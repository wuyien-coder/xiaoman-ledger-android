package com.xiaoman.ledger.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.xiaoman.ledger.MainActivity;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.util.List;

public class BillsFragment extends Fragment implements MainActivity.Refreshable {
    private TransactionAdapter adapter;
    private String filter = "all";
    private String search = "";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_bills, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        RecyclerView recycler = view.findViewById(R.id.recycler_bills);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new TransactionAdapter(transaction -> TransactionUi.showDetails(requireContext(), transaction, this::refreshData));
        recycler.setAdapter(adapter);

        TextInputEditText searchInput = view.findViewById(R.id.edit_search);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                search = s.toString();
                refreshData();
            }
            @Override public void afterTextChanged(Editable s) { }
        });

        MaterialButtonToggleGroup toggle = view.findViewById(R.id.toggle_filter);
        toggle.check(R.id.filter_all);
        toggle.addOnButtonCheckedListener((group, checkedId, checked) -> {
            if (!checked) return;
            if (checkedId == R.id.filter_expense) filter = Transaction.TYPE_EXPENSE;
            else if (checkedId == R.id.filter_income) filter = Transaction.TYPE_INCOME;
            else filter = "all";
            refreshData();
        });
        refreshData();
    }

    @Override
    public void refreshData() {
        if (getView() == null || adapter == null) return;
        Bundle args = getArguments();
        String effectiveType = args != null && args.getString("filter_type") != null
                ? args.getString("filter_type") : filter;
        String effectiveSearch = args != null && args.getString("filter_search") != null
                ? args.getString("filter_search") : search;
        String monthKey = args == null ? "" : args.getString("filter_month", "");
        List<Transaction> transactions;
        if (monthKey != null && monthKey.length() >= 7) {
            try {
                int year = Integer.parseInt(monthKey.substring(0, 4));
                int month = Integer.parseInt(monthKey.substring(5, 7)) - 1;
                transactions = TransactionDbHelper.getInstance(requireContext()).getMonth(year, month);
                List<Transaction> matched = new java.util.ArrayList<>();
                for (Transaction transaction : transactions) {
                    if (!"all".equals(effectiveType) && !effectiveType.equals(transaction.getType())) continue;
                    String needle = effectiveSearch == null ? "" : effectiveSearch.trim();
                    if (!needle.isEmpty() && !(contains(transaction.getMerchant(), needle)
                            || contains(transaction.getCategory(), needle)
                            || contains(transaction.getNote(), needle))) continue;
                    matched.add(transaction);
                }
                transactions = matched;
            } catch (NumberFormatException exception) {
                transactions = TransactionDbHelper.getInstance(requireContext()).query(effectiveType, effectiveSearch);
            }
        } else {
            transactions = TransactionDbHelper.getInstance(requireContext()).query(effectiveType, effectiveSearch);
        }
        adapter.submitList(transactions);
        getView().findViewById(R.id.text_bill_empty).setVisibility(transactions.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.contains(needle);
    }
}
