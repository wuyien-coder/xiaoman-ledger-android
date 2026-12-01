package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.data.Transaction;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The single source of truth for every number shown by the agent. All values
 * are derived from local SQLite rows; the gateway never supplies a metric.
 */
public final class LocalMetrics {
    private final List<Transaction> transactions;
    private final long nowMs;

    public LocalMetrics(List<Transaction> transactions, long nowMs) {
        this.transactions = transactions == null ? new ArrayList<>() : new ArrayList<>(transactions);
        this.nowMs = nowMs > 0 ? nowMs : System.currentTimeMillis();
    }

    /** Filters SQLite-backed rows through the whitelisted period/type/category slots. */
    public static LocalMetrics from(List<Transaction> all, AgentState state) {
        String period = state.slot(SlotKeys.PERIOD, Nlu.PERIOD_THIS_MONTH);
        String type = state.slot(SlotKeys.TYPE, Transaction.TYPE_EXPENSE);
        String category = state.slot(SlotKeys.CATEGORY, Nlu.ALL);
        long[] range = periodRange(period, state.getNowMs());
        List<Transaction> filtered = new ArrayList<>();
        if (all == null) return new LocalMetrics(filtered, state.getNowMs());
        for (Transaction transaction : all) {
            if (transaction == null) continue;
            if (transaction.getTimestamp() < range[0] || transaction.getTimestamp() >= range[1]) continue;
            if (!Nlu.ALL.equals(type) && !type.equals(transaction.getType())) continue;
            if (!Nlu.ALL.equals(category) && !category.equals(transaction.getCategory())) continue;
            filtered.add(transaction);
        }
        return new LocalMetrics(filtered, state.getNowMs());
    }

    /** Returns {fromInclusive, toExclusive}. */
    public static long[] periodRange(String period, long nowMs) {
        long now = nowMs > 0 ? nowMs : System.currentTimeMillis();
        Calendar start = Calendar.getInstance();
        start.setTimeInMillis(now);
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        Calendar end = Calendar.getInstance();
        end.setTimeInMillis(now);
        end.set(Calendar.HOUR_OF_DAY, 0);
        end.set(Calendar.MINUTE, 0);
        end.set(Calendar.SECOND, 0);
        end.set(Calendar.MILLISECOND, 0);
        switch (period == null ? Nlu.PERIOD_THIS_MONTH : period) {
            case Nlu.PERIOD_LAST_MONTH:
                start.add(Calendar.MONTH, -1);
                start.set(Calendar.DAY_OF_MONTH, 1);
                end.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case Nlu.PERIOD_LAST_3M:
                start.add(Calendar.MONTH, -2);
                start.set(Calendar.DAY_OF_MONTH, 1);
                end.add(Calendar.MONTH, 1);
                end.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case Nlu.PERIOD_LAST_6M:
                start.add(Calendar.MONTH, -5);
                start.set(Calendar.DAY_OF_MONTH, 1);
                end.add(Calendar.MONTH, 1);
                end.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case Nlu.PERIOD_THIS_YEAR:
                start.set(Calendar.MONTH, Calendar.JANUARY);
                start.set(Calendar.DAY_OF_MONTH, 1);
                end.add(Calendar.YEAR, 1);
                end.set(Calendar.MONTH, Calendar.JANUARY);
                end.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case Nlu.PERIOD_ALL:
                return new long[]{0L, Long.MAX_VALUE};
            case Nlu.PERIOD_THIS_MONTH:
            default:
                start.set(Calendar.DAY_OF_MONTH, 1);
                end.add(Calendar.MONTH, 1);
                end.set(Calendar.DAY_OF_MONTH, 1);
                break;
        }
        return new long[]{start.getTimeInMillis(), end.getTimeInMillis()};
    }

    public List<Transaction> getTransactions() { return new ArrayList<>(transactions); }

    public int count() { return transactions.size(); }

    public double total() {
        double sum = 0;
        for (Transaction transaction : transactions) sum += transaction.getAmount();
        return sum;
    }

    public double average() { return count() == 0 ? 0 : total() / count(); }

    public Map<String, Double> categoryTotals() {
        Map<String, Double> totals = new LinkedHashMap<>();
        for (Transaction transaction : transactions) {
            String key = transaction.getCategory() == null ? "其他" : transaction.getCategory();
            totals.put(key, (totals.get(key) == null ? 0d : totals.get(key)) + transaction.getAmount());
        }
        return sortByValueDesc(totals);
    }

    public Map<String, Double> monthlyTotals() {
        Map<String, Double> totals = new LinkedHashMap<>();
        for (Transaction transaction : transactions) {
            String key = monthKey(transaction.getTimestamp());
            totals.put(key, (totals.get(key) == null ? 0d : totals.get(key)) + transaction.getAmount());
        }
        return sortByKeyAsc(totals);
    }

