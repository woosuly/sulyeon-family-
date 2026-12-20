package com.seolyeon.family;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.Arrays;
import java.util.List;

/**
 * 폰에 뜨는 알림 중 문자 앱의 문자와 카드 결제·취소 문자만 골라 보관함(CardQueue)에 넣음.
 * 다른 앱 알림과 인증번호 문자는 저장하지 않음. 카드 문자가 새로 들어오면 '가계부 확인 대기' 알림을 띄움.
 */
public class CardNotifListener extends NotificationListenerService {
    /** 문자 앱 (삼성 메시지, 구글 메시지, 기본 문자) */
    private static final List<String> SMS_APPS = Arrays.asList(
            "com.samsung.android.messaging", "com.google.android.apps.messaging",
            "com.android.mms", "com.android.messaging");

    /** 네이버 앱 (예약 알림이 오는 곳) */
    private static final List<String> NAVER_APPS = Arrays.asList(
            "com.nhn.android.search", "com.nhn.android.nmap", "com.nhn.android.calendar", "com.naver.booking");

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || getPackageName().equals(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle x = n.extras;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;   // '새 메시지 3개' 같은 묶음 요약은 건너뜀
            String pkg = sbn.getPackageName();
            if ((n.flags & Notification.FLAG_ONGOING_EVENT) == 0 && x.getCharSequence(Notification.EXTRA_TITLE) != null) MsgHub.seen(this, pkg);   // 설정의 '알림 받을 앱' 목록용 (앱 이름만)
            boolean smsApp = SMS_APPS.contains(sbn.getPackageName());
            CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
            String from = title == null ? "" : title.toString();

            // 알림 하나에 문자 여러 개가 묶여 올 수 있어 모두 확인
            Set<String> texts = new LinkedHashSet<>();
            addCs(texts, x.getCharSequence(Notification.EXTRA_BIG_TEXT));
            addCs(texts, x.getCharSequence(Notification.EXTRA_TEXT));
            CharSequence[] lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) for (CharSequence l : lines) addCs(texts, l);
            Parcelable[] msgs = android.os.Build.VERSION.SDK_INT >= 24 ? x.getParcelableArray(Notification.EXTRA_MESSAGES) : null;
            if (msgs != null) for (Parcelable m : msgs) {
                if (m instanceof Bundle) addCs(texts, ((Bundle) m).getCharSequence("text"));
            }

