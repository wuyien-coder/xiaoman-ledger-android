package com.xiaoman.ledger.agent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Keyword-to-category rules persisted in the {@code category_rules} table. */
public final class CategoryRules {
    public static final String ANNOTATION = "已按你的习惯分类";

    private final LedgerStore store;

    public CategoryRules(LedgerStore store) {
        this.store = store == null ? new LedgerStore() {
            @Override public List<com.xiaoman.ledger.data.Transaction> queryAll() { return new ArrayList<>(); }
            @Override public boolean insert(com.xiaoman.ledger.data.Transaction transaction) { return false; }
            @Override public boolean updateCategory(long id, String category) { return false; }
            @Override public List<com.xiaoman.ledger.data.Transaction> findByMerchant(String merchant) { return new ArrayList<>(); }
            @Override public List<String[]> listRules() { return new ArrayList<>(); }
            @Override public void upsertRule(String merchant, String category) { }
            @Override public boolean deleteRule(String merchant) { return false; }
        } : store;
    }

    /** A learned rule for one merchant. */
    public static final class Rule {
        private final String merchant;
        private final String category;
        private final long updatedAt;

        public Rule(String merchant, String category, long updatedAt) {
            this.merchant = merchant == null ? "" : merchant;
            this.category = category == null ? "" : category;
            this.updatedAt = updatedAt;
        }

        public String getMerchant() { return merchant; }
        public String getCategory() { return category; }
        public long getUpdatedAt() { return updatedAt; }
    }

    /** Applies the most specific learned rule; returns the default when none matches. */
    public String apply(String type, String merchant, String defaultCategory) {
        String fallback = defaultCategory == null ? "其他" : defaultCategory;
        if (merchant == null || merchant.trim().isEmpty()) return fallback;
        String target = normalize(merchant);
        List<Rule> rules = list();
        rules.sort(Comparator.comparingInt((Rule rule) -> normalize(rule.getMerchant()).length()).reversed());
        for (Rule rule : rules) {
            String key = normalize(rule.getMerchant());
            if (key.isEmpty()) continue;
            if (target.equals(key) || (key.length() >= 2 && target.contains(key))
                    || (target.length() >= 2 && key.contains(target))) {
                return rule.getCategory();
            }
        }
        return fallback;
    }

    public boolean learn(String merchant, String category) {
        if (merchant == null || merchant.trim().isEmpty() || category == null || category.trim().isEmpty()) {
            return false;
        }
        store.upsertRule(merchant.trim(), category.trim());
        return true;
    }

    public List<Rule> list() {
        List<Rule> result = new ArrayList<>();
        for (String[] row : store.listRules()) {
            if (row == null || row.length < 2) continue;
            long updatedAt = row.length >= 3 ? parseLong(row[2]) : 0L;
            result.add(new Rule(row[0], row[1], updatedAt));
        }
        return result;
    }

    /** Forgets a learned rule, used by the one-tap revert action. */
    public boolean forget(String merchant) {
        return store.deleteRule(merchant);
    }

    public boolean hasRuleFor(String merchant) {
        String target = normalize(merchant);
        for (Rule rule : list()) {
            if (target.equals(normalize(rule.getMerchant()))) return true;
        }
        return false;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            return 0L;
        }
    }
}
