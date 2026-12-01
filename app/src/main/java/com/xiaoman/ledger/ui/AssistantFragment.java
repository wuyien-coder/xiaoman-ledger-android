package com.xiaoman.ledger.ui;

import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.charts.PieChart;
import com.github.mikephil.charting.components.AxisBase;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.github.mikephil.charting.data.PieData;
import com.github.mikephil.charting.data.PieDataSet;
import com.github.mikephil.charting.data.PieEntry;
import com.github.mikephil.charting.formatter.ValueFormatter;
import com.github.mikephil.charting.highlight.Highlight;
import com.github.mikephil.charting.listener.OnChartValueSelectedListener;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.xiaoman.ledger.BuildConfig;
import com.xiaoman.ledger.MainActivity;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.agent.AgentContext;
import com.xiaoman.ledger.agent.AgentResult;
import com.xiaoman.ledger.agent.AgentState;
import com.xiaoman.ledger.agent.GatewayClient;
import com.xiaoman.ledger.agent.LiteAgent;
import com.xiaoman.ledger.agent.LocalMetrics;
import com.xiaoman.ledger.agent.chart.ChartDataBuilder;
import com.xiaoman.ledger.agent.chart.ChartSpec;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.DbLedgerStore;
import com.xiaoman.ledger.data.Prefs;
import com.xiaoman.ledger.data.TransactionDbHelper;
import com.xiaoman.ledger.secret.KeystoreSecretStore;
import com.xiaoman.ledger.secret.LegacyAccountPurger;
import com.xiaoman.ledger.secret.SecretStore;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Assistant tab: local-first agent UI with an optional, revocable direct
 * model connection. There is no account and no local backend.
 */
public class AssistantFragment extends Fragment implements MainActivity.Refreshable {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Prefs prefs;
    private SecretStore secretStore;
    private LiteAgent agent;
    private GatewayClient gateway;
    private LinearLayout messageContainer;
    private TextInputEditText questionInput;
    private MaterialButton sendButton;
    private MaterialSwitch gatewaySwitch;
    private TextView gatewayStatus;
    private TextView keyStatus;
    private TextInputEditText keyInput;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_assistant, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        prefs = new Prefs(requireContext());
        new LegacyAccountPurger(requireContext()).purgeIfNeeded();
        secretStore = new KeystoreSecretStore(requireContext());

        messageContainer = view.findViewById(R.id.message_container);
        questionInput = view.findViewById(R.id.edit_question);
        sendButton = view.findViewById(R.id.button_send);
        gatewaySwitch = view.findViewById(R.id.switch_gateway);
        gatewayStatus = view.findViewById(R.id.text_gateway_status);
        keyStatus = view.findViewById(R.id.text_key_status);
        keyInput = view.findViewById(R.id.edit_llm_key);

        rebuildAgent();
        addMessage("小满", "我可以帮你查账、记一笔、改分类、解读趋势或画图。默认全部在本机完成。",
                R.string.assistant_local_label, null, 0, null);

