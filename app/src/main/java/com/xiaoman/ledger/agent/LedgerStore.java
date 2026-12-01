package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.data.Transaction;

import java.util.List;

/**
 * Storage abstraction used by tools. Implemented by SQLite on Android and by
 * in-memory fakes in JVM unit tests; keeps the agent layer platform-neutral.
 */
public interface LedgerStore {
    List<Transaction> queryAll();

    boolean insert(Transaction transaction);

    boolean updateCategory(long id, String category);

    List<Transaction> findByMerchant(String merchant);

    /** Each entry contains exactly {merchant, category, updatedAt}. */
    List<String[]> listRules();

    void upsertRule(String merchant, String category);

    boolean deleteRule(String merchant);
}
