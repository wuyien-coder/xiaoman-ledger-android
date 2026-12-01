package com.xiaoman.ledger.agent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Substitutes {@code {{token}}} placeholders with locally computed values.
 * The template is checked for digits BEFORE values are inserted, so any
 * number in the final text provably came from local metrics.
 */
public final class SafeFormatter {
    // Escape the closing braces: Android's ICU regex rejects a bare '}' that
    // the JVM accepts, making this pattern a hard crash on device if left as
    // \\s*}}. Keep both runtimes in sync.
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}");
    private static final Pattern DIGIT = Pattern.compile("\\d");

    public static final class Result {
        private final boolean ok;
        private final String text;
        private final String errorCode;

        private Result(boolean ok, String text, String errorCode) {
            this.ok = ok;
            this.text = text == null ? "" : text;
            this.errorCode = errorCode == null ? "" : errorCode;
        }

        public static Result success(String text) { return new Result(true, text, GatewayContract.ERR_OK); }
        public static Result failure(String errorCode) { return new Result(false, "", errorCode); }

        public boolean isOk() { return ok; }
        public String getText() { return text; }
        public String getErrorCode() { return errorCode; }
    }

    private SafeFormatter() { }

    /** Digit-free marker so the stray-number check cannot see its own index. */
    private static String markerFor(int index) {
        StringBuilder marker = new StringBuilder("\u0001");
        for (int i = 0; i <= index; i++) marker.append('\u0003');
        return marker.append('\u0002').toString();
    }

    public static Result inject(String template, Map<String, String> values) {
        if (template == null || template.isEmpty()) return Result.failure(GatewayContract.ERR_INVALID_REQUEST);
        Map<String, String> safeValues = values == null ? new LinkedHashMap<>() : values;
        StringBuilder masked = new StringBuilder(template.length());
        Map<String, String> markers = new LinkedHashMap<>();
        int cursor = 0;
        Matcher matcher = TOKEN.matcher(template);
        while (matcher.find()) {
            String token = matcher.group(1);
            if (!safeValues.containsKey(token) || safeValues.get(token) == null) {
                return Result.failure(GatewayContract.ERR_WHITELIST_VIOLATION);
            }
            masked.append(template, cursor, matcher.start());
            String marker = markerFor(markers.size());
            markers.put(marker, safeValues.get(token));
            masked.append(marker);
            cursor = matcher.end();
        }
        masked.append(template.substring(cursor));
        if (masked.toString().contains("{{") || masked.toString().contains("}}")) {
            return Result.failure(GatewayContract.ERR_WHITELIST_VIOLATION);
        }
        if (DIGIT.matcher(masked.toString()).find()) {
            return Result.failure(GatewayContract.ERR_WHITELIST_VIOLATION);
        }
        String result = masked.toString();
        for (Map.Entry<String, String> entry : markers.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue());
        }
        return Result.success(result);
    }
}
