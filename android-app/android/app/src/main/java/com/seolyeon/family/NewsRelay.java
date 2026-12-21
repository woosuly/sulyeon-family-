package com.seolyeon.family;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 뉴스 브리핑 자동 공유 (정우설 폰)
 *   카톡으로 매일 오는 "★★12월 21일 주요신문 헤드라인★★" 같은 글을 받으면 (그 방 멤버가 올린 것 포함)
 *   맨 위에 청주 날씨를 붙여 지정한 카톡방(기본: SDI 전우회)에 바로 보냄.
 *   카톡은 단톡방에 보내는 공식 통로가 없어서, 그 방 알림의 '답장' 칸으로 보냄
 *   → 그 방 답장 칸이 없으면(24시간 안에 그 방 알림이 없었으면) 기다렸다가 그 방에 새 알림이 오면 그때 보냄 (그날 21시까지).
 *   보내는 시각은 아침 08:00 기준: 그 전에 받으면 08:00에 보내고, 08:00 이후에 받으면 바로 보냄.
 *   주말·공휴일(앱이 넘겨 준 공휴일 목록)엔 보내지 않음.
 *   하루 한 번만 보냄. 처리 기록은 설정 화면에서 확인.
 */
public class NewsRelay {
    static final String PREF = "news_relay", KAKAO = "com.kakao.talk";
    static final double LAT = 36.6424, LON = 127.4890;   // 청주

