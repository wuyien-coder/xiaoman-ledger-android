package com.xiaoman.ledger.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Non-sensitive local preferences. API keys, passwords and tokens are never
 * written here; they live in Keystore-backed EncryptedSharedPreferences.
 */
public final class Prefs {
    private static final String NAME = "xiaoman_ledger";
    private static final String KEY_CONSENT = "consent_accepted";
    private static final String KEY_SMS = "sms_enabled";
    private static final String KEY_NOTIFICATION = "notification_enabled";
    private static final String KEY_BUDGET = "monthly_budget";
    private static final String KEY_LAST_SCAN = "last_scan_at";
    private static final String KEY_GATEWAY_ENABLED = "gateway_enabled";
    private static final String KEY_LEGACY_PURGED = "legacy_purged_v4";

    private static final String LEGACY_ACCOUNT_EMAIL_HINT = "account_email_hint";
    private static final String LEGACY_ACCOUNT_KEY_CONFIGURED = "account_key_configured";
    private static final String LEGACY_GATEWAY_URL = "gateway_base_url";
    private static final String LEGACY_GATEWAY_MODEL = "gateway_model";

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

    /**
     * Opt-in switch for direct model enhancement. It is off by default and is
     * only turned on after the privacy notice plus a saved API key.
     */
    public boolean isGatewayEnabled() { return preferences.getBoolean(KEY_GATEWAY_ENABLED, false); }
    public void setGatewayEnabled(boolean value) { preferences.edit().putBoolean(KEY_GATEWAY_ENABLED, value).apply(); }

    public boolean isLegacyPurged() { return preferences.getBoolean(KEY_LEGACY_PURGED, false); }
    public void setLegacyPurged(boolean value) { preferences.edit().putBoolean(KEY_LEGACY_PURGED, value).apply(); }

    /** Removes 3.0.x account/gateway mirrors; no migration is performed. */
    public void clearLegacyAccountFields() {
        preferences.edit()
                .remove(LEGACY_ACCOUNT_EMAIL_HINT)
                .remove(LEGACY_ACCOUNT_KEY_CONFIGURED)
                .remove(LEGACY_GATEWAY_URL)
                .remove(LEGACY_GATEWAY_MODEL)
                .apply();
    }

    /** Deliberately absent: API keys, tokens and passwords are never written here. */
}
