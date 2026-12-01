package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Contract tests for the direct-to-model body, output guard and error codes. */
public class GatewayContractTest {
    private static final String[] FORBIDDEN = {"amount", "merchant", "note", "timestamp",
            "exact_date", "source_key", "account", "raw_text", "free_text", "bill", "transactions"};

    private static final String CONTENT =
            "{\"narrative\":\"近半年支出{{trend_direction}}，最大类别为{{top_category}}。\","
                    + "\"metrics\":[\"trend_direction\",\"top_category\"],"
                    + "\"advice\":[\"给{{top_category}}设一个月度上限\"],"
                    + "\"chart_config\":{\"type\":\"line\",\"dimension\":\"month\",\"aggregation\":\"sum\","
                    + "\"metric\":\"expense\",\"period\":\"LAST_6M\",\"title_key\":\"trend_6m\",\"limit\":6}}";

    @Test
    public void requestStripsForbiddenSlotsAndExtraFields() {
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put(SlotKeys.PERIOD, "LAST_6M");
        slots.put(SlotKeys.TYPE, "expense");
        slots.put(SlotKeys.CATEGORY, "ALL");
        for (String forbidden : FORBIDDEN) slots.put(forbidden, "secret-detail");

        String json = new GatewayContract.InferRequest()
                .setRequestId("uuid-1")
                .setIntent(AgentIntent.ANALYSIS)
                .setSlotsUnchecked(slots)
                .setExtra("amount", "999")
                .toJson();

        assertTrue(json.contains("\"model\":\"deepseek-flash\""));
        assertTrue(json.contains("period=LAST_6M"));
        assertTrue(json.contains("\"temperature\":0.2"));
        assertTrue(json.contains("\"stream\":false"));
        for (String forbidden : FORBIDDEN) assertFalse(json.contains(forbidden));
        assertFalse(json.contains("secret-detail"));
        assertFalse(json.contains("999"));
        assertFalse(json.contains("schema_version"));
        assertFalse(json.contains("request_id"));
        assertFalse(json.contains("client_version"));
        for (String forbidden : FORBIDDEN) {
            assertFalse(new GatewayContract.InferRequest().putSlot(forbidden, "leak")
                    .getSerializedSlots().containsKey(forbidden));
        }
    }

    @Test
    public void forbiddenFieldsAreHardRejectedAtEveryEntryPoint() {
        GatewayContract.InferRequest request = new GatewayContract.InferRequest()
                .setIntent(AgentIntent.ANALYSIS);
        Map<String, String> disguised = new LinkedHashMap<>();
        for (String forbidden : FORBIDDEN) {
            request.putSlot(forbidden, "leak");
            request.setExtra(forbidden, "leak");
            disguised.put(forbidden, "leak");
        }
        disguised.put(SlotKeys.PERIOD, "LAST_6M amount=999");
        disguised.put(SlotKeys.TYPE, "expense\nraw_text=早餐");
        request.setSlotsUnchecked(disguised);

        assertTrue("illegal fields must be dropped at entry, not just at serialization",
                request.getSerializedSlots().isEmpty());
        String body = request.toJson().toLowerCase(Locale.US);
        for (String forbidden : FORBIDDEN) assertFalse(body.contains(forbidden));
        assertFalse(body.contains("999"));
        assertFalse(body.contains("leak"));
    }

    @Test
    public void bodyHasOnlyFourWhitelistedTopLevelFields() {
        String json = new GatewayContract.InferRequest().setIntent(AgentIntent.ANALYSIS).toJson();
        Map<?, ?> root = (Map<?, ?>) StrictJson.parse(json);
        assertEquals(4, root.size());
        assertTrue(root.containsKey("model"));
        assertTrue(root.containsKey("messages"));
        assertTrue(root.containsKey("temperature"));
        assertTrue(root.containsKey("stream"));
        assertFalse(root.containsKey("data"));
        assertFalse(root.containsKey("error_code"));
    }

    @Test
    public void bodyIsStrictJsonWithExactlyTwoMessages() {
        String json = new GatewayContract.InferRequest()
                .setIntent(AgentIntent.ANALYSIS)
                .putSlot(SlotKeys.PERIOD, "LAST_6M")
                .putSlot(SlotKeys.CATEGORY, "ALL")
                .toJson();

        Object parsed = StrictJson.parse(json);
        assertTrue(parsed instanceof Map);
        Map<?, ?> root = (Map<?, ?>) parsed;
        assertEquals("deepseek-flash", root.get("model"));
        assertEquals(Double.valueOf(0.2), root.get("temperature"));
        assertEquals(Boolean.FALSE, root.get("stream"));

        Object messages = root.get("messages");
        assertTrue(messages instanceof List);
        assertEquals(2, ((List<?>) messages).size());
        for (Object message : (List<?>) messages) {
            assertTrue("each message must be a closed JSON object", message instanceof Map);
            Map<?, ?> map = (Map<?, ?>) message;
            assertTrue(map.containsKey("role"));
            assertTrue(map.containsKey("content"));
        }
        assertEquals("system", ((Map<?, ?>) ((List<?>) messages).get(0)).get("role"));
        assertEquals("user", ((Map<?, ?>) ((List<?>) messages).get(1)).get("role"));
    }

