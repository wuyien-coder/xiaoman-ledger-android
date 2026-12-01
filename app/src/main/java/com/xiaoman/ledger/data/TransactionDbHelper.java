package com.xiaoman.ledger.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.xiaoman.ledger.collect.BillParser;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TransactionDbHelper extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "xiaoman_ledger.db";
    private static final int DATABASE_VERSION = 2;
    private static TransactionDbHelper instance;

    private static final String CREATE_CATEGORY_RULES =
            "CREATE TABLE category_rules (" +
                    "merchant TEXT NOT NULL PRIMARY KEY," +
                    "category TEXT NOT NULL," +
                    "updated_at INTEGER NOT NULL)";

    private TransactionDbHelper(Context context) {
        super(context.getApplicationContext(), DATABASE_NAME, null, DATABASE_VERSION);
    }

    public static synchronized TransactionDbHelper getInstance(Context context) {
        if (instance == null) instance = new TransactionDbHelper(context);
        return instance;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE transactions (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "amount REAL NOT NULL," +
                "type TEXT NOT NULL," +
                "merchant TEXT NOT NULL," +
                "category TEXT NOT NULL," +
                "timestamp INTEGER NOT NULL," +
                "source TEXT NOT NULL," +
                "source_key TEXT NOT NULL UNIQUE," +
                "account TEXT," +
                "note TEXT)");
        db.execSQL("CREATE INDEX idx_transactions_timestamp ON transactions(timestamp DESC)");
        db.execSQL("CREATE INDEX idx_transactions_amount_time ON transactions(amount, timestamp)");
        db.execSQL(CREATE_CATEGORY_RULES);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Idempotent: safe when the index already exists in a v1 database.
        if (oldVersion < 2) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_amount_time ON transactions(amount, timestamp)");
        }
        if (newVersion >= 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS category_rules (" +
                    "merchant TEXT NOT NULL PRIMARY KEY," +
                    "category TEXT NOT NULL," +
                    "updated_at INTEGER NOT NULL)");
        }
    }

    public synchronized boolean insert(Transaction transaction) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor existing = db.rawQuery("SELECT 1 FROM transactions WHERE source_key = ? LIMIT 1",
                new String[]{transaction.getSourceKey()});
        boolean hasExisting = existing.moveToFirst();
        existing.close();
        if (hasExisting) return false;

        if (!Transaction.SOURCE_MANUAL.equals(transaction.getSource())) {
            Cursor duplicate = db.rawQuery("SELECT 1 FROM transactions " +
                            "WHERE type = ? AND ABS(amount - ?) < 0.01 AND merchant = ? " +
                            "AND ((source = ? AND timestamp BETWEEN ? AND ?) " +
                            "OR (source <> ? AND timestamp BETWEEN ? AND ?)) LIMIT 1",
                    new String[]{
                            transaction.getType(),
                            String.valueOf(transaction.getAmount()),
                            transaction.getMerchant(),
                            transaction.getSource(),
                            String.valueOf(transaction.getTimestamp() - 120_000L),
                            String.valueOf(transaction.getTimestamp() + 120_000L),
                            transaction.getSource(),
                            String.valueOf(transaction.getTimestamp() - 300_000L),
                            String.valueOf(transaction.getTimestamp() + 300_000L)
                    });
            boolean hasDuplicate = duplicate.moveToFirst();
            duplicate.close();
            if (hasDuplicate) return false;
        }

        ContentValues values = new ContentValues();
        values.put("amount", transaction.getAmount());
        values.put("type", transaction.getType());
        values.put("merchant", transaction.getMerchant());
        values.put("category", transaction.getCategory());
        values.put("timestamp", transaction.getTimestamp());
        values.put("source", transaction.getSource());
        values.put("source_key", transaction.getSourceKey());
        values.put("account", transaction.getAccount());
        values.put("note", transaction.getNote());
        return db.insert("transactions", null, values) != -1;
    }

    public List<Transaction> getRecent(int limit) {
        return query(null, new String[]{}, "timestamp DESC", String.valueOf(limit));
    }

    public List<Transaction> query(String type, String search) {
        List<String> selection = new ArrayList<>();
        List<String> args = new ArrayList<>();
        if (!"all".equals(type)) {
            selection.add("type = ?");
            args.add(type);
        }
        if (search != null && !search.trim().isEmpty()) {
            selection.add("(merchant LIKE ? OR category LIKE ? OR note LIKE ?)");
            String like = "%" + search.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        return query(selection.isEmpty() ? null : join(selection), args.toArray(new String[0]),
                "timestamp DESC", null);
    }

    public List<Transaction> getMonth(int year, int month) {
        Calendar start = Calendar.getInstance();
        start.clear();
        start.set(year, month, 1, 0, 0, 0);
        Calendar end = Calendar.getInstance();
        end.clear();
        end.set(year, month + 1, 1, 0, 0, 0);
        return query("timestamp >= ? AND timestamp < ?",
                new String[]{String.valueOf(start.getTimeInMillis()), String.valueOf(end.getTimeInMillis())},
                "timestamp DESC", null);
    }

    public double getMonthTotal(int year, int month, String type) {
        Calendar start = Calendar.getInstance();
        start.clear();
        start.set(year, month, 1, 0, 0, 0);
        Calendar end = Calendar.getInstance();
        end.clear();
        end.set(year, month + 1, 1, 0, 0, 0);
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT COALESCE(SUM(amount), 0) FROM transactions " +
                        "WHERE type = ? AND timestamp >= ? AND timestamp < ?",
                new String[]{type, String.valueOf(start.getTimeInMillis()), String.valueOf(end.getTimeInMillis())});
        double total = cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        cursor.close();
        return total;
    }

    public int count() {
        Cursor cursor = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transactions", null);
        int count = cursor.moveToFirst() ? cursor.getInt(0) : 0;
        cursor.close();
        return count;
    }

    public void clear() {
        getWritableDatabase().delete("transactions", null, null);
    }

    public void delete(long id) {
        getWritableDatabase().delete("transactions", "_id = ?", new String[]{String.valueOf(id)});
    }

    /** Aggregations below are read-only and never mutate transaction rows. */
    public Map<String, Double> categoryTotals(String type, long fromInclusive, long toExclusive) {
        return aggregate("category", type, fromInclusive, toExclusive);
    }

    public Map<String, Double> dailyTotals(String type, long fromInclusive, long toExclusive) {
        return aggregate("date", type, fromInclusive, toExclusive);
    }

    public Map<String, Double> monthlyTotals(String type, long fromInclusive, long toExclusive) {
        return aggregate("month", type, fromInclusive, toExclusive);
    }

    private Map<String, Double> aggregate(String dimension, String type, long fromInclusive, long toExclusive) {
        String expression;
        if ("category".equals(dimension)) {
            expression = "category";
        } else if ("month".equals(dimension)) {
            expression = "strftime('%Y-%m', timestamp / 1000, 'unixepoch', 'localtime')";
        } else {
            expression = "strftime('%Y-%m-%d', timestamp / 1000, 'unixepoch', 'localtime')";
        }
        List<String> where = new ArrayList<>();
        List<String> args = new ArrayList<>();
        if (type != null && !"all".equals(type)) {
            where.add("type = ?");
            args.add(type);
        }
        where.add("timestamp >= ?");
        where.add("timestamp < ?");
        args.add(String.valueOf(fromInclusive));
        args.add(String.valueOf(toExclusive));
        String sql = "SELECT " + expression + " AS bucket, SUM(amount) FROM transactions WHERE "
                + join(where) + " GROUP BY bucket ORDER BY bucket ASC";
        Map<String, Double> result = new LinkedHashMap<>();
        Cursor cursor = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]));
        while (cursor.moveToNext()) {
            String key = cursor.getString(0);
            result.put(key == null ? "其他" : key, cursor.getDouble(1));
        }
        cursor.close();
        return result;
    }

    public synchronized boolean updateCategory(long id, String category) {
        if (category == null || category.trim().isEmpty()) return false;
        if (!BillParser.EXPENSE_CATEGORIES.contains(category)
                && !BillParser.INCOME_CATEGORIES.contains(category)) return false;
        ContentValues values = new ContentValues();
        values.put("category", category);
        return getWritableDatabase().update("transactions", values, "_id = ?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public List<Transaction> findByMerchant(String merchant) {
        if (merchant == null || merchant.trim().isEmpty()) return new ArrayList<>();
        String like = "%" + merchant.trim() + "%";
        return query("merchant LIKE ?", new String[]{like}, "timestamp DESC", "20");
    }

    public List<String[]> listCategoryRules() {
        List<String[]> result = new ArrayList<>();
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT merchant, category, updated_at FROM category_rules ORDER BY LENGTH(merchant) DESC", null);
        while (cursor.moveToNext()) {
            result.add(new String[]{
                    cursor.getString(0), cursor.getString(1), String.valueOf(cursor.getLong(2))});
        }
        cursor.close();
        return result;
    }

    public synchronized void upsertCategoryRule(String merchant, String category) {
        if (merchant == null || merchant.trim().isEmpty() || category == null || category.trim().isEmpty()) return;
        ContentValues values = new ContentValues();
        values.put("merchant", merchant.trim());
        values.put("category", category.trim());
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("category_rules", null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized boolean deleteCategoryRule(String merchant) {
        if (merchant == null || merchant.trim().isEmpty()) return false;
        return getWritableDatabase().delete("category_rules", "merchant = ?",
                new String[]{merchant.trim()}) > 0;
    }

    private List<Transaction> query(String selection, String[] args, String order, String limit) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor cursor = db.query("transactions", null, selection, args, null, null, order, limit);
        List<Transaction> result = new ArrayList<>();
        while (cursor.moveToNext()) {
            result.add(fromCursor(cursor));
        }
        cursor.close();
        return result;
    }

    private Transaction fromCursor(Cursor cursor) {
        return new Transaction(
                cursor.getLong(cursor.getColumnIndexOrThrow("_id")),
                cursor.getDouble(cursor.getColumnIndexOrThrow("amount")),
                cursor.getString(cursor.getColumnIndexOrThrow("type")),
                cursor.getString(cursor.getColumnIndexOrThrow("merchant")),
                cursor.getString(cursor.getColumnIndexOrThrow("category")),
                cursor.getLong(cursor.getColumnIndexOrThrow("timestamp")),
                cursor.getString(cursor.getColumnIndexOrThrow("source")),
                cursor.getString(cursor.getColumnIndexOrThrow("source_key")),
                cursor.getString(cursor.getColumnIndexOrThrow("account")),
                cursor.getString(cursor.getColumnIndexOrThrow("note"))
        );
    }

    private String join(List<String> values) {
        return android.text.TextUtils.join(" AND ", values);
    }
}
