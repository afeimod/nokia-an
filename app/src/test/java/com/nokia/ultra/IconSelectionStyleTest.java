package com.nokia.ultra;

import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class IconSelectionStyleTest {
  @Test
  public void everyThemeHasItsOwnBackgroundAndReadableSelectedCaption() {
    Set<Integer> backgrounds = new HashSet<>();
    for (int theme = 0; theme < ShellThemes.count(); theme++) {
      assertTrue(backgrounds.add(IconSelectionStyle.top(theme)));
      assertEquals(ShellThemes.ink(theme), IconSelectionStyle.foreground(theme));
      int first = IconSelectionStyle.top(theme), last = IconSelectionStyle.bottom(theme);
      assertEquals(255, first >>> 24);
      assertEquals(255, last >>> 24);
      assertEquals(255, IconSelectionStyle.border(theme) >>> 24);
      for (int sample = 0; sample <= 100; sample++) {
        int color = mix(first, last, sample / 100.0);
        assertTrue(
            "Selected caption contrast in theme " + theme,
            contrast(IconSelectionStyle.foreground(theme), color) >= 4.5);
      }
    }
    assertEquals(ShellThemes.count(), backgrounds.size());
  }

  @Test
  public void fullTileCoversImageAndCaptionInGridAndStandbyLayouts() {
    for (float[] dimensions : new float[][] {{117, 84}, {58, 61}}) {
      float w = dimensions[0], h = dimensions[1];
      float previousArea = 0f;
      for (int frame = 0; frame <= 100; frame++) {
        float[] b = IconSelectionStyle.bounds(w, h, frame / 100f);
        assertTrue(b[0] >= 0 && b[1] >= 0 && b[2] <= w && b[3] <= h);
        assertEquals(w, b[0] + b[2], .0001f);
        assertEquals(h, b[1] + b[3], .0001f);
        assertTrue("Full background height, never a baseline", b[3] - b[1] > h * .84f);
        assertTrue(b[2] - b[0] > w * .80f);
        float area = (b[2] - b[0]) * (b[3] - b[1]);
        assertTrue(area >= previousArea);
        previousArea = area;
      }
    }
  }

  @Test
  public void invalidSavedThemeUsesDefaultColors() {
    for (int invalid : new int[] {-1, Integer.MIN_VALUE, ShellThemes.count(), Integer.MAX_VALUE}) {
      assertEquals(IconSelectionStyle.top(0), IconSelectionStyle.top(invalid));
      assertEquals(IconSelectionStyle.bottom(0), IconSelectionStyle.bottom(invalid));
      assertEquals(IconSelectionStyle.border(0), IconSelectionStyle.border(invalid));
      assertEquals(IconSelectionStyle.foreground(0), IconSelectionStyle.foreground(invalid));
    }
  }

  @Test
  public void malformedGeometryAndAnimationProgressStayBounded() {
    for (float value : new float[] {-1, 0, Float.NaN, Float.POSITIVE_INFINITY}) {
      assertArrayEquals(new float[] {0, 0, 0, 0}, IconSelectionStyle.bounds(value, 84, .5f), 0f);
      assertArrayEquals(new float[] {0, 0, 0, 0}, IconSelectionStyle.bounds(117, value, .5f), 0f);
    }
    assertArrayEquals(
        IconSelectionStyle.bounds(117, 84, 0), IconSelectionStyle.bounds(117, 84, Float.NaN), 0f);
    assertArrayEquals(
        IconSelectionStyle.bounds(117, 84, 0), IconSelectionStyle.bounds(117, 84, -1), 0f);
    assertArrayEquals(
        IconSelectionStyle.bounds(117, 84, 1), IconSelectionStyle.bounds(117, 84, 2), 0f);
    float[] tiny = IconSelectionStyle.bounds(1, 1, 1);
    assertTrue(tiny[0] >= 0 && tiny[1] >= 0 && tiny[2] <= 1 && tiny[3] <= 1);
    assertTrue(IconSelectionStyle.ENTER_MILLIS > 0);
    assertTrue(IconSelectionStyle.SHIMMER_MILLIS > IconSelectionStyle.ENTER_MILLIS);
  }

  @Test
  public void fastNavigationRemovesOldBackgroundAndRejectsItsShimmerFrames() {
    SelectionState first = new SelectionState(), next = new SelectionState();
    long oldFrame = first.select(true);
    first.select(false);
    long currentFrame = next.select(true);
    assertEquals(0, first.highlightProgress(1), 0f);
    assertFalse(first.acceptsAnimation(oldFrame));
    assertTrue(next.highlightProgress(0) > 0);
    assertTrue(next.acceptsAnimation(currentFrame));
    next.detach();
    assertFalse(next.acceptsAnimation(currentFrame));
  }

  private static int mix(int a, int b, double amount) {
    int color = 0xff000000;
    for (int shift = 0; shift <= 16; shift += 8) {
      int first = (a >>> shift) & 255, last = (b >>> shift) & 255;
      color |= ((int) Math.round(first + (last - first) * amount)) << shift;
    }
    return color;
  }

  private static double contrast(int first, int last) {
    double a = luminance(first), b = luminance(last);
    return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
  }

  private static double luminance(int color) {
    double total = 0;
    double[] weights = {.2126, .7152, .0722};
    for (int i = 0; i < 3; i++) {
      double value = ((color >>> (16 - i * 8)) & 255) / 255.0;
      total +=
          weights[i] * (value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4));
    }
    return total;
  }
}
