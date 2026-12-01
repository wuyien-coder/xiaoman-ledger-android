package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;

import org.junit.Test;

import java.util.Map;

public class NluTest {
    @Test
    public void extractsAddSlotsFromChineseUtterance() {
        Nlu.Result result = Nlu.parse("记一笔在星巴克喝咖啡花了35.5元");
        assertEquals(AgentIntent.ADD, result.getIntent());
        assertEquals(35.5, result.getAmount(), 0.001);
        assertEquals(Transaction.TYPE_EXPENSE, result.getSlots().get(SlotKeys.TYPE));
        assertEquals("餐饮", result.getSlots().get(SlotKeys.CATEGORY));
        assertFalse(result.getMerchantHint().isEmpty());
    }

    @Test
    public void extractsHalfYearTrendWithoutLeakingAmount() {
        Nlu.Result result = Nlu.parse("近半年支出趋势怎么样？");
        assertEquals(AgentIntent.ANALYSIS, result.getIntent());
        assertEquals(Nlu.PERIOD_LAST_6M, result.getSlots().get(SlotKeys.PERIOD));
        assertEquals(Nlu.METRIC_TREND, result.getSlots().get(SlotKeys.METRIC));
        assertNull(result.getAmount());
        for (String key : result.getSlots().keySet()) assertTrue(SlotKeys.isAllowed(key));
    }

    @Test
    public void treatsVerificationCodeAsUnknown() {
        Nlu.Result result = Nlu.parse("验证码 123456，金额 88 元");
        assertEquals(AgentIntent.UNKNOWN, result.getIntent());
        assertNull(result.getAmount());
    }

    @Test
    public void recognizesIncomeAndChartSlots() {
        Nlu.Result salary = Nlu.parse("收到工资 12000 元");
        assertEquals(AgentIntent.ADD, salary.getIntent());
        assertEquals(Transaction.TYPE_INCOME, salary.getSlots().get(SlotKeys.TYPE));
        assertEquals("工资", salary.getSlots().get(SlotKeys.CATEGORY));

        Nlu.Result chart = Nlu.parse("画个饼图看看本月购物占比");
        assertEquals(AgentIntent.CHART, chart.getIntent());
        assertEquals("pie", chart.getSlots().get(SlotKeys.CHART_TYPE));
        assertEquals("购物", chart.getSlots().get(SlotKeys.CATEGORY));
        assertEquals(Nlu.METRIC_SHARE, chart.getSlots().get(SlotKeys.METRIC));
    }

    @Test
    public void categorySlotIsAlwaysAKnownConstantOrAll() {
        String[] texts = {"午餐花了20元", "买了本书花了60元", "记一笔房租2500元", "随便聊聊"};
        for (String text : texts) {
            Map<String, String> slots = Nlu.parse(text).getSlots();
            String category = slots.get(SlotKeys.CATEGORY);
            assertTrue(BillParser.EXPENSE_CATEGORIES.contains(category)
                    || BillParser.INCOME_CATEGORIES.contains(category)
                    || Nlu.ALL.equals(category));
        }
    }
}
