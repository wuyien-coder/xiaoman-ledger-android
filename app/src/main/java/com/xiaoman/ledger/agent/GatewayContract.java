package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.BuildConfig;
import com.xiaoman.ledger.agent.chart.ChartSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Contract for the direct call to the OpenAI-compatible model endpoint.
 *
 * <p>The outbound body contains only a system prompt with placeholder
 * instructions plus enumerated intent and whitelisted slots. Ledger details
 * and the API key can never be represented in it.</p>
 */
public final class GatewayContract {
    public static final int SCHEMA_VERSION = 1;
    public static final String CLIENT_VERSION = BuildConfig.VERSION_NAME;

    /**
     * Build-time constants; never shown in the assistant UI.
     * Built-in values: https://api.deepseek.com/v1/chat/completions and
     * deepseek-flash (also asserted by unit tests).
     */
    public static final String MODEL_ENDPOINT = BuildConfig.MODEL_ENDPOINT;
    public static final String MODEL_NAME = BuildConfig.MODEL_NAME;
    public static final String AUTH_HEADER = "Authorization";
    public static final String AUTH_SCHEME = "Bearer ";

    /** Only these seven local status codes exist in 4.0.0. */
    public static final String ERR_OK = "0";
    public static final String ERR_INVALID_REQUEST = "40001";
    public static final String ERR_WHITELIST_VIOLATION = "40003";
    public static final String ERR_RATE_LIMITED = "42901";
    public static final String ERR_LLM_ERROR = "50001";
    public static final String ERR_TIMEOUT = "50002";
    public static final String ERR_KEY_NOT_CONFIGURED = "50302";

    /** Placeholders the local side knows how to fill from SQLite. */
    public static final List<String> PLACEHOLDERS = Arrays.asList(
            "trend_direction", "top_category", "top_category_pct",
            "top_category_share", "dominant_category", "peak_month");

    /**
     * Ledger-detail fields that must never cross the network boundary.
     * There is no server-side second line of defence in 4.0.0, so every
     * entry point and the serializer itself enforce this list.
     */
    public static final List<String> FORBIDDEN_FIELDS = Arrays.asList(
            "amount", "merchant", "note", "timestamp", "exact_date", "source_key",
            "account", "raw_text", "free_text", "bill", "transactions");

