package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class LcdTextPolicyTest {
  @Test
  public void largeFallbackFontFitsBothCalendarBandsInPortraitAndLandscape() {
    for (float rowHeight : new float[] {39.6f, 29f}) {
      for (float[] band :
          new float[][] {{19, 25, 31, rowHeight * .6f - 1}, {11, 40, 19, rowHeight * .4f - 1}}) {
        float size = LcdTextPolicy.fit(band[0], band[1], band[2], 46, band[3]);
        assertTrue(size <= band[0]);
        assertTrue(band[2] * size / band[0] <= band[3] + .001f);
      }
    }
  }

  @Test
  public void longFestivalLabelFitsWidthWithoutChangingOtherTextBand() {
    float lunar = LcdTextPolicy.fit(11, 77, 13, 46, 15);
    assertTrue(77 * lunar / 11 <= 46.001f);
    assertEquals(19, LcdTextPolicy.fit(19, 22, 23, 46, 25), 0);
  }

  @Test
  public void shortNormalTextDoesNotGrowWhenSpaceIncreases() {
    assertEquals(11, LcdTextPolicy.fit(11, 22, 13, 100, 30), 0);
    assertEquals(19, LcdTextPolicy.fit(19, 28, 22, 50, 24), 0);
  }

  @Test
  public void zeroOrMalformedRequestedSizeCannotBecomeNaN() {
    for (float value : new float[] {0, -1, Float.NaN, Float.POSITIVE_INFINITY})
      assertEquals(1, LcdTextPolicy.fit(value, 12, 12, 20, 20), 0);
  }
}
