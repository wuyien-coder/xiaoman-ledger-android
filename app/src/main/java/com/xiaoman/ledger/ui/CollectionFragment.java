package com.xiaoman.ledger.ui;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.xiaoman.ledger.MainActivity;
import com.xiaoman.ledger.PendingBillsActivity;
import com.xiaoman.ledger.collect.PendingBillStore;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.collect.Collector;
import com.xiaoman.ledger.data.Prefs;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CollectionFragment extends Fragment implements MainActivity.Refreshable {
    private Prefs prefs;
    private Collector collector;
    private MaterialSwitch smsSwitch;
    private MaterialSwitch notificationSwitch;
    private MaterialButton scanButton;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_collection, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        prefs = new Prefs(requireContext());
        collector = Collector.getInstance(requireContext());
        smsSwitch = view.findViewById(R.id.switch_sms);
        notificationSwitch = view.findViewById(R.id.switch_notification);
        scanButton = view.findViewById(R.id.button_scan);
        view.findViewById(R.id.button_pending).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), PendingBillsActivity.class)));
        view.findViewById(R.id.button_revoke_consent).setOnClickListener(v ->
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle("撤回采集同意？")
                        .setMessage("撤回后将立即关闭短信和通知采集。已经保存的待确认账单和正式账本不会被删除。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("撤回并关闭", (dialog, which) -> {
                            prefs.setConsentAccepted(false);
                            prefs.setSmsEnabled(false);
                            prefs.setNotificationEnabled(false);
                            refreshData();
                            Toast.makeText(requireContext(), "采集已关闭，已保存账单保留", Toast.LENGTH_SHORT).show();
                        }).show());

        smsSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) enableSmsCollection();
            else { prefs.setSmsEnabled(false); refreshData(); }
        });
        notificationSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                if (!prefs.isConsentAccepted()) {
                    showConsent(R.string.notification_permission_rationale, this::enableNotificationCollection);
                } else {
                    enableNotificationCollection();
                }
            } else {
                prefs.setNotificationEnabled(false);
            }
            refreshData();
        });
        scanButton.setOnClickListener(action -> {
            if (!prefs.isConsentAccepted()) {
                showConsent(R.string.sms_permission_rationale, this::requestSmsScan);
            } else {
                requestSmsScan();
            }
        });
        view.findViewById(R.id.button_clear).setOnClickListener(action -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle("清除本机账单数据？")
                .setMessage("所有手动记录和自动采集的账单都会被删除，此操作无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清除", (dialog, which) -> {
                    TransactionDbHelper.getInstance(requireContext()).clear();
                    PendingBillStore.get(requireContext()).clearAll();
                    refreshData();
                    Toast.makeText(requireContext(), "本机账单已清除", Toast.LENGTH_SHORT).show();
                }).show());
        refreshData();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (prefs.isNotificationEnabled() && !collector.hasNotificationAccess()) {
            prefs.setNotificationEnabled(false);
        }
        refreshData();
    }

    @Override
    public void refreshData() {
        if (getView() == null) return;
        boolean smsPermission = collector.hasSmsPermission();
        boolean notificationAccess = collector.hasNotificationAccess();
        smsSwitch.setOnCheckedChangeListener(null);
        notificationSwitch.setOnCheckedChangeListener(null);
        smsSwitch.setChecked(prefs.isSmsEnabled() && smsPermission);
        notificationSwitch.setChecked(prefs.isNotificationEnabled() && notificationAccess);
        smsSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) enableSmsCollection();
            else prefs.setSmsEnabled(false);
        });
        notificationSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                if (!prefs.isConsentAccepted()) {
                    showConsent(R.string.notification_permission_rationale, this::enableNotificationCollection);
                } else {
                    enableNotificationCollection();
                }
            } else {
                prefs.setNotificationEnabled(false);
            }
            refreshData();
        });

        ((TextView) getView().findViewById(R.id.text_sms_status)).setText(
                prefs.isSmsEnabled() && smsPermission ? "已授权 · 识别后待确认" : smsPermission ? "已授权 · 尚未开启" : "未授权");
        ((TextView) getView().findViewById(R.id.text_notification_status)).setText(
                prefs.isNotificationEnabled() && notificationAccess ? "已授权 · 支付 App 通知识别后待确认" : notificationAccess ? "已授权 · 尚未开启" : "未授权");
        ((TextView) getView().findViewById(R.id.text_local_count)).setText(
                "正式账本 " + TransactionDbHelper.getInstance(requireContext()).count() + " 笔 · 待确认 "
                        + PendingBillStore.get(requireContext()).countPending() + " 笔");
        long lastScan = prefs.getLastScanAt();
        ((TextView) getView().findViewById(R.id.text_scan_result)).setText(lastScan == 0
                ? "尚未执行扫描"
                : "最近扫描：" + new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA).format(new Date(lastScan)));
    }

    private void enableSmsCollection() {
        if (!prefs.isConsentAccepted()) {
            showConsent(R.string.sms_permission_rationale, () -> requestSmsPermissionAndScan());
        } else {
            requestSmsPermissionAndScan();
        }
    }

    private void enableNotificationCollection() {
        prefs.setNotificationEnabled(true);
        if (!collector.hasNotificationAccess()) {
            Toast.makeText(requireContext(), "请在系统设置中允许小满记账读取通知", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
        refreshData();
    }

    private void requestSmsScan() {
        if (collector.hasSmsPermission()) performScan();
        else requestSmsPermissionAndScan();
    }

    private void requestSmsPermissionAndScan() {
        ((MainActivity) requireActivity()).requestSmsPermission(() -> {
            prefs.setSmsEnabled(true);
            refreshData();
            performScan();
        });
    }

    private void performScan() {
        scanButton.setEnabled(false);
        scanButton.setText("正在本机扫描…");
        collector.scanSms((scanned, inserted, error) -> {
            if (!isAdded() || getView() == null || scanButton == null) return;
            scanButton.setEnabled(true);
            scanButton.setText("立即扫描最近 90 天短信");
            if (error != null) {
                ((TextView) getView().findViewById(R.id.text_scan_result)).setText(error);
            } else {
                ((TextView) getView().findViewById(R.id.text_scan_result)).setText(
                        "扫描完成：检查 " + scanned + " 条短信，新增 " + inserted + " 笔待确认候选");
            }
            refreshData();
        });
    }

    private void showConsent(int messageRes, Runnable onAccepted) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("开启本机账单采集？")
                .setMessage(getString(messageRes))
                .setNegativeButton("暂不开启", (dialog, which) -> refreshData())
                .setPositiveButton("同意并继续", (dialog, which) -> {
                    prefs.setConsentAccepted(true);
                    onAccepted.run();
                }).show();
    }
}
