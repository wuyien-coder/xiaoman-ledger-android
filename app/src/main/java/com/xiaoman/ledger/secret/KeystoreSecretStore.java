package com.xiaoman.ledger.secret;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/**
 * Keystore-backed implementation of {@link SecretStore}.
 *
 * <p>The AES master key is generated inside the Android Keystore and cannot be
 * exported. Values are encrypted with AES256_GCM and keys with AES256_SIV. If
 * the device cannot provide secure storage the store silently degrades to a
 * local-only empty store so the app never crashes.</p>
 */
public final class KeystoreSecretStore implements SecretStore {
    private static final String PREF_NAME = "xiaoman_secure_secret";
    private static final String KEY_API_KEY = "llm_api_key";

    private final SharedPreferences encryptedPrefs;

    public KeystoreSecretStore(Context context) {
        SharedPreferences created = null;
        try {
            Context application = context.getApplicationContext();
            created = EncryptedSharedPreferences.create(
                    application,
                    PREF_NAME,
                    buildMasterKey(application),
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Throwable unavailable) {
            // No Keystore / broken TEE / stubbed unit-test environment: keep
            // the app usable in local-only mode. Never log the exception: it
            // may carry storage details, and no UI should see a raw error.
            created = null;
        }
        encryptedPrefs = created;
    }

    private static MasterKey buildMasterKey(Context context) throws Exception {
        return new MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build();
    }

    @Override
    public String getApiKey() {
        if (encryptedPrefs == null) return "";
        try {
            return nullToEmpty(encryptedPrefs.getString(KEY_API_KEY, ""));
        } catch (Throwable unreadable) {
            return "";
        }
    }

    @Override
    public boolean hasApiKey() {
        return !getApiKey().isEmpty();
    }

    @Override
    public void saveApiKey(String apiKey) {
        if (encryptedPrefs == null) return;
        try {
            String value = nullToEmpty(apiKey);
            if (value.isEmpty()) {
                encryptedPrefs.edit().remove(KEY_API_KEY).apply();
            } else {
                encryptedPrefs.edit().putString(KEY_API_KEY, value).apply();
            }
        } catch (Throwable unwritable) {
            // Degrade to local-only; never surface the raw failure.
        }
    }

    @Override
    public void clearApiKey() {
        if (encryptedPrefs == null) return;
        try {
            encryptedPrefs.edit().remove(KEY_API_KEY).apply();
        } catch (Throwable unwritable) {
            // Nothing else to do; the in-memory view stays empty.
        }
    }

    @Override
    public String getLocalMask() {
        String key = getApiKey();
        if (key.isEmpty()) return "";
        String tail = key.length() > 4 ? key.substring(key.length() - 4) : key;
        return "****" + tail;
    }

    private static String nullToEmpty(String value) { return value == null ? "" : value; }
}
