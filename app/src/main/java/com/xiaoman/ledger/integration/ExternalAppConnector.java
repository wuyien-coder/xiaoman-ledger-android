package com.xiaoman.ledger.integration;

import android.content.Context;
import android.content.Intent;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Bridges ledger exports to installed spreadsheet/cloud apps through Android's user-mediated share sheet. */
public final class ExternalAppConnector {
    private final Context context;

    public ExternalAppConnector(Context context) {
        this.context = context.getApplicationContext();
    }

    public void shareLedgerCsv() {
        List<Transaction> rows = TransactionDbHelper.getInstance(context).getRecent(5000);
        StringBuilder csv = new StringBuilder("\uFEFF金额,收支类型,商户,分类,时间,来源,备注\n");
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        for (Transaction row : rows) {
            csv.append(row.getAmount()).append(',')
                    .append(cell(row.getType())).append(',')
                    .append(cell(row.getMerchant())).append(',')
                    .append(cell(row.getCategory())).append(',')
                    .append(cell(dateFormat.format(new Date(row.getTimestamp())))).append(',')
                    .append(cell(row.getSource())).append(',')
                    .append(cell(row.getNote())).append('\n');
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT, "小满记账账单导出");
        send.putExtra(Intent.EXTRA_TEXT, csv.toString());
        context.startActivity(Intent.createChooser(send, "选择要连接的表格或云端应用")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private String cell(String value) {
        String safe = value == null ? "" : value.replace("\"", "\"\"");
        String trimmed = safe.trim();
        if (!trimmed.isEmpty()) {
            char first = trimmed.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') safe = "'" + safe;
        }
        return "\"" + safe + "\"";
    }
}
