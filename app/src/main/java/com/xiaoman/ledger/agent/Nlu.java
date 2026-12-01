package com.xiaoman.ledger.agent;

import com.xiaoman.ledger.collect.BillParser;
import com.xiaoman.ledger.data.Transaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic Chinese rule-based NLU. No Android and no network dependency
 * so it can be exercised by plain JVM unit tests.
 */
public final class Nlu {
    public static final String PERIOD_THIS_MONTH = "THIS_MONTH";
    public static final String PERIOD_LAST_MONTH = "LAST_MONTH";
    public static final String PERIOD_LAST_3M = "LAST_3M";
    public static final String PERIOD_LAST_6M = "LAST_6M";
    public static final String PERIOD_THIS_YEAR = "THIS_YEAR";
    public static final String PERIOD_ALL = "ALL";

    public static final String METRIC_TREND = "TREND";
    public static final String METRIC_SHARE = "SHARE";
    public static final String METRIC_TOTAL = "TOTAL";
    public static final String METRIC_AVERAGE = "AVERAGE";

    public static final String ALL = "ALL";

    /** Result of one utterance. {@code amount} and merchant are local-only. */
    public static final class Result {
        private final AgentIntent intent;
        private final Map<String, String> slots;
        private final Double amount;
        private final String merchantHint;
        private final String rawText;

        private Result(AgentIntent intent, Map<String, String> slots, Double amount,
                       String merchantHint, String rawText) {
            this.intent = intent;
            this.slots = Collections.unmodifiableMap(slots);
            this.amount = amount;
            this.merchantHint = merchantHint == null ? "" : merchantHint;
            this.rawText = rawText == null ? "" : rawText;
        }

        public AgentIntent getIntent() { return intent; }
        public Map<String, String> getSlots() { return slots; }
        public Double getAmount() { return amount; }
        public String getMerchantHint() { return merchantHint; }
        public String getRawText() { return rawText; }
    }

    private static final Pattern AMOUNT = Pattern.compile(
            "(?:¥|￥)?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*(?:元|块钱|块)?");
    private static final Pattern[] PERIOD_PATTERNS = {
            Pattern.compile("近半年|最近半年|过去半年|半年|六个月|6个月"),
            Pattern.compile("近三个月|最近三个月|过去三个月|三个月|3个月"),
            Pattern.compile("上个月|上月"),
            Pattern.compile("这个月|本月|当月|近一个月|最近一个月"),
            Pattern.compile("今年|本年度"),
            Pattern.compile("所有|全部|历来|从开始|一直")
    };
    private static final String[] PERIOD_VALUES = {
            PERIOD_LAST_6M, PERIOD_LAST_3M, PERIOD_LAST_MONTH,
            PERIOD_THIS_MONTH, PERIOD_THIS_YEAR, PERIOD_ALL
    };
    private static final Pattern MERCHANT = Pattern.compile(
            "(?:商户|收款方|商家|店名)[：:]?\\s*([\\u4e00-\\u9fa5A-Za-z0-9]{2,20})");
    private static final Pattern MERCHANT_ACTION = Pattern.compile(
            "(?:在|向|给)\\s*([\\u4e00-\\u9fa5A-Za-z0-9]{2,16})\\s*(?:消费|付款|支付|花了|转账|买了|充值)");
    private static final Map<String, String[]> CATEGORY_KEYWORDS = new LinkedHashMap<>();

    static {
        CATEGORY_KEYWORDS.put("餐饮", new String[]{"餐饮", "饭店", "餐厅", "咖啡", "奶茶", "早餐", "午餐", "晚餐", "外卖", "美团", "饿了么", "星巴克", "肯德基", "麦当劳"});
        CATEGORY_KEYWORDS.put("购物", new String[]{"购物", "淘宝", "天猫", "京东", "拼多多", "超市", "商场", "便利店"});
        CATEGORY_KEYWORDS.put("交通", new String[]{"交通", "地铁", "公交", "打车", "滴滴", "出行", "铁路", "加油", "停车", "高速"});
        CATEGORY_KEYWORDS.put("居住", new String[]{"居住", "房租", "物业", "水电", "燃气", "电费", "水费"});
        CATEGORY_KEYWORDS.put("娱乐", new String[]{"娱乐", "电影", "游戏", "音乐", "视频", "旅游", "景点"});
        CATEGORY_KEYWORDS.put("医疗", new String[]{"医疗", "医院", "药店", "挂号", "体检"});
        CATEGORY_KEYWORDS.put("学习", new String[]{"学习", "教育", "学校", "学费", "课程", "图书", "书店"});
        CATEGORY_KEYWORDS.put("工资", new String[]{"工资", "薪资"});
        CATEGORY_KEYWORDS.put("奖金", new String[]{"奖金", "奖励"});
        CATEGORY_KEYWORDS.put("理财", new String[]{"理财", "利息", "基金"});
    }

    private Nlu() { }

