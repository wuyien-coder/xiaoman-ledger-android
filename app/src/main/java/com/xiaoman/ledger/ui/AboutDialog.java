package com.xiaoman.ledger.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDialogFragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.xiaoman.ledger.BuildConfig;
import com.xiaoman.ledger.R;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Version, privacy summary and CHANGELOG entry point. */
public final class AboutDialog extends AppCompatDialogFragment {
    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_about, null);
        TextView version = view.findViewById(R.id.text_version);
        version.setText(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME
                + " (" + BuildConfig.VERSION_CODE + ")");
        MaterialButton changelog = view.findViewById(R.id.button_changelog);
        changelog.setOnClickListener(ignored -> showChangelog());
        view.findViewById(R.id.button_close).setOnClickListener(ignored -> dismiss());
        return new MaterialAlertDialogBuilder(requireContext()).setView(view).create();
    }

    private void showChangelog() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.about_changelog)
                .setMessage(readChangelog())
                .setPositiveButton(R.string.about_close, null)
                .show();
    }

    private String readChangelog() {
        StringBuilder text = new StringBuilder();
        try {
            InputStream input = getResources().openRawResource(R.raw.changelog);
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) text.append(line).append('\n');
            reader.close();
        } catch (Exception exception) {
            text.append("4.0.0：去账号化、只填密钥、App 直连模型；密钥仅存本机、直连模型服务商（DeepSeek）、账目明细绝不上云。\n")
                    .append("3.0.1：修复点击助手 Tab 崩溃；正则闭合花括号按 ICU 规则转义。\n")
                    .append("3.0.0：账号体系、密钥托管与隐私边界；账目明细不上云。\n")
                    .append("2.0.0：首次联网、智能体交互与本地图表。");
        }
        return text.toString();
    }
}