    @Test
    public void parseChatCompletionKeepsPlaceholdersAndProtocolChart() {
        GatewayContract.InferResponse response =
                GatewayContract.parseChatCompletion(CONTENT, "uuid");
        assertTrue(response.isSuccess());
        assertEquals(GatewayContract.ERR_OK, response.getErrorCode());
        assertEquals("uuid", response.getRequestId());
        assertEquals(1, response.getData().getAdvice().size());
        assertNotNull(response.getData().getChartConfig());
        assertEquals(6, response.getData().getChartConfig().getLimit());
    }

    @Test
    public void parseChatCompletionRejectsIllegalChartField() {
        String content = "{\"narrative\":\"{{trend_direction}}\",\"metrics\":[\"trend_direction\"],"
                + "\"advice\":[],\"chart_config\":{\"type\":\"line\",\"amount\":12}}";
        GatewayContract.InferResponse response = GatewayContract.parseChatCompletion(content, "r");
        assertFalse(response.isSuccess());
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION, response.getErrorCode());
    }

    @Test
    public void parseChatCompletionRejectsDigitsInText() {
        String content = "{\"narrative\":\"近半年支出12元{{trend_direction}}\","
                + "\"metrics\":[\"trend_direction\"],\"advice\":[]}";
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION,
                GatewayContract.parseChatCompletion(content, "r").getErrorCode());

        String advice = "{\"narrative\":\"{{trend_direction}}\",\"metrics\":[\"trend_direction\"],"
                + "\"advice\":[\"把上限设为 500\"]}";
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION,
                GatewayContract.parseChatCompletion(advice, "r").getErrorCode());
    }

    @Test
    public void parseChatCompletionRejectsUnregisteredPlaceholder() {
        String content = "{\"narrative\":\"{{secret_amount}}\",\"metrics\":[\"secret_amount\"],\"advice\":[]}";
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION,
                GatewayContract.parseChatCompletion(content, "r").getErrorCode());

        String absentFromMetrics = "{\"narrative\":\"{{top_category}}\",\"metrics\":[],\"advice\":[]}";
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION,
                GatewayContract.parseChatCompletion(absentFromMetrics, "r").getErrorCode());
    }

    @Test
    public void parseOpenAiEnvelopeUnwrapsTwoJsonLayers() {
        String envelope = "{\"id\":\"chatcmpl-1\",\"choices\":[{\"message\":{\"role\":\"assistant\","
                + "\"content\":" + jsonQuote(CONTENT) + "},\"finish_reason\":\"stop\"}]}";
        GatewayContract.InferResponse response =
                GatewayContract.parseChatCompletionResponse(envelope, "local-id");
        assertTrue(response.isSuccess());
        assertEquals("local-id", response.getRequestId());
        assertEquals(2, response.getData().getMetrics().size());
    }

    @Test
    public void keyNotConfiguredFailureHasNullData() {
        GatewayContract.InferResponse response = GatewayContract.InferResponse.failure(
                GatewayContract.ERR_KEY_NOT_CONFIGURED, "no key");
        assertEquals(GatewayContract.ERR_KEY_NOT_CONFIGURED, response.getErrorCode());
        assertEquals(null, response.getData());
        assertFalse(response.isSuccess());
    }

    @Test
    public void mapsHttpAndTimeoutErrors() {
        assertEquals(GatewayContract.ERR_RATE_LIMITED, GatewayContract.errorCodeFromHttp(429));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(400));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(401));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(403));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(404));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(500));
        assertEquals(GatewayContract.ERR_LLM_ERROR, GatewayContract.errorCodeFromHttp(503));
        assertEquals(GatewayContract.ERR_TIMEOUT,
                GatewayContract.errorCodeFromException(new SocketTimeoutException("timeout")));
        assertEquals(GatewayContract.ERR_LLM_ERROR,
                GatewayContract.errorCodeFromException(new IllegalStateException("boom")));
    }

    @Test
    public void errorCodeConstantsAreExactlyTheDocumentedSeven() throws Exception {
        Set<String> actual = new HashSet<>();
        for (Field field : GatewayContract.class.getDeclaredFields()) {
            if (field.getName().startsWith("ERR_") && field.getType() == String.class
                    && Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                actual.add((String) field.get(null));
            }
        }
        Set<String> expected = new HashSet<>(Arrays.asList(
                "0", "40001", "40003", "42901", "50001", "50002", "50302"));
        assertEquals(expected, actual);
    }

    @Test
    public void endpointModelAndHeaderAreBuiltIn() {
        assertEquals("https://api.deepseek.com/v1/chat/completions", GatewayContract.MODEL_ENDPOINT);
        assertEquals("deepseek-flash", GatewayContract.MODEL_NAME);
        assertEquals("Authorization", GatewayContract.AUTH_HEADER);
        assertEquals("Bearer ", GatewayContract.AUTH_SCHEME);
    }

    /**
     * Minimal strict JSON reader used by tests only. Unlike production's
     * lenient parser it rejects trailing characters and unbalanced objects,
     * so malformed request bodies cannot slip past a contains() assertion.
     */
    private static final class StrictJson {
        private final String source;
        private int cursor;

        private StrictJson(String source) { this.source = source; }

        static Object parse(String text) {
            StrictJson parser = new StrictJson(text);
            Object value = parser.value();
            parser.whitespace();
            if (parser.cursor != parser.source.length()) {
                throw new AssertionError("trailing characters in JSON at " + parser.cursor);
            }
            return value;
        }

        private void whitespace() {
            while (cursor < source.length() && Character.isWhitespace(source.charAt(cursor))) cursor++;
        }

        private char peek() {
            if (cursor >= source.length()) throw new AssertionError("unexpected end of JSON");
            return source.charAt(cursor);
        }

        private Object value() {
            whitespace();
            char c = peek();
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == 't') return literal("true", Boolean.TRUE);
            if (c == 'f') return literal("false", Boolean.FALSE);
            if (c == 'n') return literal("null", null);
            return number();
        }

        private Object literal(String token, Object value) {
            if (!source.startsWith(token, cursor)) throw new AssertionError("bad literal at " + cursor);
            cursor += token.length();
            return value;
        }

        private Map<String, Object> object() {
            Map<String, Object> result = new LinkedHashMap<>();
            cursor++;
            whitespace();
            if (peek() == '}') { cursor++; return result; }
            while (true) {
                whitespace();
                String key = string();
                whitespace();
                if (peek() != ':') throw new AssertionError("expected ':' at " + cursor);
                cursor++;
                result.put(key, value());
                whitespace();
                char separator = peek();
                if (separator == ',') { cursor++; continue; }
                if (separator == '}') { cursor++; return result; }
                throw new AssertionError("expected ',' or '}' at " + cursor);
            }
        }

        private List<Object> array() {
            List<Object> result = new ArrayList<>();
            cursor++;
            whitespace();
            if (peek() == ']') { cursor++; return result; }
            while (true) {
                result.add(value());
                whitespace();
                char separator = peek();
                if (separator == ',') { cursor++; continue; }
                if (separator == ']') { cursor++; return result; }
                throw new AssertionError("expected ',' or ']' at " + cursor);
            }
        }

        private String string() {
            if (peek() != '"') throw new AssertionError("expected string at " + cursor);
            cursor++;
            StringBuilder result = new StringBuilder();
            while (true) {
                char c = peek();
                cursor++;
                if (c == '"') return result.toString();
                if (c != '\\') { result.append(c); continue; }
                char escaped = peek();
                cursor++;
                switch (escaped) {
                    case 'n': result.append('\n'); break;
                    case 'r': result.append('\r'); break;
                    case 't': result.append('\t'); break;
                    case 'b': result.append('\b'); break;
                    case 'f': result.append('\f'); break;
                    case '"': result.append('"'); break;
                    case '\\': result.append('\\'); break;
                    case '/': result.append('/'); break;
                    case 'u':
                        if (cursor + 4 > source.length()) throw new AssertionError("bad unicode");
                        result.append((char) Integer.parseInt(source.substring(cursor, cursor + 4), 16));
                        cursor += 4;
                        break;
                    default: throw new AssertionError("bad escape at " + cursor);
                }
            }
        }

        private Double number() {
            int start = cursor;
            while (cursor < source.length()) {
                char c = source.charAt(cursor);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') cursor++;
                else break;
            }
            if (start == cursor) throw new AssertionError("bad number at " + cursor);
            return Double.valueOf(source.substring(start, cursor));
        }
    }

    private static String jsonQuote(String value) {
        StringBuilder result = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"') result.append("\\\"");
            else if (c == '\\') result.append("\\\\");
            else result.append(c);
        }
        return result.append('"').toString();
    }
}
