package com.xiaoman.ledger.agent;

/** Intents understood by the on-device LiteAgent and by the optional gateway. */
public enum AgentIntent {
    QUERY,
    ADD,
    ANALYSIS,
    CHART,
    CORRECT_CATEGORY,
    CHAT,
    UNKNOWN
}
