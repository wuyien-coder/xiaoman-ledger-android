package com.xiaoman.ledger;

import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.xiaoman.ledger.collect.Collector;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;
import com.xiaoman.ledger.integration.LedgerCsvImporter;
import com.xiaoman.ledger.ui.AddTransactionDialog;
import com.xiaoman.ledger.ui.BillsFragment;
import com.xiaoman.ledger.ui.CollectionFragment;
import com.xiaoman.ledger.ui.OverviewFragment;

import java.io.InputStream;
import java.util.List;

public class MainActivity extends AppCompatActivity implements AddTransactionDialog.OnSaved {
    public interface Refreshable {
        void refreshData();
    }

    private Runnable pendingSmsGranted;

    private final ActivityResultLauncher<String[]> importCsvLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onCsvSelected);

    private final ActivityResultLauncher<String[]> smsPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
                Runnable pending = pendingSmsGranted;
                pendingSmsGranted = null;
                boolean allowed = Boolean.TRUE.equals(granted.get(android.Manifest.permission.READ_SMS))
                        && Boolean.TRUE.equals(granted.get(android.Manifest.permission.RECEIVE_SMS));
                if (allowed && pending != null) {
                    pending.run();
                } else {
                    Toast.makeText(this, "未获得短信权限，可在系统设置中手动开启", Toast.LENGTH_LONG).show();
                    refreshCurrentFragment();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        View root = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        BottomNavigationView navigation = findViewById(R.id.bottom_nav);
        navigation.setOnItemSelectedListener(item -> {
            if (item.getItemId() == R.id.nav_overview) showFragment(new OverviewFragment(), "overview");
            else if (item.getItemId() == R.id.nav_bills) showFragment(new BillsFragment(), "bills");
            else if (item.getItemId() == R.id.nav_collection) showFragment(new CollectionFragment(), "collection");
            refreshCurrentFragment();
            return true;
        });

        ExtendedFloatingActionButton addButton = findViewById(R.id.fab_add);
        addButton.setOnClickListener(view -> new AddTransactionDialog()
                .show(getSupportFragmentManager(), "add_transaction"));

        findViewById(R.id.btn_ai_assistant).setOnClickListener(view ->
                startActivity(new Intent(this, AssistantActivity.class)));
        findViewById(R.id.btn_import_csv).setOnClickListener(view ->
                importCsvLauncher.launch(new String[]{"*/*"}));

        if (savedInstanceState == null) {
            navigation.setSelectedItemId(R.id.nav_overview);
        }
    }

    @Override
    public void onSaved() {
        refreshCurrentFragment();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshCurrentFragment();
    }

    public void requestSmsPermission(Runnable onGranted) {
        if (Collector.getInstance(this).hasSmsPermission()) {
            onGranted.run();
            return;
        }
        pendingSmsGranted = onGranted;
        smsPermissionLauncher.launch(new String[]{
                android.Manifest.permission.READ_SMS,
                android.Manifest.permission.RECEIVE_SMS
        });
    }

    public void refreshCurrentFragment() {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.nav_host);
        if (fragment instanceof Refreshable) ((Refreshable) fragment).refreshData();
    }

    private void onCsvSelected(Uri uri) {
        if (uri == null) return;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new java.io.IOException("无法读取所选文件");
            List<Transaction> transactions = LedgerCsvImporter.parse(input);
            if (transactions.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("导入账单")
                        .setMessage("文件中没有可导入的账单记录。")
                        .setPositiveButton("知道了", null).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle("确认导入")
                    .setMessage("找到 " + transactions.size() + " 条有效账单。导入后会保存在本机；重复导入的记录会自动跳过。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入", (dialog, which) -> {
                        int imported = 0;
                        TransactionDbHelper database = TransactionDbHelper.getInstance(this);
                        for (Transaction transaction : transactions) {
                            if (database.insert(transaction)) imported++;
                        }
                        int skipped = transactions.size() - imported;
                        Toast.makeText(this, "已导入 " + imported + " 条，跳过 " + skipped + " 条重复记录",
                                Toast.LENGTH_LONG).show();
                        refreshCurrentFragment();
                    }).show();
        } catch (Exception e) {
            String message = e.getMessage() == null ? "请检查 CSV 文件格式" : e.getMessage();
            new AlertDialog.Builder(this).setTitle("导入失败")
                    .setMessage(message).setPositiveButton("知道了", null).show();
        }
    }

    private void showFragment(Fragment fragment, String tag) {
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.nav_host, fragment, tag)
                .commitAllowingStateLoss();
    }
}
