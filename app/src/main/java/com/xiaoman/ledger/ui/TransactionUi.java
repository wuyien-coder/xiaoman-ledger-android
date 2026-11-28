package com.xiaoman.ledger.ui;

import android.content.Context;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.text.SimpleDateFormat;
import java.util.Locale;

public final class TransactionUi {
    private TransactionUi() { }

    public static void showDetails(Context context, Transaction transaction, Runnable onChanged) {
        String date = new SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.CHINA).format(transaction.getTimestamp());
        String sign = Transaction.TYPE_INCOME.equals(transaction.getType()) ? "+" : "-";
        String message = (Transaction.TYPE_INCOME.equals(transaction.getType()) ? "收入" : "支出")
                + " · " + transaction.getCategory() + "\n"
                + sign + "¥" + String.format(Locale.CHINA, "%.2f", transaction.getAmount()) + "\n"
                + date + "\n来源：" + transaction.getAccount();
        new MaterialAlertDialogBuilder(context)
                .setTitle(transaction.getMerchant())
                .setMessage(message)
                .setNegativeButton("关闭", null)
                .setNeutralButton("删除", (dialog, which) -> new MaterialAlertDialogBuilder(context)
                        .setTitle("删除这笔账单？")
                        .setMessage("删除后无法恢复。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (confirmDialog, confirmWhich) -> {
                            TransactionDbHelper.getInstance(context).delete(transaction.getId());
                            onChanged.run();
                        }).show())
                .show();
    }
}
