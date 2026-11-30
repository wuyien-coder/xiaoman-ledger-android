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

/** Local, read-only tools exposed to the assistant. No transaction data is uploaded automatically. */
public final class FinanceTools {
    private final TransactionDbHelper db;

    public FinanceTools(Context context) {
        db = TransactionDbHelper.getInstance(context);
    }

    public JSONArray definitions() throws Exception {
        JSONArray tools = new JSONArray();
        tools.put(tool("get_month_summary", "读取指定月份的收入、支出、结余和账单数量。月份格式 YYYY-MM；不传则为本月。",
                new JSONObject().put("type", "object").put("properties",
                        new JSONObject().put("month", new JSONObject().put("type", "string").put("description", "月份 YYYY-MM")))
                        .put("required", new JSONArray())));
        tools.put(tool("get_category_breakdown", "按分类汇总指定月份的收入或支出。type 可为 expense、income 或 all。",
                new JSONObject().put("type", "object").put("properties",
                        new JSONObject().put("month", new JSONObject().put("type", "string"))
                                .put("type", new JSONObject().put("type", "string").put("enum", new JSONArray().put("expense").put("income").put("all"))))
                        .put("required", new JSONArray())));
        return tools;
    }

    public String call(String name, String arguments) throws Exception {
        JSONObject args = new JSONObject(arguments == null || arguments.isEmpty() ? "{}" : arguments);
        Calendar month = parseMonth(args.optString("month", ""));
        List<Transaction> rows = db.getMonth(month.get(Calendar.YEAR), month.get(Calendar.MONTH));
        if ("get_month_summary".equals(name)) return monthSummary(rows, month).toString();
        if ("get_category_breakdown".equals(name)) return categoryBreakdown(rows, args.optString("type", "expense"), month).toString();
        return new JSONObject().put("error", "Unsupported tool").toString();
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
                + " 元；账单 " + rows.size() + " 笔。需要更细数据时可调用本地只读统计工具。";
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

    private JSONObject tool(String name, String description, JSONObject parameters) throws Exception {
        return new JSONObject().put("type", "function").put("function",
                new JSONObject().put("name", name).put("description", description).put("parameters", parameters));
    }

    private Calendar parseMonth(String value) {
        Calendar result = Calendar.getInstance();
        if (value == null || value.trim().isEmpty()) return result;
        if (!value.matches("\\d{4}-\\d{2}")) {
            throw new IllegalArgumentException("月份格式应为 YYYY-MM，例如 2026-11");
        }
        String[] parts = value.split("-");
        int year = Integer.parseInt(parts[0]);
        int month = Integer.parseInt(parts[1]);
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("月份必须在 01 到 12 之间");
        }
        result.set(year, month - 1, 1, 0, 0, 0);
        result.set(Calendar.MILLISECOND, 0);
        return result;
    }

    private String monthLabel(Calendar month) {
        return new SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(month.getTime());
    }

    private String money(double value) {
        return String.format(Locale.CHINA, "%.2f", value);
    }
}
