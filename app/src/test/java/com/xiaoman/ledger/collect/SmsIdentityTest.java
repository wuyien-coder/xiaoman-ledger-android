package com.xiaoman.ledger.collect;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class SmsIdentityTest {
    @Test
    public void sameMessageHasSameIdentityAcrossCollectionPaths() {
        String live = SmsIdentity.stableKey(123456L, "招商银行 支出 32.50元 星巴克");
        String scan = SmsIdentity.stableKey(123456L, "招商银行 支出 32.50元 星巴克");
        assertEquals(live, scan);
    }

    @Test
    public void differentMessagesHaveDifferentIdentities() {
        assertNotEquals(SmsIdentity.stableKey(123456L, "消费 32.50元"),
                SmsIdentity.stableKey(123456L, "消费 35.50元"));
    }

    @Test
    public void differentTimestampsHaveDifferentIdentities() {
        assertNotEquals(SmsIdentity.stableKey(123456L, "消费 32.50元"),
                SmsIdentity.stableKey(123457L, "消费 32.50元"));
    }
}
