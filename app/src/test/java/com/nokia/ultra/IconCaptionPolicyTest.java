package com.nokia.ultra;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class IconCaptionPolicyTest {
  @Test
  public void onlySelectedCaptionsThatOverflowScroll() {
    assertTrue(IconCaptionPolicy.shouldScroll(true, true, 101f, 100f));
    assertFalse(IconCaptionPolicy.shouldScroll(true, false, 101f, 100f));
    assertFalse(IconCaptionPolicy.shouldScroll(true, true, 100f, 100f));
  }

  @Test
  public void invalidDimensionsDoNotStartAnimation() {
    assertFalse(IconCaptionPolicy.shouldScroll(false, true, 200f, 100f));
    assertFalse(IconCaptionPolicy.shouldScroll(true, true, Float.NaN, 100f));
    assertFalse(IconCaptionPolicy.shouldScroll(true, true, 200f, 0f));
  }
}
