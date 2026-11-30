package com.xiaoman.ledger.collect;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Stable, content-derived identity shared by live SMS broadcasts and inbox scans. */
public final class SmsIdentity {
    private SmsIdentity() { }

    public static String stableKey(long timestamp, String body) {
        String value = body == null ? "" : body;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte item : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            return "sms:" + timestamp + ":" + hex;
        } catch (Exception exception) {
            return "sms:" + timestamp + ":" + Integer.toHexString(value.hashCode());
        }
    }
}
