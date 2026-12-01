package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.secret.SecretStore;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/**
 * Direct HTTPS client for the OpenAI-compatible model endpoint.
 *
 * <p>The API key is read from {@link SecretStore} for every request and is
 * sent only in the {@code Authorization: Bearer} header. There is no local
 * FastAPI hop, no account token and no refresh retry. All failures are
 * returned as degradable response envelopes, never thrown to the UI.</p>
 */
public class GatewayClient {
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    private final String endpointUrl;
    private final String model;
    private final SecretStore secretStore;
    private volatile HttpsURLConnection activeConnection;

    /** Uses the built-in endpoint and model compiled into {@link GatewayContract}. */
    public GatewayClient(SecretStore secretStore) {
        this(GatewayContract.MODEL_ENDPOINT, GatewayContract.MODEL_NAME, secretStore);
    }

    /** Overridable endpoint/model for builds and tests; the UI never exposes them. */
    public GatewayClient(String endpointUrl, String model, SecretStore secretStore) {
        this.endpointUrl = endpointUrl == null ? "" : endpointUrl.trim();
        this.model = model == null || model.isEmpty() ? GatewayContract.MODEL_NAME : model;
        this.secretStore = secretStore;
    }

    /** True only for a non-empty https endpoint. */
    public boolean isConfigured() {
        String lower = endpointUrl.toLowerCase(Locale.ROOT);
        return !lower.isEmpty() && lower.startsWith("https://")
                && !lower.contains("your-gateway.example.com");
    }

    public String getEndpointUrl() { return endpointUrl; }
    public String getModel() { return model; }

    /**
     * Sends one request with the current key. Without a key this makes zero
     * network calls and returns {@code 50302}.
     */
    public GatewayContract.InferResponse infer(GatewayContract.InferRequest request) {
        if (!isConfigured()) {
            return GatewayContract.InferResponse.failure(
                    GatewayContract.ERR_LLM_ERROR, "endpoint not configured");
        }
        String apiKey = secretStore == null ? "" : secretStore.getApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            return GatewayContract.InferResponse.failure(
                    GatewayContract.ERR_KEY_NOT_CONFIGURED, "api key not configured");
        }
        return sendOnce(apiKey, request);
    }

    /** Performs a single HTTPS round trip; overridable in JVM contract tests. */
    protected GatewayContract.InferResponse sendOnce(String apiKey,
                                                     GatewayContract.InferRequest request) {
        HttpsURLConnection connection = null;
        try {
            URL url = new URL(endpointUrl);
            connection = (HttpsURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty(GatewayContract.AUTH_HEADER,
                    GatewayContract.AUTH_SCHEME + apiKey);
            activeConnection = connection;

            byte[] body = request == null
                    ? new byte[0] : request.toJson(model).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            OutputStream output = connection.getOutputStream();
            try {
                output.write(body);
                output.flush();
            } finally {
                output.close();
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String payload = readAll(stream);
            if (status < 200 || status >= 300) {
                return GatewayContract.InferResponse.failure(
                        GatewayContract.errorCodeFromHttp(status), "http status " + status);
            }
            String requestId = request == null ? "" : request.getRequestId();
            return GatewayContract.parseChatCompletionResponse(payload, requestId);
        } catch (Exception exception) {
            // Only the exception class name is used; no key, body or response
            // text is echoed to logs or to the UI.
            return GatewayContract.InferResponse.failure(
                    GatewayContract.errorCodeFromException(exception),
                    exception.getClass().getSimpleName());
        } finally {
            if (connection != null) connection.disconnect();
            if (activeConnection == connection) activeConnection = null;
        }
    }

    /** Aborts an in-flight request; safe to call repeatedly. */
    public void cancel() {
        HttpsURLConnection connection = activeConnection;
        if (connection != null) connection.disconnect();
        activeConnection = null;
    }

    private static String readAll(InputStream input) throws Exception {
        if (input == null) return "";
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
    }
}
