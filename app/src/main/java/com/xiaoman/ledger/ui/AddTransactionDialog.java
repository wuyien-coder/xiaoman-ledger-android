package com.xiaoman.ledger.ui;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDialogFragment;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.xiaoman.ledger.R;
import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;
import com.xiaoman.ledger.data.TransactionDbHelper;

import java.util.List;
import java.util.UUID;

public class AddTransactionDialog extends AppCompatDialogFragment {
    public interface OnSaved {
        void onSaved();
    }

    private OnSaved callback;
    private String type = Transaction.TYPE_EXPENSE;

    public AddTransactionDialog() { }

    @Override
    public void onAttach(@NonNull android.content.Context context) {
        super.onAttach(context);
        callback = (OnSaved) context;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_transaction, null);
        TextInputEditText amountInput = view.findViewById(R.id.edit_amount);
        TextInputEditText merchantInput = view.findViewById(R.id.edit_merchant);
        Spinner categorySpinner = view.findViewById(R.id.spinner_category);
        MaterialButtonToggleGroup typeToggle = view.findViewById(R.id.toggle_type);
        MaterialButton saveButton = view.findViewById(R.id.button_save);
        MaterialButton cancelButton = view.findViewById(R.id.button_cancel);

        typeToggle.check(R.id.type_expense);
        updateCategories(categorySpinner, type);
        typeToggle.addOnButtonCheckedListener((group, checkedId, checked) -> {
            if (!checked) return;
            type = checkedId == R.id.type_income ? Transaction.TYPE_INCOME : Transaction.TYPE_EXPENSE;
            updateCategories(categorySpinner, type);
        });

        saveButton.setOnClickListener(action -> {
            double amount;
            try {
                amount = Double.parseDouble(amountInput.getText().toString().trim());
            } catch (NumberFormatException exception) {
                Toast.makeText(requireContext(), "请输入有效金额", Toast.LENGTH_SHORT).show();
                return;
            }
            if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0 || amount > 100_000_000) {
                Toast.makeText(requireContext(), "金额需大于 0 且不超过 1 亿元", Toast.LENGTH_SHORT).show();
                return;
            }
            String category = (String) categorySpinner.getSelectedItem();
            String merchant = merchantInput.getText().toString().trim();
            if (merchant.isEmpty()) merchant = category;
            Transaction transaction = new Transaction(amount, type, merchant, category,
                    System.currentTimeMillis(), Transaction.SOURCE_MANUAL, "manual:" + UUID.randomUUID(),
                    BillParser.sourceAccount(Transaction.SOURCE_MANUAL), "");
            boolean inserted = TransactionDbHelper.getInstance(requireContext()).insert(transaction);
            if (inserted) {
                callback.onSaved();
                dismiss();
            } else {
                Toast.makeText(requireContext(), "保存失败，请重试", Toast.LENGTH_SHORT).show();
            }
        });
        cancelButton.setOnClickListener(action -> dismiss());

        return new MaterialAlertDialogBuilder(requireContext())
                .setView(view)
                .create();
    }

    private void updateCategories(Spinner spinner, String selectedType) {
        List<String> categories = BillParser.categoriesFor(selectedType);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, categories);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }
}
