package com.xiaoman.ledger;

import android.os.Bundle;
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
            actions.addView(ignore);
            actions.addView(confirm);
            card.addView(actions);
        }
    }

    private String TransactionType(String type) {
        return "income".equals(type) ? "收入" : "支出";
    }
}
