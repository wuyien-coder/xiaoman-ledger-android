package com.xiaoman.ledger.agent.tools;

import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.CategoryRules;
import com.xiaoman.ledger.agent.GatewayContract;
import com.xiaoman.ledger.agent.Nlu;
import com.xiaoman.ledger.agent.SlotKeys;
import com.xiaoman.ledger.agent.Tool;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;

import java.util.List;

/** Silent category learning with a one-tap revert. */
public final class CorrectCategoryTool implements Tool {
    @Override
    public String name() { return "correct_category"; }

    @Override
    public AgentResult run(AgentState state, AgentContext context) {
        Transaction target = pickTarget(state, context);
        if (target == null) {
            return AgentResult.local("还没有可修改分类的账单。", GatewayContract.ERR_INVALID_REQUEST);
        }
        String category = state.slot(SlotKeys.CATEGORY, Nlu.ALL);
        if (Nlu.ALL.equals(category)) category = categoryFromText(state.getLocalRawText());
        if (Nlu.ALL.equals(category)) {
            return AgentResult.local("请说明要改成哪个分类，例如：把星巴克改成餐饮。",
                    GatewayContract.ERR_INVALID_REQUEST);
        }
        List<String> allowed = BillParser.categoriesFor(target.getType());
        if (!allowed.contains(category)) {
            return AgentResult.local("分类无效，请选择「" + String.join("、", allowed) + "」。",
                    GatewayContract.ERR_INVALID_REQUEST);
        }
        String previous = target.getCategory();
        if (!context.getStore().updateCategory(target.getId(), category)) {
            return AgentResult.local("修改失败，请重试。", GatewayContract.ERR_LLM_ERROR);
        }
        boolean learned = context.getRules().learn(target.getMerchant(), category);
        state.setPhase(AgentState.Phase.DONE);
        String text = "已把「" + target.getMerchant() + "」归到「" + category + "」。";
        if (!previous.equals(category)) text += " 原分类：" + previous + "。";
        if (learned) text += " " + CategoryRules.ANNOTATION;
        return AgentResult.corrected(text, target.getId(), previous, learned);
    }

    /** Restores the previous category and forgets the learned merchant rule. */
    public AgentResult revert(AgentState state, AgentContext context, long transactionId,
                              String previousCategory) {
        Transaction target = null;
        for (Transaction candidate : context.getStore().queryAll()) {
            if (candidate.getId() == transactionId) {
                target = candidate;
                break;
            }
        }
        if (target == null || previousCategory == null || previousCategory.isEmpty()) {
            return AgentResult.local("没有可撤回的分类修改。", GatewayContract.ERR_INVALID_REQUEST);
        }
        boolean updated = context.getStore().updateCategory(transactionId, previousCategory);
        context.getRules().forget(target.getMerchant());
        state.setPhase(AgentState.Phase.DONE);
        if (!updated) return AgentResult.local("撤回失败，请重试。", GatewayContract.ERR_LLM_ERROR);
        return AgentResult.local("已改回原分类「" + previousCategory + "」，并取消该商户的习惯规则。");
    }

    private static Transaction pickTarget(AgentState state, AgentContext context) {
        String merchant = state.getMerchantHint();
        List<Transaction> byMerchant = context.getStore().findByMerchant(merchant);
        if (!byMerchant.isEmpty()) return byMerchant.get(0);
        List<Transaction> all = context.getStore().queryAll();
        return all.isEmpty() ? null : all.get(0);
    }

    private static String categoryFromText(String text) {
        if (text == null) return Nlu.ALL;
        String best = Nlu.ALL;
        for (String category : BillParser.EXPENSE_CATEGORIES) {
            if (text.contains(category) && category.length() > best.length()) best = category;
        }
        for (String category : BillParser.INCOME_CATEGORIES) {
            if (text.contains(category) && category.length() > best.length()) best = category;
        }
        return best;
    }
}
