package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.agent.chart.ChartSpec;

/** Result of one agent turn. {@code chart} is a protocol, never a data set. */
public final class AgentResult {
    public static final String SOURCE_LOCAL = "LOCAL";
    public static final String SOURCE_GATEWAY = "GATEWAY";

    private final String text;
    private final ChartSpec chart;
    private final String source;
    private final String errorCode;
    private final AgentState.PendingTx pendingTx;
    private final long correctedTxId;
    private final String previousCategory;
    private final boolean learned;

    private AgentResult(String text, ChartSpec chart, String source, String errorCode,
                        AgentState.PendingTx pendingTx, long correctedTxId,
                        String previousCategory, boolean learned) {
        this.text = text == null ? "" : text;
        this.chart = chart;
        this.source = source == null ? SOURCE_LOCAL : source;
        this.errorCode = errorCode == null ? GatewayContract.ERR_OK : errorCode;
        this.pendingTx = pendingTx;
        this.correctedTxId = correctedTxId;
        this.previousCategory = previousCategory == null ? "" : previousCategory;
        this.learned = learned;
    }

    public static AgentResult local(String text) {
        return new AgentResult(text, null, SOURCE_LOCAL, GatewayContract.ERR_OK, null, 0, "", false);
    }

    public static AgentResult local(String text, String errorCode) {
        return new AgentResult(text, null, SOURCE_LOCAL, errorCode, null, 0, "", false);
    }

    public static AgentResult localWithChart(String text, ChartSpec chart, String errorCode) {
        return new AgentResult(text, chart, SOURCE_LOCAL, errorCode, null, 0, "", false);
    }

    public static AgentResult gateway(String text, ChartSpec chart) {
        return new AgentResult(text, chart, SOURCE_GATEWAY, GatewayContract.ERR_OK, null, 0, "", false);
    }

    public static AgentResult pending(String text, AgentState.PendingTx pendingTx, boolean learned) {
        return new AgentResult(text, null, SOURCE_LOCAL, GatewayContract.ERR_OK, pendingTx, 0, "", learned);
    }

    public static AgentResult corrected(String text, long txId, String previousCategory, boolean learned) {
        return new AgentResult(text, null, SOURCE_LOCAL, GatewayContract.ERR_OK, null, txId, previousCategory, learned);
    }

    public String getText() { return text; }
    public ChartSpec getChart() { return chart; }
    public String getSource() { return source; }
    public String getErrorCode() { return errorCode; }
    public AgentState.PendingTx getPendingTx() { return pendingTx; }
    public long getCorrectedTxId() { return correctedTxId; }
    public String getPreviousCategory() { return previousCategory; }
    public boolean isLearned() { return learned; }
    public boolean isGateway() { return SOURCE_GATEWAY.equals(source); }
}
