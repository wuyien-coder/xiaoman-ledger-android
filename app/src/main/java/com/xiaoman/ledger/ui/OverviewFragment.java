package com.xiaoman.ledger.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.xiaoman.ledger.MainActivity;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.collect.Collector;
import com.xiaoman.ledger.data.Prefs;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.util.Calendar;
import java.util.List;

public class OverviewFragment extends Fragment implements MainActivity.Refreshable {
    private TransactionAdapter adapter;
    private Prefs prefs;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_overview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        prefs = new Prefs(requireContext());
        RecyclerView recycler = view.findViewById(R.id.recycler_recent);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new TransactionAdapter(transaction -> TransactionUi.showDetails(requireContext(), transaction, this::refreshData));
        recycler.setAdapter(adapter);
        refreshData();
    }

    @Override
    public void refreshData() {
        if (getView() == null) return;
        Calendar calendar = Calendar.getInstance();
        int year = calendar.get(Calendar.YEAR);
        int month = calendar.get(Calendar.MONTH);
        double expense = TransactionDbHelper.getInstance(requireContext()).getMonthTotal(year, month, Transaction.TYPE_EXPENSE);
        double income = TransactionDbHelper.getInstance(requireContext()).getMonthTotal(year, month, Transaction.TYPE_INCOME);
        double budget = prefs.getMonthlyBudget();

        ((TextView) getView().findViewById(R.id.text_month)).setText((month + 1) + "月");
        ((TextView) getView().findViewById(R.id.text_expense)).setText(money(expense));
        ((TextView) getView().findViewById(R.id.text_income)).setText(money(income));
        ((TextView) getView().findViewById(R.id.text_balance)).setText(money(income - expense));
        ((TextView) getView().findViewById(R.id.text_budget)).setText(money(expense) + " / " + money(budget));
        int progress = budget > 0 ? (int) Math.min(100, expense / budget * 100) : 0;
        ((LinearProgressIndicator) getView().findViewById(R.id.progress_budget)).setProgress(progress);
        ((TextView) getView().findViewById(R.id.text_budget_foot)).setText("本月预算使用 " + progress + "%");

        Collector collector = Collector.getInstance(requireContext());
        boolean smsActive = prefs.isSmsEnabled() && collector.hasSmsPermission();
        boolean notificationActive = prefs.isNotificationEnabled() && collector.hasNotificationAccess();
        String status = smsActive || notificationActive ? "自动采集已开启" : "自动采集未开启";
        ((TextView) getView().findViewById(R.id.text_collector_status)).setText(status);

        List<Transaction> recent = TransactionDbHelper.getInstance(requireContext()).getRecent(20);
        adapter.submitList(recent);
        getView().findViewById(R.id.text_empty).setVisibility(recent.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private String money(double value) {
        return String.format(java.util.Locale.CHINA, "¥%,.2f", value);
    }
}
