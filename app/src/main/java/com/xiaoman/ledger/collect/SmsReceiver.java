package com.xiaoman.ledger.collect;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;

import com.xiaoman.ledger.data.Prefs;

public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        Prefs prefs = new Prefs(context);
        Collector collector = Collector.getInstance(context);
        if (!prefs.isSmsEnabled() || !collector.hasSmsPermission()) return;

        android.telephony.SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;
        StringBuilder body = new StringBuilder();
        long timestamp = messages[0].getTimestampMillis();
        for (android.telephony.SmsMessage message : messages) body.append(message.getMessageBody());
        collector.handleSms("live:" + timestamp + ":" + body.toString().hashCode(), body.toString(), timestamp);
    }
}
