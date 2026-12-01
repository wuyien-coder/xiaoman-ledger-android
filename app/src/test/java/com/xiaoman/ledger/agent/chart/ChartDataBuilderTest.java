package com.xiaoman.ledger.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xiaoman.ledger.agent.chart.ChartDataBuilder;
import com.xiaoman.ledger.agent.chart.ChartSpec;
import com.xiaoman.ledger.data.Transaction;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ChartDataBuilderTest {
    @Test
    public void protocolHasNoNumericMeasurementFields() {
        assertFalse(ChartSpec.ALLOWED_KEYS.contains("amount"));
        assertFalse(ChartSpec.ALLOWED_KEYS.contains("value"));
        assertFalse(ChartSpec.ALLOWED_KEYS.contains("total"));
        assertTrue(ChartSpec.ALLOWED_KEYS.contains("limit"));
        assertFalse(ChartSpec.fromStrictMap(new java.util.LinkedHashMap<String, Object>() {{
            put("type", "line");
            put("amount", 12);
        }}) != null);
    }

    @Test
    public void monthlyPointsComeOnlyFromLocalRows() {
        long now = 1_700_000_000_000L;
        List<Transaction> rows = new ArrayList<>();
        rows.add(new Transaction(1, 15, Transaction.TYPE_EXPENSE, "a", "餐饮",
                now - 10L * 86_400_000, Transaction.SOURCE_MANUAL, "m1", "", ""));
        rows.add(new Transaction(2, 25, Transaction.TYPE_EXPENSE, "b", "购物",
                now - 40L * 86_400_000, Transaction.SOURCE_MANUAL, "m2", "", ""));
        LocalMetrics metrics = new LocalMetrics(rows, now);

        ChartSpec spec = new ChartSpec();
        List<ChartDataBuilder.Point> points = ChartDataBuilder.buildPoints(spec, metrics);
        assertEquals(2, points.size());
        assertTrue(points.get(0).getLabel().compareTo(points.get(1).getLabel()) < 0);
        assertEquals(25f, points.get(0).getValue(), 0.001f);
        assertEquals(15f, points.get(1).getValue(), 0.001f);
    }

    @Test
    public void categoryPointsAreSortedByLocalValue() {
        long now = 1_700_000_000_000L;
        List<Transaction> rows = Arrays.asList(
                new Transaction(1, 10, Transaction.TYPE_EXPENSE, "a", "餐饮", now, "manual", "m1", "", ""),
                new Transaction(2, 40, Transaction.TYPE_EXPENSE, "b", "购物", now, "manual", "m2", "", ""));
        LocalMetrics metrics = new LocalMetrics(rows, now);
        ChartSpec spec = ChartSpec.fromSlots(new java.util.LinkedHashMap<String, String>() {{
            put("chart_type", "pie");
            put("dimension", "category");
            put("limit", "6");
            put("period", "ALL");
        }});
        List<ChartDataBuilder.Point> points = ChartDataBuilder.buildPoints(spec, metrics);
        assertEquals("购物", points.get(0).getLabel());
        assertEquals(40f, points.get(0).getValue(), 0.001f);
    }
}
