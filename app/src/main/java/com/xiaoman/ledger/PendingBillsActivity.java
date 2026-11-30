package com.xiaoman.ledger;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.xiaoman.ledger.collect.PendingBillStore;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;\nimport com.xiaoman.ledger.data.TransactionDbHelper;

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
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(20 + bars.left, 16 + bars.top, 20 + bars.right, 20 + bars.bottom);
            return insets;
        });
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

            if (hasPossibleDuplicate(row, rows)) {
                TextView warning = new TextView(this);
                warning.setText("可能与其他来源的相似记录重复，请核对后再入账");
                warning.setTextColor(0xFF9A5B16);
                warning.setTextSize(12);
                warning.setPadding(0, 6, 0, 0);
                card.addView(warning);
            }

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

    private boolean hasPossibleDuplicate(PendingBillStore.Candidate row,
                                         List<PendingBillStore.Candidate> rows) {
        if (row.merchant == null || row.merchant.trim().isEmpty()
                || "支付通知".equals(row.merchant) || "短信账单".equals(row.merchant)
                || "银行短信".equals(row.merchant)) return false;
        if (TransactionDbHelper.getInstance(this).hasSimilarTransaction(
                row.amount, row.type, row.merchant, row.timestamp, row.source)) return true;
        for (PendingBillStore.Candidate other : rows) {
            if (other.id == row.id || other.source.equals(row.source)) continue;
            if (!row.type.equals(other.type) || !row.merchant.equals(other.merchant)) continue;
            if (Math.abs(row.amount - other.amount) < 0.01
                    && Math.abs(row.timestamp - other.timestamp) <= 300_000L) return true;
        }
        return false;
    }

    private void showEditDialog(PendingBillStore.Candidate row) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(48, 8, 48, 0);

        EditText amount = field(String.valueOf(row.amount), InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText merchant = field(row.merchant, InputType.TYPE_CLASS_TEXT);
        amount.setHint("金额（元）");
        merchant.setHint("商户");
        form.addView(amount);
        form.addView(merchant);

        TextView typeLabel = new TextView(this);
        typeLabel.setText("收支类型");
        form.addView(typeLabel);
        Spinner type = new Spinner(this);
        String[] typeLabels = {"支出", "收入"};
        type.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, typeLabels));
        type.setSelection(Transaction.TYPE_INCOME.equals(row.type) ? 1 : 0);
        form.addView(type);

        TextView categoryLabel = new TextView(this);
        categoryLabel.setText("账单分类");
        form.addView(categoryLabel);
        Spinner category = new Spinner(this);
        form.addView(category);
        updateCategoryOptions(category, type.getSelectedItemPosition() == 1 ? Transaction.TYPE_INCOME : Transaction.TYPE_EXPENSE,
                row.category);

        type.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                String txType = position == 1 ? Transaction.TYPE_INCOME : Transaction.TYPE_EXPENSE;
                String current = category.getSelectedItem() == null ? row.category : category.getSelectedItem().toString();
                updateCategoryOptions(category, txType, current);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("核对并修改账单")
                .setMessage("保存前请核对金额、商户和分类。")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存修改", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String rawAmount = amount.getText().toString().trim();
                    double value;
                    try {
                        value = Double.parseDouble(rawAmount);
                    } catch (NumberFormatException ex) {
                        amount.setError("请输入有效金额");
                        return;
                    }
                    if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0 || value > 100_000_000) {
                        amount.setError("金额须大于 0 且不超过 1 亿元");
                        return;
                    }
                    String merchantValue = merchant.getText().toString().trim();
                    if (merchantValue.isEmpty()) {
                        merchant.setError("请填写商户或交易对方");
                        return;
                    }
                    String txType = type.getSelectedItemPosition() == 1
                            ? Transaction.TYPE_INCOME : Transaction.TYPE_EXPENSE;
                    String categoryValue = category.getSelectedItem() == null ? "" : category.getSelectedItem().toString();
                    boolean saved = store.updateCandidate(row.id, value, txType, merchantValue, categoryValue);
                    if (!saved) {
                        Toast.makeText(this, "保存失败，请检查账单信息后重试", Toast.LENGTH_LONG).show();
                        return;
                    }
                    dialog.dismiss();
                    Toast.makeText(this, "修改已保存", Toast.LENGTH_SHORT).show();
                    render();
                }));
        dialog.show();
    }

    private void updateCategoryOptions(Spinner spinner, String type, String selected) {
        java.util.ArrayList<String> options = new java.util.ArrayList<>(BillParser.categoriesFor(type));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int index = options.indexOf(selected);
        spinner.setSelection(index >= 0 ? index : 0);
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
