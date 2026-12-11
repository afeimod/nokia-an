package com.nokia.ultra.wie;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class WieTickPolicyTest {
    @Test public void matchesReferenceHostBudgetHintAndInputRules() {
        assertEquals(-1, WieTickPolicy.nextDelayMs(19, false, -1));
        assertEquals(-1, WieTickPolicy.nextDelayMs(20, false, 100));
        assertEquals(-1, WieTickPolicy.nextDelayMs(1, true, 100));
        assertEquals(4, WieTickPolicy.nextDelayMs(0, false, -1));
        assertEquals(0, WieTickPolicy.nextDelayMs(0, false, 0));
        assertEquals(7, WieTickPolicy.nextDelayMs(3, false, 7));
        assertEquals(16, WieTickPolicy.nextDelayMs(3, false, 100));
    }
}
