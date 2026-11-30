package com.xiaoman.ledger.collect;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.util.ArrayList;
import java.util.List;

/** Separate review queue database. Pending candidates never enter the ledger until user confirmation. */
public final class PendingBillStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "xiaoman_pending_bills.db";
    private static final int DB_VERSION = 1;
    private static PendingBillStore instance;

    public static final class Candidate {
        public final long id, timestamp;
        public final double amount;
        public final String type, merchant, category, source, sourceKey, account;

        Candidate(long id, double amount, String type, String merchant, String category,
                  long timestamp, String source, String sourceKey, String account) {
            this.id=id; this.amount=amount; this.type=type; this.merchant=merchant;
            this.category=category; this.timestamp=timestamp; this.source=source;
            this.sourceKey=sourceKey; this.account=account;
        }

        public Transaction toTransaction() {
            return new Transaction(amount,type,merchant,category,timestamp,source,sourceKey,account,"由消费通知识别，用户已确认");
        }
    }

    private PendingBillStore(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static synchronized PendingBillStore get(Context context) {
        if (instance == null) instance = new PendingBillStore(context);
        return instance;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE pending_bills (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, amount REAL NOT NULL, type TEXT NOT NULL," +
                "merchant TEXT NOT NULL, category TEXT NOT NULL, timestamp INTEGER NOT NULL," +
                "source TEXT NOT NULL, source_key TEXT NOT NULL UNIQUE, account TEXT NOT NULL," +
                "status TEXT NOT NULL DEFAULT 'pending')");
        db.execSQL("CREATE INDEX idx_pending_status_time ON pending_bills(status,timestamp DESC)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    public synchronized boolean stage(Transaction t, String stableKey, String accountLabel) {
        if (t == null || stableKey == null || stableKey.trim().isEmpty()) return false;
        // Cross-source matching is safe only when a real merchant was extracted.
        // Generic fallback labels would otherwise merge two unrelated purchases of the same amount.
        String merchant = t.getMerchant() == null ? "" : t.getMerchant().trim();
        boolean identifiableMerchant = !merchant.isEmpty()
                && !"支付通知".equals(merchant) && !"短信账单".equals(merchant)
                && !"银行短信".equals(merchant);
        if (identifiableMerchant) {
            try (Cursor duplicate = getReadableDatabase().rawQuery(
                    "SELECT 1 FROM pending_bills WHERE status='pending' AND type=? AND ABS(amount-?)<0.01 "
                            + "AND merchant=? AND timestamp BETWEEN ? AND ? LIMIT 1",
                    new String[]{t.getType(), String.valueOf(t.getAmount()), merchant,
                            String.valueOf(t.getTimestamp() - 300000L), String.valueOf(t.getTimestamp() + 300000L)})) {
                if (duplicate.moveToFirst()) return false;
            }
        }
        ContentValues v = new ContentValues();
        v.put("amount", t.getAmount()); v.put("type", t.getType());
        v.put("merchant", t.getMerchant()); v.put("category", t.getCategory());
        v.put("timestamp", t.getTimestamp()); v.put("source", t.getSource());
        v.put("source_key", stableKey); v.put("account", accountLabel == null ? "支付通知" : accountLabel);
        v.put("status", "pending");
        return getWritableDatabase().insertWithOnConflict("pending_bills", null, v,
                SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    public synchronized List<Candidate> getPending() {
        List<Candidate> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("pending_bills", null, "status = ?",
                new String[]{"pending"}, null, null, "timestamp DESC")) {
            while (c.moveToNext()) result.add(from(c));
        }
        return result;
    }

    public synchronized boolean confirm(Context context, long id) {
        SQLiteDatabase db = getWritableDatabase();
        Candidate candidate = find(db, id);
        if (candidate == null) return false;
        TransactionDbHelper ledger = TransactionDbHelper.getInstance(context);
        boolean inserted = ledger.insert(candidate.toTransaction());
        // Recover safely if the app was interrupted after ledger insert but before queue status update.
        if (!inserted && !ledger.containsSourceKey(candidate.sourceKey)) return false;
        ContentValues values = new ContentValues();
        values.put("status", "confirmed");
        return db.update("pending_bills", values, "_id = ? AND status = 'pending'",
                new String[]{String.valueOf(id)}) == 1;
    }

    public synchronized boolean updateCandidate(long id, double amount, String type,
                                                String merchant, String category) {
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0 || amount > 100_000_000 || merchant == null || merchant.trim().isEmpty()
                || category == null || category.trim().isEmpty()
                || !(Transaction.TYPE_EXPENSE.equals(type) || Transaction.TYPE_INCOME.equals(type))) return false;
        ContentValues values = new ContentValues();
        values.put("amount", amount);
        values.put("type", type);
        values.put("merchant", merchant.trim());
        values.put("category", category.trim());
        return getWritableDatabase().update("pending_bills", values,
                "_id = ? AND status = 'pending'", new String[]{String.valueOf(id)}) == 1;
    }

    public synchronized boolean reject(long id) {
        ContentValues values = new ContentValues();
        values.put("status", "ignored");
        return getWritableDatabase().update("pending_bills", values, "_id = ? AND status = 'pending'",
                new String[]{String.valueOf(id)}) == 1;
    }

    public synchronized int countPending() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM pending_bills WHERE status='pending'", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public synchronized void clearAll() {
        getWritableDatabase().delete("pending_bills", null, null);
    }

    private Candidate find(SQLiteDatabase db, long id) {
        try (Cursor c = db.query("pending_bills", null, "_id=? AND status='pending'",
                new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? from(c) : null;
        }
    }

    private Candidate from(Cursor c) {
        return new Candidate(c.getLong(c.getColumnIndexOrThrow("_id")),
                c.getDouble(c.getColumnIndexOrThrow("amount")),
                c.getString(c.getColumnIndexOrThrow("type")),
                c.getString(c.getColumnIndexOrThrow("merchant")),
                c.getString(c.getColumnIndexOrThrow("category")),
                c.getLong(c.getColumnIndexOrThrow("timestamp")),
                c.getString(c.getColumnIndexOrThrow("source")),
                c.getString(c.getColumnIndexOrThrow("source_key")),
                c.getString(c.getColumnIndexOrThrow("account")));
    }
}
