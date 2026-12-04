package com.xiaoman.ledger.ai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** OpenAI-compatible agent with bounded, allow-listed local function calling and chart payloads. */
public final class FinanceAgentClient {
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient http;
    private final FinanceTools tools;

    public static final class AgentResult {
        public final String answer;
        public final JSONArray charts;
        public AgentResult(String answer, JSONArray charts) {
            this.answer = answer;
            this.charts = charts;
        }
    }

    public FinanceAgentClient(Context context) {
        http = new OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build();
        tools = new FinanceTools(context.getApplicationContext());
    }

    /** Sends a minimal prompt only; no ledger, memory, or conversation data is included. */
    public String testConnection(String baseUrl, String model, String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) throw new IllegalArgumentException("请先填写 API Key");
        if (model == null || model.trim().isEmpty()) throw new IllegalArgumentException("请填写模型名称");
        JSONObject payload = new JSONObject().put("model", model.trim())
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "user").put("content", "请只回复：连接成功")));
        Request request = new Request.Builder().url(normalizeEndpoint(baseUrl))
                .header("Authorization", "Bearer " + apiKey.trim())
                .header("Content-Type", "application/json")
                .post(RequestBody.create(payload.toString(), JSON)).build();
        try (Response response = http.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) throw new IOException("模型服务返回 HTTP " + response.code() + "：" + shortError(body));
            JSONObject result = new JSONObject(body);
            JSONArray choices = result.optJSONArray("choices");
            if (choices == null || choices.length() == 0) throw new IOException("服务已响应，但没有返回模型内容");
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            if (message == null) throw new IOException("服务返回格式不符合 Chat Completions 规范");
            String answer = message.optString("content", "").trim();
            return answer.isEmpty() ? "连接成功，模型已返回响应。" : "连接成功：" + answer;
        }
    }
    public String ask(String baseUrl, String model, String apiKey, JSONArray conversation) throws Exception {
        return askDetailed(baseUrl, model, apiKey, conversation).answer;
    }

    /** Tests connectivity to a Mastra agent service through its generate endpoint (no API key involved). */
    public String testMastraConnection(String baseUrl, String agentName) throws Exception {
        if (agentName == null || agentName.trim().isEmpty()) throw new IllegalArgumentException("请填写智能体名称");
        JSONObject payload = new JSONObject().put("messages", new JSONArray().put(new JSONObject()
                .put("role", "user").put("content", "请只回复：连接成功")));
        Request request = new Request.Builder().url(mastraEndpoint(baseUrl, agentName))
                .header("Content-Type", "application/json")
                .post(RequestBody.create(payload.toString(), JSON)).build();
        try (Response response = http.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) throw new IOException("智能体服务返回 HTTP " + response.code() + "：" + shortError(body));
            String answer = new JSONObject(body).optString("text", "").trim();
            if (answer.isEmpty()) throw new IOException("服务已响应，但没有返回智能体内容");
            return "连接成功：" + answer;
        }
    }

    /**
     * Sends the conversation to a Mastra agent service. Ledger context is computed locally and
     * attached to the latest user message; the agent service never writes to the local ledger.
     */
    public AgentResult askMastraDetailed(String baseUrl, String agentName, JSONArray conversation) throws Exception {
        if (agentName == null || agentName.trim().isEmpty()) throw new IllegalArgumentException("请填写智能体名称");
        StringBuilder context = new StringBuilder();
        try {
            context.append("\n\n[账本数据]\n")
                    .append("以下是设备端本地账本的汇总统计，回答时请以此数据为准：\n")
                    .append(tools.localSnapshot()).append("\n").append(tools.memoryContext());
        } catch (Exception ignored) { }
        JSONArray messages = new JSONArray();
        for (int i = 0; i < conversation.length(); i++) {
            JSONObject item = new JSONObject(conversation.getJSONObject(i).toString());
            boolean latestUser = i == conversation.length() - 1 && "user".equals(item.optString("role"));
            if (latestUser) item.put("content", item.optString("content", "") + context);
            messages.put(item);
        }
        Request request = new Request.Builder().url(mastraEndpoint(baseUrl, agentName))
                .header("Content-Type", "application/json")
                .post(RequestBody.create(messages.toString(), JSON)).build();
        try (Response response = http.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) throw new IOException("智能体服务返回 HTTP " + response.code() + "：" + shortError(body));
            String answer = new JSONObject(body).optString("text", "").trim();
            if (answer.isEmpty()) answer = "智能体没有返回文本，请换一种问法或检查服务状态。";
            return new AgentResult(answer, new JSONArray());
        }
    }

    private String mastraEndpoint(String baseUrl, String agentName) {
        String value = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            boolean schemeOk = "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
            if (!schemeOk || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getFragment() != null || uri.getQuery() != null) {
                throw new IllegalArgumentException("智能体服务地址必须是有效的 http(s) 地址");
            }
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("智能体服务地址格式无效", exception);
        }
        return value + "/api/agents/" + agentName.trim() + "/generate";
    }

    public AgentResult askDetailed(String baseUrl, String model, String apiKey, JSONArray conversation) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) throw new IllegalArgumentException("请先配置 API Key");
        if (model == null || model.trim().isEmpty()) throw new IllegalArgumentException("请填写模型名称");
        JSONArray messages = new JSONArray();
        JSONArray charts = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content",
                "你是小满记账的智能财务助理。用中文回答，语气友好、简洁、具体。"
                + "只能根据用户提供的信息和本地工具返回的数据分析，不得编造金额或账单。"
                + "账单查询、统计、图表、预算和记忆操作必须调用对应工具，不可猜测。"
                + "用户要求趋势图时调用 get_spending_trend；要求每日趋势时调用 get_daily_spending；"
                + "要求分类占比时调用 get_top_categories；要求商户排行时调用 get_top_merchants。"
                + "工具返回的 chart_type/labels/values 会在 App 中绘制图表；请解释图表含义，不要重新编造数据。"
                + "比较月份使用 compare_months；查找具体消费使用 search_transactions。"
                + "只有用户明确要求‘记住’某个非敏感偏好时才调用 remember_preference；"
                + "只有用户明确要求查看记忆时才调用 list_memories；只有用户明确要求忘记时才调用 forget_memory。"
                + "禁止保存密码、API Key、账号、支付凭证及敏感个人信息。"
                + "任何写入正式账本的操作都必须由用户在 App 界面确认；本 Agent 当前没有直接写入正式账本的工具。"
                + "预算工具只读取设置，不得声称可以自动修改预算。"
                + "本地账本数据仅在用户主动发送问题后，按需通过工具查询。\n"
                + tools.localSnapshot() + "\n" + tools.memoryContext()));
        for (int i = 0; i < conversation.length(); i++) messages.put(conversation.getJSONObject(i));

        for (int round = 0; round < 6; round++) {
            JSONObject payload = new JSONObject().put("model", model).put("messages", messages)
                    .put("tools", tools.definitions()).put("tool_choice", "auto").put("temperature", 0.3);
            Request request = new Request.Builder().url(normalizeEndpoint(baseUrl))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(payload.toString(), JSON)).build();
            try (Response response = http.newCall(request).execute()) {
                String body = response.body() == null ? "" : response.body().string();
                if (!response.isSuccessful()) throw new IOException("模型服务返回 HTTP " + response.code() + "：" + shortError(body));
                JSONObject message = new JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message");
                JSONArray calls = message.optJSONArray("tool_calls");
                if (calls == null || calls.length() == 0) {
                    String answer = message.optString("content", "").trim();
                    return new AgentResult(answer.isEmpty() ? "模型没有返回文本，请换一种问法。" : answer, charts);
                }
                messages.put(message);
                for (int j = 0; j < calls.length(); j++) {
                    JSONObject call = calls.getJSONObject(j);
                    String result;
                    try {
                        JSONObject function = call.getJSONObject("function");
                        result = tools.call(function.getString("name"), function.optString("arguments", "{}"));
                        JSONObject parsed = new JSONObject(result);
                        if (parsed.has("chart_type") && parsed.has("labels") && parsed.has("values")) {
                            charts.put(parsed);
                        }
                    } catch (Exception toolError) {
                        result = new JSONObject().put("error", safeToolError(toolError)).toString();
                    }
                    messages.put(new JSONObject().put("role", "tool")
                            .put("tool_call_id", call.getString("id")).put("content", result));
                }
            }
        }
        return new AgentResult("本次任务已达到工具调用轮数上限。请缩小问题范围后重试。", charts);
    }

    private String safeToolError(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? "工具参数无效或执行失败" : message;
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
        return value.endsWith("/chat/completions") ? value : value + "/chat/completions";
    }

    private String shortError(String body) {
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            if (error != null) return error.optString("message", "请求失败");
        } catch (Exception ignored) { }
        return body.length() > 240 ? body.substring(0, 240) : body;
    }
}