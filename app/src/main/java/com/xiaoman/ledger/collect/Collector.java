package com.xiaoman.ledger.collect;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.xiaoman.ledger.data.Prefs;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Collector {
    public interface ScanCallback {
        void onResult(int scanned, int inserted, String error);
    }

    private static final long SCAN_WINDOW_MS = 90L * 24 * 60 * 60 * 1000;
    private static Collector instance;

    private final Context context;
    private final Prefs prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Collector(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = new Prefs(context);
    }

    public static synchronized Collector getInstance(Context context) {
        if (instance == null) instance = new Collector(context);
        return instance;
    }

    public boolean hasSmsPermission() {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean hasNotificationAccess() {
        return NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.getPackageName());
    }

    public void handleSms(String smsId, String body, long timestamp) {
        if (!prefs.isConsentAccepted() || !prefs.isSmsEnabled() || !hasSmsPermission()) return;
        Transaction transaction = BillParser.parse(body, Transaction.SOURCE_SMS, timestamp);
        if (transaction == null) return;
        transaction = withSourceKey(transaction, "sms:" + smsId);
        TransactionDbHelper.getInstance(context).insert(transaction);
    }

    public void handleNotification(String packageName, String notificationKey, String text, long timestamp) {
        if (!prefs.isConsentAccepted() || !prefs.isNotificationEnabled() || !isSupportedPackage(packageName)) return;
        Transaction transaction = BillParser.parse(text, Transaction.SOURCE_NOTIFICATION, timestamp);
        if (transaction == null) return;
        String key = notificationKey != null ? notificationKey : hash(text + timestamp);
        transaction = withSourceKey(transaction, "notification:" + packageName + ":" + key);
        TransactionDbHelper.getInstance(context).insert(transaction);
    }

    public void scanSms(ScanCallback callback) {
        if (!prefs.isConsentAccepted()) {
            callback.onResult(0, 0, "请先阅读并同意本机采集说明");
            return;
        }
        if (!hasSmsPermission()) {
            callback.onResult(0, 0, "请先授予短信读取权限");
            return;
        }
        executor.execute(() -> {
            int scanned = 0;
            int inserted = 0;
            String error = null;
            ContentResolver resolver = context.getContentResolver();
            long cutoff = System.currentTimeMillis() - SCAN_WINDOW_MS;
            try (Cursor cursor = resolver.query(
                    Uri.parse("content://sms/inbox"),
                    new String[]{"_id", "body", "date"},
                    "date >= ?",
                    new String[]{String.valueOf(cutoff)},
                    "date DESC")) {
                if (cursor == null) throw new IllegalStateException("无法读取系统短信");
                while (cursor.moveToNext() && scanned < 500) {
                    scanned++;
                    String smsId = cursor.getString(0);
                    String body = cursor.getString(1);
                    long timestamp = cursor.getLong(2);
                    Transaction transaction = BillParser.parse(body, Transaction.SOURCE_SMS, timestamp);
                    if (transaction == null) continue;
                    transaction = withSourceKey(transaction, "sms:" + smsId);
                    if (TransactionDbHelper.getInstance(context).insert(transaction)) inserted++;
                }
                prefs.setLastScanAt(System.currentTimeMillis());
            } catch (Exception exception) {
                error = "扫描失败：" + exception.getMessage();
            }
            int finalScanned = scanned;
            int finalInserted = inserted;
            String finalError = error;
            mainHandler.post(() -> callback.onResult(finalScanned, finalInserted, finalError));
        });
    }

    private Transaction withSourceKey(Transaction transaction, String sourceKey) {
        return new Transaction(transaction.getAmount(), transaction.getType(), transaction.getMerchant(),
                transaction.getCategory(), transaction.getTimestamp(), transaction.getSource(), sourceKey,
                transaction.getAccount(), transaction.getNote());
    }

    private boolean isSupportedPackage(String packageName) {
        return "com.tencent.mm".equals(packageName) || "com.eg.android.AlipayGphone".equals(packageName);
    }

    private String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes("UTF-8"));
            StringBuilder result = new StringBuilder();
            for (byte item : bytes) result.append(String.format("%02x", item));
            return result.toString();
        } catch (Exception exception) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
