package com.xiaoman.ledger.ai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;\nimport java.net.URI;\nimport java.net.URISyntaxException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** OpenAI-compatible tool-calling agent. Model requests are sent only after the user taps Send. */
public final class FinanceAgentClient {
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient http;
    private final FinanceTools tools;

    public FinanceAgentClient(Context context) {
        http = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        tools = new FinanceTools(context.getApplicationContext());
    }

    public String ask(String baseUrl, String model, String apiKey, JSONArray conversation) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) throw new IllegalArgumentException("请先配置 API Key");
        if (model == null || model.trim().isEmpty()) throw new IllegalArgumentException("请填写模型名称");
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content",
                "你是小满记账的智能财务助理。用中文回答，语气友好、简洁、具体。"
                + "只能根据用户提供的信息和本地统计工具返回的数据分析，不得编造金额或账单。"
                + "先解释数据口径；不要把记账建议说成专业投资或税务意见。"
                + "默认只使用月度汇总和分类汇总，不索取或输出不必要的个人信息。"
                + "本地账本数据仅在用户主动发送问题后，按需通过工具查询。\n"
                + tools.localSnapshot()));
        for (int i = 0; i < conversation.length(); i++) messages.put(conversation.getJSONObject(i));

        for (int round = 0; round < 4; round++) {
            JSONObject payload = new JSONObject()
                    .put("model", model)
                    .put("messages", messages)
                    .put("tools", tools.definitions())
                    .put("tool_choice", "auto")
                    .put("temperature", 0.3);
            String url = normalizeEndpoint(baseUrl);
            Request request = new Request.Builder().url(url)
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(payload.toString(), JSON)).build();
            try (Response response = http.newCall(request).execute()) {
                String body = response.body() == null ? "" : response.body().string();
                if (!response.isSuccessful()) {
                    throw new IOException("模型服务返回 HTTP " + response.code() + "：" + shortError(body));
                }
                JSONObject root = new JSONObject(body);
                JSONObject message = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
                JSONArray calls = message.optJSONArray("tool_calls");
                if (calls == null || calls.length() == 0) {
                    String answer = message.optString("content", "").trim();
                    return answer.isEmpty() ? "模型没有返回文本，请换一种问法。" : answer;
                }
                messages.put(message);
                for (int j = 0; j < calls.length(); j++) {
                    JSONObject call = calls.getJSONObject(j);
                    JSONObject function = call.getJSONObject("function");
                    String result = tools.call(function.getString("name"), function.optString("arguments", "{}"));
                    messages.put(new JSONObject().put("role", "tool")
                            .put("tool_call_id", call.getString("id")).put("content", result));
                }
            }
        }
        return "本次分析调用了多轮本地统计工具仍未完成，请缩小问题范围后重试。";
    }

    private String normalizeEndpoint(String baseUrl) {
        String value = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        try {
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null) {
                throw new IllegalArgumentException("模型服务地址必须使用有效的 HTTPS 地址");
            }
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("模型服务地址格式无效", exception);
        }
        if (value.endsWith("/chat/completions")) return value;
        return value + "/chat/completions";
    }

    private String shortError(String body) {
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            if (error != null) return error.optString("message", "请求失败");
        } catch (Exception ignored) { }
        return body.length() > 240 ? body.substring(0, 240) : body;
    }
}