    /** Escaped braces keep the pattern valid on Android ICU regex too. */
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}");
    private static final Pattern DIGIT = Pattern.compile("\\d");

    public static final String SYSTEM_PROMPT =
            "你只输出一个 JSON 对象，字段为 narrative、metrics、advice、chart_config。"
                    + "narrative 与 advice 禁止出现阿拉伯数字，也禁止出现金额、商户、备注、原文或账目明细，"
                    + "只能使用这些占位符：{{trend_direction}}、{{top_category}}、{{top_category_pct}}、"
                    + "{{top_category_share}}、{{dominant_category}}、{{peak_month}}。"
                    + "metrics 必须是上述占位符名称的子集；advice 是字符串数组。"
                    + "chart_config 只能使用 type、dimension、aggregation、metric、period、title_key、limit 枚举字段，"
                    + "禁止任何金额、数值或账目明细。不要输出解释文字或 Markdown。";

    private GatewayContract() { }

    public static final class InferRequest {
        private String requestId = "";
        private String clientVersion = CLIENT_VERSION;
        private String locale = "zh-CN";
        private String intent = AgentIntent.UNKNOWN.name();
        private final Map<String, String> slots = new LinkedHashMap<>();
        private final Map<String, String> extras = new LinkedHashMap<>();

        public InferRequest() { }

        public InferRequest setRequestId(String requestId) {
            this.requestId = requestId == null ? "" : requestId;
            return this;
        }

        public String getRequestId() { return requestId; }

        public InferRequest setClientVersion(String clientVersion) {
            this.clientVersion = clientVersion == null ? CLIENT_VERSION : clientVersion;
            return this;
        }

        public InferRequest setLocale(String locale) {
            this.locale = locale == null ? "zh-CN" : locale;
            return this;
        }

        public InferRequest setIntent(AgentIntent intent) {
            this.intent = intent == null ? AgentIntent.UNKNOWN.name() : intent.name();
            return this;
        }

        /** Safe setter: forbidden keys/values are rejected at the entry point. */
        public InferRequest putSlot(String key, String value) {
            if (isForbiddenKey(key) || !SlotKeys.isAllowed(key) || isUnsafeValue(value)) return this;
            slots.put(key, value.trim());
            return this;
        }

        /**
         * Bulk entry point used by contract tests. It delegates to
         * {@link #putSlot(String, String)} so illegal fields are dropped here
         * rather than silently retained for the serializer to strip later.
         */
        public InferRequest setSlotsUnchecked(Map<String, String> values) {
            slots.clear();
            if (values == null) return this;
            for (Map.Entry<String, String> entry : values.entrySet()) {
                putSlot(entry.getKey(), entry.getValue());
            }
            return this;
        }

        /** Forbidden extra keys are dropped; allowed extras are never serialized. */
        public InferRequest setExtra(String key, String value) {
            if (isForbiddenKey(key)) return this;
            if (key != null) extras.put(key, value == null ? "" : value);
            return this;
        }

        public String getIntent() { return intent; }

        /** Second independent filter; only whitelisted, clean values survive. */
        public Map<String, String> getSerializedSlots() {
            Map<String, String> result = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : slots.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (SlotKeys.isAllowed(key) && !isForbiddenKey(key)
                        && !SlotKeys.INTENT.equals(key) && !isUnsafeValue(value)) {
                    result.put(key, value);
                }
            }
            return result;
        }

        /** Builds the OpenAI-compatible body with the built-in model name. */
        public String toJson() { return toJson(MODEL_NAME); }

        /** Builds the OpenAI-compatible body; only four top-level fields. */
        public String toJson(String model) {
            String modelName = model == null || model.isEmpty() ? MODEL_NAME : model;
            StringBuilder json = new StringBuilder(512);
            json.append('{');
            json.append("\"model\":").append(quote(modelName)).append(',');
            json.append("\"messages\":[");
            json.append("{\"role\":\"system\",\"content\":").append(quote(SYSTEM_PROMPT)).append("},");
            json.append("{\"role\":\"user\",\"content\":").append(quote(userContent())).append("}]");
            json.append(",\"temperature\":0.2,\"stream\":false}");
            return json.toString();
        }

        /** Enumerated intent plus whitelisted slots only; no ledger details. */
        private String userContent() {
            StringBuilder content = new StringBuilder(160);
            content.append("intent=").append(intent).append("\nslots={");
            boolean first = true;
            for (Map.Entry<String, String> entry : getSerializedSlots().entrySet()) {
                if (!first) content.append(", ");
                first = false;
                content.append(entry.getKey()).append('=').append(entry.getValue());
            }
            return content.append('}').toString();
        }

        public static InferRequest from(AgentState state, String requestId) {
            InferRequest request = new InferRequest()
                    .setRequestId(requestId)
                    .setClientVersion(CLIENT_VERSION)
                    .setLocale(state.slot(SlotKeys.LOCALE, "zh-CN"))
                    .setIntent(state.getIntent());
            String locale = state.slot(SlotKeys.LOCALE, "zh-CN");
            request.putSlot(SlotKeys.LOCALE, locale);
            for (Map.Entry<String, String> entry : state.getSlots().entrySet()) {
                request.putSlot(entry.getKey(), entry.getValue());
            }
            return request;
        }
    }

    public static final class Data {
        private final String intent;
        private final String narrative;
        private final List<String> metrics;
        private final List<String> advice;
        private final ChartSpec chartConfig;

        private Data(String intent, String narrative, List<String> metrics,
                     List<String> advice, ChartSpec chartConfig) {
            this.intent = intent == null ? "" : intent;
            this.narrative = narrative == null ? "" : narrative;
            this.metrics = metrics == null ? new ArrayList<>() : metrics;
            this.advice = advice == null ? new ArrayList<>() : advice;
            this.chartConfig = chartConfig;
        }

        public String getIntent() { return intent; }
        public String getNarrative() { return narrative; }
        public List<String> getMetrics() { return metrics; }
        public List<String> getAdvice() { return advice; }
        public ChartSpec getChartConfig() { return chartConfig; }
    }

    public static final class InferResponse {
        private final int schemaVersion;
        private final String requestId;
        private final String errorCode;
        private final String message;
        private final Data data;

        private InferResponse(int schemaVersion, String requestId, String errorCode,
                              String message, Data data) {
            this.schemaVersion = schemaVersion;
            this.requestId = requestId == null ? "" : requestId;
            this.errorCode = errorCode == null ? ERR_LLM_ERROR : errorCode;
            this.message = message == null ? "" : message;
            this.data = data;
        }

        public static InferResponse failure(String errorCode, String message) {
            return new InferResponse(SCHEMA_VERSION, "", errorCode, message, null);
        }

        public static InferResponse success(Data data, String requestId) {
            return new InferResponse(SCHEMA_VERSION, requestId, ERR_OK, "ok", data);
        }

        /** Legacy parser retained for the zero-change local tool chain. */
        public static InferResponse parse(String json) {
            try {
                Object parsed = new JsonParser(json).parse();
                if (!(parsed instanceof Map)) return failure(ERR_INVALID_REQUEST, "invalid json");
                Map<?, ?> root = (Map<?, ?>) parsed;
                int version = number(root.get("schema_version"));
                if (version != SCHEMA_VERSION) return failure(ERR_INVALID_REQUEST, "schema_version mismatch");
                String code = string(root.get("error_code"));
                if (code.isEmpty()) code = ERR_INVALID_REQUEST;
                Object rawData = root.get("data");
                if (!ERR_OK.equals(code) || rawData == null) {
                    return new InferResponse(version, string(root.get("request_id")), code,
                            string(root.get("message")), null);
                }
                if (!(rawData instanceof Map)) return failure(ERR_INVALID_REQUEST, "invalid data");
                Map<?, ?> dataMap = (Map<?, ?>) rawData;
                List<String> metrics = stringList(dataMap.get("metrics"));
                for (String metric : metrics) {
                    if (!PLACEHOLDERS.contains(metric)) {
                        return new InferResponse(version, string(root.get("request_id")),
                                ERR_WHITELIST_VIOLATION, "unknown placeholder", null);
                    }
                }
                ChartSpec chart = null;
                Object rawChart = dataMap.get("chart_config");
                if (rawChart != null) {
                    if (!(rawChart instanceof Map)) {
                        return new InferResponse(version, string(root.get("request_id")),
                                ERR_WHITELIST_VIOLATION, "invalid chart_config", null);
                    }
                    chart = ChartSpec.fromStrictMap((Map<?, ?>) rawChart);
                    if (chart == null) {
                        return new InferResponse(version, string(root.get("request_id")),
                                ERR_WHITELIST_VIOLATION, "chart_config has illegal field", null);
                    }
                }
                Data data = new Data(string(dataMap.get("intent")), string(dataMap.get("narrative")),
                        metrics, stringList(dataMap.get("advice")), chart);
                return new InferResponse(version, string(root.get("request_id")), code,
                        string(root.get("message")), data);
            } catch (RuntimeException exception) {
                return failure(ERR_INVALID_REQUEST, "malformed json");
            }
        }

        public int getSchemaVersion() { return schemaVersion; }
        public String getRequestId() { return requestId; }
        public String getErrorCode() { return errorCode; }
        public String getMessage() { return message; }
        public Data getData() { return data; }
        public boolean isSuccess() { return ERR_OK.equals(errorCode) && data != null; }
    }

    /**
     * Unwraps an OpenAI Chat Completions envelope and validates the JSON string
     * held in {@code choices[0].message.content}.
     */
    public static InferResponse parseChatCompletionResponse(String json, String requestId) {
        try {
            Object parsed = new JsonParser(json).parse();
            if (!(parsed instanceof Map)) return InferResponse.failure(ERR_LLM_ERROR, "invalid response");
            Map<?, ?> root = (Map<?, ?>) parsed;
            Object choices = root.get("choices");
            if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
                return InferResponse.failure(ERR_LLM_ERROR, "no choices");
            }
            Object first = ((List<?>) choices).get(0);
            if (!(first instanceof Map)) return InferResponse.failure(ERR_LLM_ERROR, "invalid choice");
            Object message = ((Map<?, ?>) first).get("message");
            if (!(message instanceof Map)) return InferResponse.failure(ERR_LLM_ERROR, "invalid message");
            Object content = ((Map<?, ?>) message).get("content");
            if (!(content instanceof String)) {
                return InferResponse.failure(ERR_WHITELIST_VIOLATION, "unexpected content type");
            }
            return parseChatCompletion((String) content, requestId);
        } catch (RuntimeException exception) {
            return InferResponse.failure(ERR_LLM_ERROR, "malformed response");
        }
    }

    /**
     * Validates model output: no digits, only registered placeholders in the
     * declared metrics subset, and a strictly enumerated chart config.
     */
    public static InferResponse parseChatCompletion(String content, String requestId) {
        try {
            Object parsed = new JsonParser(content).parse();
            if (!(parsed instanceof Map)) {
                return InferResponse.failure(ERR_WHITELIST_VIOLATION, "invalid model output");
            }
            Map<?, ?> raw = (Map<?, ?>) parsed;
            String narrative = string(raw.get("narrative"));
            List<String> metrics = stringList(raw.get("metrics"));
            List<String> advice = stringList(raw.get("advice"));

            if (DIGIT.matcher(narrative).find()) {
                return InferResponse.failure(ERR_WHITELIST_VIOLATION, "digit in narrative");
            }
            for (String line : advice) {
                if (DIGIT.matcher(line).find()) {
                    return InferResponse.failure(ERR_WHITELIST_VIOLATION, "digit in advice");
                }
            }
            for (String metric : metrics) {
                if (!PLACEHOLDERS.contains(metric)) {
                    return InferResponse.failure(ERR_WHITELIST_VIOLATION, "unknown placeholder");
                }
            }
            Matcher matcher = TOKEN.matcher(narrative + " " + join(advice));
            while (matcher.find()) {
                String token = matcher.group(1);
                if (!metrics.contains(token) || !PLACEHOLDERS.contains(token)) {
                    return InferResponse.failure(ERR_WHITELIST_VIOLATION, "unregistered placeholder");
                }
            }
            ChartSpec chart = null;
            Object rawChart = raw.get("chart_config");
            if (rawChart != null && !"null".equals(rawChart)) {
                if (!(rawChart instanceof Map)) {
                    return InferResponse.failure(ERR_WHITELIST_VIOLATION, "invalid chart_config");
                }
                chart = ChartSpec.fromStrictMap((Map<?, ?>) rawChart);
                if (chart == null) {
                    return InferResponse.failure(ERR_WHITELIST_VIOLATION, "chart_config has illegal field");
                }
            }
            String intent = string(raw.get("intent"));
            if (intent.isEmpty()) intent = AgentIntent.ANALYSIS.name();
            Data data = new Data(intent, narrative, metrics, advice, chart);
            return InferResponse.success(data, requestId);
        } catch (RuntimeException exception) {
            return InferResponse.failure(ERR_WHITELIST_VIOLATION, "malformed model output");
        }
    }

    /** 429 is rate limiting; every other HTTP error is a local LLM error. */
    public static String errorCodeFromHttp(int status) {
        return status == 429 ? ERR_RATE_LIMITED : ERR_LLM_ERROR;
    }

    public static String errorCodeFromException(Exception exception) {
        String name = exception == null ? "" : exception.getClass().getName();
        if (name.contains("Timeout") || name.contains("SocketTimeout")
                || (exception != null && "timeout".equalsIgnoreCase(exception.getMessage()))) {
            return ERR_TIMEOUT;
        }
        return ERR_LLM_ERROR;
    }

    private static String join(List<String> values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) result.append(value).append(' ');
        return result.toString();
    }

    /** Hard rejection for known ledger-detail field names, case-insensitive. */
    private static boolean isForbiddenKey(String key) {
        if (key == null) return true;
        String lower = key.toLowerCase(Locale.US);
        for (String field : FORBIDDEN_FIELDS) {
            if (lower.contains(field)) return true;
        }
        return false;
    }

    /**
     * Rejects values that smuggle a forbidden field name into the user
     * content string, plus any control character that could break its shape.
     */
    private static boolean isUnsafeValue(String value) {
        if (value == null || value.isEmpty()) return true;
        String lower = value.toLowerCase(Locale.US);
        for (String field : FORBIDDEN_FIELDS) {
            if (lower.contains(field)) return true;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder(value == null ? 2 : value.length() + 2);
        result.append('"');
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"': result.append("\\\""); break;
                    case '\\': result.append("\\\\"); break;
                    case '\n': result.append("\\n"); break;
                    case '\r': result.append("\\r"); break;
                    case '\t': result.append("\\t"); break;
                    default:
                        if (c < 0x20) result.append(String.format(Locale.US, "\\u%04x", (int) c));
                        else result.append(c);
                }
            }
        }
        result.append('"');
        return result.toString();
    }

    private static String string(Object value) { return value instanceof String ? (String) value : ""; }

    private static int number(Object value) {
        if (value instanceof Number) return ((Number) value).intValue();
        return -1;
    }

    private static List<String> stringList(Object value) {
        List<String> result = new ArrayList<>();
        if (!(value instanceof List)) return result;
        for (Object item : (List<?>) value) {
            if (item instanceof String) result.add((String) item);
        }
        return result;
    }

    /** Minimal recursive-descent JSON reader; avoids extra dependencies. */
    private static final class JsonParser {
        private final String source;
        private int cursor = 0;

        JsonParser(String source) { this.source = source == null ? "" : source; }

        Object parse() {
            Object value = parseValue();
            skipWhitespace();
            return value;
        }

        private Object parseValue() {
            skipWhitespace();
            if (cursor >= source.length()) throw new IllegalArgumentException("unexpected end");
            char c = source.charAt(cursor);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (source.startsWith("true", cursor)) { cursor += 4; return Boolean.TRUE; }
            if (source.startsWith("false", cursor)) { cursor += 5; return Boolean.FALSE; }
            if (source.startsWith("null", cursor)) { cursor += 4; return null; }
            return parseNumber();
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> result = new LinkedHashMap<>();
            cursor++;
            skipWhitespace();
            if (cursor < source.length() && source.charAt(cursor) == '}') { cursor++; return result; }
            while (cursor < source.length()) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expect(':');
                result.put(key, parseValue());
                skipWhitespace();
                if (cursor < source.length() && source.charAt(cursor) == ',') { cursor++; continue; }
                expect('}');
                break;
            }
            return result;
        }

        private List<Object> parseArray() {
            List<Object> result = new ArrayList<>();
            cursor++;
            skipWhitespace();
            if (cursor < source.length() && source.charAt(cursor) == ']') { cursor++; return result; }
            while (cursor < source.length()) {
                result.add(parseValue());
                skipWhitespace();
                if (cursor < source.length() && source.charAt(cursor) == ',') { cursor++; continue; }
                expect(']');
                break;
            }
            return result;
        }

        private String parseString() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (cursor < source.length()) {
                char c = source.charAt(cursor++);
                if (c == '"') return result.toString();
                if (c != '\\') { result.append(c); continue; }
                if (cursor >= source.length()) break;
                char escaped = source.charAt(cursor++);
                switch (escaped) {
                    case 'n': result.append('\n'); break;
                    case 'r': result.append('\r'); break;
                    case 't': result.append('\t'); break;
                    case 'b': result.append('\b'); break;
                    case 'f': result.append('\f'); break;
                    case 'u':
                        if (cursor + 4 > source.length()) throw new IllegalArgumentException("bad unicode");
                        result.append((char) Integer.parseInt(source.substring(cursor, cursor + 4), 16));
                        cursor += 4;
                        break;
                    default: result.append(escaped);
                }
            }
            throw new IllegalArgumentException("unterminated string");
        }

        private Double parseNumber() {
            int start = cursor;
            while (cursor < source.length()) {
                char c = source.charAt(cursor);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') cursor++;
                else break;
            }
            if (start == cursor) throw new IllegalArgumentException("bad number");
            return Double.valueOf(source.substring(start, cursor));
        }

        private void skipWhitespace() {
            while (cursor < source.length() && Character.isWhitespace(source.charAt(cursor))) cursor++;
        }

        private void expect(char expected) {
            skipWhitespace();
            if (cursor >= source.length() || source.charAt(cursor) != expected) {
                throw new IllegalArgumentException("expected " + expected);
            }
            cursor++;
        }
    }
}
