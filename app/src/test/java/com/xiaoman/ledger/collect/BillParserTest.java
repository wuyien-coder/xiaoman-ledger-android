package com.xiaoman.ledger.collect;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.xiaoman.ledger.data.Transaction;

import org.junit.Test;

public class BillParserTest {
    @Test
    public void parsesSmsExpense() {
        Transaction transaction = BillParser.parse(
                "【招商银行】您尾号1234的账户支出人民币32.50元，商户：星巴克。", Transaction.SOURCE_SMS, 1000L);
        assertNotNull(transaction);
        assertEquals(Transaction.TYPE_EXPENSE, transaction.getType());
        assertEquals(32.50, transaction.getAmount(), 0.001);
        assertEquals("餐饮", transaction.getCategory());
    }

    @Test
    public void parsesWechatExpenseWithoutTreatingPayeeAsIncome() {
        Transaction transaction = BillParser.parse(
                "微信支付 付款成功通知 收款方：午餐轻食 付款金额：¥88.50", Transaction.SOURCE_NOTIFICATION, 2000L);
        assertNotNull(transaction);
        assertEquals(Transaction.TYPE_EXPENSE, transaction.getType());
        assertEquals(88.50, transaction.getAmount(), 0.001);
        assertEquals("午餐轻食", transaction.getMerchant());
        assertEquals("餐饮", transaction.getCategory());
    }

    @Test
    public void parsesRefundAsIncome() {
        Transaction transaction = BillParser.parse(
                "支付宝 退款成功 退款金额：¥129.00 原商户：京东", Transaction.SOURCE_NOTIFICATION, 3000L);
        assertNotNull(transaction);
        assertEquals(Transaction.TYPE_INCOME, transaction.getType());
        assertEquals(129.00, transaction.getAmount(), 0.001);
    }

    @Test
    public void ignoresVerificationCode() {
        assertNull(BillParser.parse("【支付平台】验证码 123456，金额 99.00 元", Transaction.SOURCE_SMS, 4000L));
    }

    @Test
    public void ignoresMessageWithoutPaymentContext() {
        assertNull(BillParser.parse("您的账户余额为 1,234.56 元", Transaction.SOURCE_SMS, 5000L));
    }

    @Test
    public void ignoresTransferWithoutDirection() {
        assertNull(BillParser.parse("转账 ¥100.00", Transaction.SOURCE_SMS, 6000L));
    }
}
