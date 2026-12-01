package com.xiaoman.ledger.agent.tools;

import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentIntent;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.LocalMetrics;
import com.xiaoman.ledger.agent.Tool;

/** Local-only bill lookup; all figures come from LocalMetrics. */
public final class QueryTool implements Tool {
    @Override
    public String name() { return "query"; }

    @Override
    public AgentResult run(AgentState state, AgentContext context) {
        LocalMetrics metrics = LocalMetrics.from(context.getStore().queryAll(), state);
        String text = LocalMetrics.localTemplate(AgentIntent.QUERY, metrics);
        state.setPhase(AgentState.Phase.DONE);
        return AgentResult.local(text);
    }
}
