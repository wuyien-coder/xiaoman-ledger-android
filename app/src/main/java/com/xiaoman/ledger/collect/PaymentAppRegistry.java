package com.xiaoman.ledger.collect;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Explicit allow-list: only payment/commerce/banking apps are inspected for transaction-like notifications. */
public final class PaymentAppRegistry {
    private static final Set<String> PACKAGES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.eg.android.AlipayGphone",       // Alipay
            "com.tencent.mm",                   // WeChat
            "com.unionpay",                     // UnionPay (package may vary by release)
            "com.sankuai.meituan",               // Meituan
            "com.jingdong.app.mall",             // JD
            "com.jd.jdlite",
            "com.icbc",                         // ICBC (verify on device)
            "com.chinamworld.main",              // CCB / BOC variants; verify installed package
            "com.android.bankabc",               // ABC
            "com.cmbchina.ccd.pluto.cmbActivity",// CMB (may vary)
            "com.bankcomm.Bankcomm",             // Bank of Communications
            "com.cib.cibmb",                     // Industrial Bank
            "com.ecitic.bank.mobile",            // CITIC
            "com.pingan.paces.ccms",             // Ping An
            "cn.com.spdb.mobilebank.per",        // SPDB
            "com.psbc.mbank"                     // PSBC
    )));

    private PaymentAppRegistry() { }

    public static boolean supports(String packageName) {
        return packageName != null && PACKAGES.contains(packageName);
    }

    public static String label(String packageName) {
        if ("com.eg.android.AlipayGphone".equals(packageName)) return "支付宝";
        if ("com.tencent.mm".equals(packageName)) return "微信支付";
        if ("com.unionpay".equals(packageName)) return "云闪付";
        if ("com.sankuai.meituan".equals(packageName)) return "美团";
        if ("com.jingdong.app.mall".equals(packageName) || "com.jd.jdlite".equals(packageName)) return "京东";
        return "银行 App";
    }
}
