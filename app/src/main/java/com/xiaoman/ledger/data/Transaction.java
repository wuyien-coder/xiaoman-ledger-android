package com.xiaoman.ledger.data;

public class Transaction {
    public static final String TYPE_EXPENSE = "expense";
    public static final String TYPE_INCOME = "income";
    public static final String SOURCE_SMS = "sms";
    public static final String SOURCE_NOTIFICATION = "notification";
    public static final String SOURCE_MANUAL = "manual";
    public static final String SOURCE_MANUAL_NL = "manual_nl";

    private long id;
    private double amount;
    private String type;
    private String merchant;
    private String category;
    private long timestamp;
    private String source;
    private String sourceKey;
    private String account;
    private String note;

    public Transaction(long id, double amount, String type, String merchant, String category,
                       long timestamp, String source, String sourceKey, String account, String note) {
        this.id = id;
        this.amount = amount;
        this.type = type;
        this.merchant = merchant;
        this.category = category;
        this.timestamp = timestamp;
        this.source = source;
        this.sourceKey = sourceKey;
        this.account = account;
        this.note = note;
    }

    public Transaction(double amount, String type, String merchant, String category,
                       long timestamp, String source, String sourceKey, String account, String note) {
        this(0, amount, type, merchant, category, timestamp, source, sourceKey, account, note);
    }

    public long getId() { return id; }
    public double getAmount() { return amount; }
    public String getType() { return type; }
    public String getMerchant() { return merchant; }
    public String getCategory() { return category; }
    public long getTimestamp() { return timestamp; }
    public String getSource() { return source; }
    public String getSourceKey() { return sourceKey; }
    public String getAccount() { return account; }
    public String getNote() { return note; }
}
