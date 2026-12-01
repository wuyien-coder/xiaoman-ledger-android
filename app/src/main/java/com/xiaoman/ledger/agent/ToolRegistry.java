package com.xiaoman.ledger.agent;

import java.util.LinkedHashMap;
import java.util.Map;

/** Maps intents to their tools; unknown or chat intents stay local. */
public final class ToolRegistry {
    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry register(Tool tool) {
        tools.put(tool.name(), tool);
        return this;
    }

    public Tool get(String name) { return tools.get(name); }

    public Tool forIntent(AgentIntent intent) {
        if (intent == null) return null;
        switch (intent) {
            case QUERY: return tools.get("query");
            case ADD: return tools.get("add");
            case ANALYSIS: return tools.get("analyze");
            case CHART: return tools.get("chart");
            case CORRECT_CATEGORY: return tools.get("correct_category");
            default: return null;
        }
    }
}
