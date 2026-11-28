package com.xiaoman.ledger.collect;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

public class BillNotificationListenerService extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification statusBarNotification) {
        if (statusBarNotification == null || statusBarNotification.getNotification() == null) return;
        String packageName = statusBarNotification.getPackageName();
        if (!"com.tencent.mm".equals(packageName) && !"com.eg.android.AlipayGphone".equals(packageName)) return;

        Bundle extras = statusBarNotification.getNotification().extras;
        if (extras == null) return;
        StringBuilder text = new StringBuilder();
        append(text, extras.getCharSequence(Notification.EXTRA_TITLE));
        append(text, extras.getCharSequence(Notification.EXTRA_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (!looksLikeBillNotification(text.toString())) return;
        Collector.getInstance(this).handleNotification(packageName, statusBarNotification.getKey(),
                text.toString(), statusBarNotification.getPostTime());
    }

    private boolean looksLikeBillNotification(String text) {
        return text.contains("微信支付") || text.contains("微信付款") || text.contains("支付宝")
                || text.contains("付款成功") || text.contains("支付成功") || text.contains("收款成功")
                || text.contains("退款成功") || text.contains("交易成功") || text.contains("账单");
    }

    private void append(StringBuilder target, CharSequence value) {
        if (value == null) return;
        if (target.length() > 0) target.append(' ');
        target.append(value);
    }
}
