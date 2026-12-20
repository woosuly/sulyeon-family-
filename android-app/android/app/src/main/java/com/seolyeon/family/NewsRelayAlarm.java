package com.seolyeon.family;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 08:00 뉴스 브리핑 보내기 (NewsRelay.schedule) */
public class NewsRelayAlarm extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        final PendingResult pr = goAsync(); final Context ac = c.getApplicationContext();
        new Thread(() -> { try { NewsRelay.trySend(ac, "08:00 예약"); } finally { pr.finish(); } }).start();
    }
}
