package com.seolyeon.family;

import android.content.Context;
import android.content.Intent;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.getcapacitor.PermissionState;
import com.getcapacitor.JSArray;
import android.Manifest;
import android.content.ComponentName;
import android.database.Cursor;
import android.provider.Telephony;
import android.provider.ContactsContract;
import androidx.core.app.NotificationManagerCompat;
import org.json.JSONArray;
import androidx.core.content.ContextCompat;
import android.graphics.Color;
import android.view.View;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

/** 알림이 잘 오도록 휴대폰 설정 화면을 열어 주는 기능 */
@CapacitorPlugin(name = "SeolyeonNative",
    permissions = { @Permission(alias = "sms", strings = { Manifest.permission.READ_SMS }),
                    @Permission(alias = "contacts", strings = { Manifest.permission.READ_CONTACTS }),
                    @Permission(alias = "calendar", strings = { Manifest.permission.READ_CALENDAR }),
                    @Permission(alias = "phone", strings = { Manifest.permission.CALL_PHONE }) })
public class SeolyeonNativePlugin extends Plugin {
    private static SeolyeonNativePlugin instance;
    private static String pendK = null, pendId = null;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @Override
    public void load() {
        instance = this;
        tts = new TextToSpeech(getContext(), status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (!ttsReady) return;
            // 읽기가 끝나면 웹화면에 알려 스피커 버튼을 원래대로
            tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { JSObject r = new JSObject(); r.put("id", id); notifyListeners("ttsDone", r); }
                @Override public void onError(String id) { JSObject r = new JSObject(); r.put("id", id); notifyListeners("ttsDone", r); }
            });
        });
    }

    /** 알림을 눌러 앱이 열렸을 때 어떤 화면인지 기억 */
    static void takeIntent(Intent i) {
        if (i == null) return;
        String act = i.getAction();
        if (Intent.ACTION_ASSIST.equals(act) || Intent.ACTION_VOICE_COMMAND.equals(act) || "com.seolyeon.family.VOICE".equals(act)) {
            pendK = "voice"; pendId = ""; i.setAction(Intent.ACTION_MAIN); return;
        }
        String k = i.getStringExtra("push_k");
        if (k == null || k.isEmpty()) return;
        pendK = k;
        pendId = i.getStringExtra("push_id");
        i.removeExtra("push_k");
    }

    /** 앱이 이미 열려 있을 때 알림을 누르면 화면에 바로 알림 */
    static void firePushOpen() {
        if (instance == null || pendK == null) return;
        JSObject r = new JSObject();
        r.put("k", pendK);
        r.put("id", pendId == null ? "" : pendId);
        pendK = null;
        pendId = null;
        instance.notifyListeners("pushOpen", r, true);
    }

    /** 앱이 처음 열릴 때 알림으로 열렸는지 확인 (한 번만) */
    @PluginMethod
    public void takeLaunchPush(PluginCall call) {
        JSObject r = new JSObject();
        if (pendK != null) {
            r.put("k", pendK);
            r.put("id", pendId == null ? "" : pendId);
            pendK = null;
            pendId = null;
        }
        call.resolve(r);
    }

    /** 글을 소리로 읽기 */
    @PluginMethod
    public void speak(PluginCall call) {
        String text = call.getString("text", "");
        String lang = call.getString("lang", "ko-KR");
        Float rate = call.getFloat("rate", 0.9f);
        if (tts == null || !ttsReady) {
            call.reject("not ready");
            return;
        }
        tts.setLanguage(Locale.forLanguageTag(lang));
        tts.setSpeechRate(rate);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, call.getString("id", "hs"));
        call.resolve();
    }

    @PluginMethod
    public void stopSpeak(PluginCall call) {
        if (tts != null) tts.stop();
        call.resolve();
    }

    /** 시험 알림 */
    @PluginMethod
    public void testNotify(PluginCall call) {
        Map<String, String> d = new HashMap<>();
        d.put("k", "test");
        d.put("title", "설연");
        d.put("body", "알림 시험입니다. 화면 위에 이렇게 뜨면 정상이에요.");
        d.put("tag", "test");
        Notify.show(getContext(), d);
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        if (tts != null) tts.shutdown();
        super.handleOnDestroy();
    }

    /** 절전(배터리 최적화) 예외 여부 */
    @PluginMethod
    public void batteryStatus(PluginCall call) {
        boolean ignoring = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getContext().getPackageName());
        }
        JSObject r = new JSObject();
        r.put("ignoring", ignoring);
        call.resolve(r);
    }

    /** 절전 예외 요청 창 */
    @PluginMethod
    public void requestIgnoreBattery(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getContext().getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            openAppDetails();
            call.resolve();
        }
    }

    /** 알림 설정 화면 (channel 값이 있으면 그 알림 종류 화면) */
    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        try {
            Intent i;
            String channel = call.getString("channel");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (channel != null) {
                    i = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
                    i.putExtra(Settings.EXTRA_CHANNEL_ID, channel);
                } else {
                    i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                }
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getContext().getPackageName());
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
            } else {
                openAppDetails();
            }
            call.resolve();
        } catch (Exception e) {
            openAppDetails();
            call.resolve();
        }
    }

    /** 앱 정보 화면 */
    @PluginMethod
    public void openAppSettings(PluginCall call) {
        openAppDetails();
        call.resolve();
    }

    private void openAppDetails() {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        i.setData(Uri.parse("package:" + getContext().getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(i);
    }

    /** Google 로그인 (앱 안 웹화면에서는 Google 로그인 페이지가 막혀 있어 안드로이드 기본 로그인 창 사용) */
    @PluginMethod
    public void googleSignIn(PluginCall call) {
        String cid = call.getString("clientId");
        if (cid == null || cid.isEmpty()) { call.reject("clientId 없음"); return; }
        GetSignInWithGoogleOption opt = new GetSignInWithGoogleOption.Builder(cid).build();
        GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
        CredentialManager cm = CredentialManager.create(getContext());
        cm.getCredentialAsync(getActivity(), req, null, ContextCompat.getMainExecutor(getContext()),
            new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                @Override
                public void onResult(GetCredentialResponse r) {
                    Credential c = r.getCredential();
                    if (c instanceof CustomCredential && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                        try {
                            GoogleIdTokenCredential g = GoogleIdTokenCredential.createFrom(((CustomCredential) c).getData());
                            JSObject o = new JSObject();
                            o.put("idToken", g.getIdToken());
                            call.resolve(o);
                        } catch (Exception e) { call.reject("토큰 읽기 실패: " + e.getMessage()); }
                    } else call.reject("Google 계정 정보가 아님");
                }
                @Override
                public void onError(GetCredentialException e) { call.reject(e.getType() + " " + e.getMessage()); }
            });
    }

    /** 상태바·내비게이션 바 영역 색 (웹 테마 색에 맞춤) */
    @PluginMethod
    public void setBars(PluginCall call) {
        String c = call.getString("color");
        getActivity().runOnUiThread(() -> {
            try {
                int col = Color.parseColor(c);
                View wv = getBridge().getWebView();
                ((View) wv.getParent()).setBackgroundColor(col);
                double lum = (0.299 * Color.red(col) + 0.587 * Color.green(col) + 0.114 * Color.blue(col)) / 255.0;
                WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(getActivity().getWindow(), getActivity().getWindow().getDecorView());
                ic.setAppearanceLightStatusBars(lum > 0.6);
                ic.setAppearanceLightNavigationBars(lum > 0.6);
                call.resolve();
            } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
        });
    }

    /** 안드로이드 공유창 (카톡·문자 등으로 글 보내기) */
    @PluginMethod
    public void share(PluginCall call) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, call.getString("text", ""));
            Intent c = Intent.createChooser(i, "공유");
            c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(c);
            call.resolve();
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    // ═══ 카드 결제 문자 → 가계부 ═══

    /** 앱이 열려 있을 때 새 카드 문자가 들어오면 웹화면에 바로 알림 */
    static void fireCardQueued(int n) {
        if (instance == null) return;
        JSObject r = new JSObject();
        r.put("n", n);
        instance.notifyListeners("cardQueued", r, true);
    }

    /** 보관함의 카드 문자를 모두 꺼냄 [{text, ts}] */
    @PluginMethod
    public void cardQueueTake(PluginCall call) {
        JSArray a = new JSArray();
        try {
            JSONArray q = CardQueue.take(getContext());
            for (int i = 0; i < q.length(); i++) a.put(q.getJSONObject(i));
        } catch (Exception ignored) { }
        JSObject r = new JSObject();
        r.put("items", a);
        call.resolve(r);
    }

    /** 알림 읽기 허용 여부, 문자 읽기 허용 여부 */
    @PluginMethod
    public void cardState(PluginCall call) {
        JSObject r = new JSObject();
        r.put("listener", NotificationManagerCompat.getEnabledListenerPackages(getContext()).contains(getContext().getPackageName()));
        r.put("sms", getPermissionState("sms") == PermissionState.GRANTED);
        call.resolve(r);
    }

    /** 알림 읽기 허용 화면 열기 */
    @PluginMethod
    public void openCardListenerSettings(PluginCall call) {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 30) {
                i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
                i.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        new ComponentName(getContext(), CardNotifListener.class).flattenToString());
            } else {
                i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
        } catch (Exception e) {
            Intent i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
        }
        call.resolve();
    }

    /** 받은 문자함에서 최근 문자 읽기 (알림을 놓친 것까지 채움, 인증번호 제외) — days: 며칠 전부터 */
    @PluginMethod
    public void readCardSms(PluginCall call) {
        if (getPermissionState("sms") != PermissionState.GRANTED) {
            if (Boolean.TRUE.equals(call.getBoolean("ask", false))) requestPermissionForAlias("sms", call, "smsPermCb");
            else call.reject("no-permission");
            return;
        }
        doReadSms(call);
    }

    @PermissionCallback
    private void smsPermCb(PluginCall call) {
        if (getPermissionState("sms") == PermissionState.GRANTED) doReadSms(call);
        else call.reject("denied");
    }

    private void doReadSms(PluginCall call) {
        int days = call.getInt("days", 3);
        long since = System.currentTimeMillis() - days * 86400000L;
        JSArray a = new JSArray();
        try (Cursor c = getContext().getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{ Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.ADDRESS },
                Telephony.Sms.DATE + " >= ?", new String[]{ String.valueOf(since) },
                Telephony.Sms.DATE + " DESC")) {
            int n = 0;
            while (c != null && c.moveToNext() && n < 300) {
                String body = c.getString(0);
                if (body == null || CardQueue.isSecret(body)) continue;   // 인증번호 문자 제외
                JSObject o = new JSObject();
                o.put("text", body.replaceAll("\\s+", " ").trim());
                o.put("ts", c.getLong(1));
                o.put("from", c.getString(2) == null ? "" : c.getString(2));
                o.put("kind", CardQueue.looksCard(body) ? "card" : "sms");
                a.put(o);
                n++;
            }
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); return; }
        JSObject r = new JSObject();
        r.put("items", a);
        call.resolve(r);
    }

    // ═══ 연락처 · 전화 · 문자 · 카톡 보내기 ═══

    // ═══ 폰 캘린더 (삼성·구글 등 폰에 연결된 모든 캘린더) 읽기 ═══
    /** {ask} → {granted, calendars:[{id,name,account,type,color}]} */
    @PluginMethod
    public void calList(PluginCall call) {
        if (getPermissionState("calendar") != PermissionState.GRANTED) {
            if (Boolean.TRUE.equals(call.getBoolean("ask", false))) requestPermissionForAlias("calendar", call, "calPermCb");
            else { JSObject r = new JSObject(); r.put("granted", false); call.resolve(r); }
            return;
        }
        doCalList(call);
    }
    @PermissionCallback
    private void calPermCb(PluginCall call) {
        if (getPermissionState("calendar") == PermissionState.GRANTED) doCalList(call);
        else { JSObject r = new JSObject(); r.put("granted", false); call.resolve(r); }
    }
    private void doCalList(PluginCall call) {
        JSArray out = new JSArray();
        String[] p = { android.provider.CalendarContract.Calendars._ID, android.provider.CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            android.provider.CalendarContract.Calendars.ACCOUNT_NAME, android.provider.CalendarContract.Calendars.ACCOUNT_TYPE,
            android.provider.CalendarContract.Calendars.CALENDAR_COLOR, android.provider.CalendarContract.Calendars.VISIBLE };
        try (Cursor c = getContext().getContentResolver().query(android.provider.CalendarContract.Calendars.CONTENT_URI, p, null, null, null)) {
            while (c != null && c.moveToNext()) {
                JSObject o = new JSObject();
                o.put("id", c.getLong(0)); o.put("name", c.getString(1)); o.put("account", c.getString(2)); o.put("type", c.getString(3));
                o.put("color", String.format("#%06X", 0xFFFFFF & c.getInt(4))); o.put("visible", c.getInt(5) == 1);
                out.put(o);
            }
        } catch (Exception e) { call.reject(e.getMessage()); return; }
        JSObject r = new JSObject(); r.put("granted", true); r.put("calendars", out); call.resolve(r);
    }
    /** {from, to (ms), ids:[캘린더 id]} → {events:[{key, eid, cal, title, start, end, allDay, loc}]} 반복 일정은 날짜별로 펼침 */
    @PluginMethod
    public void calEvents(PluginCall call) {
        if (getPermissionState("calendar") != PermissionState.GRANTED) { call.reject("no-permission"); return; }
        long from = call.getLong("from", System.currentTimeMillis()), to = call.getLong("to", from + 180L * 86400000L);
        java.util.Set<String> ids = new java.util.HashSet<>();
        try { JSArray a = call.getArray("ids", new JSArray()); for (int i = 0; i < a.length(); i++) ids.add(String.valueOf(a.get(i))); } catch (Exception ignored) { }
        android.net.Uri.Builder b = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(b, from); android.content.ContentUris.appendId(b, to);
        String[] p = { android.provider.CalendarContract.Instances.EVENT_ID, android.provider.CalendarContract.Instances.CALENDAR_ID,
            android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN, android.provider.CalendarContract.Instances.END,
            android.provider.CalendarContract.Instances.ALL_DAY, android.provider.CalendarContract.Instances.EVENT_LOCATION,
            android.provider.CalendarContract.Instances.STATUS };
        JSArray out = new JSArray();
        try (Cursor c = getContext().getContentResolver().query(b.build(), p, null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")) {
            while (c != null && c.moveToNext() && out.length() < 1500) {
                String cal = String.valueOf(c.getLong(1));
                if (!ids.isEmpty() && !ids.contains(cal)) continue;
                if (c.getInt(7) == android.provider.CalendarContract.Instances.STATUS_CANCELED) continue;
                JSObject o = new JSObject();
                o.put("eid", c.getLong(0)); o.put("cal", cal); o.put("title", c.getString(2)); o.put("start", c.getLong(3)); o.put("end", c.getLong(4));
                o.put("allDay", c.getInt(5) == 1); o.put("loc", c.getString(6)); o.put("key", c.getLong(0) + "_" + c.getLong(3));
                out.put(o);
            }
        } catch (Exception e) { call.reject(e.getMessage()); return; }
        JSObject r = new JSObject(); r.put("events", out); call.resolve(r);
    }

    /** 번호들을 연락처 이름으로 바꿈 {numbers:[...]} → {names:{번호:이름}} (ask:true면 권한 요청) */
    @PluginMethod
    public void lookupContacts(PluginCall call) {
        if (getPermissionState("contacts") != PermissionState.GRANTED) {
            if (Boolean.TRUE.equals(call.getBoolean("ask", false))) requestPermissionForAlias("contacts", call, "contactsPermCb");
            else call.reject("no-permission");
            return;
        }
        doLookup(call);
    }

    @PermissionCallback
    private void contactsPermCb(PluginCall call) {
        if (getPermissionState("contacts") == PermissionState.GRANTED) doLookup(call);
        else call.reject("denied");
    }

    private void doLookup(PluginCall call) {
        JSObject names = new JSObject();
        try {
            JSArray nums = call.getArray("numbers", new JSArray());
            for (int i = 0; i < nums.length() && i < 200; i++) {
                String n = nums.getString(i);
                if (n == null || n.replaceAll("\\D", "").length() < 7) continue;
                Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n));
                try (Cursor c = getContext().getContentResolver().query(u, new String[]{ ContactsContract.PhoneLookup.DISPLAY_NAME }, null, null, null)) {
                    if (c != null && c.moveToFirst()) names.put(n, c.getString(0));
                }
            }
        } catch (Exception ignored) { }
        JSObject r = new JSObject();
        r.put("names", names);
        call.resolve(r);
    }

    /** 연락처에서 이름으로 찾기 {names:[...]} → {items:[{name, number}]} (이름 일부만 맞아도, 최대 10개) */
    @PluginMethod
    public void findContact(PluginCall call) {
        if (getPermissionState("contacts") != PermissionState.GRANTED) { requestPermissionForAlias("contacts", call, "findContactCb"); return; }
        doFind(call);
    }
    @PermissionCallback
    private void findContactCb(PluginCall call) {
        if (getPermissionState("contacts") == PermissionState.GRANTED) doFind(call); else call.reject("denied");
    }
    private void doFind(PluginCall call) {
        JSArray out = new JSArray(); java.util.Set<String> seen = new java.util.HashSet<>();
        try {
            JSArray names = call.getArray("names", new JSArray());
            for (int i = 0; i < names.length() && out.length() < 10; i++) {
                String q = names.getString(i); if (q == null || q.trim().isEmpty()) continue;
                try (Cursor c = getContext().getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY },
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?", new String[]{ "%" + q.trim() + "%" }, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY + " DESC")) {
                    while (c != null && c.moveToNext() && out.length() < 10) {
                        String nm = c.getString(0), num = c.getString(1); if (num == null) continue;
                        String key = nm + "|" + num.replaceAll("\\D", ""); if (!seen.add(key)) continue;
                        JSObject o = new JSObject(); o.put("name", nm); o.put("number", num); o.put("q", q); out.put(o);
                    }
                }
            }
        } catch (Exception ignored) { }
        JSObject r = new JSObject(); r.put("items", out); call.resolve(r);
    }

    /** 바로 전화 걸기 {number} — 전화 걸기 권한이 없으면 한 번 묻고, 거절하면 전화 앱에 번호만 넣어 엶 */
    @PluginMethod
    public void callNumber(PluginCall call) {
        if (getPermissionState("phone") != PermissionState.GRANTED) { requestPermissionForAlias("phone", call, "callNumberCb"); return; }
        doCall(call, true);
    }
    @PermissionCallback
    private void callNumberCb(PluginCall call) { doCall(call, getPermissionState("phone") == PermissionState.GRANTED); }
    private void doCall(PluginCall call, boolean direct) {
        try {
            Intent i = new Intent(direct ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + call.getString("number", "").replaceAll("[^0-9+*#]", "")));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            JSObject r = new JSObject(); r.put("direct", direct); call.resolve(r);
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    /** 휴대폰 소리 모드 {mode: 0 무음, 1 진동, 2 소리} — 앱 안 알림음을 휴대폰 설정에 맞추려고 */
    @PluginMethod
    public void ringerMode(PluginCall call) {
        android.media.AudioManager am = (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        JSObject r = new JSObject(); r.put("mode", am == null ? 2 : am.getRingerMode()); call.resolve(r);
    }

    /** 전화 앱에 번호를 넣어 열기 (통화는 직접 누름) */
    @PluginMethod
    public void dial(PluginCall call) {
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + call.getString("number", "")));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    /** 문자 앱에 받는 사람·내용을 채워 열기 (전송은 직접 누름) */
    @PluginMethod
    public void smsTo(PluginCall call) {
        try {
            Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + call.getString("number", "")));
            i.putExtra("sms_body", call.getString("text", ""));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    /** 카톡 친구 선택 화면으로 바로 (내용이 들어간 상태, 받는 사람만 고르면 됨) */
    @PluginMethod
    public void kakaoShare(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, call.getString("text", ""));
        i.setPackage("com.kakao.talk");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(i);
        } catch (Exception e) {
            i.setPackage(null);
            Intent c = Intent.createChooser(i, "보내기");
            c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(c);
        }
        call.resolve();
    }

    /** 카톡: 최근 본 대화방 목록과 받을 대화방 */
    @PluginMethod
    public void kakaoRooms(PluginCall call) {
        JSObject r = new JSObject();
        try {
            r.put("seen", new JSArray(CardQueue.kakaoSeenList(getContext()).toString()));
            r.put("allow", new JSArray(CardQueue.kakaoAllow(getContext()).toString()));
            r.put("contacts", getPermissionState("contacts") == PermissionState.GRANTED);
        } catch (Exception ignored) { }
        call.resolve(r);
    }

    // ═══ 설연 듣기: 말하는 동안 글자 표시 + 잠깐 쉬어도 이어 듣기 (Ears) ═══
    private Ears ears;
    private Ears ears() {
        if (ears == null) ears = new Ears(getContext(), (type, text, err, sid) -> {
            JSObject r = new JSObject(); r.put("type", type); r.put("text", text); r.put("err", err); r.put("sid", sid);
            notifyListeners("ear", r);
        });
        return ears;
    }
    @PluginMethod
    public void listenStart(PluginCall call) { ears().start(call.getString("lang", "ko-KR"), call.getInt("sid", 0)); call.resolve(); }
    @PluginMethod
    public void listenStop(PluginCall call) { ears().stop(); call.resolve(); }
    @PluginMethod
    public void listenAbort(PluginCall call) { ears().abort(); call.resolve(); }

    // ═══ 알림 받을 앱(위챗·회사 메신저 등) · 알림 답장 칸으로 바로 보내기 ═══
    @PluginMethod
    public void msgApps(PluginCall call) {
        JSObject r = new JSObject();
        try {
            r.put("allow", new JSArray(MsgHub.allow(getContext()).toString()));
            r.put("seen", new JSArray(MsgHub.seenList(getContext()).toString()));
            r.put("wechat", MsgHub.label(getContext(), MsgHub.WECHAT));
        } catch (Exception ignored) { }
        call.resolve(r);
    }
    @PluginMethod
    public void setMsgApp(PluginCall call) {
        MsgHub.setAllowed(getContext(), call.getString("pkg", ""), call.getBoolean("on", false));
        call.resolve();
    }
    @PluginMethod
    public void replyTargets(PluginCall call) {
        JSObject r = new JSObject();
        try { r.put("items", new JSArray(MsgHub.targetList().toString())); } catch (Exception ignored) { }
        call.resolve(r);
    }
    @PluginMethod
    public void replySend(PluginCall call) {
        String[] err = { "" };
        boolean ok = MsgHub.send(getContext(), call.getString("pkg", ""), call.getString("room", ""), call.getString("text", ""), err);
        JSObject r = new JSObject(); r.put("sent", ok); r.put("err", err[0]);
        call.resolve(r);
    }

    @PluginMethod
    public void setKakaoRooms(PluginCall call) {
        try { CardQueue.setKakaoAllow(getContext(), new JSONArray(call.getArray("rooms", new JSArray()).toString())); } catch (Exception ignored) { }
        call.resolve();
    }

    // ═══ 홈 화면 위젯에 보여 줄 후보 저장 → 위젯 다시 그림 ═══
    @PluginMethod
    public void widgetSet(PluginCall call) {
        try {
            JSObject d = new JSObject();
            d.put("wx", call.getString("wx", "")); d.put("empty", call.getString("empty", ""));
            d.put("items", call.getArray("items", new JSArray())); d.put("at", System.currentTimeMillis()); d.put("cards", call.getInt("cards", 0));
            android.content.SharedPreferences sp = getContext().getSharedPreferences(GlanceWidget.PREF, Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor ed = sp.edit().putString("data", d.toString());
            JSObject w = call.getObject("w");   // {t, c, day, city, lat, lon} — 위치는 위젯이 직접 날씨를 받을 때 씀
            if (w != null) {
                org.json.JSONObject o = GlanceWidget.wx(getContext());
                java.util.Iterator<String> ks = w.keys(); while (ks.hasNext()) { String k = ks.next(); o.put(k, w.get(k)); }
                if (w.has("t")) o.put("at", System.currentTimeMillis());
                ed.putString("wx", o.toString());
            }
            ed.apply();
            GlanceWidget.refreshAll(getContext());
        } catch (Exception ignored) { }
        call.resolve();
    }

    // ═══ 소리 우선권: 듣기·읽어주기 동안 음악을 잠깐 멈추고 끝나면 다시 재생 ═══
    private static android.media.AudioFocusRequest afr;
    @PluginMethod
    public void audioFocus(PluginCall call) {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null && Build.VERSION.SDK_INT >= 26) {
                if (afr == null) afr = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
                if (Boolean.TRUE.equals(call.getBoolean("on", true))) am.requestAudioFocus(afr); else am.abandonAudioFocusRequest(afr);
            }
        } catch (Exception ignored) { }
        call.resolve();
    }

    // ═══ 카톡 "읽어드릴까요?" ═══
    /** 앱이 열려 있으면 웹화면 팝업으로 (true면 알림 팝업은 안 띄움) */
    static boolean fireKakaoIn(String room, String from, String text, int n) {
        if (instance == null) return false;
        JSObject r = new JSObject();
        r.put("room", room); r.put("from", from); r.put("text", text); r.put("n", n);
        instance.notifyListeners("kakaoIn", r, false);
        return true;
    }
    @PluginMethod
    public void kakaoRead(PluginCall call) { KakaoAsk.read(getContext(), call.getString("room", "")); call.resolve(); }
    @PluginMethod
    public void kakaoClear(PluginCall call) { String room = call.getString("room", ""); KakaoAsk.clear(room); KakaoAsk.cancel(getContext(), room); KakaoAsk.stop(); call.resolve(); }
    @PluginMethod
    public void kakaoAsk(PluginCall call) {
        if (call.hasOption("on")) KakaoAsk.setOn(getContext(), Boolean.TRUE.equals(call.getBoolean("on", true)));
        if (call.hasOption("btOnly")) KakaoAsk.setBtOnly(getContext(), Boolean.TRUE.equals(call.getBoolean("btOnly", true)));
        JSObject r = new JSObject(); r.put("on", KakaoAsk.on(getContext())); r.put("btOnly", KakaoAsk.btOnly(getContext())); r.put("bt", KakaoAsk.btConnected(getContext())); r.put("n", KakaoAsk.count(call.getString("room", "")));
        JSArray list = new JSArray();
        for (String[] m : KakaoAsk.peek(call.getString("room", ""))) { JSObject o = new JSObject(); o.put("from", m[0]); o.put("text", m[1]); list.put(o); }
        r.put("list", list); call.resolve(r);
    }

    /** 뉴스 브리핑 자동 공유 — {on?, room?, send?} → {on, room, log, lastLen, pend} (send:true면 대기 중인 브리핑을 지금 보내 봄) */
    @PluginMethod
    public void newsRelay(PluginCall call) {
        android.content.SharedPreferences.Editor e = NewsRelay.p(getContext()).edit();
        if (call.hasOption("on")) e.putBoolean("on", Boolean.TRUE.equals(call.getBoolean("on", false)));
        if (call.hasOption("room")) { String r = call.getString("room", "").trim(); if (!r.isEmpty()) e.putString("room", r); }
        if (call.hasOption("holi")) e.putString("holi", call.getString("holi", ""));
        JSObject ai = call.getObject("ai");   // 투자 요약용 AI (앱의 AI 설정을 그대로 넘겨 받음)
        org.json.JSONArray ais = null; try { ais = call.getArray("ais"); } catch (Exception ignored) { }
        if (ais != null) e.putString("ais", ais.toString());   // 지금 AI가 실패하면 다른 AI로
        if (ai != null) e.putString("aiProv", ai.getString("p", "")).putString("aiKey", ai.getString("key", "")).putString("aiModel", ai.getString("model", ""));   // 공휴일 "yyyy-MM-dd,..." (앱이 넘겨 줌)
        e.apply();
        String paste = call.getString("text", "");
        if (paste != null && paste.trim().length() > 0) {   // 붙여 넣은 뉴스로 지금 시험 발송 (날씨 붙이고 3,000자 안으로)
            final android.content.Context ctx = getContext(); final String body = paste.trim();
            new Thread(() -> {
                String made = NewsRelay.compose(ctx, body);
                NewsRelay.p(ctx).edit().putString("pend", made == null ? "" : made)
                        .putString("pendDay", NewsRelay.today()).putInt("lastLen", body.length()).putBoolean("cut", false).remove("sentDay").apply();
                if (made != null && !NewsRelay.trySend(ctx, "시험 발송")) NewsRelay.showNote(ctx, made);
                android.content.SharedPreferences sp = NewsRelay.p(ctx);
                JSObject r = new JSObject(); r.put("on", NewsRelay.on(ctx)); r.put("room", NewsRelay.room(ctx)); r.put("log", sp.getString("log", ""));
                r.put("lastLen", sp.getInt("lastLen", 0)); r.put("pend", !sp.getString("pend", "").isEmpty()); r.put("sentDay", sp.getString("sentDay", ""));
                call.resolve(r);
            }).start();
            return;
        }
        if (NewsRelay.on(getContext())) NewsRelay.ensure(getContext()); else NewsRelay.p(getContext()).edit().remove("next").apply();
        if (Boolean.TRUE.equals(call.getBoolean("make", false))) {   // 지금 만들어 보내기 (시험: 받은 헤드라인 또는 RSS)
            final android.content.Context ctx = getContext();
            new Thread(() -> {
                NewsRelay.p(ctx).edit().remove("sentDay").remove("pend").remove("madeDay").apply();
                String raw = NewsRelay.today().equals(NewsRelay.p(ctx).getString("rawDay", "")) ? NewsRelay.p(ctx).getString("raw", "") : "";
                String msg = NewsRelay.compose(ctx, raw);
                if (msg == null) msg = "";
                NewsRelay.p(ctx).edit().putString("pend", msg).putString("pendDay", NewsRelay.today()).apply();
                if (msg.isEmpty()) NewsRelay.log(ctx, "뉴스를 못 가져옴(인터넷 확인)");
                else if (!NewsRelay.trySend(ctx, "시험 발송")) NewsRelay.showNote(ctx, msg);
                android.content.SharedPreferences sp = NewsRelay.p(ctx);
                JSObject r = new JSObject(); r.put("on", NewsRelay.on(ctx)); r.put("room", NewsRelay.room(ctx)); r.put("log", sp.getString("log", ""));
                r.put("lastLen", sp.getInt("lastLen", 0)); r.put("pend", !sp.getString("pend", "").isEmpty()); r.put("sentDay", sp.getString("sentDay", ""));
                call.resolve(r);
            }).start();
            return;
        }
        if (Boolean.TRUE.equals(call.getBoolean("send", false))) NewsRelay.trySend(getContext(), "수동");
        android.content.SharedPreferences sp = NewsRelay.p(getContext());
        JSObject r = new JSObject(); r.put("on", NewsRelay.on(getContext())); r.put("room", NewsRelay.room(getContext())); r.put("log", sp.getString("log", ""));
        r.put("lastLen", sp.getInt("lastLen", 0)); r.put("pend", !sp.getString("pend", "").isEmpty()); r.put("sentDay", sp.getString("sentDay", ""));
        r.put("lastMsg", sp.getString("lastMsg", sp.getString("pend", "")));
        call.resolve(r);
    }

    /** 파일을 폰 '다운로드' 폴더에 저장하고 (open:true면) 바로 열기 — {name, data(base64), mime} */
    @PluginMethod
    public void saveFile(PluginCall call) {
        try {
            String name = call.getString("name", "file"), mime = call.getString("mime", "application/octet-stream");
            byte[] bytes = android.util.Base64.decode(call.getString("data", ""), android.util.Base64.DEFAULT);
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Downloads.MIME_TYPE, mime);
                uri = getContext().getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                try (java.io.OutputStream o = getContext().getContentResolver().openOutputStream(uri)) { o.write(bytes); }
            } else {
                java.io.File f = new java.io.File(getContext().getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), name);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(bytes); }
                uri = androidx.core.content.FileProvider.getUriForFile(getContext(), getContext().getPackageName() + ".fileprovider", f);
            }
            if (Boolean.TRUE.equals(call.getBoolean("open", false))) {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(uri, mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { getContext().startActivity(Intent.createChooser(i, "열기").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) { }
            }
            JSObject r = new JSObject(); r.put("uri", String.valueOf(uri)); call.resolve(r);
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    /** 기본 디지털 어시스턴트 앱 고르는 화면 (설연을 고르면 홈 버튼 길게 → 설연) */
    @PluginMethod
    public void openAssistantSettings(PluginCall call) {
        String[] acts = { "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_SETTINGS };
        for (String a : acts) {
            try { Intent i = new Intent(a); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); getContext().startActivity(i); call.resolve(); return; } catch (Exception ignored) { }
        }
        call.reject("no settings");
    }

    /** 설치된 앱 실행 (My BMW 등) — {pkg}: 없으면 Play 스토어 화면 */
    @PluginMethod
    public void openApp(PluginCall call) {
        String pkg = call.getString("pkg", "");
        try {
            Intent i = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); getContext().startActivity(i); JSObject r = new JSObject(); r.put("opened", true); call.resolve(r); return; }
            Intent s = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)); s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); getContext().startActivity(s);
            JSObject r = new JSObject(); r.put("opened", false); call.resolve(r);
        } catch (Exception e) { call.reject(String.valueOf(e.getMessage())); }
    }

    /** 다른 앱으로 열기 (유튜브 뮤직·유튜브 등) — {url, pkg}: pkg 앱이 없으면 기본 앱·브라우저 */
    @PluginMethod
    public void openUrl(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(call.getString("url", "")));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String pkg = call.getString("pkg", "");
        if (pkg != null && !pkg.isEmpty()) i.setPackage(pkg);
        try { getContext().startActivity(i); }
        catch (Exception e) {
            i.setPackage(null);
            try { getContext().startActivity(i); } catch (Exception e2) { call.reject(String.valueOf(e2.getMessage())); return; }
        }
        call.resolve();
    }
}
