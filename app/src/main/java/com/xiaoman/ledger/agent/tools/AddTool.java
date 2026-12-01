package com.xiaoman.ledger.agent.tools;

import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.CategoryRules;
import com.xiaoman.ledger.agent.Nlu;
import com.xiaoman.ledger.agent.SlotKeys;
import com.xiaoman.ledger.agent.Tool;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Two-step write: NLU creates a preview, and only an explicit confirmation
 * writes to SQLite. The bill carries source=manual_nl and a unique key.
 */
public final class AddTool implements Tool {
    @Override
    public String name() { return "add"; }

    @Override
    public AgentResult run(AgentState state, AgentContext context) {
        if (state.getPhase() == AgentState.Phase.AWAITING_CONFIRM && state.getPendingTx() != null) {
            return AgentResult.pending("上一笔还在等待确认，请确认或取消后再记新的。", state.getPendingTx(), false);
        }
        Double amount = state.getLocalAmount();
        if (amount == null || amount <= 0 || amount > 100_000_000) {
            state.setPhase(AgentState.Phase.ERROR);
            state.setLastError("invalid amount");
            return AgentResult.local("没有识别到有效金额，请再说一次，例如：午餐花了 35 元。",
                    com.xiaoman.ledger.agent.GatewayContract.ERR_INVALID_REQUEST);
        }

        String type = state.slot(SlotKeys.TYPE, Transaction.TYPE_EXPENSE);
        String merchant = state.getMerchantHint();
        if (merchant.isEmpty()) {
            merchant = state.slot(SlotKeys.CATEGORY, Nlu.ALL);
            if (Nlu.ALL.equals(merchant)) merchant = "手动记录";
        }
        String slotCategory = state.slot(SlotKeys.CATEGORY, Nlu.ALL);
        String defaultCategory = Nlu.ALL.equals(slotCategory)
                ? (Transaction.TYPE_INCOME.equals(type) ? "其他收入" : "其他") : slotCategory;
        CategoryRules rules = context.getRules();
        String category = rules.apply(type, merchant, defaultCategory);
        boolean learned = !category.equals(defaultCategory);

        AgentState.PendingTx pending = new AgentState.PendingTx();
        pending.setAmount(amount);
        pending.setType(type);
        pending.setMerchant(merchant);
        pending.setCategory(category);
        pending.setOriginalCategory(defaultCategory);
        pending.setTimestamp(state.getNowMs());
        pending.setSource(Transaction.SOURCE_MANUAL_NL);
        pending.setSourceKey(Transaction.SOURCE_MANUAL_NL + ":" + UUID.randomUUID());
        state.setPendingTx(pending);
        state.setPhase(AgentState.Phase.AWAITING_CONFIRM);

        String text = String.format(Locale.CHINA,
                "待确认：%s ¥%,.2f，分类「%s」。确认后才写入本机。",
                merchant, amount, category);
        if (learned) text += " " + CategoryRules.ANNOTATION;
        return AgentResult.pending(text, pending, learned);
    }

    /** Commits the reviewed preview. Edited amount/category take precedence. */
    public AgentResult confirm(AgentState state, AgentContext context,
                               Double editedAmount, String editedCategory) {
        AgentState.PendingTx pending = state.getPendingTx();
        if (pending == null || state.getPhase() != AgentState.Phase.AWAITING_CONFIRM) {
            return AgentResult.local("没有待确认的账单。",
                    com.xiaoman.ledger.agent.GatewayContract.ERR_INVALID_REQUEST);
        }
        double amount = editedAmount == null ? pending.getAmount() : editedAmount;
        if (amount <= 0 || amount > 100_000_000) {
            return AgentResult.local("金额需大于 0 且不超过 1 亿元。",
                    com.xiaoman.ledger.agent.GatewayContract.ERR_INVALID_REQUEST);
        }
        String category = editedCategory == null || editedCategory.trim().isEmpty()
                ? pending.getCategory() : editedCategory.trim();
        List<String> allowed = BillParser.categoriesFor(pending.getType());
        if (!allowed.contains(category)) {
            return AgentResult.local("请选择有效的分类。",
                    com.xiaoman.ledger.agent.GatewayContract.ERR_INVALID_REQUEST);
        }

        Transaction transaction = new Transaction(amount, pending.getType(), pending.getMerchant(),
                category, pending.getTimestamp(), Transaction.SOURCE_MANUAL_NL,
                pending.getSourceKey(), BillParser.sourceAccount(Transaction.SOURCE_MANUAL), "已确认");
        boolean inserted = context.getStore().insert(transaction);
        if (!inserted) {
            state.setPhase(AgentState.Phase.ERROR);
            state.setLastError("insert failed");
            return AgentResult.local("保存失败，请重试。",
                    com.xiaoman.ledger.agent.GatewayContract.ERR_LLM_ERROR);
        }
        boolean learned = !category.equals(pending.getOriginalCategory())
                && context.getRules().learn(pending.getMerchant(), category);
        state.setPhase(AgentState.Phase.DONE);
        state.setPendingTx(null);
        String text = String.format(Locale.CHINA, "已记入本机：%s ¥%,.2f，分类「%s」。",
                pending.getMerchant(), amount, category);
        if (learned) text += " " + CategoryRules.ANNOTATION;
        return AgentResult.local(text);
    }
}