    public static Result parse(String rawText) {
        String text = rawText == null ? "" : rawText.replace('\u00a0', ' ').trim();
        Map<String, String> slots = new LinkedHashMap<>();
        slots.put(SlotKeys.LOCALE, "zh-CN");
        slots.put(SlotKeys.PERIOD, PERIOD_THIS_MONTH);
        slots.put(SlotKeys.TYPE, Transaction.TYPE_EXPENSE);
        slots.put(SlotKeys.CATEGORY, ALL);

        if (text.isEmpty() || containsAny(text, "验证码", "校验码", "动态码")) {
            return new Result(AgentIntent.UNKNOWN, slots, null, "", text);
        }

        AgentIntent intent = detectIntent(text);
        String period = detectPeriod(text);
        slots.put(SlotKeys.PERIOD, period);
        String type = detectType(text);
        slots.put(SlotKeys.TYPE, type);

        String merchant = detectMerchant(text);
        String category = detectCategory(text, type);
        if (!ALL.equals(category)) slots.put(SlotKeys.CATEGORY, category);

        String cleaned = stripPeriods(text);
        Double amount = extractAmount(cleaned);
        if (intent == AgentIntent.ADD && amount == null) intent = AgentIntent.CHAT;

        slots.put(SlotKeys.METRIC, detectMetric(text, intent));
        slots.put(SlotKeys.CHART_TYPE, detectChartType(text));
        slots.put(SlotKeys.DIMENSION, detectDimension(text));
        slots.put(SlotKeys.AGGREGATION, containsAny(text, "平均", "均值", "均价") ? "avg" : "sum");

        return new Result(intent, slots, amount, merchant, text);
    }

    private static AgentIntent detectIntent(String text) {
        if (containsAny(text, "改分类", "分类改成", "归到", "归类", "分类改为", "改成分类",
                "改成", "改为", "归为", "换成分类")) {
            return AgentIntent.CORRECT_CATEGORY;
        }
        boolean moneySignal = extractAmount(stripPeriods(text)) != null;
        boolean addSignal = containsAny(text, "记一笔", "记下", "花了", "花掉", "支出", "付了", "买了",
                "消费了", "收到", "收入", "入账", "转账给", "报销");
        if (moneySignal && addSignal) return AgentIntent.ADD;
        if (containsAny(text, "图表", "画个图", "看看图", "趋势图", "饼图", "柱状图", "折线图", "统计图")) {
            return AgentIntent.CHART;
        }
        if (containsAny(text, "分析", "解读", "建议", "为什么", "原因", "怎么样", "情况", "复盘", "展望")) {
            return AgentIntent.ANALYSIS;
        }
        if (containsAny(text, "多少", "查", "明细", "清单", "总额", "汇总", "有哪几笔", "账单")) {
            return AgentIntent.QUERY;
        }
        return AgentIntent.CHAT;
    }

    private static String detectPeriod(String text) {
        for (int i = 0; i < PERIOD_PATTERNS.length; i++) {
            if (PERIOD_PATTERNS[i].matcher(text).find()) return PERIOD_VALUES[i];
        }
        return PERIOD_THIS_MONTH;
    }

    private static String stripPeriods(String text) {
        String result = text;
        for (Pattern pattern : PERIOD_PATTERNS) {
            result = pattern.matcher(result).replaceAll(" ");
        }
        return result;
    }

    private static String detectType(String text) {
        if (containsAny(text, "收入", "收到", "入账", "工资", "奖金", "理财", "退款", "收款")) {
            return Transaction.TYPE_INCOME;
        }
        return Transaction.TYPE_EXPENSE;
    }

    private static String detectCategory(String text, String type) {
        String[] keys = CATEGORY_KEYWORDS.keySet().toArray(new String[0]);
        for (String category : keys) {
            boolean incomeCategory = BillParser.INCOME_CATEGORIES.contains(category);
            if (Transaction.TYPE_INCOME.equals(type) != incomeCategory) continue;
            for (String keyword : CATEGORY_KEYWORDS.get(category)) {
                if (text.contains(keyword)) return category;
            }
        }
        return ALL;
    }

    private static String detectMetric(String text, AgentIntent intent) {
        if (containsAny(text, "占比", "结构", "构成", "比例")) return METRIC_SHARE;
        if (containsAny(text, "平均", "均值", "均价")) return METRIC_AVERAGE;
        if (containsAny(text, "趋势", "走势", "变化", "增长")) return METRIC_TREND;
        if (intent == AgentIntent.CHART) return METRIC_TREND;
        if (intent == AgentIntent.ANALYSIS) return METRIC_TREND;
        return METRIC_TOTAL;
    }

    private static String detectChartType(String text) {
        if (containsAny(text, "饼图", "占比", "环形")) return "pie";
        if (containsAny(text, "柱状", "条形", "对比")) return "bar";
        return "line";
    }

    private static String detectDimension(String text) {
        if (containsAny(text, "按天", "每日", "每天", "日趋势")) return "day";
        if (containsAny(text, "按分类", "分类对比", "类别")) return "category";
        return "month";
    }

    private static String detectMerchant(String text) {
        Matcher matcher = MERCHANT.matcher(text);
        if (matcher.find()) return matcher.group(1);
        matcher = MERCHANT_ACTION.matcher(text);
        if (matcher.find()) return matcher.group(1);
        return "";
    }

    private static Double extractAmount(String text) {
        if (text == null) return null;
        Matcher matcher = AMOUNT.matcher(text);
        while (matcher.find()) {
            try {
                double value = Double.parseDouble(matcher.group(1).replace(",", ""));
                if (value > 0 && value <= 100_000_000) return value;
            } catch (NumberFormatException ignored) {
                // Try the next numeric candidate.
            }
        }
        return null;
    }

    private static boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }
}