            // 네이버(앱·지도·캘린더) 예약 확정·변경·취소 알림 → 비서가 일정 후보로 정리
            if (NAVER_APPS.contains(sbn.getPackageName())) {
                StringBuilder all = new StringBuilder(from);
                for (String t : texts) all.append(' ').append(t);
                String t = all.toString();
                if (t.contains("예약") && t.matches("(?s).*(확정|완료|접수|변경|취소|방문|이용일|일시).*") && !CardQueue.isSecret(t)) {
                    CardQueue.add(this, "[네이버 예약] " + t, sbn.getPostTime(), "네이버", "sms");
                    KakaoAsk.notifyInbox(this, "네이버 예약", "네이버 예약", t);
                }
                return;
            }
            // 카톡: 허용한 대화방, 또는 1:1 대화의 예약·택배 같은 알림톡만 받음
            if ("com.kakao.talk".equals(sbn.getPackageName())) {
                CharSequence sub = x.getCharSequence(Notification.EXTRA_SUB_TEXT);
                CharSequence conv = android.os.Build.VERSION.SDK_INT >= 28 ? x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) : null;
                String room = conv != null ? conv.toString() : sub != null ? sub.toString() : from;
                boolean group = conv != null || sub != null;
                if (room == null || room.isEmpty()) return;
                CardQueue.kakaoSeen(this, room, group);
                MsgHub.remember(this, pkg, room, n);   // 답장 칸 기억 (말로 "OO방에 보내 줘")
                try { NewsRelay.onKakao(this, room, longest(x)); } catch (Exception ignored) { }   // 뉴스 브리핑 → 날씨 붙여 지정 방에 공유
                boolean allow = CardQueue.kakaoAllowed(this, room);
                CharSequence body = x.getCharSequence(Notification.EXTRA_TEXT);
                if (body == null) return;
                String t = body.toString();
                if (allow || (!group && CardQueue.ALIMTALK.matcher(t).find() && CardQueue.HAS_WHEN.matcher(t).find())) {
                    CardQueue.add(this, t, sbn.getPostTime(), from, "kakao", room);
                }
                if (allow) KakaoAsk.incoming(this, room, from, t);   // 받는 방이면 "읽어드릴까요?" 팝업
                return;
            }

            // 위챗·회사 메신저 등 '알림 받을 앱': 방 이름·보낸 사람·내용 → 보관함 (본인 화면에만)
            if (!smsApp && MsgHub.allowed(this, pkg)) {
                CharSequence conv = android.os.Build.VERSION.SDK_INT >= 28 ? x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) : null;
                String room = conv != null ? conv.toString() : from, app = MsgHub.label(this, pkg);
                if (room == null || room.isEmpty()) return;
                MsgHub.remember(this, pkg, room, n);
                boolean any = false;
                if (msgs != null && msgs.length > 0) {   // 대화형 알림: 보낸 사람이 따로 들어 있음
                    for (Parcelable m : msgs) if (m instanceof Bundle) {
                        CharSequence tx = ((Bundle) m).getCharSequence("text"), sd = ((Bundle) m).getCharSequence("sender");
                        if (tx != null && tx.length() > 0) { CardQueue.add(this, tx.toString(), sbn.getPostTime(), sd != null ? sd.toString() : room, "app", room, app, pkg); any = true; }
                    }
                }
                if (!any) {
                    CharSequence body = x.getCharSequence(Notification.EXTRA_BIG_TEXT); if (body == null) body = x.getCharSequence(Notification.EXTRA_TEXT);
                    if (body == null) return;
                    String t = body.toString().replaceFirst("^\\[\\d+条\\]\\s*", "").replaceFirst("^\\[\\d+개?\\]\\s*", ""), who = room;
                    java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^(.{1,24}?)\\s?[:：]\\s(.+)$", java.util.regex.Pattern.DOTALL).matcher(t);
                    if (mm.find()) { who = mm.group(1).trim(); t = mm.group(2).trim(); }   // 단체방: "보낸 사람: 내용"
                    CardQueue.add(this, t, sbn.getPostTime(), who, "app", room, app, pkg);
                }
                return;
            }

            int added = 0;
            for (String t : texts) {
                if (CardQueue.looksCard(t)) {
                    if (CardQueue.add(this, t, sbn.getPostTime(), from, "card")) added++;
                } else if (smsApp) {
                    CardQueue.add(this, t, sbn.getPostTime(), from, "sms");   // 택배·예약 등: 앱을 열 때 비서가 정리
                }
            }
            // 연락처에 저장된 사람의 문자면 "읽어드릴까요?" 팝업
            if (smsApp) MsgHub.remember(this, pkg, from, n);
            if (smsApp && added == 0) { CharSequence body = x.getCharSequence(Notification.EXTRA_TEXT); if (body != null) KakaoAsk.incomingSms(this, from, body.toString()); }
            if (added > 0) {
                int total = CardQueue.size(this);
                Map<String, String> d = new HashMap<>();
                d.put("k", "card");
                d.put("id", "");
                d.put("tag", "card-pending");
                d.put("title", "가계부 확인 대기 " + total + "건");
                d.put("body", "카드 결제 문자를 받았습니다. 눌러서 가계부 반영을 확인하세요.");
                Notify.show(this, d);
                SeolyeonNativePlugin.fireCardQueued(total);
            }
        } catch (Exception ignored) { }
    }

    /** 알림에 담긴 글 중 가장 긴 것 (긴 글은 큰 글씨 칸이나 대화 목록 마지막에 통째로 들어옴) */
    private static String longest(Bundle x) {
        String best = "";
        CharSequence[] cs = { x.getCharSequence(Notification.EXTRA_BIG_TEXT), x.getCharSequence(Notification.EXTRA_TEXT) };
        for (CharSequence c : cs) if (c != null && c.length() > best.length()) best = c.toString();
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            Parcelable[] ms = x.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (ms != null) for (Parcelable m : ms) if (m instanceof Bundle) { CharSequence t = ((Bundle) m).getCharSequence("text"); if (t != null && t.length() > best.length()) best = t.toString(); }
        }
        return best;
    }

    private static void addCs(Set<String> s, CharSequence cs) {
        if (cs != null && cs.length() > 0) s.add(cs.toString());
    }
}
