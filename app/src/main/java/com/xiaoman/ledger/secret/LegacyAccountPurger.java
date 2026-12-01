package com.xiaoman.ledger.secret;

import android.content.Context;

import com.xiaoman.ledger.data.Prefs;

/**
 * One-shot, idempotent cleanup of 3.0.x account data.
 *
 * <p>No account data is migrated. Every step is best effort: a broken file or
 * a failing preference write must never block entry to the main UI.</p>
 */
public final class LegacyAccountPurger {
    private static final String LEGACY_SECURE_PREFS = "xiaoman_secure_account";

    private final Context context;

    public LegacyAccountPurger(Context context) {
        this.context = context;
    }

    /** Removes legacy account storage once, guarded by a Prefs flag. */
    public void purgeIfNeeded() {
        Prefs prefs;
        try {
            prefs = new Prefs(context);
            if (prefs.isLegacyPurged()) return;
        } catch (Throwable unavailable) {
            return;
        }
        try {
            deleteLegacySecureAccountPrefsFile();
        } catch (Throwable ignored) {
            // Best effort only.
        }
        try {
            removePrefsAccountMirrors(prefs);
        } catch (Throwable ignored) {
            // Best effort only.
        }
        try {
            markPurged(prefs);
        } catch (Throwable ignored) {
            // A retry on the next launch is harmless.
        }
    }

    /** Deletes the whole old EncryptedSharedPreferences file and its alias. */
    private void deleteLegacySecureAccountPrefsFile() {
        Context application = context == null ? null : context.getApplicationContext();
        if (application != null) application.deleteSharedPreferences(LEGACY_SECURE_PREFS);
    }

    /** Drops the non-sensitive account mirrors kept in ordinary Prefs. */
    private void removePrefsAccountMirrors(Prefs prefs) {
        prefs.clearLegacyAccountFields();
    }

    /** Marks cleanup complete so subsequent launches skip it. */
    private void markPurged(Prefs prefs) {
        prefs.setLegacyPurged(true);
    }
}
