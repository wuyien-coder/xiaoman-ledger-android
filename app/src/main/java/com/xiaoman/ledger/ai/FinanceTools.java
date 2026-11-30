package com.xiaoman.ledger.ai;

import android.content.Context;
import android.content.SharedPreferences;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Allow-listed local finance tools. All numeric chart values are computed from the local ledger. */
public final class FinanceTools {
    private final TransactionDbHelper db;
    private final AgentMemoryStore memories;
    private final SharedPreferences budgets;

    public FinanceTools(Context context) {
        db = TransactionDbHelper.getInstance(context);
        memories = new AgentMemoryStore(context);
        budgets = context.getApplicationContext().getSharedPreferences("xiaoman_budgets", Context.MODE_PRIVATE);
    }

    public JSONArray definitions() throws Exception {
        JSONArray tools = new JSONArray();
        tools.put(tool("get_month_summary", "读取指定月份的收入、支出、结余和账单数量。月份格式 YYYY-MM；不传则为本月。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM")), new JSONArray())));
        tools.put(tool("get_category_breakdown", "按分类汇总指定月份的收入或支出。type 可为 expense、income 或 all。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM"))
                        .put("type", enumProperty("expense", "income", "all")), new JSONArray())));
        tools.put(tool("get_recent_transactions", "读取最近账单的有限字段，最多 20 条，不返回 source_key。",
                schema(new JSONObject().put("limit", intProperty(1, 20)), new JSONArray())));
        tools.put(tool("search_transactions", "按商户、分类或备注关键词搜索本地账单。最多返回 30 条。",
                schema(new JSONObject().put("keyword", stringProperty("搜索关键词"))
                        .put("type", enumProperty("expense", "income", "all"))
                        .put("limit", intProperty(1, 30)), new JSONArray().put("keyword"))));
        tools.put(tool("compare_months", "比较两个自然月的收入、支出和结余，计算环比变化。",
                schema(new JSONObject().put("month_a", stringProperty("第一个月份 YYYY-MM"))
                        .put("month_b", stringProperty("第二个月份 YYYY-MM")),
                        new JSONArray().put("month_a").put("month_b"))));
        tools.put(tool("get_spending_trend", "生成最近 3 至 12 个月的月支出趋势图数据，适合折线图。",
                schema(new JSONObject().put("months", intProperty(3, 12)), new JSONArray())));
        tools.put(tool("get_daily_spending", "生成指定月份每日支出趋势图数据，适合折线图。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM")), new JSONArray())));
        tools.put(tool("get_top_categories", "生成指定月份支出分类排行和饼图数据，最多 8 类，其余合并为其他。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM"))
                        .put("limit", intProperty(3, 8)), new JSONArray())));
        tools.put(tool("get_top_merchants", "统计指定月份支出最多的商户，最多 10 个。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM"))
                        .put("limit", intProperty(3, 10)), new JSONArray())));
        tools.put(tool("get_budget_status", "读取本机设置的月度总预算并计算本月执行情况；若未设置会明确返回未设置。",
                schema(new JSONObject(), new JSONArray())));
        tools.put(tool("remember_preference", "仅当用户明确说‘记住/以后按此/我通常’等希望长期记住的偏好时保存；不要保存密码、密钥、账号或敏感信息。",
                schema(new JSONObject().put("text", new JSONObject().put("type", "string").put("minLength", 2).put("maxLength", 240)), new JSONArray().put("text"))));
        tools.put(tool("list_memories", "列出用户在本机明确保存的长期偏好。", schema(new JSONObject(), new JSONArray())));
        tools.put(tool("forget_memory", "仅当用户明确要求忘记某条记忆时删除，参数为 list_memories 返回的 id。",
                schema(new JSONObject().put("id", stringProperty("记忆 id")), new JSONArray().put("id"))));
        return tools;
    }

    public String call(String name, String arguments) throws Exception {
        JSONObject args = new JSONObject(arguments == null || arguments.isEmpty() ? "{}" : arguments);
        if ("remember_preference".equals(name)) {
            String id = memories.remember(args.optString("text", ""));
            return new JSONObject().put("saved", true).put("id", id).put("storage", "local_device").toString();
        }
        if ("list_memories".equals(name)) return new JSONObject().put("memories", memories.list()).toString();
        if ("forget_memory".equals(name)) return new JSONObject().put("deleted", memories.forget(args.optString("id", ""))).toString();
        if ("search_transactions".equals(name)) return searchTransactions(args).toString();
        if ("compare_months".equals(name)) return compareMonths(args).toString();
        if ("get_spending_trend".equals(name)) return spendingTrend(args.optInt("months", 6)).toString();
        if ("get_daily_spending".equals(name)) return dailySpending(parseMonth(args.optString("month", ""))).toString();
        if ("get_top_categories".equals(name)) return topCategories(args).toString();
        if ("get_top_merchants".equals(name)) return topMerchants(args).toString();
        if ("get_budget_status".equals(name)) return budgetStatus().toString();

        Calendar month = parseMonth(args.optString("month", ""));
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        if ("get_month_summary".equals(name)) return monthSummary(rows, month).toString();
        if ("get_category_breakdown".equals(name)) return categoryBreakdown(rows, args.optString("type", "expense"), month).toString();
        if ("get_recent_transactions".equals(name)) return recentTransactions(args.optInt("limit", 10)).toString();
        throw new IllegalArgumentException("不支持的本地工具：" + name);
    }

    public String localSnapshot() throws Exception {
        Calendar month = Calendar.getInstance();
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        double income = 0, expense = 0;
        for (Transaction row : rows) {
            if (Transaction.TYPE_INCOME.equals(row.getType())) income += row.getAmount();
            else expense += row.getAmount();
        }
        return "本月本地账本概况：" + monthLabel(month) + "；收入 " + money(income)
                + " 元；支出 " + money(expense) + " 元；结余 " + money(income - expense)
                + " 元；账单 " + rows.size() + " 笔。需要更细数据时可调用本地工具。";
    }

    public String memoryContext() throws Exception { return memories.promptContext(); }

    private JSONObject searchTransactions(JSONObject args) throws Exception {
        String keyword = args.optString("keyword", "").trim();
        if (keyword.length() < 1 || keyword.length() > 60) throw new IllegalArgumentException("关键词长度应为 1 至 60 个字符");
        String type = args.optString("type", "all");
        if (!isValidType(type)) throw new IllegalArgumentException("type 只能是 expense、income 或 all");
        int limit = Math.max(1, Math.min(30, args.optInt("limit", 20)));
        List<Transaction> rows = db.query(type, keyword);
        JSONArray items = new JSONArray();
        for (int i = 0; i < rows.size() && i < limit; i++) items.put(transactionJson(rows.get(i)));
        return new JSONObject().put("keyword", keyword).put("count", items.length()).put("transactions", items);
    }

    private JSONObject recentTransactions(int limit) throws Exception {
        int safeLimit = Math.max(1, Math.min(20, limit));
        List<Transaction> rows = db.getRecent(safeLimit);
        JSONArray items = new JSONArray();
        for (Transaction row : rows) items.put(transactionJson(row));
        return new JSONObject().put("count", items.length()).put("transactions", items);
    }

    private JSONObject transactionJson(Transaction row) throws Exception {
        return new JSONObject().put("amount", row.getAmount()).put("type", row.getType())
                .put("merchant", row.getMerchant()).put("category", row.getCategory())
                .put("timestamp", row.getTimestamp()).put("source", row.getSource());
    }

    private JSONObject monthSummary(List<Transaction> rows, Calendar month) throws Exception {
        double income = 0, expense = 0;
        for (Transaction row : rows) {
            if (Transaction.TYPE_INCOME.equals(row.getType())) income += row.getAmount();
            else expense += row.getAmount();
        }
        return new JSONObject().put("month", monthLabel(month)).put("income", income)
                .put("expense", expense).put("net", income - expense).put("transaction_count", rows.size());
    }

    private JSONObject categoryBreakdown(List<Transaction> rows, String type, Calendar month) throws Exception {
        if (!isValidType(type)) throw new IllegalArgumentException("type 只能是 expense、income 或 all");
        Map<String, Double> totals = categoryTotals(rows, type);
        JSONArray items = new JSONArray();
        for (Map.Entry<String, Double> entry : sortedEntries(totals)) {
            items.put(new JSONObject().put("category", entry.getKey()).put("amount", entry.getValue()));
        }
        return new JSONObject().put("month", monthLabel(month)).put("type", type).put("categories", items);
    }

    private JSONObject compareMonths(JSONObject args) throws Exception {
        Calendar a = parseMonth(args.getString("month_a"));
        Calendar b = parseMonth(args.getString("month_b"));
        JSONObject one = monthSummary(db.getMonth(a.get(Calendar.YEAR), a.get(Calendar.MONTH)), a);
        JSONObject two = monthSummary(db.getMonth(b.get(Calendar.YEAR), b.get(Calendar.MONTH)), b);
        return new JSONObject().put("month_a", one).put("month_b", two)
                .put("expense_change", percentChange(one.optDouble("expense"), two.optDouble("expense")))
                .put("income_change", percentChange(one.optDouble("income"), two.optDouble("income")));
    }

    private JSONObject spendingTrend(int months) throws Exception {
        int count = Math.max(3, Math.min(12, months));
        Calendar cursor = Calendar.getInstance();
        cursor.set(Calendar.DAY_OF_MONTH, 1);
        cursor.set(Calendar.HOUR_OF_DAY, 0);
        cursor.set(Calendar.MINUTE, 0);
        cursor.set(Calendar.SECOND, 0);
        cursor.set(Calendar.MILLISECOND, 0);
        cursor.add(Calendar.MONTH, -(count - 1));
        JSONArray labels = new JSONArray(), values = new JSONArray();
        for (int i = 0; i < count; i++) {
            List<Transaction> rows = db.getMonth(cursor.get(Calendar.YEAR), cursor.get(Calendar.MONTH));
            double expense = 0;
            for (Transaction row : rows) if (Transaction.TYPE_EXPENSE.equals(row.getType())) expense += row.getAmount();
            labels.put(monthLabel(cursor));
            values.put(round(expense));
            cursor.add(Calendar.MONTH, 1);
        }
        return new JSONObject().put("chart_type", "line").put("title", "近" + count + "个月支出趋势")
                .put("unit", "元").put("labels", labels).put("values", values);
    }

    private JSONObject dailySpending(Calendar month) throws Exception {
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        int days = month.getActualMaximum(Calendar.DAY_OF_MONTH);
        double[] totals = new double[days];
        for (Transaction row : rows) {
            if (Transaction.TYPE_EXPENSE.equals(row.getType())) {
                Calendar day = Calendar.getInstance();
                day.setTimeInMillis(row.getTimestamp());
                int index = day.get(Calendar.DAY_OF_MONTH) - 1;
                if (index >= 0 && index < days) totals[index] += row.getAmount();
            }
        }
        JSONArray labels = new JSONArray(), values = new JSONArray();
        for (int i = 0; i < days; i++) {
            labels.put(String.valueOf(i + 1));
            values.put(round(totals[i]));
        }
        return new JSONObject().put("chart_type", "line").put("title", monthLabel(month) + "每日支出")
                .put("unit", "元").put("labels", labels).put("values", values);
    }

    private JSONObject topCategories(JSONObject args) throws Exception {
        Calendar month = parseMonth(args.optString("month", ""));
        int limit = Math.max(3, Math.min(8, args.optInt("limit", 6)));
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        List<Map.Entry<String, Double>> sorted = sortedEntries(categoryTotals(rows, "expense"));
        JSONArray labels = new JSONArray(), values = new JSONArray();
        double other = 0;
        for (int i = 0; i < sorted.size(); i++) {
            if (i < limit - 1) {
                labels.put(sorted.get(i).getKey());
                values.put(round(sorted.get(i).getValue()));
            } else other += sorted.get(i).getValue();
        }
        if (other > 0) { labels.put("其他"); values.put(round(other)); }
        return new JSONObject().put("chart_type", "pie").put("title", monthLabel(month) + "支出分类占比")
                .put("unit", "元").put("labels", labels).put("values", values);
    }

    private JSONObject topMerchants(JSONObject args) throws Exception {
        Calendar month = parseMonth(args.optString("month", ""));
        int limit = Math.max(3, Math.min(10, args.optInt("limit", 5)));
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        Map<String, Double> totals = new HashMap<>();
        for (Transaction row : rows) if (Transaction.TYPE_EXPENSE.equals(row.getType())) {
            String merchant = row.getMerchant() == null || row.getMerchant().trim().isEmpty() ? "未填写商户" : row.getMerchant();
            Double old = totals.get(merchant);
            totals.put(merchant, (old == null ? 0 : old) + row.getAmount());
        }
        JSONArray labels = new JSONArray(), values = new JSONArray();
        List<Map.Entry<String, Double>> sorted = sortedEntries(totals);
        for (int i = 0; i < sorted.size() && i < limit; i++) {
            labels.put(sorted.get(i).getKey());
            values.put(round(sorted.get(i).getValue()));
        }
        return new JSONObject().put("chart_type", "bar").put("title", monthLabel(month) + "高支出商户")
                .put("unit", "元").put("labels", labels).put("values", values);
    }

    private JSONObject budgetStatus() throws Exception {
        double budget = Double.longBitsToDouble(budgets.getLong("monthly_total", Double.doubleToRawLongBits(0)));
        Calendar month = Calendar.getInstance();
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        double expense = 0;
        for (Transaction row : rows) if (Transaction.TYPE_EXPENSE.equals(row.getType())) expense += row.getAmount();
        if (budget <= 0) return new JSONObject().put("configured", false).put("message", "尚未设置月度总预算，请先在预算设置中配置。");
        return new JSONObject().put("configured", true).put("month", monthLabel(month))
                .put("budget", budget).put("spent", round(expense)).put("remaining", round(budget - expense))
                .put("usage_percent", round(expense * 100 / budget));
    }

    public static void saveMonthlyBudget(Context context, double amount) {
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0 || amount > 100000000) {
            throw new IllegalArgumentException("预算金额无效");
        }
        context.getApplicationContext().getSharedPreferences("xiaoman_budgets", Context.MODE_PRIVATE)
                .edit().putLong("monthly_total", Double.doubleToRawLongBits(amount)).apply();
    }

    private Map<String, Double> categoryTotals(List<Transaction> rows, String type) {
        Map<String, Double> totals = new HashMap<>();
        for (Transaction row : rows) {
            if (!"all".equals(type) && !type.equals(row.getType())) continue;
            String category = row.getCategory() == null || row.getCategory().trim().isEmpty() ? "未分类" : row.getCategory();
            Double old = totals.get(category);
            totals.put(category, (old == null ? 0 : old) + row.getAmount());
        }
        return totals;
    }

    private List<Map.Entry<String, Double>> sortedEntries(Map<String, Double> values) {
        List<Map.Entry<String, Double>> result = new ArrayList<>(values.entrySet());
        Collections.sort(result, (a, b) -> Double.compare(b.getValue(), a.getValue()));
        return result;
    }

    private JSONObject schema(JSONObject properties, JSONArray required) throws Exception {
        return new JSONObject().put("type", "object").put("properties", properties)
                .put("required", required).put("additionalProperties", false);
    }

    private JSONObject stringProperty(String description) throws Exception {
        return new JSONObject().put("type", "string").put("description", description);
    }

    private JSONObject intProperty(int min, int max) throws Exception {
        return new JSONObject().put("type", "integer").put("minimum", min).put("maximum", max);
    }

    private JSONObject enumProperty(String... values) throws Exception {
        JSONArray choices = new JSONArray();
        for (String value : values) choices.put(value);
        return new JSONObject().put("type", "string").put("enum", choices);
    }

    private JSONObject tool(String name, String description, JSONObject parameters) throws Exception {
        return new JSONObject().put("type", "function").put("function",
                new JSONObject().put("name", name).put("description", description).put("parameters", parameters));
    }

    private Calendar parseMonth(String value) {
        Calendar result = Calendar.getInstance();
        if (value == null || value.trim().isEmpty()) return result;
        if (!value.matches("\\d{4}-\\d{2}")) throw new IllegalArgumentException("月份格式应为 YYYY-MM，例如 2026-11");
        String[] parts = value.split("-");
        int year = Integer.parseInt(parts[0]);
        int month = Integer.parseInt(parts[1]);
        if (month < 1 || month > 12) throw new IllegalArgumentException("月份必须在 01 到 12 之间");
        result.set(year, month - 1, 1, 0, 0, 0);
        result.set(Calendar.MILLISECOND, 0);
        return result;
    }

    private boolean isValidType(String type) {
        return "all".equals(type) || Transaction.TYPE_EXPENSE.equals(type) || Transaction.TYPE_INCOME.equals(type);
    }

    private double percentChange(double oldValue, double newValue) {
        if (oldValue == 0) return newValue == 0 ? 0 : 100;
        return round((newValue - oldValue) * 100 / Math.abs(oldValue));
    }

    private double round(double value) { return Math.round(value * 100.0) / 100.0; }
    private String monthLabel(Calendar month) { return new SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(month.getTime()); }
    private String money(double value) { return String.format(Locale.CHINA, "%.2f", value); }
}
