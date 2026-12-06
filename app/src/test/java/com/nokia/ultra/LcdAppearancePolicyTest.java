package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class LcdAppearancePolicyTest {
  @Test public void oldAppearanceIsDefault() {
    assertEquals(12, LcdAppearancePolicy.DEFAULT_RADIUS);
  }
  @Test public void corruptPreferencesAreClamped() {
    assertEquals(0, LcdAppearancePolicy.normalizeRadius(Integer.MIN_VALUE));
    assertEquals(80, LcdAppearancePolicy.normalizeRadius(Integer.MAX_VALUE));
  }
  @Test public void cornersNeverExceedHalfShortSide() {
    assertEquals(50f, LcdAppearancePolicy.radiusForBounds(80, 100, 200), 0f);
    assertEquals(50f, LcdAppearancePolicy.radiusForBounds(80, 200, 100), 0f);
    assertEquals(12f, LcdAppearancePolicy.radiusForBounds(12, 352, 416), 0f);
    assertEquals(0f, LcdAppearancePolicy.radiusForBounds(80, 0, 416), 0f);
    assertEquals(0f, LcdAppearancePolicy.radiusForBounds(-1, 352, 416), 0f);
  }
}