        sendButton.setOnClickListener(ignored -> submitQuestion());
        gatewaySwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) requestGatewayConsent();
            else disableGateway(false);
        });
        view.findViewById(R.id.button_key_save).setOnClickListener(ignored ->
                onApiKeySaved(textOf(keyInput)));
        view.findViewById(R.id.button_key_delete).setOnClickListener(ignored -> onApiKeyDeleted());
        view.findViewById(R.id.button_withdraw).setOnClickListener(ignored -> disableGateway(true));
        view.findViewById(R.id.button_about).setOnClickListener(ignored ->
                new AboutDialog().show(getParentFragmentManager(), "about"));
        refreshData();
    }

    @Override
    public void onDestroyView() {
        executor.shutdownNow();
        if (agent != null) agent.cancel();
        super.onDestroyView();
    }

    @Override
    public void refreshData() {
        if (getView() == null || gatewaySwitch == null || secretStore == null) return;
        boolean hasKey = secretStore.hasApiKey();
        boolean staleEnabled = !hasKey && prefs.isGatewayEnabled();
        if (staleEnabled) prefs.setGatewayEnabled(false);
        boolean enabled = hasKey && prefs.isGatewayEnabled();

        gatewaySwitch.setOnCheckedChangeListener(null);
        gatewaySwitch.setChecked(enabled);
        gatewaySwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked) requestGatewayConsent();
            else disableGateway(false);
        });

        if (!hasKey) {
            gatewayStatus.setText(R.string.assistant_status_no_key);
        } else if (enabled) {
            gatewayStatus.setText(R.string.assistant_status_enabled);
        } else {
            gatewayStatus.setText(R.string.assistant_status_disabled);
        }
        String mask = secretStore.getLocalMask();
        keyStatus.setText(mask.isEmpty()
                ? getString(R.string.assistant_key_none)
                : getString(R.string.assistant_key_mask, mask));
        if (staleEnabled) rebuildAgent();
    }

    /**
     * Handles a pasted key: privacy consent is required and a refusal never
     * stores the key. The plaintext input is cleared immediately afterwards.
     */
    public void onApiKeySaved(String key) {
        String apiKey = key == null ? "" : key.trim();
        if (apiKey.isEmpty()) {
            Toast.makeText(requireContext(), R.string.assistant_key_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.assistant_gateway_privacy_title)
                .setMessage(R.string.assistant_gateway_privacy)
                .setNegativeButton(R.string.assistant_gateway_decline, (dialog, which) -> {
                    keyInput.setText("");
                    refreshData();
                })
                .setPositiveButton(R.string.assistant_gateway_agree, (dialog, which) -> {
                    secretStore.saveApiKey(apiKey);
                    keyInput.setText("");
                    if (!secretStore.hasApiKey()) {
                        prefs.setGatewayEnabled(false);
                        Toast.makeText(requireContext(), R.string.assistant_key_unavailable,
                                Toast.LENGTH_LONG).show();
                        refreshData();
                        return;
                    }
                    prefs.setGatewayEnabled(true);
                    rebuildAgent();
                    refreshData();
                    addMessage("小满", getString(R.string.assistant_key_saved),
                            R.string.assistant_gateway_label, null, 0, null);
                })
                .setOnCancelListener(dialog -> keyInput.setText(""))
                .show();
    }

    /** Second confirmation before erasing the key and stopping all traffic. */
    public void onApiKeyDeleted() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.assistant_key_delete)
                .setMessage(R.string.assistant_key_delete_confirm)
                .setNegativeButton(R.string.assistant_cancel, null)
                .setPositiveButton(R.string.assistant_key_delete, (dialog, which) -> {
                    if (agent != null) agent.cancel();
                    secretStore.clearApiKey();
                    prefs.setGatewayEnabled(false);
                    rebuildAgent();
                    refreshData();
                    Toast.makeText(requireContext(), R.string.assistant_key_deleted,
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    /** Consent flow when the enhancement switch is turned on. */
    public void requestGatewayConsent() {
        if (secretStore == null || !secretStore.hasApiKey()) {
            setSwitchQuietly(false);
            prefs.setGatewayEnabled(false);
            Toast.makeText(requireContext(), R.string.assistant_gateway_need_key,
                    Toast.LENGTH_LONG).show();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.assistant_gateway_privacy_title)
                .setMessage(R.string.assistant_gateway_privacy)
                .setNegativeButton(R.string.assistant_gateway_decline, (dialog, which) -> {
                    setSwitchQuietly(false);
                    prefs.setGatewayEnabled(false);
                    refreshData();
                })
                .setPositiveButton(R.string.assistant_gateway_agree, (dialog, which) -> {
                    prefs.setGatewayEnabled(true);
                    rebuildAgent();
                    refreshData();
                    addMessage("小满", getString(R.string.assistant_status_enabled),
                            R.string.assistant_gateway_label, null, 0, null);
                })
                .setOnCancelListener(dialog -> refreshData())
                .show();
    }

    private void rebuildAgent() {
        DbLedgerStore store = new DbLedgerStore(TransactionDbHelper.getInstance(requireContext()));
        gateway = new GatewayClient(secretStore);
        agent = new LiteAgent(new AgentContext(store, gateway, prefs.isGatewayEnabled(),
                "zh-CN", BuildConfig.VERSION_NAME));
    }

    private void submitQuestion() {
        String text = questionInput.getText() == null ? "" : questionInput.getText().toString().trim();
        if (text.isEmpty()) return;
        addMessage("你", text, 0, null, 0, null);
        questionInput.setText("");
        sendButton.setEnabled(false);
        executor.execute(() -> {
            AgentResult result = agent.submit(text);
            mainHandler.post(() -> {
                sendButton.setEnabled(true);
                showResult(result);
            });
        });
    }

    private void showResult(AgentResult result) {
        if (result.getPendingTx() != null) {
            addPendingView(result);
            return;
        }
        int label = result.isGateway() ? R.string.assistant_gateway_label : R.string.assistant_local_label;
        addMessage("小满", result.getText(), label, result.getChart(),
                result.getCorrectedTxId(), result.getPreviousCategory());
    }

    private void addMessage(String role, String text, int labelRes, ChartSpec spec,
                            long correctedTxId, String previousCategory) {
        View card = LayoutInflater.from(requireContext()).inflate(R.layout.item_agent_message, messageContainer, false);
        ((TextView) card.findViewById(R.id.text_role)).setText(labelRes == 0
                ? role : role + " · " + getString(labelRes));
        ((TextView) card.findViewById(R.id.text_message)).setText(text);
        FrameLayout chartContainer = card.findViewById(R.id.chart_container);
        if (spec != null) renderChart(chartContainer, spec);

        MaterialButton billsButton = card.findViewById(R.id.button_goto_bills);
        if (spec != null) {
            billsButton.setVisibility(View.VISIBLE);
            billsButton.setOnClickListener(ignored -> openBills("all", "", ""));
        }
        MaterialButton revertButton = card.findViewById(R.id.button_revert);
        if (correctedTxId > 0 && previousCategory != null && !previousCategory.isEmpty()) {
            revertButton.setVisibility(View.VISIBLE);
            revertButton.setOnClickListener(ignored -> {
                AgentResult reverted = agent.revertCategory(correctedTxId, previousCategory);
                addMessage("小满", reverted.getText(), R.string.assistant_local_label, null, 0, null);
                revertButton.setVisibility(View.GONE);
            });
        }
        messageContainer.addView(card);
        scrollToBottom();
    }

    private void addPendingView(AgentResult result) {
        View card = LayoutInflater.from(requireContext()).inflate(
                R.layout.item_pending_confirm, messageContainer, false);
        AgentState.PendingTx pending = result.getPendingTx();
        ((TextView) card.findViewById(R.id.text_pending_merchant)).setText(
                pending.getMerchant() + " · " + pending.getType());
        TextInputEditText amountInput = card.findViewById(R.id.edit_pending_amount);
        amountInput.setText(String.valueOf(pending.getAmount()));
        Spinner spinner = card.findViewById(R.id.spinner_pending_category);
        List<String> categories = BillParser.categoriesFor(pending.getType());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, categories);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int index = categories.indexOf(pending.getCategory());
        spinner.setSelection(index >= 0 ? index : 0);
        addMessage("小满", result.getText(), R.string.assistant_local_label, null, 0, null);

        card.findViewById(R.id.button_confirm).setOnClickListener(ignored -> {
            Double amount;
            try {
                amount = Double.parseDouble(amountInput.getText().toString().trim());
            } catch (NumberFormatException exception) {
                Toast.makeText(requireContext(), "请输入有效金额", Toast.LENGTH_SHORT).show();
                return;
            }
            AgentResult saved = agent.confirm(amount, (String) spinner.getSelectedItem());
            card.setVisibility(View.GONE);
            showResult(saved);
            requireActivity().runOnUiThread(() ->
                    ((MainActivity) requireActivity()).refreshCurrentFragment());
        });
        card.findViewById(R.id.button_cancel_pending).setOnClickListener(ignored -> {
            showResult(agent.cancelPending());
            card.setVisibility(View.GONE);
        });
        messageContainer.addView(card);
        scrollToBottom();
    }

    private void renderChart(FrameLayout container, ChartSpec spec) {
        container.setVisibility(View.VISIBLE);
        LocalMetrics metrics = LocalMetrics.from(
                TransactionDbHelper.getInstance(requireContext()).query("all", ""), agent.getState());
        if ("pie".equals(spec.getType())) {
            PieChart chart = new PieChart(requireContext());
            List<PieEntry> entries = ChartDataBuilder.buildPieEntries(spec, metrics);
            PieDataSet set = new PieDataSet(entries, "");
            set.setColors(new int[]{Color.parseColor("#315D49"), Color.parseColor("#EAA276"),
                    Color.parseColor("#7BA58B"), Color.parseColor("#C9A227"), Color.parseColor("#859087")});
            set.setValueTextSize(10f);
            PieData data = new PieData(set);
            chart.setData(data);
            chart.getDescription().setEnabled(false);
            chart.setOnChartValueSelectedListener(new OnChartValueSelectedListener() {
                @Override
                public void onValueSelected(Entry entry, Highlight highlight) {
                    if (entry instanceof PieEntry) openBills("all", ((PieEntry) entry).getLabel(), "");
                }

                @Override
                public void onNothingSelected() { }
            });
            container.addView(chart, FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT);
            chart.invalidate();
            return;
        }

        LineChart chart = new LineChart(requireContext());
        final List<ChartDataBuilder.Point> points = ChartDataBuilder.buildPoints(spec, metrics);
        List<Entry> entries = ChartDataBuilder.buildLineEntries(spec, metrics);
        LineDataSet set = new LineDataSet(entries, "本机金额");
        set.setColor(Color.parseColor("#315D49"));
        set.setLineWidth(2f);
        set.setCircleColor(Color.parseColor("#EAA276"));
        set.setCircleRadius(3f);
        LineData data = new LineData(set);
        chart.setData(data);
        chart.getDescription().setEnabled(false);
        chart.getAxisRight().setEnabled(false);
        chart.getXAxis().setValueFormatter(new ValueFormatter() {
            @Override
            public String getAxisLabel(float value, AxisBase axis) {
                int index = (int) value;
                if (index < 0 || index >= points.size()) return "";
                String label = points.get(index).getLabel();
                return label.length() > 7 ? label.substring(5) : label;
            }
        });
        chart.setOnChartValueSelectedListener(new OnChartValueSelectedListener() {
            @Override
            public void onValueSelected(Entry entry, Highlight highlight) {
                int index = (int) entry.getX();
                if (index >= 0 && index < points.size()) {
                    openBills("all", "", points.get(index).getLabel());
                }
            }

            @Override
            public void onNothingSelected() { }
        });
        container.addView(chart, FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        chart.invalidate();
    }

    private void openBills(String type, String search, String monthKey) {
        BottomNavigationView navigation = requireActivity().findViewById(R.id.bottom_nav);
        navigation.setSelectedItemId(R.id.nav_bills);
        Bundle args = new Bundle();
        args.putString("filter_type", type);
        args.putString("filter_search", search);
        args.putString("filter_month", monthKey);
        BillsFragment fragment = new BillsFragment();
        fragment.setArguments(args);
        requireActivity().getSupportFragmentManager().beginTransaction()
                .replace(R.id.nav_host, fragment, "bills")
                .commitAllowingStateLoss();
    }

    /** Turns the switch off without touching the stored key. */
    private void disableGateway(boolean showMessage) {
        if (agent != null) agent.cancel();
        prefs.setGatewayEnabled(false);
        rebuildAgent();
        refreshData();
        if (showMessage) {
            addMessage("小满", "已关闭增强开关并停止在途请求；密钥仍保留在本机，账目仍只保存在本机。",
                    R.string.assistant_local_label, null, 0, null);
        }
    }

    private void setSwitchQuietly(boolean checked) {
        gatewaySwitch.setOnCheckedChangeListener(null);
        gatewaySwitch.setChecked(checked);
        gatewaySwitch.setOnCheckedChangeListener((button, value) -> {
            if (value) requestGatewayConsent();
            else disableGateway(false);
        });
    }

    private static String textOf(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }

    private void scrollToBottom() {
        android.view.ViewParent parent = messageContainer.getParent();
        if (parent instanceof androidx.core.widget.NestedScrollView) {
            ((androidx.core.widget.NestedScrollView) parent).fullScroll(View.FOCUS_DOWN);
        }
    }
}