    public Map<String, Double> dailyTotals() {
        Map<String, Double> totals = new LinkedHashMap<>();
        for (Transaction transaction : transactions) {
            String key = dayKey(transaction.getTimestamp());
            totals.put(key, (totals.get(key) == null ? 0d : totals.get(key)) + transaction.getAmount());
        }
        return sortByKeyAsc(totals);
    }

    public Map<String, Double> monthlyCounts() {
        Map<String, Double> counts = new LinkedHashMap<>();
        for (Transaction transaction : transactions) {
            String key = monthKey(transaction.getTimestamp());
            counts.put(key, (counts.get(key) == null ? 0d : counts.get(key)) + 1d);
        }
        return sortByKeyAsc(counts);
    }

    public String topCategory() {
        Map<String, Double> totals = categoryTotals();
        return totals.isEmpty() ? "" : totals.keySet().iterator().next();
    }

    /** Digits are allowed here only because this value is injected locally. */
    public String topCategoryPct() {
        Map<String, Double> totals = categoryTotals();
        if (totals.isEmpty()) return "0%";
        double top = totals.values().iterator().next();
        return String.format(Locale.CHINA, "%.1f%%", total() <= 0 ? 0 : top / total() * 100);
    }

    /** Returns a digit-free trend word so the LLM output stays numeric-free. */
    public String trendDirection() {
        Map<String, Double> months = monthlyTotals();
        if (months.size() < 2) return "样本不足";
        List<Double> values = new ArrayList<>(months.values());
        double previous = values.get(values.size() - 2);
        double latest = values.get(values.size() - 1);
        double tolerance = Math.max(1d, previous * 0.05);
        if (latest > previous + tolerance) return "上升";
        if (latest < previous - tolerance) return "下降";
        return "持平";
    }

    /** Digit-free month label used as a placeholder value. */
    public String peakMonth() {
        Map<String, Double> months = monthlyTotals();
        if (months.isEmpty()) return "无";
        Map.Entry<String, Double> best = null;
        for (Map.Entry<String, Double> entry : months.entrySet()) {
            if (best == null || entry.getValue() > best.getValue()) best = entry;
        }
        return best.getKey();
    }

    public boolean hasEnoughForNarrative() { return count() >= 5; }

    public boolean hasEnoughForTrend() {
        Map<String, Double> counts = monthlyCounts();
        if (counts.size() < 2) return false;
        for (double value : counts.values()) {
            if (value < 3) return false;
        }
        return true;
    }

    public boolean hasEnoughForPie() { return count() >= 3 && categoryTotals().size() >= 2; }

    /** Local-only fallback text; never sent to the gateway. */
    public static String localTemplate(AgentIntent intent, LocalMetrics metrics) {
        if (metrics.count() == 0) return "所选范围内还没有确认的账单，先记一笔再来看看吧。";
        String money = String.format(Locale.CHINA, "¥%,.2f", metrics.total());
        String average = String.format(Locale.CHINA, "¥%,.2f", metrics.average());
        StringBuilder text = new StringBuilder();
        text.append("本地统计：共 ").append(metrics.count()).append(" 笔，合计 ").append(money)
                .append("，平均每笔 ").append(average).append("。");
        if (intent == AgentIntent.CHART || intent == AgentIntent.ANALYSIS) {
            text.append("最大类别为 ").append(metrics.topCategory())
                    .append("，占比 ").append(metrics.topCategoryPct())
                    .append("，趋势").append(metrics.trendDirection()).append("。");
        }
        if (!metrics.hasEnoughForNarrative() || !metrics.hasEnoughForTrend()) {
            text.append("样本不足，以上为本地统计，仅供参考。");
        }
        return text.toString();
    }

    private static Map<String, Double> sortByValueDesc(Map<String, Double> input) {
        List<Map.Entry<String, Double>> entries = new ArrayList<>(input.entrySet());
        entries.sort(Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        Map<String, Double> result = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : entries) result.put(entry.getKey(), entry.getValue());
        return result;
    }

    private static Map<String, Double> sortByKeyAsc(Map<String, Double> input) {
        List<Map.Entry<String, Double>> entries = new ArrayList<>(input.entrySet());
        entries.sort(Comparator.comparing(Map.Entry::getKey));
        Map<String, Double> result = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : entries) result.put(entry.getKey(), entry.getValue());
        return result;
    }

    private static String monthKey(long timestamp) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timestamp);
        return String.format(Locale.US, "%04d-%02d",
                calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1);
    }

    private static String dayKey(long timestamp) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timestamp);
        return String.format(Locale.US, "%04d-%02d-%02d",
                calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH));
    }
}
