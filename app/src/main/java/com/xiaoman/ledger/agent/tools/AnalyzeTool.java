package com.xiaoman.ledger.agent.tools;

import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentIntent;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.GatewayContract;
import com.xiaoman.ledger.agent.LocalMetrics;
import com.xiaoman.ledger.agent.SafeFormatter;
import com.xiaoman.ledger.agent.Tool;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local template first. The gateway is optional: any failure, illegal
 * placeholder or stray digit falls straight back to the local template.
 */
public final class AnalyzeTool implements Tool {
    // ICU regex on Android rejects a bare '}' outside a quantifier, while the
    // JVM tolerates it. Escape both closing braces so the pattern compiles on
    // every runtime; do not "simplify" this back to \\s*}}.
    private static final Pattern TOKEN = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}");
    private static final Pattern DIGIT = Pattern.compile("\\d");

    @Override
    public String name() { return "analyze"; }

    @Override
    public AgentResult run(AgentState state, AgentContext context) {
        LocalMetrics metrics = LocalMetrics.from(context.getStore().queryAll(), state);
        String fallback = LocalMetrics.localTemplate(AgentIntent.ANALYSIS, metrics);
        if (!metrics.hasEnoughForNarrative()) {
            state.setPhase(AgentState.Phase.DONE);
            return AgentResult.local(fallback + " 解读建议至少需要五笔确认账。");
        }
        if (!context.isGatewayEnabled() || context.getGateway() == null
                || !context.getGateway().isConfigured()) {
            state.setPhase(AgentState.Phase.DONE);
            return AgentResult.local(fallback);
        }

        GatewayContract.InferRequest request = GatewayContract.InferRequest.from(state,
                java.util.UUID.randomUUID().toString())
                .setClientVersion(context.getClientVersion())
                .setLocale(context.getLocale());
        GatewayContract.InferResponse response = context.getGateway().infer(request);
        if (!response.isSuccess()) {
            state.setLastError(response.getErrorCode());
            state.setPhase(AgentState.Phase.DONE);
            return AgentResult.local(fallback + "（本地解读）", response.getErrorCode());
        }

        GatewayContract.Data data = response.getData();
        if (DIGIT.matcher(data.getNarrative()).find()) {
            return failedLocally(state, fallback, GatewayContract.ERR_WHITELIST_VIOLATION);
        }
        for (String advice : data.getAdvice()) {
            if (DIGIT.matcher(advice).find()) {
                return failedLocally(state, fallback, GatewayContract.ERR_WHITELIST_VIOLATION);
            }
        }
        for (String token : tokensOf(data.getNarrative() + " " + join(data.getAdvice()))) {
            if (!data.getMetrics().contains(token) || !GatewayContract.PLACEHOLDERS.contains(token)) {
                return failedLocally(state, fallback, GatewayContract.ERR_WHITELIST_VIOLATION);
            }
        }

        Map<String, String> values = valuesOf(metrics);
        SafeFormatter.Result narrative = SafeFormatter.inject(data.getNarrative(), values);
        if (!narrative.isOk()) return failedLocally(state, fallback, narrative.getErrorCode());
        StringBuilder text = new StringBuilder(narrative.getText());
        if (!data.getAdvice().isEmpty()) {
            text.append("\n建议：");
            for (String advice : data.getAdvice()) {
                SafeFormatter.Result injected = SafeFormatter.inject(advice, values);
                if (!injected.isOk()) return failedLocally(state, fallback, injected.getErrorCode());
                text.append(injected.getText());
            }
        }
        state.setPhase(AgentState.Phase.DONE);
        state.setLastError("");
        return AgentResult.gateway(text.toString(), data.getChartConfig());
    }

    private AgentResult failedLocally(AgentState state, String fallback, String errorCode) {
        state.setLastError(errorCode);
        state.setPhase(AgentState.Phase.DONE);
        return AgentResult.local(fallback + "（本地解读）", errorCode);
    }

    private static Map<String, String> valuesOf(LocalMetrics metrics) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", metrics.trendDirection());
        values.put("top_category", metrics.topCategory());
        values.put("top_category_pct", metrics.topCategoryPct());
        values.put("top_category_share", metrics.topCategoryPct());
        values.put("dominant_category", metrics.topCategory());
        values.put("peak_month", metrics.peakMonth());
        return values;
    }

    private static List<String> tokensOf(String text) {
        List<String> tokens = new java.util.ArrayList<>();
        Matcher matcher = TOKEN.matcher(text == null ? "" : text);
        while (matcher.find()) tokens.add(matcher.group(1));
        return tokens;
    }

    private static String join(List<String> values) {
        return String.join(" ", values);
    }
}
