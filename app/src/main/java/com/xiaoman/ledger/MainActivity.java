package com.xiaoman.ledger;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.collect.Collector;
import com.xiaoman.ledger.ui.AddTransactionDialog;
import com.xiaoman.ledger.ui.AssistantFragment;
import com.xiaoman.ledger.ui.BillsFragment;
import com.xiaoman.ledger.ui.CollectionFragment;
import com.xiaoman.ledger.ui.OverviewFragment;

public class MainActivity extends AppCompatActivity implements AddTransactionDialog.OnSaved {
    public interface Refreshable {
        void refreshData();
    }

    private Runnable pendingSmsGranted;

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
            else if (item.getItemId() == R.id.nav_assistant) showFragment(new AssistantFragment(), "assistant");
            refreshCurrentFragment();
            return true;
        });

        ExtendedFloatingActionButton addButton = findViewById(R.id.fab_add);
        addButton.setOnClickListener(view -> new AddTransactionDialog()
                .show(getSupportFragmentManager(), "add_transaction"));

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

    private void showFragment(Fragment fragment, String tag) {
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.nav_host, fragment, tag)
                .commitAllowingStateLoss();
    }
}
