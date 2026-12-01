package com.xiaoman.ledger.agent.chart;

import com.xiaoman.ledger.agent.SlotKeys;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure chart protocol: no amount, total, value or any other numeric
 * measurement may ever be part of the specification.
 */
public final class ChartSpec {
    public static final Set<String> ALLOWED_KEYS = java.util.Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("type", "dimension", "aggregation",
                    "metric", "period", "title_key", "limit")));

    private String type = "line";
    private String dimension = "month";
    private String aggregation = "sum";
    private String metric = "expense";
    private String period = "THIS_MONTH";
    private String titleKey = "trend_this_month";
    private int limit = 6;

    public ChartSpec() { }

    public static ChartSpec fromSlots(Map<String, String> slots) {
        ChartSpec spec = new ChartSpec();
        if (slots == null) return spec;
        String chartType = slots.get(SlotKeys.CHART_TYPE);
        if (chartType != null && (chartType.equals("pie") || chartType.equals("bar") || chartType.equals("line"))) {
            spec.type = chartType;
        }
        String dimension = slots.get(SlotKeys.DIMENSION);
        if (dimension != null && !dimension.isEmpty()) spec.dimension = dimension;
        String aggregation = slots.get(SlotKeys.AGGREGATION);
        if (aggregation != null && !aggregation.isEmpty()) spec.aggregation = aggregation;
        String period = slots.get(SlotKeys.PERIOD);
        if (period != null && !period.isEmpty()) spec.period = period;
        String type = slots.get(SlotKeys.TYPE);
        if (type != null && (type.equals("expense") || type.equals("income"))) spec.metric = type;
        spec.titleKey = ("pie".equals(spec.type) ? "share_" : "trend_") + spec.period.toLowerCase(Locale.US);
        return spec;
    }

    /** Returns null when the remote chart config contains any illegal field. */
    public static ChartSpec fromStrictMap(Map<?, ?> raw) {
        if (raw == null) return null;
        for (Object key : raw.keySet()) {
            if (!(key instanceof String) || !ALLOWED_KEYS.contains(key)) return null;
        }
        ChartSpec spec = new ChartSpec();
        Object type = raw.get("type");
        Object dimension = raw.get("dimension");
        Object aggregation = raw.get("aggregation");
        Object metric = raw.get("metric");
        Object period = raw.get("period");
        Object titleKey = raw.get("title_key");
        Object limit = raw.get("limit");
        if (type != null) {
            if (!(type instanceof String)) return null;
            spec.type = (String) type;
        }
        if (dimension != null) {
            if (!(dimension instanceof String)) return null;
            spec.dimension = (String) dimension;
        }
        if (aggregation != null) {
            if (!(aggregation instanceof String)) return null;
            spec.aggregation = (String) aggregation;
        }
        if (metric != null) {
            if (!(metric instanceof String)) return null;
            spec.metric = (String) metric;
        }
        if (period != null) {
            if (!(period instanceof String)) return null;
            spec.period = (String) period;
        }
        if (titleKey != null) {
            if (!(titleKey instanceof String)) return null;
            spec.titleKey = (String) titleKey;
        }
        if (limit != null) {
            if (!(limit instanceof Number)) return null;
            spec.limit = ((Number) limit).intValue();
        }
        if (spec.limit <= 0 || spec.limit > 31) return null;
        return spec;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("dimension", dimension);
        result.put("aggregation", aggregation);
        result.put("metric", metric);
        result.put("period", period);
        result.put("title_key", titleKey);
        result.put("limit", limit);
        return result;
    }

    public String getType() { return type; }
    public String getDimension() { return dimension; }
    public String getAggregation() { return aggregation; }
    public String getMetric() { return metric; }
    public String getPeriod() { return period; }
    public String getTitleKey() { return titleKey; }
    public int getLimit() { return limit; }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof ChartSpec)) return false;
        ChartSpec spec = (ChartSpec) other;
        return limit == spec.limit && type.equals(spec.type) && dimension.equals(spec.dimension)
                && aggregation.equals(spec.aggregation) && metric.equals(spec.metric)
                && period.equals(spec.period) && titleKey.equals(spec.titleKey);
    }

    @Override
    public int hashCode() {
        int result = type.hashCode();
        result = 31 * result + dimension.hashCode();
        result = 31 * result + aggregation.hashCode();
        result = 31 * result + metric.hashCode();
        result = 31 * result + period.hashCode();
        result = 31 * result + titleKey.hashCode();
        result = 31 * result + limit;
        return result;
    }
}
