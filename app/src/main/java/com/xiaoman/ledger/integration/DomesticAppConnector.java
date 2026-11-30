package com.xiaoman.ledger.integration;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** User-mediated CSV export to popular Chinese productivity and messaging apps. */
public final class DomesticAppConnector {
    private static final class Target {
        final String label, packageName;
        Target(String label, String packageName) { this.label = label; this.packageName = packageName; }
    }

    private final Activity activity;
    private final PackageManager pm;
    private final List<Target> targets = new ArrayList<>();

    public DomesticAppConnector(Activity activity) {
        this.activity = activity;
        this.pm = activity.getPackageManager();
        targets.add(new Target("微信", "com.tencent.mm"));
        targets.add(new Target("QQ", "com.tencent.mobileqq"));
        targets.add(new Target("支付宝", "com.eg.android.AlipayGphone"));
        targets.add(new Target("WPS Office", "cn.wps.moffice_eng"));
        targets.add(new Target("飞书", "com.ss.android.lark"));
        targets.add(new Target("钉钉", "com.alibaba.android.rimet"));
        targets.add(new Target("企业微信", "com.tencent.wework"));
        targets.add(new Target("百度网盘", "com.baidu.netdisk"));
        targets.add(new Target("夸克", "com.quark.browser"));
    }

    public void showConnectorPicker() {
        List<Target> installed = new ArrayList<>();
        for (Target target : targets) {
            try {
                pm.getPackageInfo(target.packageName, 0);
                installed.add(target);
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        String[] labels = new String[installed.size() + 1];
        labels[0] = "系统分享面板（选择其他应用）";
        for (int i = 0; i < installed.size(); i++) labels[i + 1] = installed.get(i).label;
        new AlertDialog.Builder(activity).setTitle("连接国内应用 · 导出账单")
                .setMessage("可发送到已安装的微信、QQ、支付宝、WPS、飞书、钉钉、企业微信、百度网盘或夸克。"
                        + "实际能否接收 CSV 取决于目标应用支持的分享类型。账单只在你选择后分享，不会自动上传。")
                .setItems(labels, (dialog, which) -> {
                    try {
                        File file = createExportFile();
                        if (which == 0) {
                            Intent chooser = Intent.createChooser(shareIntent(file, null), "分享账单到其他应用");
                            activity.startActivity(chooser);
                        } else {
                            Target target = installed.get(which - 1);
                            Intent send = shareIntent(file, target.packageName);
                            if (send.resolveActivity(pm) == null) throw new ActivityNotFoundException();
                            activity.startActivity(send);
                        }
                    } catch (Exception error) {
                        Toast.makeText(activity, "导出失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private File createExportFile() {
        try {
            List<Transaction> rows = TransactionDbHelper.getInstance(activity).getRecent(5000);
            StringBuilder csv = new StringBuilder("\uFEFF金额,收支类型,商户,分类,时间,来源,备注\r\n");
            SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            for (Transaction row : rows) {
                csv.append(row.getAmount()).append(',')
                        .append(cell(row.getType())).append(',')
                        .append(cell(row.getMerchant())).append(',')
                        .append(cell(row.getCategory())).append(',')
                        .append(cell(dateFormat.format(new Date(row.getTimestamp())))).append(',')
                        .append(cell(row.getSource())).append(',')
                        .append(cell(row.getNote())).append("\r\n");
            }
            File dir = new File(activity.getCacheDir(), "exports");
            if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("无法创建导出目录");
            File file = new File(dir, "xiaoman-ledger-" + System.currentTimeMillis() + ".csv");
            try (FileOutputStream output = new FileOutputStream(file)) {
                output.write(csv.toString().getBytes(StandardCharsets.UTF_8));
                output.flush();
            }
            return file;
        } catch (Exception error) {
            throw new IllegalStateException("无法生成账单 CSV", error);
        }
    }

    private Intent shareIntent(File file, String packageName) {
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", file);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT, "小满记账账单");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(android.content.ClipData.newUri(activity.getContentResolver(), "小满记账账单", uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (packageName != null) send.setPackage(packageName);
        return send;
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
