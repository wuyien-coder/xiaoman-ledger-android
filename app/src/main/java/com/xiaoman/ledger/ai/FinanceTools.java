package com.xiaoman.ledger.ai;

import android.content.Context;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Allow-listed local finance and explicit-memory tools exposed to the model. */
public final class FinanceTools {
    private final TransactionDbHelper db;
    private final AgentMemoryStore memories;

    public FinanceTools(Context context) {
        db = TransactionDbHelper.getInstance(context);
        memories = new AgentMemoryStore(context);
    }

    public JSONArray definitions() throws Exception {
        JSONArray tools = new JSONArray();
        tools.put(tool("get_month_summary", "读取指定月份的收入、支出、结余和账单数量。月份格式 YYYY-MM；不传则为本月。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM")), new JSONArray())));
        tools.put(tool("get_category_breakdown", "按分类汇总指定月份的收入或支出。type 可为 expense、income 或 all。",
                schema(new JSONObject().put("month", stringProperty("月份 YYYY-MM"))
                        .put("type", new JSONObject().put("type", "string").put("enum", new JSONArray().put("expense").put("income").put("all"))), new JSONArray())));
        tools.put(tool("get_recent_transactions", "读取最近账单的有限字段用于用户主动要求的账单查询；最多 20 条，不返回 source_key。",
                schema(new JSONObject().put("limit", new JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 20)), new JSONArray())));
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
        if ("list_memories".equals(name)) {
            return new JSONObject().put("memories", memories.list()).toString();
        }
        if ("forget_memory".equals(name)) {
            return new JSONObject().put("deleted", memories.forget(args.optString("id", ""))).toString();
        }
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

    private JSONObject recentTransactions(int limit) throws Exception {
        int safeLimit = Math.max(1, Math.min(20, limit));
        List<Transaction> rows = db.getRecent(safeLimit);
        JSONArray items = new JSONArray();
        for (Transaction row : rows) {
            items.put(new JSONObject().put("amount", row.getAmount()).put("type", row.getType())
                    .put("merchant", row.getMerchant()).put("category", row.getCategory())
                    .put("timestamp", row.getTimestamp()).put("source", row.getSource()));
        }
        return new JSONObject().put("count", items.length()).put("transactions", items);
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
        if (!("all".equals(type) || "expense".equals(type) || "income".equals(type))) {
            throw new IllegalArgumentException("type 只能是 expense、income 或 all");
        }
        Map<String, Double> totals = new HashMap<>();
        for (Transaction row : rows) {
            if (!"all".equals(type) && !type.equals(row.getType())) continue;
            String category = row.getCategory() == null || row.getCategory().trim().isEmpty()
                    ? "未分类" : row.getCategory();
            Double old = totals.get(category);
            totals.put(category, (old == null ? 0 : old) + row.getAmount());
        }
        JSONArray items = new JSONArray();
        for (Map.Entry<String, Double> entry : totals.entrySet()) {
            items.put(new JSONObject().put("category", entry.getKey()).put("amount", entry.getValue()));
        }
        return new JSONObject().put("month", monthLabel(month)).put("type", type).put("categories", items);
    }

    private JSONObject schema(JSONObject properties, JSONArray required) throws Exception {
        return new JSONObject().put("type", "object").put("properties", properties).put("required", required)
                .put("additionalProperties", false);
    }

    private JSONObject stringProperty(String description) throws Exception {
        return new JSONObject().put("type", "string").put("description", description);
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

    private String monthLabel(Calendar month) {
        return new SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(month.getTime());
    }

    private String money(double value) { return String.format(Locale.CHINA, "%.2f", value); }
}