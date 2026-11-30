package com.xiaoman.ledger.collect;

import com.xiaoman.ledger.data.Transaction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BillParser {
    public static final List<String> EXPENSE_CATEGORIES = Arrays.asList(
            "餐饮", "购物", "交通", "居住", "娱乐", "医疗", "学习", "其他");
    public static final List<String> INCOME_CATEGORIES = Arrays.asList(
            "工资", "奖金", "理财", "其他收入");

    private static final Pattern[] AMOUNT_PATTERNS = {
            Pattern.compile("(?:交易金额|支付金额|付款金额|消费金额|支出金额|收入金额|收款金额|入账金额|退款金额|金额)\\s*[：:]?\\s*[¥￥]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("[¥￥]\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元", Pattern.CASE_INSENSITIVE)
    };

    private static final Pattern[] MERCHANT_PATTERNS = {
            Pattern.compile("(?:收款方|收款人|交易对方|对方账户|对方|商户名称|商户|商家|付款方|收款账户|消费商户)\\s*[：:]\\s*([^\\n，,；;。]+)"),
            Pattern.compile("向\\s*([^\\s，,；;。]+)\\s*(?:付款|转账|支付)"),
            Pattern.compile("在\\s*([^\\s，,；;。]+)\\s*(?:消费|支付|付款)")
    };

    private BillParser() { }

    public static Transaction parse(String rawText, String source, long timestamp) {
        if (rawText == null) return null;
        String text = rawText.replace('\u00a0', ' ').trim();
        if (text.isEmpty() || text.contains("验证码") || text.contains("校验码") || text.contains("动态码")) return null;
        if (!(text.contains("支付") || text.contains("付款") || text.contains("消费") || text.contains("支出")
                || text.contains("扣款") || text.contains("收款") || text.contains("入账") || text.contains("收入")
                || text.contains("退款") || text.contains("退回") || text.contains("转账") || text.contains("工资")
                || text.contains("奖金") || text.contains("账单"))) return null;

        Double amount = extractAmount(text);
        if (amount == null || amount <= 0 || amount > 100_000_000) return null;

        boolean refund = text.contains("退款") || text.contains("退回");
        boolean expenseSignal = text.contains("支出") || text.contains("付款") || text.contains("消费")
                || text.contains("扣款") || text.contains("支付成功") || text.contains("付款成功");
        boolean incomeSignal = text.contains("收款成功") || text.contains("已收款") || text.contains("入账")
                || text.contains("收入") || text.contains("工资") || text.contains("奖金")
                || text.contains("利息") || text.contains("返现");
        // A bare transfer notification has no reliable direction; do not guess its ledger type.\n        if (text.contains("转账") && !expenseSignal && !incomeSignal) return null;\n        boolean income = refund || (!expenseSignal && incomeSignal);
        String type = income ? Transaction.TYPE_INCOME : Transaction.TYPE_EXPENSE;
        String merchant = extractMerchant(text, source);
        String category = categorize(text, merchant, type);
        return new Transaction(amount, type, merchant, category, timestamp, source,
                "pending:" + source + ":" + timestamp, sourceAccount(source), "");
    }

    private static Double extractAmount(String text) {
        for (Pattern pattern : AMOUNT_PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                try {
                    return Double.parseDouble(matcher.group(1).replace(",", ""));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String extractMerchant(String text, String source) {
        for (Pattern pattern : MERCHANT_PATTERNS) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                String merchant = cleanMerchant(matcher.group(1));
                if (!merchant.isEmpty()) return merchant;
            }
        }
        return sourceAccount(source);
    }

    private static String cleanMerchant(String value) {
        String merchant = value.replaceAll("[【\\[（(]", "")
                .replaceAll("[】\\])）]", "")
                .split("\\s+(?=(?:付款|支付|交易|金额|时间|订单|余额|账户|收款|入账|退款))")[0]
                .replaceAll("(?:成功|通知|账单|支付|付款|收款|转账|消费|支出|收入|人民币|CNY|RMB)+$", "")
                .replaceAll("[，,；;。\\s]+$", "")
                .trim();
        return merchant.length() > 30 ? merchant.substring(0, 30) : merchant;
    }

    private static String categorize(String text, String merchant, String type) {
        String content = text + " " + merchant;
        if (Transaction.TYPE_INCOME.equals(type)) {
            if (content.contains("工资") || content.contains("薪资")) return "工资";
            if (content.contains("奖金") || content.contains("奖励")) return "奖金";
            if (content.contains("利息") || content.contains("基金") || content.contains("理财")) return "理财";
            return "其他收入";
        }
        if (containsAny(content, "餐饮", "饭店", "餐厅", "咖啡", "奶茶", "轻食", "早餐", "午餐", "晚餐", "外卖", "美团", "饿了么", "肯德基", "麦当劳", "星巴克")) return "餐饮";
        if (containsAny(content, "地铁", "公交", "打车", "滴滴", "出行", "铁路", "12306", "加油", "停车", "高速")) return "交通";
        if (containsAny(content, "淘宝", "天猫", "京东", "拼多多", "购物", "超市", "商场", "便利店")) return "购物";
        if (containsAny(content, "房租", "物业", "水电", "燃气", "电费", "水费")) return "居住";
        if (containsAny(content, "电影", "游戏", "音乐", "视频", "爱奇艺", "腾讯视频", "旅游", "景点")) return "娱乐";
        if (containsAny(content, "医院", "药店", "医疗", "挂号", "体检")) return "医疗";
        if (containsAny(content, "教育", "学校", "学费", "课程", "图书", "书店")) return "学习";
        return "其他";
    }

    private static boolean containsAny(String content, String... words) {
        for (String word : words) {
            if (content.contains(word)) return true;
        }
        return false;
    }

    public static String sourceAccount(String source) {
        if (Transaction.SOURCE_NOTIFICATION.equals(source)) return "支付通知";
        if (Transaction.SOURCE_SMS.equals(source)) return "短信账单";
        return "手动记账";
    }

    public static List<String> categoriesFor(String type) {
        return Transaction.TYPE_INCOME.equals(type) ? INCOME_CATEGORIES : EXPENSE_CATEGORIES;
    }
}
