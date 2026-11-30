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

/** Stores provider settings locally; the API key is encrypted with an Android Keystore key. */
public final class AgentSettings {
    private static final String PREFS = "xiaoman_ai_settings";
    private static final String KEY_ALIAS = "xiaoman_ai_api_key";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_MODEL = "model";
    private static final String KEY_SECRET = "encrypted_api_key";

    private final SharedPreferences prefs;

    public AgentSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        return prefs.getString(KEY_BASE_URL, "https://api.openai.com/v1");
    }

    public String getModel() {
        return prefs.getString(KEY_MODEL, "gpt-4o-mini");
    }

    public void save(String baseUrl, String model, String apiKey) throws Exception {
        String normalizedUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        String normalizedModel = model == null ? "" : model.trim();
        if (normalizedUrl.isEmpty() || normalizedModel.isEmpty()) {
            throw new IllegalArgumentException("请填写 API 地址和模型名称");
        }
        validateBaseUrl(normalizedUrl);
        String previousUrl = getBaseUrl() == null ? "" : getBaseUrl().trim().replaceAll("/+$", "");
        if (!normalizedUrl.equals(previousUrl) && (apiKey == null || apiKey.trim().isEmpty())) {
            throw new IllegalArgumentException("更换模型服务地址后，请重新填写该服务对应的 API Key");
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_BASE_URL, normalizedUrl)
                .putString(KEY_MODEL, normalizedModel);
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            editor.putString(KEY_SECRET, encrypt(apiKey.trim()));
        }
        editor.apply();
    }

    public String getApiKey() throws Exception {
        String encrypted = prefs.getString(KEY_SECRET, null);
        return encrypted == null ? "" : decrypt(encrypted);
    }

    private void validateBaseUrl(String value) {
        try {
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null) {
                throw new IllegalArgumentException("API 地址必须是有效的 HTTPS 地址，不能包含账号、查询参数或片段");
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
