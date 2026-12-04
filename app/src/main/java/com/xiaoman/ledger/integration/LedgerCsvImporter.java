package com.xiaoman.ledger.integration;

import com.xiaoman.ledger.data.Transaction;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Parses the ledger CSV format shared by the Android app and its web prototype. */
public final class LedgerCsvImporter {
    private static final int MAX_ROWS = 10_000;

    private LedgerCsvImporter() {}

    public static List<Transaction> parse(InputStream input) throws IOException {
        List<List<String>> rows = readRows(input);
        if (rows.isEmpty()) throw new IOException("CSV 文件为空");
        List<String> header = rows.get(0);
        int amountCol = find(header, "金额", "amount");
        int typeCol = find(header, "收支类型", "type", "收支");
        int merchantCol = find(header, "商户", "merchant", "商家");
        int categoryCol = find(header, "分类", "category", "类别");
        int timeCol = find(header, "时间", "timestamp", "date");
        int sourceCol = find(header, "来源", "source");
        int noteCol = find(header, "备注", "note", "memo");
        if (amountCol < 0 || typeCol < 0 || merchantCol < 0 || categoryCol < 0 || timeCol < 0) {
            throw new IOException("无法识别账单表头，需要金额、收支类型、商户、分类和时间列");
        }
        List<Transaction> transactions = new ArrayList<>();
        for (int rowIndex = 1; rowIndex < rows.size(); rowIndex++) {
            List<String> row = rows.get(rowIndex);
            if (row.size() == 1 && row.get(0).trim().isEmpty()) continue;
            if (rowIndex > MAX_ROWS) throw new IOException("单次最多导入 " + MAX_ROWS + " 条账单");
            try {
                double amount = Double.parseDouble(value(row, amountCol).trim().replace("'", ""));
                if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0 || amount > 100_000_000) {
                    throw new IllegalArgumentException("金额超出范围");
                }
                String typeValue = value(row, typeCol).trim().toLowerCase(Locale.ROOT);
                String type;
                if ("expense".equals(typeValue) || "支出".equals(typeValue)) type = Transaction.TYPE_EXPENSE;
                else if ("income".equals(typeValue) || "收入".equals(typeValue)) type = Transaction.TYPE_INCOME;
                else throw new IllegalArgumentException("收支类型无效");
                String merchant = value(row, merchantCol).trim();
                String category = value(row, categoryCol).trim();
                if (merchant.isEmpty() || category.isEmpty()) throw new IllegalArgumentException("商户或分类为空");
                String dateText = value(row, timeCol).trim();
                long timestamp = parseDate(dateText);
                String source = sourceCol < 0 ? Transaction.SOURCE_MANUAL : value(row, sourceCol).trim();
                if (source.isEmpty()) source = Transaction.SOURCE_MANUAL;
                String note = noteCol < 0 ? "" : value(row, noteCol);
                String sourceKey = "csv:" + sha256(type + "\n" + amount + "\n" + merchant + "\n"
                        + category + "\n" + timestamp + "\n" + source + "\n" + note);
                transactions.add(new Transaction(amount, type, merchant, category, timestamp,
                        source, sourceKey, "", note));
            } catch (RuntimeException e) {
                throw new IOException("第 " + (rowIndex + 1) + " 行格式有误：" + e.getMessage(), e);
            }
        }
        return transactions;
    }

    private static int find(List<String> header, String... names) {
        for (int i = 0; i < header.size(); i++) {
            String normalized = header.get(i).replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT);
            for (String name : names) if (normalized.equals(name.toLowerCase(Locale.ROOT))) return i;
        }
        return -1;
    }

    private static String value(List<String> row, int index) {
        return index < 0 || index >= row.size() ? "" : row.get(index);
    }

    private static long parseDate(String value) {
        for (String pattern : Arrays.asList("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd")) {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
            format.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date parsed = format.parse(value, position);
            if (parsed != null && position.getIndex() == value.length()) return parsed.getTime();
        }
        throw new IllegalArgumentException("时间格式无效");
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : digest) result.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("无法生成账单标识", e);
        }
    }

    private static List<List<String>> readRows(InputStream input) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        int ch;
        while ((ch = reader.read()) != -1) {
            char c = (char) ch;
            if (quoted) {
                if (c == '"') {
                    reader.mark(1);
                    int next = reader.read();
                    if (next == '"') cell.append('"');
                    else {
                        quoted = false;
                        if (next != -1) reader.reset();
                    }
                } else cell.append(c);
            } else if (c == '"' && cell.length() == 0) quoted = true;
            else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r') {
                    reader.mark(1);
                    if (reader.read() != '\n') reader.reset();
                }
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                if (rows.size() > MAX_ROWS + 1) throw new IOException("单次最多导入 " + MAX_ROWS + " 条账单");
            } else cell.append(c);
        }
        if (quoted) throw new IOException("CSV 引号未闭合");
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }
}
