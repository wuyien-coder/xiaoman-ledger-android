package com.xiaoman.ledger;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.xiaoman.ledger.ai.AgentSettings;
import com.xiaoman.ledger.ai.FinanceAgentClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AssistantActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final JSONArray conversation = new JSONArray();
    private AgentSettings settings;
    private EditText baseUrl, model, apiKey, question;
    private TextView chat, status;
    private ScrollView chatScroll;
    private Button send;
    private FinanceAgentClient agent;
    private boolean dataSharingConfirmed = false;
    private String consentedEndpoint = "";
    private static final int MAX_HISTORY_MESSAGES = 20;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_assistant);
        View root = findViewById(android.R.id.content);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        settings = new AgentSettings(this);
        agent = new FinanceAgentClient(this);
        baseUrl = findViewById(R.id.ai_base_url);
        model = findViewById(R.id.ai_model);
        apiKey = findViewById(R.id.ai_api_key);
        question = findViewById(R.id.ai_question);
        chat = findViewById(R.id.ai_chat);
        status = findViewById(R.id.ai_status);
        chatScroll = findViewById(R.id.ai_chat_scroll);
        send = findViewById(R.id.ai_send);
        baseUrl.setText(settings.getBaseUrl());
        model.setText(settings.getModel());
        baseUrl.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable value) {
                String current = normalizeEndpointForConsent(value.toString());
                String saved = normalizeEndpointForConsent(settings.getBaseUrl());
                if (!current.equals(saved)) {
                    dataSharingConfirmed = false;
                    consentedEndpoint = "";
                    if (apiKey.length() > 0) apiKey.setText("");
                    status.setText("服务地址已更改，请填写对应服务的 API Key，并重新确认数据共享");
                }
            }
        });
        findViewById(R.id.ai_save).setOnClickListener(v -> saveSettings());
        send.setOnClickListener(v -> confirmAndSend());
        findViewById(R.id.ai_back).setOnClickListener(v -> finish());
        append("小满", "你好，我是小满的智能财务助理。你可以问我本月花了多少、哪些分类支出较高，或请我制定合理的预算建议。");
    }

    private void saveSettings() {
        try {
            settings.save(baseUrl.getText().toString(), model.getText().toString(), apiKey.getText().toString());
            apiKey.setText("");
            Toast.makeText(this, "配置已安全保存在本机", Toast.LENGTH_SHORT).show();
            status.setText("配置已保存 · API Key 使用 Android Keystore 加密");
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void confirmAndSend() {
        String endpoint = normalizeEndpointForConsent(baseUrl.getText().toString());
        if (!endpoint.equals(normalizeEndpointForConsent(settings.getBaseUrl()))
                && apiKey.getText().toString().trim().isEmpty()) {
            apiKey.setError("更换模型服务地址后，请先填写该服务对应的 API Key");
            return;
        }
        if (dataSharingConfirmed && endpoint.equals(consentedEndpoint)) {
            sendQuestion();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("确认向模型服务发送数据")
                .setMessage("本次服务地址：\n" + endpoint
                        + "\n\n为了回答记账问题，小满会向该服务发送本次问题、对话上下文，以及本月收入、支出、结余和账单笔数汇总。分类统计仅在模型调用本地工具时按需返回。账单明细不会自动上传。第三方服务商可能按其隐私政策处理收到的数据。是否继续？")
                .setNegativeButton("暂不发送", (dialog, which) -> { })
                .setPositiveButton("同意并继续", (dialog, which) -> {
                    dataSharingConfirmed = true;
                    consentedEndpoint = endpoint;
                    sendQuestion();
                })
                .show();
    }

    private String normalizeEndpointForConsent(String value) {
        return value == null ? "" : value.trim().replaceAll("/+$", "");
    }

    private void sendQuestion() {
        String text = question.getText().toString().trim();
        if (text.isEmpty()) return;
        String endpoint = baseUrl.getText().toString().trim();
        String modelName = model.getText().toString().trim();
        String typedKey = apiKey.getText().toString().trim();
        if (typedKey.isEmpty()
                && !normalizeEndpointForConsent(endpoint).equals(
                normalizeEndpointForConsent(settings.getBaseUrl()))) {
            apiKey.setError("更换模型服务地址后，请填写该服务对应的 API Key");
            Toast.makeText(this, "为避免把旧服务商密钥发送到新地址，请填写新 API Key", Toast.LENGTH_LONG).show();
            return;
        }
        append("我", text);
        question.setText("");
        send.setEnabled(false);
        status.setText("正在分析…");
        executor.execute(() -> {
            try {
                String key = typedKey.isEmpty() ? settings.getApiKey() : typedKey;
                if (!typedKey.isEmpty()) settings.save(endpoint, modelName, typedKey);
                addConversationMessage(new JSONObject().put("role", "user").put("content", text));
                String answer = agent.ask(endpoint, modelName, key, conversation);
                addConversationMessage(new JSONObject().put("role", "assistant").put("content", answer));
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    append("小满", answer);
                    status.setText("分析完成 · 账本统计在本机读取");
                    send.setEnabled(true);
                    apiKey.setText("");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    status.setText("请求未完成");
                    append("提示", friendlyError(e));
                    send.setEnabled(true);
                });
            }
        });
    }

    private void addConversationMessage(JSONObject message) throws Exception {
        conversation.put(message);
        while (conversation.length() > MAX_HISTORY_MESSAGES) {
            conversation.remove(0);
            if (conversation.length() > 0) conversation.remove(0);
        }
    }

    private String friendlyError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return "连接失败，请检查网络和模型配置。";
        return message;
    }

    private void append(String role, String text) {
        chat.append(role + "\n" + text + "\n\n");
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
