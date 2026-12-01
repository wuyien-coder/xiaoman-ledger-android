package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.agent.tools.AnalyzeTool;
import com.xiaoman.ledger.agent.tools.AddTool;
import com.xiaoman.ledger.agent.tools.ChartTool;
import com.xiaoman.ledger.agent.tools.CorrectCategoryTool;
import com.xiaoman.ledger.agent.tools.QueryTool;

import java.util.UUID;

/**
 * On-device orchestrator: extract -> choose tool -> produce result. The
 * gateway is an optional tool dependency, never a prerequisite.
 */
public final class LiteAgent {
    private final AgentContext context;
    private final ToolRegistry registry = new ToolRegistry();
    private final AgentState state = new AgentState();
    private final AddTool addTool = new AddTool();
    private final CorrectCategoryTool correctTool = new CorrectCategoryTool();

    public LiteAgent(AgentContext context) {
        this.context = context;
        registry.register(new QueryTool())
                .register(addTool)
                .register(new AnalyzeTool())
                .register(new ChartTool())
                .register(correctTool);
    }

    public AgentResult submit(String text) {
        String utterance = text == null ? "" : text.trim();
        if (state.getPhase() == AgentState.Phase.AWAITING_CONFIRM) {
            if (utterance.equals("确认") || utterance.equals("确定") || utterance.equals("保存")) {
                return confirm(null, null);
            }
            if (utterance.equals("取消") || utterance.equals("放弃")) {
                return cancelPending();
            }
            state.setPendingTx(null);
            state.setPhase(AgentState.Phase.IDLE);
        }
        state.setTurnId(UUID.randomUUID().toString());
        state.setLastError("");
        state.setPhase(AgentState.Phase.IDLE);
        Nlu.Result nlu = Nlu.parse(utterance);
        state.setIntent(nlu.getIntent());
        state.replaceSlots(nlu.getSlots());
        state.setMerchantHint(nlu.getMerchantHint());
        state.setLocalAmount(nlu.getAmount());
        state.setLocalRawText(nlu.getRawText());
        if (nlu.getIntent() == AgentIntent.UNKNOWN) {
            state.setPhase(AgentState.Phase.ERROR);
            return AgentResult.local("没太理解这句话。可以试试「本月花了多少」或「画个近半年趋势图」。",
                    GatewayContract.ERR_INVALID_REQUEST);
        }
        Tool tool = registry.forIntent(nlu.getIntent());
        if (tool == null) {
            state.setPhase(AgentState.Phase.DONE);
            return AgentResult.local("我可以帮你查账、记一笔、改分类、解读或画图。");
        }
        try {
            return tool.run(state, context);
        } catch (RuntimeException exception) {
            state.setPhase(AgentState.Phase.ERROR);
            state.setLastError(exception.getClass().getSimpleName());
            return AgentResult.local("处理时出了点问题，已切换为本地模式，请重试。",
                    GatewayContract.ERR_LLM_ERROR);
        }
    }

    /** Writes the reviewed pending bill; edited amount/category are applied. */
    public AgentResult confirm(Double editedAmount, String editedCategory) {
        return addTool.confirm(state, context, editedAmount, editedCategory);
    }

    public AgentResult cancelPending() {
        state.setPendingTx(null);
        state.setPhase(AgentState.Phase.IDLE);
        state.setLastError("");
        return AgentResult.local("已取消，这笔账没有写入。");
    }

    /** Cancels any in-flight network request without changing preferences. */
    public void cancel() {
        if (context.getGateway() != null) context.getGateway().cancel();
        state.setPendingTx(null);
        state.setPhase(AgentState.Phase.IDLE);
    }

    /** Withdraws consent: cancels network work and resets local agent state.
     * Tokens are only erased by an explicit logout in the account screen. */
    public void withdraw() {
        cancel();
        state.clear();
    }

    public AgentResult revertCategory(long transactionId, String previousCategory) {
        return correctTool.revert(state, context, transactionId, previousCategory);
    }

    public AgentState getState() { return state; }
}
