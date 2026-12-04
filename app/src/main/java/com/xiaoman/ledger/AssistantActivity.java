package com.xiaoman.ledger;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.xiaoman.ledger.ai.AgentMemoryStore;
import com.xiaoman.ledger.ai.AgentSessionStore;
import com.xiaoman.ledger.ai.AgentSettings;
import com.xiaoman.ledger.ai.ModelProvider;
import com.xiaoman.ledger.ai.FinanceAgentClient;
import com.xiaoman.ledger.ai.FinanceTools;
import com.xiaoman.ledger.integration.DomesticAppConnector;
import com.xiaoman.ledger.ui.FinanceChartView;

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
    private Spinner providerSpinner;
    private TextView chat, status;
    private ScrollView chatScroll;
    private Button send, testConnection;
    private FinanceChartView chart;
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
        providerSpinner = findViewById(R.id.ai_provider);
        baseUrl = findViewById(R.id.ai_base_url);
        model = findViewById(R.id.ai_model);
        apiKey = findViewById(R.id.ai_api_key);
        question = findViewById(R.id.ai_question);
        chat = findViewById(R.id.ai_chat);
        status = findViewById(R.id.ai_status);
        chatScroll = findViewById(R.id.ai_chat_scroll);
        chart = findViewById(R.id.ai_chart);
        send = findViewById(R.id.ai_send);
        testConnection = findViewById(R.id.ai_test_connection);
        baseUrl.setText(settings.getBaseUrl());
        model.setText(settings.getModel());
        configureProviderPicker();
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
        testConnection.setOnClickListener(v -> confirmAndTestConnection());
        send.setOnClickListener(v -> confirmAndSend());
        findViewById(R.id.ai_back).setOnClickListener(v -> finish());
        findViewById(R.id.ai_memory).setOnClickListener(v -> showMemoryManager());
        findViewById(R.id.ai_budget).setOnClickListener(v -> showBudgetEditor());
        findViewById(R.id.ai_export).setOnClickListener(v -> new DomesticAppConnector(this).showConnectorPicker());
        findViewById(R.id.ai_new_chat).setOnClickListener(v -> clearConversation());
        findViewById(R.id.ai_prompt_trend).setOnClickListener(v -> setPrompt("分析近 6 个月支出趋势，生成折线图并解释变化。"));
        findViewById(R.id.ai_prompt_category).setOnClickListener(v -> setPrompt("分析本月支出分类占比，生成饼图并指出主要支出类别。"));
        findViewById(R.id.ai_prompt_compare).setOnClickListener(v -> setPrompt("对比上个月和本月的收入、支出与结余，解释变化。"));
        findViewById(R.id.ai_prompt_merchant).setOnClickListener(v -> setPrompt("统计本月消费金额最高的商户，生成排行图。"));
        if (conversation.length() == 0) {
            append("小满", "你好，我是小满财务智能体。你可以和我连续交流，也可以点上方快捷问题分析支出趋势、分类占比和月度变化。我会调用本地账本工具计算数据，再生成图表。");
        }
        status.setText("任务状态：" + sessions.getTaskStatus() + " · 对话保存在本机");
    }

    private void setPrompt(String value) {
        question.setText(value);
        question.setSelection(question.length());
        question.requestFocus();
    }

    private void clearConversation() {
        new AlertDialog.Builder(this).setTitle("开启新对话？")
                .setMessage("将清除本机保存的最近对话，不会删除账单和长期记忆。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开启", (dialog, which) -> {
                    while (conversation.length() > 0) conversation.remove(0);
                    sessions.clear();
                    chat.setText("");
                    chart.clearChart();
                    append("小满", "新对话已开启。你的账本和长期记忆仍然保留。");
                    status.setText("任务状态：空闲 · 已开启新对话");
                }).show();
    }

    private void showBudgetEditor() {
        EditText amount = new EditText(this);
        amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setHint("输入每月总支出预算，例如 5000");
        amount.setSingleLine(true);
        int pad = (int)(18 * getResources().getDisplayMetrics().density);
        amount.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this).setTitle("设置每月总预算")
                .setMessage("预算只保存在本机，用于计算预算执行率。输入 0 可清除预算。")
                .setView(amount)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    try {
                        String raw = amount.getText().toString().trim();
                        if (raw.isEmpty()) throw new IllegalArgumentException("请输入预算金额");
                        double value = Double.parseDouble(raw);
                        FinanceTools.saveMonthlyBudget(this, value);
                        Toast.makeText(this, value <= 0 ? "已清除月预算" : "月预算已保存", Toast.LENGTH_SHORT).show();
                    } catch (Exception error) {
                        Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }).show();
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
            status.setText(ModelProvider.fromId(settings.getProviderId()).getDisplayName()
                    + " 配置已保存 · API Key 使用 Android Keystore 加密");
            refreshApiKeyHint();
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void configureProviderPicker() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, ModelProvider.displayNames());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        providerSpinner.setAdapter(adapter);
        providerSpinner.setSelection(ModelProvider.indexOf(settings.getProviderId()));
        providerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ModelProvider selected = ModelProvider.values()[position];
                if (selected.getId().equals(settings.getProviderId())) return;
                settings.setProviderId(selected.getId());
                baseUrl.setText(settings.getBaseUrl());
                model.setText(settings.getModel());
                apiKey.setText("");
                dataSharingConfirmed = false;
                consentedEndpoint = "";
                refreshApiKeyHint();
                status.setText("已切换到 " + selected.getDisplayName() + "；各服务商的地址、模型和 API Key 独立保存");
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        refreshApiKeyHint();
    }

    private boolean isMastraProvider() {
        return "mastra".equals(settings.getProviderId());
    }

    private void refreshApiKeyHint() {
        if (isMastraProvider()) {
            apiKey.setHint("智能体服务无需 API Key");
            baseUrl.setHint("智能体服务地址，如 http://192.168.3.19:4111");
            model.setHint("智能体名称，如 xiaomanAgent");
        } else {
            apiKey.setHint(settings.hasApiKey() ? "已保存 API Key，留空则沿用" : "填写该服务商 API Key");
            baseUrl.setHint("模型服务 HTTPS Base URL");
            model.setHint("模型名称");
        }
    }

    private void confirmAndTestConnection() {
        new AlertDialog.Builder(this).setTitle("测试模型连接")
                .setMessage("将向当前模型服务发送一条固定测试消息“请只回复：连接成功”。不会发送账单、对话历史或本地记忆。是否继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("测试连接", (dialog, which) -> {
                    String endpoint = baseUrl.getText().toString().trim();
                    String modelName = model.getText().toString().trim();
                    String typedKey = apiKey.getText().toString().trim();
                    try {
                        settings.save(endpoint, modelName, typedKey);
                        apiKey.setText("");
                        refreshApiKeyHint();
                    } catch (Exception error) {
                        Toast.makeText(this, error.getMessage(), Toast.LENGTH_LONG).show();
                        return;
                    }
                    testConnection.setEnabled(false);
                    status.setText("正在测试 " + ModelProvider.fromId(settings.getProviderId()).getDisplayName() + " 连接…");
                    executor.execute(() -> {
                        try {
                            String result;
                            if (isMastraProvider()) {
                                result = agent.testMastraConnection(endpoint, modelName);
                            } else {
                                String key = settings.getApiKey();
                                result = agent.testConnection(endpoint, modelName, key);
                            }
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                status.setText(result);
                                Toast.makeText(this, "模型连接测试成功", Toast.LENGTH_SHORT).show();
                                testConnection.setEnabled(true);
                            });
                        } catch (Exception error) {
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                status.setText("连接测试失败：" + friendlyError(error));
                                testConnection.setEnabled(true);
                            });
                        }
                    });
                }).show();
    }
    private void confirmAndSend() {
        String endpoint = normalizeEndpointForConsent(baseUrl.getText().toString());
        if (!isMastraProvider() && !endpoint.equals(normalizeEndpointForConsent(settings.getBaseUrl()))
                && apiKey.getText().toString().trim().isEmpty()) {
            apiKey.setError("更换模型服务地址后，请先填写该服务的 API Key");
            return;
        }
        if (dataSharingConfirmed && endpoint.equals(consentedEndpoint)) {
            sendQuestion();
            return;
        }
        new AlertDialog.Builder(this).setTitle("确认向模型服务发送数据")
                .setMessage("本次服务地址：\n" + endpoint
                        + "\n\n将发送本次问题、最近对话、本月收支汇总和本地记忆。"
                        + "分类、账单检索和图表所需数据仅在调用本地工具时按需返回。"
                        + "数据会交由你配置的模型服务商处理，请确认服务商及其隐私政策。是否继续？")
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
        if (!isMastraProvider() && typedKey.isEmpty() && !normalizeEndpointForConsent(endpoint)
                .equals(normalizeEndpointForConsent(settings.getBaseUrl()))) {
            apiKey.setError("更换模型服务地址后，请先填写该服务的 API Key");
            Toast.makeText(this, "请填写新服务商 API Key", Toast.LENGTH_LONG).show();
            return;
        }
        append("我", text);
        question.setText("");
        send.setEnabled(false);
        status.setText("任务状态：运行中 · 正在分析账本并调用工具");
        sessions.setTaskStatus("running");
        executor.execute(() -> {
            try {
                settings.save(endpoint, modelName, typedKey);
                JSONArray requestHistory = new JSONArray();
                for (int i = 0; i < conversation.length(); i++) requestHistory.put(conversation.getJSONObject(i));
                requestHistory.put(new JSONObject().put("role", "user").put("content", text));
                FinanceAgentClient.AgentResult result;
                if (isMastraProvider()) {
                    result = agent.askMastraDetailed(endpoint, modelName, requestHistory);
                } else {
                    String key = settings.getApiKey();
                    result = agent.askDetailed(endpoint, modelName, key, requestHistory);
                }
                String answer = result.answer;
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
                    if (result.charts.length() > 0) chart.setChart(result.charts.optJSONObject(result.charts.length() - 1));
                    else chart.clearChart();
                    status.setText("任务状态：已完成 · 本地数据分析完成");
                    send.setEnabled(true);
                    apiKey.setText("");
                    refreshApiKeyHint();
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
