package com.nokia.ultra.wie;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class WieSpeedPolicyTest {
    @Test public void referencePresetsAndSliderValuesStayWithinSupportedRange() {
        assertEquals(1, WieSpeedPolicy.MIN_TENTHS);
        assertEquals(40, WieSpeedPolicy.MAX_TENTHS);
        assertEquals(10, WieSpeedPolicy.DEFAULT_TENTHS);
        assertEquals(0.5f, WieSpeedPolicy.toSpeed(5), 0f);
        assertEquals(1.0f, WieSpeedPolicy.toSpeed(10), 0f);
        assertEquals(1.5f, WieSpeedPolicy.toSpeed(15), 0f);
        assertEquals(4.0f, WieSpeedPolicy.toSpeed(40), 0f);
        assertEquals(10, WieSpeedPolicy.fromSpeed(Float.NaN));
    }

    @Test public void workBudgetBoundsAreMillisecondsAndPreserveReferenceDefault() {
        assertEquals(1, WieSpeedPolicy.normalizeWorkBudgetMs(-2));
        assertEquals(2, WieSpeedPolicy.normalizeWorkBudgetMs(2));
        assertEquals(5, WieSpeedPolicy.normalizeWorkBudgetMs(5));
        assertEquals(10, WieSpeedPolicy.normalizeWorkBudgetMs(10));
        assertEquals(20, WieSpeedPolicy.normalizeWorkBudgetMs(20));
        assertEquals(20, WieSpeedPolicy.normalizeWorkBudgetMs(200));
        assertEquals(20, WieSpeedPolicy.DEFAULT_WORK_BUDGET_MS);
    }
}