    static SharedPreferences p(Context c) { return c.getSharedPreferences(PREF, Context.MODE_PRIVATE); }
    static boolean on(Context c) { return p(c).getBoolean("on", false); }
    static String room(Context c) { return p(c).getString("room", "SDI 전우회"); }
    /** 주말·공휴일이면 쉼 */
    static boolean offDay(Context c) {
        int w = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK);
        if (w == java.util.Calendar.SATURDAY || w == java.util.Calendar.SUNDAY) return true;
        return ("," + p(c).getString("holi", "") + ",").contains("," + today() + ",");
    }
    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(new Date()); }
    static void log(Context c, String s) { p(c).edit().putString("log", new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date()) + " " + s).apply(); }

    /** 뉴스 브리핑처럼 보이는 글 */
    static boolean looksNews(String t) {
        if (t == null || t.length() < 300) return false;
        if (t.contains("주요신문 헤드라인") || t.contains("주요 신문 헤드라인")) return true;
        int sec = t.split("《", -1).length - 1, items = t.split("☞", -1).length - 1;
        return sec >= 3 && items >= 8;
    }

    /** 카톡 알림마다 호출 (방 이름, 글) */
    static void onKakao(Context c, String fromRoom, String text) {
        if (!on(c)) return;
        String target = room(c);
        SharedPreferences sp = p(c);
        // 1) 뉴스가 왔으면: 날씨 붙여 보낼 준비
        if (looksNews(text)) {   // 다른 방에서 오든, 그 방(SDI 전우회)에서 누가 올리든 반응 — 같은 방이면 그 글에 바로 이어서 보냄
            if (today().equals(sp.getString("sentDay", ""))) return;   // 오늘 이미 보냄 (카톡이 같은 알림을 다시 올릴 때 포함)
            if (offDay(c)) { if (!today().equals(sp.getString("offLog", ""))) { sp.edit().putString("offLog", today()).apply(); log(c, "뉴스 받음 · 주말·공휴일이라 안 보냄"); } return; }
            final String body = text.trim();
            new Thread(() -> {
                String msg = compose(c, body);
                sp.edit().putString("pend", msg).putString("pendDay", today()).putInt("lastLen", body.length())
                        .putBoolean("cut", body.endsWith("…") || body.endsWith("...")).apply();
                String got = "뉴스 " + body.length() + "자 받음(" + fromRoom + ")";
                if (beforeSendTime()) { schedule(c); log(c, got + " → 08:00에 보냄"); }
                else trySend(c, got);
            }).start();
            return;
        }
        // 2) 보낼 방에 새 알림이 왔고, 오늘 못 보낸 게 있으면 지금 보냄 (21시까지)
        if (sameRoom(target, fromRoom) && today().equals(sp.getString("pendDay", "")) && !sp.getString("pend", "").isEmpty()
                && !beforeSendTime() && Integer.parseInt(new SimpleDateFormat("H", Locale.KOREA).format(new Date())) < 21) {
            new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException ignored) { } trySend(c, "대기하던 브리핑"); }).start();
        }
    }

    // ── 투자 참고 요약 (정책·국내 경제/금융/부동산/산업 위주, 사회 사건·사고 제외) ──
    static final String PROMPT = "아래는 오늘 주요신문 헤드라인 모음이다. 투자 참고용 아침 브리핑으로 다시 정리하라.\n"
        + "- 정책(정부·한은·금융당국·세제·규제)과 국내 경제·금융시장·산업/기업·부동산 위주. 사회면 사건·사고·정치 공방은 뺀다. 해외 기사는 국내 시장·업종에 영향 있는 것만.\n"
        + "- 형식(카카오톡용 평문, 마크다운·굵게 금지):\n📊 투자 참고 브리핑\n\n[정책]\n• 핵심 한 줄 → 시장·업종 시사점\n[시장·금융]\n…\n[산업·기업]\n…\n[부동산]\n…\n[해외 변수]\n…\n\n오늘 볼 것: 원문에 나온 발표·일정만 1~3개\n"
        + "- 섹션별 2~4개, 해당 없으면 섹션 생략. 원문에 없는 수치·사실·전망을 지어내지 말 것. 매수·매도 권유 표현 금지.\n- 전체 1,600자 이내.";
    /** 날씨 + (AI 투자 요약, 실패하면 경제 섹션만 골라 줄인 원문) */
    static String compose(Context c, String body) {
        String sum = null;
        try { sum = ai(c, body); } catch (Exception e) { log(c, "AI 요약 실패 → 경제 섹션만 보냄: " + e.getMessage()); }
        if (sum == null || sum.trim().length() < 80) sum = shorten(econOnly(body), 3000 - 120);
        else if (sum.length() > 2880) sum = shorten(sum, 2880);
        return weather() + "\n\n" + sum.trim();
    }
    /** 《경 제》《금 융》《기 업》《부 동 산》 같은 투자 관련 섹션만 남김 (머리말 줄은 유지) */
    static String econOnly(String t) {
        StringBuilder o = new StringBuilder(); boolean keep = true, any = false;
        for (String line : t.split("\n")) {
            String l = line.trim();
            if (l.startsWith("《")) { String h = l.replaceAll("[\\s《》]", ""); keep = h.matches(".*(경제|금융|기업|부동산|정책|산업|증권|재테크|산업).*"); any |= keep; }
            if (keep) o.append(line).append('\n');
        }
        return any ? o.toString().trim() : t;
    }
    /** 앱이 넘겨 준 AI 키로 요약 (claude / gpt / gemini) */
    static String ai(Context c, String body) throws Exception {
        SharedPreferences sp = p(c);
        String prov = sp.getString("aiProv", ""), key = sp.getString("aiKey", ""), model = sp.getString("aiModel", "");
        if (key.isEmpty() || model.isEmpty()) return null;
        String url; JSONObject req = new JSONObject(); java.util.Map<String, String> hd = new java.util.HashMap<>();
        if ("claude".equals(prov)) {
            url = "https://api.anthropic.com/v1/messages"; hd.put("x-api-key", key); hd.put("anthropic-version", "2023-06-01");
            req.put("model", model).put("max_tokens", 2000).put("system", PROMPT)
               .put("messages", new org.json.JSONArray().put(new JSONObject().put("role", "user").put("content", body)));
        } else if ("gemini".equals(prov)) {
            url = "https://generativelanguage.googleapis.com/v1beta/models/" + java.net.URLEncoder.encode(model, "UTF-8") + ":generateContent?key=" + java.net.URLEncoder.encode(key, "UTF-8");
            req.put("systemInstruction", new JSONObject().put("parts", new org.json.JSONArray().put(new JSONObject().put("text", PROMPT))))
               .put("contents", new org.json.JSONArray().put(new JSONObject().put("role", "user").put("parts", new org.json.JSONArray().put(new JSONObject().put("text", body)))));
        } else {
            url = "https://api.openai.com/v1/chat/completions"; hd.put("Authorization", "Bearer " + key);
            req.put("model", model).put("messages", new org.json.JSONArray().put(new JSONObject().put("role", "system").put("content", PROMPT)).put(new JSONObject().put("role", "user").put("content", body)));
        }
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        h.setRequestMethod("POST"); h.setDoOutput(true); h.setConnectTimeout(15000); h.setReadTimeout(90000);
        h.setRequestProperty("content-type", "application/json"); for (java.util.Map.Entry<String, String> e : hd.entrySet()) h.setRequestProperty(e.getKey(), e.getValue());
        h.getOutputStream().write(req.toString().getBytes("UTF-8"));
        int code = h.getResponseCode();
        java.io.InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
        if (code >= 400) throw new Exception("HTTP " + code);
        JSONObject j = new JSONObject(bo.toString("UTF-8")); StringBuilder out = new StringBuilder();
        if ("claude".equals(prov)) { org.json.JSONArray a = j.getJSONArray("content"); for (int i = 0; i < a.length(); i++) if ("text".equals(a.getJSONObject(i).optString("type"))) out.append(a.getJSONObject(i).optString("text")); }
        else if ("gemini".equals(prov)) { org.json.JSONArray a = j.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts"); for (int i = 0; i < a.length(); i++) out.append(a.getJSONObject(i).optString("text")); }
        else out.append(j.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content"));
        return out.toString().replace("**", "").trim();
    }

    /** 방 이름 비교: 띄어쓰기·끝 인원수 무시 ("SDI 전우회" = "SDI전우회 32") */
    static String norm(String r) { return r == null ? "" : r.replaceAll("\\s+", "").replaceAll("\\d+$", "").toLowerCase(); }
    static boolean sameRoom(String a, String b) { String x = norm(a), y = norm(b); return !x.isEmpty() && (x.equals(y) || x.startsWith(y) || y.startsWith(x)); }

    /** 3,000자 안으로 줄임: 기사마다 제목 + 첫 설명 한 토막 → 그래도 길면 제목만 → 그래도 길면 뒤를 자름 (AI 없이, 원문 표현 그대로) */
    static String shorten(String t, int max) {
        if (t.length() <= max) return t;
        String a = trim(t, 1); if (a.length() <= max) return a;
        String b = trim(t, 0); if (b.length() <= max) return b;
        int cut = b.lastIndexOf('\n', max - 2); return b.substring(0, cut > 0 ? cut : max - 2) + "\n…";
    }
    /** keep: 제목 뒤 '...' 토막을 몇 개 남길지 */
    static String trim(String t, int keep) {
        StringBuilder o = new StringBuilder();
        for (String line : t.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            if (l.startsWith("《") && o.length() > 0) o.append('\n');
            if (l.startsWith("☞")) {
                String[] seg = l.split("\\.\\.\\.");
                StringBuilder s = new StringBuilder(seg[0].trim());
                for (int i = 1; i <= keep && i < seg.length; i++) s.append("...").append(seg[i].trim());
                l = s.toString();
            }
            o.append(l).append('\n');
        }
        return o.toString().trim();
    }

    static final int SEND_H = 8;
    static boolean beforeSendTime() { return java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < SEND_H; }
    /** 오늘 08:00에 깨워 보내기 (정확한 알람 권한이 없으면 몇 분 늦을 수 있음) */
    static void schedule(Context c) {
        java.util.Calendar t = java.util.Calendar.getInstance();
        t.set(java.util.Calendar.HOUR_OF_DAY, SEND_H); t.set(java.util.Calendar.MINUTE, 0); t.set(java.util.Calendar.SECOND, 0); t.set(java.util.Calendar.MILLISECOND, 0);
        android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE); if (am == null) return;
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, 8800, new android.content.Intent(c, NewsRelayAlarm.class),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        boolean exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
        else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
    }

    static synchronized boolean trySend(Context c, String what) {
        SharedPreferences sp = p(c);
        String msg = sp.getString("pend", ""), target = room(c);
        if (msg.isEmpty()) return false;
        if (offDay(c) && !what.equals("시험 발송")) { sp.edit().remove("pend").apply(); log(c, "주말·공휴일이라 안 보냄"); return false; }
        if (today().equals(sp.getString("sentDay", ""))) { sp.edit().remove("pend").apply(); return false; }
        String[] err = new String[1];
        String real = MsgHub.findRoom(KAKAO, target);   // 알림에 찍힌 실제 방 이름
        if (MsgHub.send(c, KAKAO, real != null ? real : target, msg, err)) {
            sp.edit().remove("pend").putString("sentDay", today()).apply();
            log(c, what + " → " + target + " 보냄" + (sp.getBoolean("cut", false) ? " (알림에 일부만 담겨 잘렸을 수 있음)" : ""));
            return true;
        }
        log(c, what + " → " + target + " 대기: " + err[0]);
        return false;
    }

    /** "🌤 12/21(월) 청주 날씨 · 맑음 · 지금 -3° · 최저 -8° / 최고 2° · 비 올 확률 10%" */
    static String weather() {
        String day = new SimpleDateFormat("M/d(E)", Locale.KOREA).format(new Date());
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL("https://api.open-meteo.com/v1/forecast?latitude=" + LAT + "&longitude=" + LON
                    + "&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&forecast_days=1&timezone=Asia%2FSeoul").openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(8000);
            java.io.InputStream in = h.getInputStream(); java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
            JSONObject j = new JSONObject(bo.toString("UTF-8")), cur = j.getJSONObject("current"), d = j.getJSONObject("daily");
            int code = d.getJSONArray("weather_code").optInt(0, cur.optInt("weather_code", 0));
            long tmax = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)), tmin = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)), now = Math.round(cur.getDouble("temperature_2m"));
            int pop = d.getJSONArray("precipitation_probability_max").optInt(0, -1);
            return icon(code) + " " + day + " 청주 날씨 · " + GlanceWidget.wxDesc(code) + " · 지금 " + now + "° · 최저 " + tmin + "° / 최고 " + tmax + "°" + (pop >= 0 ? " · 비·눈 올 확률 " + pop + "%" : "");
        } catch (Exception e) {
            return "🌤 " + day + " 청주 날씨는 지금 불러오지 못했습니다";
        }
    }
    static String icon(int c) { return c <= 0 ? "☀️" : c <= 2 ? "🌤" : c == 3 ? "☁️" : c <= 48 ? "🌫" : c <= 67 ? "🌧" : c <= 77 ? "❄️" : c <= 82 ? "🌦" : c <= 86 ? "❄️" : "⛈"; }
}
