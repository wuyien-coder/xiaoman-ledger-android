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

import com.xiaoman.ledger.ai.AgentMemoryStore;
import com.xiaoman.ledger.ai.AgentSessionStore;
import com.xiaoman.ledger.ai.AgentSettings;
import com.xiaoman.ledger.ai.FinanceAgentClient;
import com.xiaoman.ledger.integration.ExternalAppConnector;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AssistantActivity extends AppCompatActivity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final JSONArray conversation = new JSONArray();
    private AgentSettings settings;
    private AgentSessionStore sessions;
    private AgentMemoryStore memories;
    private EditText baseUrl, model, apiKey, question;
    private TextView chat, status;
    private ScrollView chatScroll;
    private Button send;
    private FinanceAgentClient agent;
    private boolean dataSharingConfirmed = false;
    private String consentedEndpoint = "";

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
        sessions = new AgentSessionStore(this);
        memories = new AgentMemoryStore(this);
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
        restoreConversation();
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
        findViewById(R.id.ai_memory).setOnClickListener(v -> showMemoryManager());
        findViewById(R.id.ai_export).setOnClickListener(v -> {
            try {
                new ExternalAppConnector(this).shareLedgerCsv();
            } catch (Exception error) {
                Toast.makeText(this, "无法打开分享应用：" + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        if (conversation.length() == 0) {
            append("小满", "你好，我是小满的智能财务助理。现在支持本地账单查询、分类统计、最近账单、长期偏好记忆和第三方表格分享。你可以说“记住我每月餐饮预算是 1200 元”。");
        }
        status.setText("任务状态：" + sessions.getTaskStatus() + " · 对话保存在本机");
    }

    private void restoreConversation() {
        try {
            JSONArray saved = sessions.load();
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.getJSONObject(i);
                conversation.put(item);
                append("user".equals(item.optString("role")) ? "我" : "小满",
                        item.optString("content"));
            }
        } catch (Exception error) {
            sessions.clear();
            status.setText("历史对话读取失败，已重置本地会话");
        }
    }

    private void showMemoryManager() {
        try {
            JSONArray items = memories.list();
            if (items.length() == 0) {
                new AlertDialog.Builder(this).setTitle("长期记忆")
                        .setMessage("目前没有保存的记忆。你可以明确告诉小满“记住……”来保存非敏感偏好。")
                        .setPositiveButton("知道了", null).show();
                return;
            }
            String[] labels = new String[items.length()];
            String[] ids = new String[items.length()];
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                labels[i] = item.optString("text");
                ids[i] = item.optString("id");
            }
            new AlertDialog.Builder(this).setTitle("长期记忆 · 点击一条删除")
                    .setItems(labels, (dialog, which) -> {
                        try {
                            memories.forget(ids[which]);
                            Toast.makeText(this, "已删除这条本地记忆", Toast.LENGTH_SHORT).show();
                        } catch (Exception error) {
                            Toast.makeText(this, "删除失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNeutralButton("清空全部", (dialog, which) ->
                            new AlertDialog.Builder(this).setTitle("清空所有记忆？")
                                    .setMessage("只删除小满保存的偏好记忆，不会删除账单。")
                                    .setNegativeButton("取消", null)
                                    .setPositiveButton("清空", (d, w) -> {
                                        memories.clear();
                                        Toast.makeText(this, "长期记忆已清空", Toast.LENGTH_SHORT).show();
                                    }).show())
                    .setNegativeButton("关闭", null).show();
        } catch (Exception error) {
            Toast.makeText(this, "读取记忆失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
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
        new AlertDialog.Builder(this).setTitle("确认向模型服务发送数据")
                .setMessage("本次服务地址：\n" + endpoint
                        + "\n\n为了回答记账问题，小满会向该服务发送本次问题、最近对话上下文，以及本月收入、支出、结余和账单笔数汇总。"
                        + "本地记忆会用于生成个性化上下文。分类和最近账单仅在模型调用对应工具时按需返回。"
                        + "账单明细不会自动批量上传。第三方服务商可能按其隐私政策处理收到的数据。是否继续？")
                .setNegativeButton("暂不发送", (dialog, which) -> { })
                .setPositiveButton("同意并继续", (dialog, which) -> {
                    dataSharingConfirmed = true;
                    consentedEndpoint = endpoint;
                    sendQuestion();
                }).show();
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
        if (typedKey.isEmpty() && !normalizeEndpointForConsent(endpoint)
                .equals(normalizeEndpointForConsent(settings.getBaseUrl()))) {
            apiKey.setError("更换模型服务地址后，请填写该服务对应的 API Key");
            Toast.makeText(this, "为避免把旧服务商密钥发送到新地址，请填写新 API Key", Toast.LENGTH_LONG).show();
            return;
        }
        append("我", text);
        question.setText("");
        send.setEnabled(false);
        status.setText("任务状态：运行中 · 正在调用模型和本地工具");
        sessions.setTaskStatus("running");
        executor.execute(() -> {
            try {
                String key = typedKey.isEmpty() ? settings.getApiKey() : typedKey;
                if (!typedKey.isEmpty()) settings.save(endpoint, modelName, typedKey);
                JSONArray requestHistory = new JSONArray();
                for (int i = 0; i < conversation.length(); i++) requestHistory.put(conversation.getJSONObject(i));
                requestHistory.put(new JSONObject().put("role", "user").put("content", text));
                String answer = agent.ask(endpoint, modelName, key, requestHistory);
                sessions.appendPair(text, answer);
                conversation.put(new JSONObject().put("role", "user").put("content", text));
                conversation.put(new JSONObject().put("role", "assistant").put("content", answer));
                while (conversation.length() > 20) {
                    conversation.remove(0);
                    if (conversation.length() > 0) conversation.remove(0);
                }
                sessions.setTaskStatus("completed");
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    append("小满", answer);
                    status.setText("任务状态：已完成 · 记忆和对话保存在本机");
                    send.setEnabled(true);
                    apiKey.setText("");
                });
            } catch (Exception e) {
                sessions.setTaskStatus("failed");
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    status.setText("任务状态：失败 · 可检查网络和模型配置后重试");
                    append("提示", friendlyError(e));
                    send.setEnabled(true);
                });
            }
        });
    }

    private String friendlyError(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? "连接失败，请检查网络和模型配置。" : message;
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