package com.seolyeon.family;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 08:00 뉴스 브리핑 (NewsRelay.fire) — 다음 날 알람도 바로 다시 걸어 둠 */
public class NewsRelayAlarm extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        final PendingResult pr = goAsync(); final Context ac = c.getApplicationContext();
        new Thread(() -> { try { NewsRelay.schedule(ac); NewsRelay.fire(ac); } finally { pr.finish(); } }).start();
    }
}
