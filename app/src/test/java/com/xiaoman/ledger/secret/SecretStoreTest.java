package com.xiaoman.ledger.secret;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** JVM-safe tests for the key storage contract and mask handling. */
public class SecretStoreTest {

    /** In-memory stand-in for the Keystore-backed implementation. */
    private static final class MemorySecretStore implements SecretStore {
        private String key = "";

        @Override public String getApiKey() { return key; }
        @Override public boolean hasApiKey() { return !key.isEmpty(); }
        @Override public void saveApiKey(String apiKey) { key = apiKey == null ? "" : apiKey; }
        @Override public void clearApiKey() { key = ""; }
        @Override public String getLocalMask() {
            if (key.isEmpty()) return "";
            return "****" + (key.length() > 4 ? key.substring(key.length() - 4) : key);
        }
    }

    @Test
    public void savedKeyRoundTripsAndClearMakesItUnavailable() {
        MemorySecretStore store = new MemorySecretStore();
        assertFalse(store.hasApiKey());

        store.saveApiKey("sk-test-1234567890");
        assertTrue(store.hasApiKey());
        assertEquals("sk-test-1234567890", store.getApiKey());

        store.clearApiKey();
        assertFalse(store.hasApiKey());
        assertEquals("", store.getApiKey());
    }

    @Test
    public void maskNeverContainsFullKey() {
        MemorySecretStore store = new MemorySecretStore();
        store.saveApiKey("sk-abcdef123456");
        assertEquals("****3456", store.getLocalMask());
        assertFalse(store.getLocalMask().contains("sk-abcdef"));

        store.saveApiKey("abc");
        assertEquals("****abc", store.getLocalMask());

        store.clearApiKey();
        assertEquals("", store.getLocalMask());
    }

    @Test
    public void emptyKeyIsNeverStored() {
        MemorySecretStore store = new MemorySecretStore();
        store.saveApiKey("");
        assertFalse(store.hasApiKey());
        store.saveApiKey(null);
        assertFalse(store.hasApiKey());
    }

    @Test
    public void keystoreUnavailableDegradesToLocalOnlyWithoutThrowing() {
        KeystoreSecretStore store = new KeystoreSecretStore(null);
        assertFalse("no context means no Keystore: app must stay local", store.hasApiKey());
        assertEquals("", store.getApiKey());
        assertEquals("", store.getLocalMask());
        store.saveApiKey("sk-must-not-be-stored");
        assertFalse(store.hasApiKey());
        store.clearApiKey();
        assertEquals("", store.getApiKey());
    }
}
