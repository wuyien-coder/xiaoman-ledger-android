package com.xiaoman.ledger.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.ByteBuffer;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores an independent endpoint/model/API key profile for each provider. */
public final class AgentSettings {
    private static final String PREFS = "xiaoman_ai_settings";
    private static final String KEY_ALIAS = "xiaoman_ai_api_key";
    private static final String KEY_PROVIDER = "provider_id";
    // Legacy keys are retained for a one-time migration from the single-provider v3 settings.
    private static final String LEGACY_BASE_URL = "base_url";
    private static final String LEGACY_MODEL = "model";
    private static final String LEGACY_SECRET = "encrypted_api_key";

    private final SharedPreferences prefs;

    public AgentSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getProviderId() {
        if (prefs.contains(KEY_PROVIDER)) return ModelProvider.fromId(prefs.getString(KEY_PROVIDER, "deepseek")).getId();
        if (prefs.contains(LEGACY_BASE_URL) || prefs.contains(LEGACY_SECRET)) {
            prefs.edit().putString(KEY_PROVIDER, "custom").apply();
            return "custom";
        }
        return "deepseek";
    }

    public void setProviderId(String providerId) {
        ModelProvider provider = ModelProvider.fromId(providerId);
        prefs.edit().putString(KEY_PROVIDER, provider.getId()).apply();
    }

    private String profileKey(String field) {
        return "profile." + getProviderId() + "." + field;
    }

    public String getBaseUrl() {
        ModelProvider provider = ModelProvider.fromId(getProviderId());
        return prefs.getString(profileKey("base_url"),
                provider == ModelProvider.CUSTOM && prefs.contains(LEGACY_BASE_URL)
                        ? prefs.getString(LEGACY_BASE_URL, provider.getDefaultBaseUrl())
                        : provider.getDefaultBaseUrl());
    }

    public String getModel() {
        ModelProvider provider = ModelProvider.fromId(getProviderId());
        return prefs.getString(profileKey("model"),
                provider == ModelProvider.CUSTOM && prefs.contains(LEGACY_MODEL)
                        ? prefs.getString(LEGACY_MODEL, provider.getDefaultModel())
                        : provider.getDefaultModel());
    }

    public void save(String baseUrl, String model, String apiKey) throws Exception {
        String normalizedUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        String normalizedModel = model == null ? "" : model.trim();
        if (normalizedUrl.isEmpty() || normalizedModel.isEmpty()) {
            throw new IllegalArgumentException("请填写服务地址和模型/智能体名称");
        }
        validateBaseUrl(normalizedUrl);
        boolean mastra = ModelProvider.fromId(getProviderId()) == ModelProvider.MASTRA;
        if (!mastra) {
            String previousUrl = getBaseUrl() == null ? "" : getBaseUrl().trim().replaceAll("/+$", "");
            if (!normalizedUrl.equals(previousUrl) && (apiKey == null || apiKey.trim().isEmpty())) {
                throw new IllegalArgumentException("更改 API 地址后，请重新填写该服务对应的 API Key");
            }
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putString(profileKey("base_url"), normalizedUrl)
                .putString(profileKey("model"), normalizedModel);
        // Mastra development service needs no API key; direct model providers store theirs encrypted.
        if (!mastra && apiKey != null && !apiKey.trim().isEmpty()) {
            editor.putString(profileKey("secret"), encrypt(apiKey.trim()));
        }
        editor.apply();
    }

    public String getApiKey() throws Exception {
        String encrypted = prefs.getString(profileKey("secret"), null);
        if (encrypted == null && "custom".equals(getProviderId())) {
            encrypted = prefs.getString(LEGACY_SECRET, null);
        }
        return encrypted == null ? "" : decrypt(encrypted);
    }

    public boolean hasApiKey() {
        try {
            return !getApiKey().trim().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private void validateBaseUrl(String value) {
        // The local Mastra development service runs over plain http on the LAN.
        boolean allowHttp = ModelProvider.fromId(getProviderId()) == ModelProvider.MASTRA;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            boolean schemeOk = "https".equalsIgnoreCase(scheme) || (allowHttp && "http".equalsIgnoreCase(scheme));
            if (!schemeOk || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null) {
                throw new IllegalArgumentException(allowHttp
                        ? "智能体服务地址必须是有效的 http(s) 地址（开发模式允许局域网 http）"
                        : "API 地址必须是有效的 HTTPS 地址，不能包含账号、查询参数或片段");
            }
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("API 地址格式无效", exception);
        }
    }

    private String encrypt(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(value.getBytes("UTF-8"));
        ByteBuffer buffer = ByteBuffer.allocate(4 + iv.length + encrypted.length);
        buffer.putInt(iv.length);
        buffer.put(iv);
        buffer.put(encrypted);
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP);
    }

    private String decrypt(String value) throws Exception {
        byte[] packed = Base64.decode(value, Base64.NO_WRAP);
        ByteBuffer buffer = ByteBuffer.wrap(packed);
        int ivLength = buffer.getInt();
        if (ivLength <= 0 || ivLength > 32 || ivLength > buffer.remaining()) {
            throw new IllegalStateException("API 密钥配置损坏，请重新保存");
        }
        byte[] iv = new byte[ivLength];
        buffer.get(iv);
        byte[] encrypted = new byte[buffer.remaining()];
        buffer.get(encrypted);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), "UTF-8");
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}
