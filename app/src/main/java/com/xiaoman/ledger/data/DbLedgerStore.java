package com.xiaoman.ledger.data;

import com.xiaoman.ledger.agent.LedgerStore;

import java.util.ArrayList;
import java.util.List;

/** SQLite implementation of the agent's storage abstraction. */
public final class DbLedgerStore implements LedgerStore {
    private final TransactionDbHelper helper;

    public DbLedgerStore(TransactionDbHelper helper) {
        this.helper = helper;
    }

    @Override
    public List<Transaction> queryAll() {
        return helper.query("all", "");
    }

    @Override
    public boolean insert(Transaction transaction) {
        return helper.insert(transaction);
    }

    @Override
    public boolean updateCategory(long id, String category) {
        return helper.updateCategory(id, category);
    }

    @Override
    public List<Transaction> findByMerchant(String merchant) {
        return helper.findByMerchant(merchant);
    }

    @Override
    public List<String[]> listRules() {
        return helper.listCategoryRules();
    }

    @Override
    public void upsertRule(String merchant, String category) {
        helper.upsertCategoryRule(merchant, category);
    }

    @Override
    public boolean deleteRule(String merchant) {
        return helper.deleteCategoryRule(merchant);
    }
}
