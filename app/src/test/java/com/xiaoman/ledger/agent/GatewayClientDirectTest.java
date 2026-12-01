package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xiaoman.ledger.secret.SecretStore;

import org.junit.Test;

/** Verifies that inference is local-only until a key exists, then direct. */
public class GatewayClientDirectTest {
    private static final String KEY = "sk-direct-test-9876543210";

    private static final class MemorySecretStore implements SecretStore {
        private String key = "";

        @Override public String getApiKey() { return key; }
        @Override public boolean hasApiKey() { return !key.isEmpty(); }
        @Override public void saveApiKey(String apiKey) { key = apiKey == null ? "" : apiKey; }
        @Override public void clearApiKey() { key = ""; }
        @Override public String getLocalMask() { return key.isEmpty() ? "" : "****" + key.substring(key.length() - 4); }
    }

    /** Counts attempts to reach the network instead of opening a socket. */
    private static final class StubGateway extends GatewayClient {
        int calls = 0;
        String seenKey = "";
        String seenBody = "";
        GatewayContract.InferResponse response;

        StubGateway(SecretStore store) { super(store); }

        StubGateway(String endpoint, String model, SecretStore store) { super(endpoint, model, store); }

        @Override
        protected GatewayContract.InferResponse sendOnce(String apiKey,
                                                          GatewayContract.InferRequest request) {
            calls++;
            seenKey = apiKey == null ? "" : apiKey;
            seenBody = request == null ? "" : request.toJson(getModel());
            return response == null
                    ? GatewayContract.InferResponse.failure(GatewayContract.ERR_LLM_ERROR, "stub")
                    : response;
        }
    }

    @Test
    public void noKeyReturns50302AndMakesZeroNetworkCalls() {
        StubGateway gateway = new StubGateway(new MemorySecretStore());
        GatewayContract.InferResponse response = gateway.infer(new GatewayContract.InferRequest());
        assertEquals(GatewayContract.ERR_KEY_NOT_CONFIGURED, response.getErrorCode());
        assertEquals(0, gateway.calls);
        assertEquals("", gateway.seenKey);
    }

    @Test
    public void keyGoesToHeaderOnlyAndBodyStaysWhitelisted() {
        MemorySecretStore store = new MemorySecretStore();
        store.saveApiKey(KEY);
        StubGateway gateway = new StubGateway(store);

        gateway.infer(new GatewayContract.InferRequest()
                .setIntent(AgentIntent.ANALYSIS)
                .putSlot(SlotKeys.PERIOD, "LAST_6M")
                .putSlot("amount", "12345.67")
                .setExtra("raw_text", "早餐 35 元"));

        assertEquals(1, gateway.calls);
        assertEquals(KEY, gateway.seenKey);
        assertEquals("Authorization", GatewayContract.AUTH_HEADER);
        assertEquals("Bearer " + KEY, GatewayContract.AUTH_SCHEME + gateway.seenKey);
        assertFalse(gateway.seenBody.contains(KEY));
        assertFalse(gateway.seenBody.contains("12345.67"));
        assertFalse(gateway.seenBody.contains("raw_text"));
        assertFalse(gateway.seenBody.contains("amount"));
        assertTrue(gateway.seenBody.contains("period=LAST_6M"));
    }

    @Test
    public void clearingKeyStopsAllFurtherNetworkCalls() {
        MemorySecretStore store = new MemorySecretStore();
        store.saveApiKey(KEY);
        StubGateway gateway = new StubGateway(store);
        assertEquals(GatewayContract.ERR_LLM_ERROR,
                gateway.infer(new GatewayContract.InferRequest()).getErrorCode());
        assertEquals(1, gateway.calls);

        store.clearApiKey();
        GatewayContract.InferResponse response = gateway.infer(new GatewayContract.InferRequest());
        assertEquals(GatewayContract.ERR_KEY_NOT_CONFIGURED, response.getErrorCode());
        assertEquals(1, gateway.calls);
    }

    @Test
    public void builtInEndpointAndModelAreHttpsConstants() {
        StubGateway gateway = new StubGateway(new MemorySecretStore());
        assertTrue(gateway.isConfigured());
        assertEquals("https://api.deepseek.com/v1/chat/completions", gateway.getEndpointUrl());
        assertEquals("deepseek-flash", gateway.getModel());

        StubGateway cleartext = new StubGateway("http://api.deepseek.com/v1/chat/completions",
                "deepseek-flash", new MemorySecretStore());
        assertFalse(cleartext.isConfigured());
        assertEquals(GatewayContract.ERR_LLM_ERROR,
                cleartext.infer(new GatewayContract.InferRequest()).getErrorCode());
        assertEquals(0, cleartext.calls);
    }

    @Test
    public void failuresAreReturnedAsLocalDegradationEnvelopes() {
        MemorySecretStore store = new MemorySecretStore();
        store.saveApiKey(KEY);
        StubGateway gateway = new StubGateway(store);
        gateway.response = GatewayContract.InferResponse.failure(
                GatewayContract.ERR_RATE_LIMITED, "429");
        GatewayContract.InferResponse response = gateway.infer(new GatewayContract.InferRequest());
        assertFalse(response.isSuccess());
        assertEquals(GatewayContract.ERR_RATE_LIMITED, response.getErrorCode());
        assertEquals(null, response.getData());
    }

    @Test
    public void cancelIsSafeWithoutAnActiveRequest() {
        GatewayClient gateway = new GatewayClient(new MemorySecretStore());
        gateway.cancel();
        gateway.cancel();
        assertTrue(gateway.isConfigured());
    }
}
