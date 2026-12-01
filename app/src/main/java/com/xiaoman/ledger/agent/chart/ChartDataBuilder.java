package com.xiaoman.ledger.agent.chart;

import com.xiaoman.ledger.agent.LocalMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Converts a protocol-only {@link ChartSpec} plus local metrics into chart
 * entries. No remote value ever reaches this class.
 */
public final class ChartDataBuilder {
    /** One local data point: label plus a locally computed value. */
    public static final class Point {
        private final String label;
        private final float value;

        public Point(String label, float value) {
            this.label = label == null ? "" : label;
            this.value = value;
        }

        public String getLabel() { return label; }
        public float getValue() { return value; }
    }

    private ChartDataBuilder() { }

    public static List<Point> buildPoints(ChartSpec spec, LocalMetrics metrics) {
        ChartSpec safeSpec = spec == null ? new ChartSpec() : spec;
        LocalMetrics safeMetrics = metrics == null ? new LocalMetrics(null, 0) : metrics;
        Map<String, Double> source;
        if ("category".equals(safeSpec.getDimension())) {
            source = safeMetrics.categoryTotals();
        } else if ("day".equals(safeSpec.getDimension())) {
            source = safeMetrics.dailyTotals();
        } else {
            source = safeMetrics.monthlyTotals();
        }
        List<Point> points = new ArrayList<>();
        List<Map.Entry<String, Double>> entries = new ArrayList<>(source.entrySet());
        int limit = safeSpec.getLimit() > 0 ? safeSpec.getLimit() : 6;
        if ("pie".equals(safeSpec.getType())) {
            entries.sort((left, right) -> Double.compare(right.getValue(), left.getValue()));
        } else {
            entries.sort((left, right) -> left.getKey().compareTo(right.getKey()));
            if (entries.size() > limit) entries = entries.subList(entries.size() - limit, entries.size());
        }
        for (Map.Entry<String, Double> entry : entries) {
            points.add(new Point(entry.getKey(), entry.getValue().floatValue()));
        }
        return points;
    }

    public static List<com.github.mikephil.charting.data.Entry> buildLineEntries(
            ChartSpec spec, LocalMetrics metrics) {
        List<com.github.mikephil.charting.data.Entry> result = new ArrayList<>();
        List<Point> points = buildPoints(spec, metrics);
        for (int i = 0; i < points.size(); i++) {
            result.add(new com.github.mikephil.charting.data.Entry(i, points.get(i).getValue()));
        }
        return result;
    }

    public static List<com.github.mikephil.charting.data.PieEntry> buildPieEntries(
            ChartSpec spec, LocalMetrics metrics) {
        List<com.github.mikephil.charting.data.PieEntry> result = new ArrayList<>();
        for (Point point : buildPoints(spec, metrics)) {
            result.add(new com.github.mikephil.charting.data.PieEntry(point.getValue(), point.getLabel()));
        }
        return result;
    }

    /** Converts a chart point back to a BillsFragment filter. */
    public static String filterForPoint(ChartSpec spec, Point point) {
        if (spec == null || point == null) return "";
        return "category".equals(spec.getDimension()) ? point.getLabel() : point.getLabel();
    }
}
