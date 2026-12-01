package com.xiaoman.ledger.agent.tools;

import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentIntent;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.GatewayContract;
import com.xiaoman.ledger.agent.LocalMetrics;
import com.xiaoman.ledger.agent.Tool;
import com.xiaoman.ledger.agent.chart.ChartSpec;

/** Builds a protocol-only chart spec; the numbers are read locally by the UI. */
public final class ChartTool implements Tool {
    @Override
    public String name() { return "chart"; }

    @Override
    public AgentResult run(AgentState state, AgentContext context) {
        ChartSpec spec = ChartSpec.fromSlots(state.getSlots());
        LocalMetrics metrics = LocalMetrics.from(context.getStore().queryAll(), state);
        boolean enough = "pie".equals(spec.getType())
                ? metrics.hasEnoughForPie() : metrics.hasEnoughForTrend();
        String text = LocalMetrics.localTemplate(AgentIntent.CHART, metrics);
        if (!enough) {
            text += " 趋势至少需要两个月且每月三笔，饼图至少需要三笔且两类，已按本机现有数据绘制。";
        }
        state.setPhase(AgentState.Phase.DONE);
        return AgentResult.localWithChart(text, spec, GatewayContract.ERR_OK);
    }
}
