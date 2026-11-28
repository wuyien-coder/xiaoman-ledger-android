package com.xiaoman.ledger.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.xiaoman.ledger.R;
import com.xiaoman.ledger.data.Transaction;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TransactionAdapter extends RecyclerView.Adapter<TransactionAdapter.ViewHolder> {
    public interface OnTransactionClick {
        void onClick(Transaction transaction);
    }

    private final List<Transaction> items = new ArrayList<>();
    private final OnTransactionClick listener;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA);

    public TransactionAdapter(OnTransactionClick listener) {
        this.listener = listener;
    }

    public void submitList(List<Transaction> transactions) {
        items.clear();
        items.addAll(transactions);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_transaction, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Transaction transaction = items.get(position);
        holder.initial.setText(transaction.getCategory().substring(0, 1));
        holder.merchant.setText(transaction.getMerchant());
        holder.meta.setText(transaction.getCategory() + " · " + dateFormat.format(transaction.getTimestamp()));
        String sign = Transaction.TYPE_INCOME.equals(transaction.getType()) ? "+" : "-";
        holder.amount.setText(sign + "¥" + String.format(Locale.CHINA, "%.2f", transaction.getAmount()));
        holder.amount.setTextColor(holder.itemView.getContext().getColor(
                Transaction.TYPE_INCOME.equals(transaction.getType()) ? R.color.green_primary : R.color.ink));
        holder.itemView.setOnClickListener(view -> listener.onClick(transaction));
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView initial;
        final TextView merchant;
        final TextView meta;
        final TextView amount;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            initial = itemView.findViewById(R.id.text_category_initial);
            merchant = itemView.findViewById(R.id.text_merchant);
            meta = itemView.findViewById(R.id.text_meta);
            amount = itemView.findViewById(R.id.text_amount);
        }
    }
}
