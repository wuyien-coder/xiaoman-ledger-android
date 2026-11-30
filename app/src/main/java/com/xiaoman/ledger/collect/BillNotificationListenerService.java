package com.xiaoman.ledger.collect;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.Prefs;

/** Reads only explicitly allow-listed payment/commerce/banking notifications. */
public class BillNotificationListenerService extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        String packageName = sbn.getPackageName();
        Prefs prefs = new Prefs(this);
        if (!prefs.isConsentAccepted() || !prefs.isNotificationEnabled()
                || !PaymentAppRegistry.supports(packageName)) return;

        Bundle extras = sbn.getNotification().extras;
        if (extras == null) return;
        StringBuilder text = new StringBuilder();
        append(text, extras.getCharSequence(Notification.EXTRA_TITLE));
        append(text, extras.getCharSequence(Notification.EXTRA_TEXT));
        append(text, extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String content = text.toString();
        if (!looksLikeTransaction(content)) return;

        Transaction candidate = BillParser.parse(content, Transaction.SOURCE_NOTIFICATION, sbn.getPostTime());
        if (candidate == null) return;
        String stableKey = "notification:" + packageName + ":" + sbn.getKey()
                + ":" + sbn.getPostTime() + ":" + Integer.toHexString(content.hashCode());
        PendingBillStore.get(this).stage(candidate, stableKey, PaymentAppRegistry.label(packageName));
    }

    private boolean looksLikeTransaction(String text) {
        return containsAny(text, "支付", "付款", "消费", "扣款", "收款", "入账", "退款", "退回",
                "交易成功", "账单", "订单支付", "已支付");
    }

    private void append(StringBuilder target, CharSequence value) {
        if (value == null) return;
        if (target.length() > 0) target.append(' ');
        target.append(value);
    }

    private boolean containsAny(String text, String... terms) {
        for (String term : terms) if (text.contains(term)) return true;
        return false;
    }
}
