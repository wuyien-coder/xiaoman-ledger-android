package com.xiaoman.ledger.collect;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.util.Log;

import com.xiaoman.ledger.data.Prefs;
import com.xiaoman.ledger.data.Transaction;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SmsReceiver extends BroadcastReceiver {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        Prefs prefs = new Prefs(context);
        Collector collector = Collector.getInstance(context);
        if (!prefs.isConsentAccepted() || !prefs.isSmsEnabled() || !collector.hasSmsPermission()) return;

        android.telephony.SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;

        StringBuilder body = new StringBuilder();
        long timestamp = messages[0].getTimestampMillis();
        for (android.telephony.SmsMessage message : messages) {
            if (message != null && message.getMessageBody() != null) body.append(message.getMessageBody());
        }
        String raw = body.toString();
        Context appContext = context.getApplicationContext();
        PendingResult pendingResult = goAsync();
        EXECUTOR.execute(() -> {
            try {
                Prefs currentPrefs = new Prefs(appContext);
                if (!currentPrefs.isConsentAccepted() || !currentPrefs.isSmsEnabled()) return;
                Transaction candidate = BillParser.parse(raw, Transaction.SOURCE_SMS, timestamp);
                if (candidate == null) return;
                String key = SmsIdentity.stableKey(timestamp, raw);
                PendingBillStore.get(appContext).stage(candidate, key, "银行短信");
            } catch (RuntimeException exception) {
                Log.w("XiaomanSmsReceiver", "Unable to stage SMS bill candidate", exception);
            } finally {
                pendingResult.finish();
            }
        });
    }
}
