package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.xiaoman.ledger.agent.chart.ChartSpec;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.secret.SecretStore;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class LiteAgentTest {
    /** In-memory store used to keep the agent tests on the JVM. */
    private static final class FakeStore implements LedgerStore {
        private final List<Transaction> rows = new ArrayList<>();
        private final List<String[]> rules = new ArrayList<>();

        @Override public List<Transaction> queryAll() { return new ArrayList<>(rows); }
        @Override public boolean insert(Transaction transaction) { rows.add(0, transaction); return true; }
        @Override public boolean updateCategory(long id, String category) {
            for (Transaction row : rows) {
                if (row.getId() == id) {
                    rows.set(rows.indexOf(row), new Transaction(row.getId(), row.getAmount(), row.getType(),
                            row.getMerchant(), category, row.getTimestamp(), row.getSource(),
                            row.getSourceKey(), row.getAccount(), row.getNote()));
                    return true;
                }
            }
            return false;
        }
        @Override public List<Transaction> findByMerchant(String merchant) {
            List<Transaction> result = new ArrayList<>();
            for (Transaction row : rows) {
                if (merchant != null && row.getMerchant().contains(merchant)) result.add(row);
            }
            return result;
        }
        @Override public List<String[]> listRules() { return new ArrayList<>(rules); }
        @Override public void upsertRule(String merchant, String category) {
            deleteRule(merchant);
            rules.add(new String[]{merchant, category, "1"});
        }
        @Override public boolean deleteRule(String merchant) {
            rules.removeIf(rule -> rule[0].equals(merchant));
            return true;
        }
    }

    private static final class FakeGateway extends GatewayClient {
        private final MemorySecretStore secretStore;
        private int calls = 0;
        private GatewayContract.InferResponse response;

        FakeGateway(GatewayContract.InferResponse response) {
            this(new MemorySecretStore(), response);
        }

        FakeGateway(MemorySecretStore secretStore, GatewayContract.InferResponse response) {
            super(secretStore);
            this.secretStore = secretStore;
            this.response = response;
        }

        @Override
        public GatewayContract.InferResponse infer(GatewayContract.InferRequest request) {
            calls++;
            return response;
        }

        void setKey(String key) { secretStore.saveApiKey(key); }

        boolean hasKey() { return secretStore.hasApiKey(); }
    }

    /** JVM-safe key store: no Android Keystore dependency. */
    private static final class MemorySecretStore implements SecretStore {
        private String key = "";

        @Override public String getApiKey() { return key; }
        @Override public boolean hasApiKey() { return !key.isEmpty(); }
        @Override public void saveApiKey(String apiKey) { key = apiKey == null ? "" : apiKey; }
        @Override public void clearApiKey() { key = ""; }
        @Override public String getLocalMask() { return key.isEmpty() ? "" : "****" + key.substring(key.length() - 4); }
    }

    private static LiteAgent agent(FakeStore store, FakeGateway gateway, boolean enabled) {
        return new LiteAgent(new AgentContext(store, gateway, enabled, "zh-CN",
                GatewayContract.CLIENT_VERSION));
    }

    private static void seed(FakeStore store, long now, int count, String category) {
        for (int i = 0; i < count; i++) {
            store.insert(new Transaction(i + 1, 30 + i, Transaction.TYPE_EXPENSE, "商户" + i,
                    category, now - (i + 1) * 86_400_000L, Transaction.SOURCE_MANUAL,
                    "manual:" + i, "手动记账", ""));
        }
    }

    @Test
    public void addRequiresExplicitConfirmation() {
        FakeStore store = new FakeStore();
        LiteAgent agent = agent(store, new FakeGateway(null), false);
        agent.getState().setNowMs(1_700_000_000_000L);

        AgentResult preview = agent.submit("记一笔星巴克咖啡花了35.5元");
        assertEquals(AgentState.Phase.AWAITING_CONFIRM, agent.getState().getPhase());
        assertNotNull(preview.getPendingTx());
        assertEquals(35.5, preview.getPendingTx().getAmount(), 0.001);
        assertEquals(0, store.queryAll().size());

        AgentResult saved = agent.confirm(null, null);
        assertEquals(1, store.queryAll().size());
        assertEquals(Transaction.SOURCE_MANUAL_NL, store.queryAll().get(0).getSource());
        assertTrue(store.queryAll().get(0).getSourceKey().startsWith("manual_nl:"));
        assertFalse(saved.getText().isEmpty());
    }

    @Test
    public void queryStaysLocalAndNeverCallsGateway() {
        FakeStore store = new FakeStore();
        seed(store, 1_700_000_000_000L, 3, "餐饮");
        FakeGateway gateway = new FakeGateway(null);
        LiteAgent agent = agent(store, gateway, true);
        agent.getState().setNowMs(1_700_000_000_000L);
        AgentResult result = agent.submit("本月花了多少");
        assertEquals(AgentResult.SOURCE_LOCAL, result.getSource());
        assertEquals(0, gateway.calls);
        assertTrue(result.getText().contains("本地统计"));
    }

    @Test
    public void analysisFallsBackWhenGatewayReturnsError() {
        long now = 1_700_000_000_000L;
        FakeStore store = new FakeStore();
        seed(store, now, 6, "餐饮");
        FakeGateway gateway = new FakeGateway(GatewayContract.InferResponse.failure(
                GatewayContract.ERR_LLM_ERROR, "llm down"));
        LiteAgent agent = agent(store, gateway, true);
        agent.getState().setNowMs(now);

        AgentResult result = agent.submit("分析一下本月支出");
        assertEquals(1, gateway.calls);
        assertEquals(AgentResult.SOURCE_LOCAL, result.getSource());
        assertEquals(GatewayContract.ERR_LLM_ERROR, result.getErrorCode());
        assertTrue(result.getText().contains("本地统计"));
    }

    @Test
    public void analysisInjectsLocalValuesIntoGatewayNarrative() {
        long now = 1_700_000_000_000L;
        FakeStore store = new FakeStore();
        seed(store, now, 6, "餐饮");
        String json = "{\"schema_version\":1,\"request_id\":\"r\",\"error_code\":\"0\",\"message\":\"ok\","
                + "\"data\":{\"intent\":\"ANALYSIS\",\"narrative\":\"最大类别为{{top_category}}，占比{{top_category_pct}}。\","
                + "\"metrics\":[\"top_category\",\"top_category_pct\"],\"advice\":[],\"chart_config\":null}}";
        FakeGateway gateway = new FakeGateway(GatewayContract.InferResponse.parse(json));
        LiteAgent agent = agent(store, gateway, true);
        agent.getState().setNowMs(now);

        AgentResult result = agent.submit("分析一下本月支出");
        assertEquals(AgentResult.SOURCE_GATEWAY, result.getSource());
        assertTrue(result.getText().contains("餐饮"));
        assertTrue(result.getText().contains("%"));
    }

    @Test
    public void chartUsesDefaultProtocolAndWithdrawKeepsSession() {
        FakeStore store = new FakeStore();
        FakeGateway gateway = new FakeGateway(null);
        gateway.setKey("memory-only-api-key");
        LiteAgent agent = agent(store, gateway, false);

        AgentResult chart = agent.submit("画个饼图看看本月购物占比");
        assertNotNull(chart.getChart());
        ChartSpec spec = chart.getChart();
        assertEquals("pie", spec.getType());
        assertEquals("month", spec.getDimension());
        assertEquals("sum", spec.getAggregation());

        agent.withdraw();
        assertTrue(gateway.hasKey());  // the key survives withdraw; only explicit deletion clears it
        assertEquals(AgentState.Phase.IDLE, agent.getState().getPhase());
        assertTrue(agent.getState().getSlots().isEmpty());
    }

    @Test
    public void categoryCorrectionIsLearnedAndRevertible() {
        FakeStore store = new FakeStore();
        store.insert(new Transaction(1, 35, Transaction.TYPE_EXPENSE, "星巴克", "其他",
                System.currentTimeMillis(), Transaction.SOURCE_MANUAL, "manual:1", "手动记账", ""));
        LiteAgent agent = agent(store, new FakeGateway(null), false);

        AgentResult corrected = agent.submit("把星巴克改成餐饮");
        assertEquals(1, corrected.getCorrectedTxId());
        assertEquals("餐饮", store.queryAll().get(0).getCategory());
        assertTrue(corrected.isLearned());
        assertTrue(corrected.getText().contains(CategoryRules.ANNOTATION));

        AgentResult reverted = agent.revertCategory(1, corrected.getPreviousCategory());
        assertEquals("其他", store.queryAll().get(0).getCategory());
        assertTrue(reverted.getText().contains("已改回"));
    }
}
