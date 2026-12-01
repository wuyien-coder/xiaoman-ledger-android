package com.xiaoman.ledger.agent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mutable state of a single agent conversation. {@code merchantHint} and
 * {@code pendingTx} are deliberately local-only and are never serialized.
 */
public final class AgentState {
    public enum Phase { IDLE, AWAITING_CONFIRM, DONE, ERROR }

    /** A parsed bill awaiting explicit user confirmation before it is written. */
    public static final class PendingTx {
        private double amount = 0;
        private String type = "expense";
        private String merchant = "";
        private String category = "其他";
        private long timestamp = 0;
        private String source = "manual_nl";
        private String sourceKey = "";
        private String originalCategory = "";

        public double getAmount() { return amount; }
        public void setAmount(double amount) { this.amount = amount; }
        public String getType() { return type; }
        public void setType(String type) { this.type = type == null ? "expense" : type; }
        public String getMerchant() { return merchant; }
        public void setMerchant(String merchant) { this.merchant = merchant == null ? "" : merchant; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category == null ? "其他" : category; }
        public long getTimestamp() { return timestamp; }
        public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source == null ? "manual_nl" : source; }
        public String getSourceKey() { return sourceKey; }
        public void setSourceKey(String sourceKey) { this.sourceKey = sourceKey == null ? "" : sourceKey; }
        public String getOriginalCategory() { return originalCategory; }
        public void setOriginalCategory(String originalCategory) {
            this.originalCategory = originalCategory == null ? "" : originalCategory;
        }
    }

    private AgentIntent intent = AgentIntent.UNKNOWN;
    private final Map<String, String> slots = new LinkedHashMap<>();
    private Phase phase = Phase.IDLE;
    private PendingTx pendingTx;
    private String turnId = "";
    private String lastError = "";
    private String merchantHint = "";
    private String localRawText = "";
    private Double localAmount;
    private long nowMs = System.currentTimeMillis();

    public AgentIntent getIntent() { return intent; }
    public void setIntent(AgentIntent intent) { this.intent = intent == null ? AgentIntent.UNKNOWN : intent; }

    public Map<String, String> getSlots() { return Collections.unmodifiableMap(slots); }

    /** Silently ignores non-whitelisted keys so local-only values cannot leak. */
    public void setSlot(String key, String value) {
        if (!SlotKeys.isAllowed(key) || value == null) return;
        slots.put(key, value);
    }

    public void replaceSlots(Map<String, String> values) {
        slots.clear();
        if (values == null) return;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            setSlot(entry.getKey(), entry.getValue());
        }
    }

    public String slot(String key, String fallback) {
        String value = slots.get(key);
        return value == null || value.isEmpty() ? fallback : value;
    }

    public Phase getPhase() { return phase; }
    public void setPhase(Phase phase) { this.phase = phase == null ? Phase.IDLE : phase; }

    public PendingTx getPendingTx() { return pendingTx; }
    public void setPendingTx(PendingTx pendingTx) { this.pendingTx = pendingTx; }

    public String getTurnId() { return turnId; }
    public void setTurnId(String turnId) { this.turnId = turnId == null ? "" : turnId; }

    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError == null ? "" : lastError; }

    /** Kept in memory only; never placed in slots or a gateway request. */
    public String getMerchantHint() { return merchantHint; }
    public void setMerchantHint(String merchantHint) { this.merchantHint = merchantHint == null ? "" : merchantHint; }

    /** NLU amount and raw text stay on the device; they are never serialized. */
    public Double getLocalAmount() { return localAmount; }
    public void setLocalAmount(Double localAmount) { this.localAmount = localAmount; }

    public String getLocalRawText() { return localRawText; }
    public void setLocalRawText(String localRawText) {
        this.localRawText = localRawText == null ? "" : localRawText;
    }

    /** Injectable clock for deterministic tests. */
    public long getNowMs() { return nowMs; }
    public void setNowMs(long nowMs) { this.nowMs = nowMs; }

    public void clear() {
        intent = AgentIntent.UNKNOWN;
        slots.clear();
        phase = Phase.IDLE;
        pendingTx = null;
        turnId = "";
        lastError = "";
        merchantHint = "";
        localRawText = "";
        localAmount = null;
    }
}
