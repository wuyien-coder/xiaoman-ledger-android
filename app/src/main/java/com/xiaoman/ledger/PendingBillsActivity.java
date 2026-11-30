package com.xiaoman.ledger;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.xiaoman.ledger.collect.PendingBillStore;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class PendingBillsActivity extends AppCompatActivity {
    private LinearLayout list;
    private TextView empty;
    private PendingBillStore store;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = PendingBillStore.get(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 16, 20, 20);
        root.setBackgroundColor(0xFFF6F8F5);

        TextView title = new TextView(this);
        title.setText("待确认账单");
        title.setTextSize(23);
        title.setTextColor(0xFF183B2B);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title, new LinearLayout.LayoutParams(-1, 56));

        TextView hint = new TextView(this);
        hint.setText("识别结果先放在这里。核对金额、商户和分类后，再确认写入正式账本。");
        hint.setTextSize(13);
        hint.setTextColor(0xFF668071);
        root.addView(hint);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        empty = new TextView(this);
        empty.setText("目前没有待确认账单");
        empty.setTextColor(0xFF668071);
        empty.setGravity(Gravity.CENTER);
        root.addView(empty, new LinearLayout.LayoutParams(-1, 70));

        Button back = new Button(this);
        back.setText("返回");
        back.setOnClickListener(v -> finish());
        root.addView(back);
        setContentView(root);
        render();
    }

    private void render() {
        list.removeAllViews();
        List<PendingBillStore.Candidate> rows = store.getPending();
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        for (PendingBillStore.Candidate row : rows) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(16, 14, 16, 14);
            card.setBackgroundColor(0xFFFFFFFF);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, 12, 0, 0);
            list.addView(card, cp);

            TextView main = new TextView(this);
            main.setText((TransactionType(row.type) + "  ¥" + String.format(Locale.CHINA, "%.2f", row.amount)
                    + "\n" + row.merchant + " · " + row.category));
            main.setTextColor(0xFF26382E);
            main.setTextSize(16);
            card.addView(main);

            TextView meta = new TextView(this);
            meta.setText(row.account + " · " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(row.timestamp)));
            meta.setTextColor(0xFF718278);
            meta.setTextSize(12);
            card.addView(meta);

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);
            Button edit = new Button(this);
            edit.setText("修改");
            edit.setOnClickListener(v -> showEditDialog(row));
            Button ignore = new Button(this);
            ignore.setText("忽略");
            ignore.setOnClickListener(v -> { store.reject(row.id); render(); });
            Button confirm = new Button(this);
            confirm.setText("确认入账");
            confirm.setOnClickListener(v -> {
                if (store.confirm(this, row.id)) {
                    Toast.makeText(this, "已写入正式账本", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "入账失败或疑似重复，请检查账单列表", Toast.LENGTH_LONG).show();
                }
                render();
            });
            actions.addView(edit);
            actions.addView(ignore);
            actions.addView(confirm);
            card.addView(actions);
        }
    }

    private void showEditDialog(PendingBillStore.Candidate row) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(48, 8, 48, 0);

        EditText amount = field(String.valueOf(row.amount), InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        EditText merchant = field(row.merchant, InputType.TYPE_CLASS_TEXT);
        EditText category = field(row.category, InputType.TYPE_CLASS_TEXT);
        EditText type = field(row.type, InputType.TYPE_CLASS_TEXT);
        amount.setHint("金额");
        merchant.setHint("商户");
        category.setHint("分类");
        type.setHint("类型：expense 或 income");
        form.addView(amount);
        form.addView(merchant);
        form.addView(category);
        form.addView(type);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("核对并修改账单")
                .setMessage("类型填写 expense（支出）或 income（收入）。")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存修改", (dialog, which) -> {
                    try {
                        double value = Double.parseDouble(amount.getText().toString().trim());
                        String txType = type.getText().toString().trim().toLowerCase(Locale.ROOT);
                        boolean saved = store.updateCandidate(row.id, value, txType,
                                merchant.getText().toString(), category.getText().toString());
                        Toast.makeText(this, saved ? "修改已保存" : "信息无效，请检查金额、商户、分类和类型",
                                Toast.LENGTH_LONG).show();
                        render();
                    } catch (NumberFormatException ex) {
                        Toast.makeText(this, "金额格式不正确", Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private EditText field(String value, int inputType) {
        EditText edit = new EditText(this);
        edit.setSingleLine(true);
        edit.setInputType(inputType);
        edit.setText(value);
        return edit;
    }

    private String TransactionType(String type) {
        return "income".equals(type) ? "收入" : "支出";
    }
}
