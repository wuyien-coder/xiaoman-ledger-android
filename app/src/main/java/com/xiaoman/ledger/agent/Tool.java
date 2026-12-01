package com.xiaoman.ledger.agent;

/** One executable capability of the LiteAgent. */
public interface Tool {
    String name();

    AgentResult run(AgentState state, AgentContext context);
}
