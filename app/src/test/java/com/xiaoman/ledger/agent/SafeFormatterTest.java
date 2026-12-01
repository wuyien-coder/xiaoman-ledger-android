package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

public class SafeFormatterTest {
    @Test
    public void injectsLocalValuesIntoPlaceholders() {
        String template = "近半年支出{{trend_direction}}，最大类别为{{top_category}}，占比{{top_category_pct}}。";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", "上升");
        values.put("top_category", "餐饮");
        values.put("top_category_pct", "42.3%");
        SafeFormatter.Result result = SafeFormatter.inject(template, values);
        assertTrue(result.isOk());
        assertEquals("近半年支出上升，最大类别为餐饮，占比42.3%。", result.getText());
    }

    @Test
    public void rejectsDigitsThatWereNotInjected() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", "上升");
        SafeFormatter.Result result = SafeFormatter.inject("支出上升了 12% ，{{trend_direction}}", values);
        assertFalse(result.isOk());
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION, result.getErrorCode());
    }

    @Test
    public void rejectsMissingPlaceholderValues() {
        SafeFormatter.Result result = SafeFormatter.inject("最大类别{{top_category}}", new LinkedHashMap<>());
        assertFalse(result.isOk());
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION, result.getErrorCode());
    }

    @Test
    public void acceptsNumericFreeTemplate() {
        SafeFormatter.Result result = SafeFormatter.inject("支出趋势平稳，建议保持。", new LinkedHashMap<>());
        assertTrue(result.isOk());
        assertEquals("支出趋势平稳，建议保持。", result.getText());
    }

    @Test
    public void injectsTokenWithSurroundingWhitespace() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", "上升");
        SafeFormatter.Result result = SafeFormatter.inject("支出{{ trend_direction }}。", values);
        assertTrue(result.isOk());
        assertEquals("支出上升。", result.getText());
    }

    @Test
    public void rejectsEmptyPlaceholder() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", "上升");
        SafeFormatter.Result result = SafeFormatter.inject("支出{{}}。", values);
        assertFalse(result.isOk());
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION, result.getErrorCode());
    }

    @Test
    public void rejectsIllegalPlaceholder() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("trend_direction", "上升");
        SafeFormatter.Result result = SafeFormatter.inject("支出{{bad-token}}。", values);
        assertFalse(result.isOk());
        assertEquals(GatewayContract.ERR_WHITELIST_VIOLATION, result.getErrorCode());
    }
}
