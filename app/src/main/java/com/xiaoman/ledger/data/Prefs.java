package com.xiaoman.ledger.data;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String NAME = "xiaoman_ledger";
    private static final String KEY_CONSENT = "consent_accepted";
    private static final String KEY_SMS = "sms_enabled";
    private static final String KEY_NOTIFICATION = "notification_enabled";
    private static final String KEY_BUDGET = "monthly_budget";
    private static final String KEY_LAST_SCAN = "last_scan_at";

    private final SharedPreferences preferences;

    public Prefs(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public boolean isConsentAccepted() { return preferences.getBoolean(KEY_CONSENT, false); }
    public void setConsentAccepted(boolean value) { preferences.edit().putBoolean(KEY_CONSENT, value).apply(); }

    public boolean isSmsEnabled() { return preferences.getBoolean(KEY_SMS, false); }
    public void setSmsEnabled(boolean value) { preferences.edit().putBoolean(KEY_SMS, value).apply(); }

    public boolean isNotificationEnabled() { return preferences.getBoolean(KEY_NOTIFICATION, false); }
    public void setNotificationEnabled(boolean value) { preferences.edit().putBoolean(KEY_NOTIFICATION, value).apply(); }

    public double getMonthlyBudget() { return preferences.getFloat(KEY_BUDGET, 6000f); }
    public void setMonthlyBudget(double value) { preferences.edit().putFloat(KEY_BUDGET, (float) value).apply(); }

    public long getLastScanAt() { return preferences.getLong(KEY_LAST_SCAN, 0); }
    public void setLastScanAt(long value) { preferences.edit().putLong(KEY_LAST_SCAN, value).apply(); }
}
