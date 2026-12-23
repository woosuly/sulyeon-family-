package com.seolyeon.family;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 뉴스 브리핑 (정우설 폰) — 평일 08:00, 그 방 대화와 상관없이
 *   1) 08:00 알람: 주말·공휴일이면 쉼
 *   2) 재료: 오늘 아침 카톡으로 받은 '주요신문 헤드라인' 글이 있으면 그것, 없으면 경제 뉴스 RSS(구글 뉴스 경제·매경 헤드라인·비즈니스포스트 금융/시장) 제목
 *   3) AI로 투자 참고 요약 + 기흥·천안·청주 날씨
 *   4) 보낼 방(SDI 전우회) 알림의 답장 칸이 살아 있으면 자동 전송
 *      없으면 "브리핑 준비됨" 알림 → 누르면 요약이 채워진 카톡 공유창 (방 고르고 전송)
 *      그 뒤 21시 전에 그 방에 카톡이 오면 자동 전송하고 알림을 지움
 *   하루 한 번. 처리 기록은 설정 화면에서 확인.
 */
public class NewsRelay {
    static final String PREF = "news_relay", KAKAO = "com.kakao.talk";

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
        ensure(c);
        // 1) 뉴스 글을 받으면 오늘 재료로 저장만 (보내는 건 08:00)
        if (looksNews(text) && !sameRoom(target, fromRoom)) {
            if (text.trim().length() > sp.getString("raw", "").length() || !today().equals(sp.getString("rawDay", "")))
                sp.edit().putString("raw", text.trim()).putString("rawDay", today()).putInt("lastLen", text.trim().length()).apply();
            if (!today().equals(sp.getString("rawLog", ""))) { sp.edit().putString("rawLog", today()).apply(); log(c, "헤드라인 " + text.trim().length() + "자 받음(" + fromRoom + ") → 08:00 요약에 사용"); }
            if (!beforeSendTime() && !today().equals(sp.getString("sentDay", "")) && sp.getString("pend", "").isEmpty() && !today().equals(sp.getString("madeDay", ""))) new Thread(() -> fire(c)).start();   // 8시 지나서 왔고 오늘 아직 안 만들었으면
            return;
        }
        // 2) 보낼 방에 새 알림이 왔고, 오늘 못 보낸 게 있으면 지금 보냄 (21시까지)
        if (sameRoom(target, fromRoom) && today().equals(sp.getString("pendDay", "")) && !sp.getString("pend", "").isEmpty()
                && !beforeSendTime() && Integer.parseInt(new SimpleDateFormat("H", Locale.KOREA).format(new Date())) < 21) {
            new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException ignored) { } if (trySend(c, "대기하던 브리핑")) cancelNote(c); }).start();
        }
    }

    // ── 투자 참고 요약 (정책·국내 경제/금융/부동산/산업 위주, 사회 사건·사고 제외) ──
    static final String PROMPT = "아래는 오늘 아침 뉴스 재료다(받은 헤드라인, 기사 제목·요약). 투자 참고용 아침 브리핑으로 정리하라.\n"
        + "- 정책(정부·한은·금융당국·세제·규제)과 국내 경제·금융시장·산업/기업·부동산 위주. 사회면 사건·사고·정치 공방은 뺀다. 해외는 국내 시장·업종에 영향 있는 것만.\n"
        + "- 기사 수는 줄이고 내용을 담는다: 가장 중요한 5~7개만 골라, 각 2~3줄로 '무슨 일인지(재료에 나온 수치·주체 포함) → 시장·업종에 주는 의미'를 쓴다.\n"
        + "- 형식(카카오톡용 평문, 마크다운·굵게·링크 금지):\n📊 투자 참고 브리핑\n\n1) 제목 한 줄\n   내용 2~3줄\n\n2) …\n\n오늘 볼 것: 재료에 나온 발표·일정만 1~3개\n"
        + "- 재료에 없는 수치·사실·전망을 지어내지 말 것. 매수·매도 권유 표현 금지.\n- 전체 1,500자 이내.";
    /** 날씨 + (AI 투자 요약, 실패하면 경제 섹션만 골라 줄인 원문) */
    /** received: 카톡으로 받은 헤드라인(없으면 ""). 경제 뉴스 기사 제목·요약을 같이 넣어 5~7건으로 내용 있게 요약 (링크 없음). 재료가 없으면 null */
    static String compose(Context c, String received) {
        received = received == null ? "" : received.trim();
        java.util.List<String[]> items = rssItems();
        if (received.length() < 100 && items.isEmpty()) return null;
        StringBuilder in = new StringBuilder();
        if (!received.isEmpty()) in.append("[받은 헤드라인]\n").append(received).append("\n\n");
        if (!items.isEmpty()) { in.append("[기사 목록]\n"); for (String[] it : items) in.append("- ").append(it[0]).append(it[2].isEmpty() ? "" : " :: " + it[2]).append('\n'); }
        String sum = null;
        try { sum = ai(c, in.toString()); } catch (Exception e) { log(c, "AI 요약 실패 → 원문 줄여 보냄: " + e.getMessage()); }
        if (sum != null && sum.trim().length() >= 80) {
            sum = sum.replaceAll("\\s*\\(#\\d+\\)", "");
            if (sum.length() > 2880) sum = shorten(sum, 2880);
        } else if (!received.isEmpty()) sum = shorten(econOnly(received), 3000 - 120);
        else {   // AI 실패 + 받은 글 없음: 기사 제목 그대로
            StringBuilder o = new StringBuilder("📊 오늘 경제 뉴스\n");
            for (String[] it : items) { String add = "☞" + it[0] + "\n"; if (o.length() + add.length() > 2880) break; o.append(add); }
            sum = o.toString();
        }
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
    /** 앱이 넘겨 준 AI들(지금 쓰는 것 먼저)로 차례로, 각 2번까지 시도 */
    static String ai(Context c, String body) throws Exception {
        SharedPreferences sp = p(c);
        java.util.List<String[]> list = new java.util.ArrayList<>();
        try { org.json.JSONArray a = new org.json.JSONArray(sp.getString("ais", "[]")); for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); list.add(new String[]{ o.optString("p"), o.optString("key"), o.optString("model") }); } } catch (Exception ignored) { }
        if (list.isEmpty()) list.add(new String[]{ sp.getString("aiProv", ""), sp.getString("aiKey", ""), sp.getString("aiModel", "") });
        Exception last = null; StringBuilder why = new StringBuilder();
        for (String[] a : list) {
            if (a[1].isEmpty() || a[2].isEmpty()) continue;
            for (int t = 0; t < 2; t++) {
                try { String r = ai1(a[0], a[1], a[2], body); if (r != null && r.trim().length() >= 80) { if (why.length() > 0) log(c, "AI 재시도로 성공(" + a[0] + ") · 앞선 실패: " + why); return r; } }
                catch (Exception e) { last = e; why.append(a[0]).append(':').append(e.getMessage()).append(' '); }
                try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
            }
        }
        if (last != null) throw new Exception(why.toString().trim());
        return null;
    }
    static String ai1(String prov, String key, String model, String body) throws Exception {
        String url; JSONObject req = new JSONObject(); java.util.Map<String, String> hd = new java.util.HashMap<>();
        if ("claude".equals(prov)) {
            url = "https://api.anthropic.com/v1/messages"; hd.put("x-api-key", key); hd.put("anthropic-version", "2023-06-01");
            req.put("model", model).put("max_tokens", 4000).put("system", PROMPT)
               .put("messages", new org.json.JSONArray().put(new JSONObject().put("role", "user").put("content", body)));
        } else if ("gemini".equals(prov)) {
            url = "https://generativelanguage.googleapis.com/v1beta/models/" + java.net.URLEncoder.encode(model, "UTF-8") + ":generateContent?key=" + java.net.URLEncoder.encode(key, "UTF-8");
            req.put("systemInstruction", new JSONObject().put("parts", new org.json.JSONArray().put(new JSONObject().put("text", PROMPT))))
               .put("generationConfig", new JSONObject().put("maxOutputTokens", 16384))
               .put("contents", new org.json.JSONArray().put(new JSONObject().put("role", "user").put("parts", new org.json.JSONArray().put(new JSONObject().put("text", body)))));
        } else {
            url = "https://api.openai.com/v1/chat/completions"; hd.put("Authorization", "Bearer " + key);
            req.put("model", model).put("messages", new org.json.JSONArray().put(new JSONObject().put("role", "system").put("content", PROMPT)).put(new JSONObject().put("role", "user").put("content", body)));
        }
        java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        h.setRequestMethod("POST"); h.setDoOutput(true); h.setConnectTimeout(15000); h.setReadTimeout(150000);
        h.setRequestProperty("content-type", "application/json"); for (java.util.Map.Entry<String, String> e : hd.entrySet()) h.setRequestProperty(e.getKey(), e.getValue());
        h.getOutputStream().write(req.toString().getBytes("UTF-8"));
        int code = h.getResponseCode();
        java.io.InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
        if (code >= 400) throw new Exception("HTTP " + code);
        JSONObject j = new JSONObject(bo.toString("UTF-8")); StringBuilder out = new StringBuilder();
        if ("claude".equals(prov) && "max_tokens".equals(j.optString("stop_reason"))) throw new Exception("AI 답이 중간에 끊김(max_tokens)");
        if ("openai".equals(prov) || "gpt".equals(prov)) { String fr = j.getJSONArray("choices").getJSONObject(0).optString("finish_reason"); if ("length".equals(fr)) throw new Exception("AI 답이 중간에 끊김(length)"); }
        if ("claude".equals(prov)) { org.json.JSONArray a = j.getJSONArray("content"); for (int i = 0; i < a.length(); i++) if ("text".equals(a.getJSONObject(i).optString("type"))) out.append(a.getJSONObject(i).optString("text")); }
        else if ("gemini".equals(prov)) {
            JSONObject cand = j.getJSONArray("candidates").getJSONObject(0);
            org.json.JSONArray a = cand.getJSONObject("content").getJSONArray("parts");
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).optBoolean("thought", false)) out.append(a.getJSONObject(i).optString("text"));   // 생각 과정 제외
            String fin = cand.optString("finishReason", "STOP"); if (!"STOP".equals(fin)) throw new Exception("AI 답이 중간에 끊김(" + fin + ")");
        }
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
        if (t.getTimeInMillis() <= System.currentTimeMillis()) t.add(java.util.Calendar.DAY_OF_MONTH, 1);   // 다음 날 8시 (주말·공휴일은 깨서 확인만 하고 다시 예약)
        p(c).edit().putLong("next", t.getTimeInMillis()).apply();
        android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE); if (am == null) return;
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, 8800, new android.content.Intent(c, NewsRelayAlarm.class),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        boolean exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
        else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
    }

    /** 켜져 있으면 다음 08:00 알람이 걸려 있게 (재부팅·업데이트 뒤에도) */
    static void ensure(Context c) {
        if (!on(c)) return;
        if (p(c).getLong("next", 0) > System.currentTimeMillis()) return;
        schedule(c);
    }
    /** 08:00 실행: 만들고 → 보내 보고 → 안 되면 알림 */
    static void fire(Context c) {
        SharedPreferences sp = p(c);
        if (!on(c)) return;
        if (offDay(c)) { log(c, "주말·공휴일이라 쉼"); return; }
        if (today().equals(sp.getString("sentDay", ""))) return;
        sp.edit().putString("madeDay", today()).apply();
        String raw = today().equals(sp.getString("rawDay", "")) ? sp.getString("raw", "") : "";
        String src = raw.isEmpty() ? "경제 뉴스" : "받은 헤드라인+경제 뉴스";
        String msg = compose(c, raw);
        if (msg == null) { log(c, "뉴스를 못 가져옴(인터넷 확인)"); return; }
        sp.edit().putString("pend", msg).putString("pendDay", today()).apply();
        if (!trySend(c, "08:00 " + src)) showNote(c, msg);
    }
    /** 경제 뉴스 제목 모음 (구글 뉴스 경제, 매경 헤드라인, 비즈니스포스트 금융·시장과머니) */
    static final String[] FEEDS = {
        "https://www.mk.co.kr/rss/30000001/",
        "https://www.businesspost.co.kr/rss/Article_4.xml",
        "https://www.businesspost.co.kr/rss/Article_5.xml",
        "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=ko&gl=KR&ceid=KR:ko"
    };
    /** {제목, 링크, 요약}. 링크는 짧은 것만 (구글 뉴스 링크는 너무 길어 뺌). 매경·비즈니스포스트 먼저 */
    static java.util.List<String[]> rssItems() {
        java.util.List<String[]> out = new java.util.ArrayList<>(); java.util.Set<String> seen = new java.util.HashSet<>();
        for (String u : FEEDS) {
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                h.setConnectTimeout(8000); h.setReadTimeout(10000); h.setRequestProperty("User-Agent", "Mozilla/5.0");
                java.io.InputStream in = h.getInputStream(); java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0 && bo.size() < 600000) bo.write(buf, 0, n); in.close();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("<item[\\s>][\\s\\S]*?</item>").matcher(bo.toString("UTF-8"));
                int k = 0;
                while (m.find() && k < 15) {
                    String it = m.group();
                    String t = tag(it, "title").replaceAll("\\s+", " ").trim(), link = tag(it, "link").trim();
                    String desc = tag(it, "description").replaceAll("<[^>]+>", " ").replaceAll("&nbsp;", " ").replaceAll("\\s+", " ").trim();
                    if (desc.length() > 150) desc = desc.substring(0, 150);
                    t = t.replaceAll("\\s+-\\s+[^-]{1,20}$", "");   // 구글 뉴스 끝의 " - 언론사"
                    if (link.length() > 120 || !link.startsWith("http")) link = "";
                    String key = t.replaceAll("\\s", ""); if (t.length() < 8 || !seen.add(key)) continue;
                    out.add(new String[]{ t, link, desc.startsWith(t) ? "" : desc }); k++;
                }
            } catch (Exception ignored) { }
        }
        return out;
    }
    /** 카톡 글은 글자에 링크를 숨길 수 없어 주소를 짧게 (is.gd, 실패하면 원래 주소) */
    static String shortUrl(String u) {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL("https://is.gd/create.php?format=simple&url=" + java.net.URLEncoder.encode(u, "UTF-8")).openConnection();
            h.setConnectTimeout(5000); h.setReadTimeout(5000);
            if (h.getResponseCode() != 200) return u;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(h.getInputStream(), "UTF-8"));
            String s = r.readLine(); r.close();
            return s != null && s.trim().startsWith("https://is.gd/") ? s.trim() : u;
        } catch (Exception e) { return u; }
    }
    static String tag(String x, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<" + name + "[^>]*>(?:\\s*<!\\[CDATA\\[)?([\\s\\S]*?)(?:\\]\\]>\\s*)?</" + name + ">").matcher(x);
        return m.find() ? m.group(1).replace("&quot;", "\"").replace("&amp;", "&").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">") : "";
    }
    // ── 답장 칸이 없을 때: 알림 → 카톡 공유창 ──
    static final int NOTE_ID = 8801;
    static void showNote(Context c, String msg) {
        try {
            Notify.createChannels(c);
            android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, msg);
            android.content.Intent kakao = new android.content.Intent(send).setPackage(KAKAO);
            android.content.Intent go = c.getPackageManager().resolveActivity(kakao, 0) != null ? kakao : android.content.Intent.createChooser(send, "브리핑 보내기");
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 8801, go, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder b = (android.os.Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(c, Notify.CH_FAMILY) : new android.app.Notification.Builder(c))
                    .setSmallIcon(c.getApplicationInfo().icon).setContentTitle("📊 브리핑 준비됨 · 눌러서 " + room(c) + "에 보내기")
                    .setContentText("카톡이 열리면 " + room(c) + "을 고르고 전송").setStyle(new android.app.Notification.BigTextStyle().bigText(msg.length() > 400 ? msg.substring(0, 400) + "…" : msg))
                    .setContentIntent(pi).setAutoCancel(true);
            ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(NOTE_ID, b.build());
        } catch (Exception e) { log(c, "알림 실패: " + e.getMessage()); }
    }
    static void cancelNote(Context c) { try { ((android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NOTE_ID); } catch (Exception ignored) { } }

    static synchronized boolean trySend(Context c, String what) {
        SharedPreferences sp = p(c);
        String msg = sp.getString("pend", ""), target = room(c);
        if (msg.isEmpty()) return false;
        if (offDay(c) && !what.equals("시험 발송")) { sp.edit().remove("pend").apply(); log(c, "주말·공휴일이라 안 보냄"); return false; }
        if (today().equals(sp.getString("sentDay", ""))) { sp.edit().remove("pend").apply(); return false; }
        String[] err = new String[1];
        String real = MsgHub.findRoom(KAKAO, target);   // 알림에 찍힌 실제 방 이름
        sp.edit().putString("lastMsg", msg).apply();   // 설정 화면 '브리핑 보기'용
        if (MsgHub.send(c, KAKAO, real != null ? real : target, msg, err)) {
            sp.edit().remove("pend").putString("sentDay", today()).apply();
            log(c, what + " → " + target + " 보냄 (" + msg.length() + "자, " + msg.split("\n", -1).length + "줄)");
            return true;
        }
        log(c, what + " → " + target + " 대기: " + err[0]);
        return false;
    }

    /** "🌤 12/21(월) 청주 날씨 · 맑음 · 지금 -3° · 최저 -8° / 최고 2° · 비 올 확률 10%" */
    /** 기흥·천안·청주 날씨 (한 줄씩) */
    static final String[] CITY = { "기흥", "천안", "청주" };
    static final double[][] CITY_LL = { { 37.2753, 127.1159 }, { 36.8151, 127.1139 }, { 36.6424, 127.4890 } };
    static String weather() {
        String day = new SimpleDateFormat("M/d(E)", Locale.KOREA).format(new Date());
        StringBuilder o = new StringBuilder("🌤 " + day + " 날씨");
        int ok = 0;
        for (int i = 0; i < CITY.length; i++) {
            try {
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL("https://api.open-meteo.com/v1/forecast?latitude=" + CITY_LL[i][0] + "&longitude=" + CITY_LL[i][1]
                        + "&current=temperature_2m&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&forecast_days=1&timezone=Asia%2FSeoul").openConnection();
                h.setConnectTimeout(8000); h.setReadTimeout(8000);
                java.io.InputStream in = h.getInputStream(); java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
                JSONObject j = new JSONObject(bo.toString("UTF-8")), cur = j.getJSONObject("current"), d = j.getJSONObject("daily");
                int code = d.getJSONArray("weather_code").optInt(0, 0);
                long tmax = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)), tmin = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)), now = Math.round(cur.getDouble("temperature_2m"));
                int pop = d.getJSONArray("precipitation_probability_max").optInt(0, -1);
                o.append("\n").append(icon(code)).append(" ").append(CITY[i]).append(" ").append(GlanceWidget.wxDesc(code)).append(" · 지금 ").append(now).append("° · ")
                 .append(tmin).append("° / ").append(tmax).append("°").append(pop >= 20 ? " · 비·눈 " + pop + "%" : "");
                ok++;
            } catch (Exception e) { o.append("\n· ").append(CITY[i]).append(" 날씨 못 불러옴"); }
        }
        return ok == 0 ? "🌤 " + day + " 날씨는 지금 불러오지 못했습니다" : o.toString();
    }
    static String icon(int c) { return c <= 0 ? "☀️" : c <= 2 ? "🌤" : c == 3 ? "☁️" : c <= 48 ? "🌫" : c <= 67 ? "🌧" : c <= 77 ? "❄️" : c <= 82 ? "🌦" : c <= 86 ? "❄️" : "⛈"; }
}
