package com.seolyeon.family;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 뉴스 브리핑 자동 공유 (정우설 폰)
 *   카톡으로 매일 오는 "★★12월 21일 주요신문 헤드라인★★" 같은 글을 받으면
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
        if (looksNews(text) && !target.equals(fromRoom)) {
            if (today().equals(sp.getString("sentDay", ""))) return;   // 오늘 이미 보냄 (카톡이 같은 알림을 다시 올릴 때 포함)
            if (offDay(c)) { if (!today().equals(sp.getString("offLog", ""))) { sp.edit().putString("offLog", today()).apply(); log(c, "뉴스 받음 · 주말·공휴일이라 안 보냄"); } return; }
            final String body = text.trim();
            new Thread(() -> {
                String msg = weather() + "\n\n" + shorten(body, 3000 - 120);
                sp.edit().putString("pend", msg).putString("pendDay", today()).putInt("lastLen", body.length())
                        .putBoolean("cut", body.endsWith("…") || body.endsWith("...")).apply();
                String got = "뉴스 " + body.length() + "자 받음(" + fromRoom + ")";
                if (beforeSendTime()) { schedule(c); log(c, got + " → 08:00에 보냄"); }
                else trySend(c, got);
            }).start();
            return;
        }
        // 2) 보낼 방에 새 알림이 왔고, 오늘 못 보낸 게 있으면 지금 보냄 (21시까지)
        if (target.equals(fromRoom) && today().equals(sp.getString("pendDay", "")) && !sp.getString("pend", "").isEmpty()
                && !beforeSendTime() && Integer.parseInt(new SimpleDateFormat("H", Locale.KOREA).format(new Date())) < 21) {
            new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException ignored) { } trySend(c, "대기하던 브리핑"); }).start();
        }
    }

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
        if (MsgHub.send(c, KAKAO, target, msg, err)) {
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
