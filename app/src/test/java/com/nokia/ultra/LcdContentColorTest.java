package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

/** Real RGB transformations tested without Android or rendering/screenshot assumptions. */
public class LcdContentColorTest {
  private static final float[] IDENTITY = {1, 0, 0, 0, 0, 0, 1, 0, 0, 0,
      0, 0, 1, 0, 0, 0, 0, 0, 1, 0};

  @Test public void legacyConfigurationAddsNoNewEffects() {
    LcdScreenFilter old = LcdScreenFilter.normalize(true, "custom", 100, 0, 0, 0, 0, 0, 0, 1);
    assertEquals(LcdScreenFilter.ORIGINAL, old.style);
    assertEquals(0, old.glassThickness); assertEquals(0, old.frost); assertEquals(0, old.noise);
    assertFalse(old.hasContentTransform()); assertFalse(old.isVisible());
    assertArrayEquals(IDENTITY, old.contentColorMatrix(), 0f);
    assertFalse(LcdScreenFilter.defaults().enabled);
  }

  @Test public void everyStyleIsExactIdentityWhenDisabledOrZero() {
    for (String style : LcdScreenFilter.styleIds()) {
      LcdScreenFilter config = LcdScreenFilter.preset("glass").withStyle(style);
      for (LcdScreenFilter off : new LcdScreenFilter[] {config.withEnabled(false),
          config.withControl(LcdScreenFilter.Control.STRENGTH, 0)}) {
        assertFalse(off.hasContentTransform()); assertFalse(off.isVisible());
        assertArrayEquals(IDENTITY, off.contentColorMatrix(), 0f);
        for (int color : new int[] {0, 0x7f29eec3, 0xffff0000, 0xff00ff00, 0xff0000ff, -1})
          assertEquals(color, LcdContentColor.transformArgb(color, off.contentColorMatrix()));
      }
    }
  }

  @Test public void grayscaleActuallyRemovesContentChroma() {
    int[] colors = {0xff000000, 0xffffffff, 0xffff0000, 0xff00ff00, 0xff0000ff,
        0xff0a8fff, 0x7f157c38};
    for (int color : colors) {
      int converted = LcdContentColor.transformArgb(color, LcdScreenFilter.GRAYSCALE, 100);
      assertEquals((converted >>> 16) & 255, (converted >>> 8) & 255);
      assertEquals((converted >>> 8) & 255, converted & 255);
      assertEquals(color >>> 24, converted >>> 24);
    }
    int red = LcdContentColor.transformArgb(0xffff0000, "grayscale", 100) & 255;
    int green = LcdContentColor.transformArgb(0xff00ff00, "grayscale", 100) & 255;
    int blue = LcdContentColor.transformArgb(0xff0000ff, "grayscale", 100) & 255;
    assertTrue(green > red); assertTrue(red > blue);
    float[] matrix = LcdContentColor.matrix("grayscale", 100);
    for (int channel = 0; channel < 3; channel++) {
      assertEquals(matrix[channel], matrix[5 + channel], 0f);
      assertEquals(matrix[channel], matrix[10 + channel], 0f);
    }
    for (int r = 0; r <= 255; r += 17) for (int g = 0; g <= 255; g += 17)
      for (int b = 0; b <= 255; b += 17) {
        int output = LcdContentColor.transformArgb(0xff000000 | (r << 16) | (g << 8) | b, matrix);
        assertEquals((output >>> 16) & 255, (output >>> 8) & 255);
        assertEquals((output >>> 8) & 255, output & 255);
      }
  }

  @Test public void lowColorReducesSaturationWhileKeepingLuminance() {
    for (int input : new int[] {0xffff0000, 0xff00ff00, 0xff0000ff, 0xff237af8}) {
      int output = LcdContentColor.transformArgb(input, "low-color", 100);
      assertTrue(chroma(output) < chroma(input));
      assertEquals(luminance(input), luminance(output), 1.0);
    }
    assertEquals(0xff888888, LcdContentColor.transformArgb(0xff888888, "low-color", 100));
  }

  @Test public void monochromePalettesMapBlackAndWhiteToPhysicalScreenColors() {
    String[] styles = {"green", "amber", "nokia"};
    int[] dark = {0xff102410, 0xff301b05, 0xff263610};
    int[] light = {0xffb2cd79, 0xffffc34b, 0xffb4c67c};
    for (int i = 0; i < styles.length; i++) {
      assertEquals(dark[i], LcdContentColor.transformArgb(0xff000000, styles[i], 100));
      assertEquals(light[i], LcdContentColor.transformArgb(0xffffffff, styles[i], 100));
      float[] matrix = LcdContentColor.matrix(styles[i], 100);
      assertTrue(matrix[1] > 0); // Green input affects red output: not a static tint overlay.
      assertTrue(matrix[5] > 0); // Red input affects green output.
      int red = LcdContentColor.transformArgb(0xffff0000, styles[i], 100);
      int blue = LcdContentColor.transformArgb(0xff0000ff, styles[i], 100);
      assertTrue(luminance(red) > luminance(blue));
    }
  }

  @Test public void everyTransformPreservesAlphaAcrossStylesAndStrengths() {
    for (String style : LcdScreenFilter.styleIds())
      for (int strength = 0; strength <= 100; strength++)
        for (int alpha : new int[] {0, 1, 127, 254, 255}) {
          int input = (alpha << 24) | 0x29bce3;
          assertEquals(alpha, LcdContentColor.transformArgb(input, style, strength) >>> 24);
        }
  }

  @Test public void strengthInterpolatesMatrixAndReturnsIndependentCopies() {
    for (String style : LcdScreenFilter.styleIds()) {
      float[] full = LcdContentColor.matrix(style, 100);
      float[] half = LcdContentColor.matrix(style, 50);
      for (int i = 0; i < 20; i++) assertEquals((full[i] + IDENTITY[i]) * .5f, half[i], .00001f);
    }
    float[] returned = LcdContentColor.matrix("green", 100);
    returned[0] = -123;
    assertTrue(LcdContentColor.matrix("green", 100)[0] >= 0);
    assertArrayEquals(IDENTITY, LcdContentColor.matrix("green", Integer.MIN_VALUE), 0f);
  }

  @Test public void styleKeysNormalizeAndEditingPreservesOpticalControls() {
    LcdScreenFilter original = LcdScreenFilter.preset("glass");
    for (String style : LcdScreenFilter.styleIds()) {
      assertFalse(LcdScreenFilter.styleLabel(style).isEmpty());
      LcdScreenFilter changed = original.withStyle(style.toUpperCase(java.util.Locale.ROOT));
      assertEquals(style, changed.style); assertEquals("custom", changed.preset);
      for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
        assertEquals(original.value(control), changed.value(control));
    }
    for (String invalid : new String[] {null, "", "invalid"})
      assertEquals("original", LcdScreenFilter.normalizeStyle(invalid));
    assertEquals("grayscale", LcdScreenFilter.normalizeStyle(" GRAYSCALE "));
    String[] styles = LcdScreenFilter.styleIds(); styles[0] = "bad";
    assertEquals("original", LcdScreenFilter.styleIds()[0]);
  }

  @Test public void extendedPersistenceRoundTripsAndClampsAllNewFields() {
    LcdScreenFilter input = LcdScreenFilter.preset("nokia-lcd");
    LcdScreenFilter copy = LcdScreenFilter.normalize(input.enabled, input.preset, input.strength,
        input.pixelGrid, input.scanlines, input.backlight, input.warmth, input.vignette,
        input.glare, input.pitch, input.style, input.glassThickness, input.frost, input.noise);
    assertEquals(input, copy); assertEquals(input.hashCode(), copy.hashCode());
    LcdScreenFilter malformed = LcdScreenFilter.normalize(true, "bad", -2, 200, -3, 0, 0, 0, 0, 1,
        "bad", Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
    assertEquals(100, malformed.glassThickness); assertEquals(0, malformed.frost);
    assertEquals(100, malformed.noise); assertEquals("original", malformed.style);
    assertNotEquals(input, input.withStyle("original"));
    assertNotEquals(input.hashCode(), input.withStyle("original").hashCode());
  }

  @Test public void newPresetsHaveDistinctPaletteAndMaterialWithoutChangingOldOnes() {
    assertEquals("original", LcdScreenFilter.preset("tft").style);
    assertEquals(0, LcdScreenFilter.preset("stn").glassThickness);
    for (String id : new String[] {"glass", "green-lcd", "amber-lcd", "nokia-lcd"}) {
      LcdScreenFilter config = LcdScreenFilter.preset(id);
      assertTrue(config.enabled); assertTrue(config.glassThickness > 0);
      assertTrue(config.frost > 0); assertTrue(config.noise > 0);
      assertTrue(config.isOverlayVisible());
      assertEquals(!id.equals("glass"), config.hasContentTransform());
    }
  }

  @Test public void staticNoiseRepeatsDeterministicallyAndBalancesLightDarkPairs() {
    LcdScreenFilter config = LcdScreenFilter.preset("glass")
        .withControl(LcdScreenFilter.Control.STRENGTH, 100)
        .withControl(LcdScreenFilter.Control.NOISE, 100);
    long light = 0, dark = 0;
    java.util.HashSet<Integer> alphas = new java.util.HashSet<>();
    for (int y = 0; y < config.noisePeriod(); y++)
      for (int x = 0; x < config.noisePeriod(); x++) {
        int pixel = config.noiseArgb(x, y), alpha = pixel >>> 24;
        assertTrue(alpha <= config.alpha(LcdScreenFilter.Control.NOISE));
        assertEquals(pixel, config.noiseArgb(x + 32, y - 32));
        alphas.add(alpha);
        if ((pixel & 0xffffff) == 0xffffff) light += alpha; else dark += alpha;
      }
    assertTrue(light > 0); assertEquals(light, dark); assertTrue(alphas.size() > 4);
    assertEquals(0, config.withEnabled(false).noiseArgb(2, 9));
  }

  @Test public void frostedMicrotextureIsBoundedPeriodicAndZeroSafe() {
    LcdScreenFilter config = LcdScreenFilter.preset("glass")
        .withControl(LcdScreenFilter.Control.FROST, 100);
    java.util.HashSet<Integer> alphas = new java.util.HashSet<>();
    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
      int pixel = config.frostArgb(x, y);
      assertEquals(pixel, config.frostArgb(x - 16, y + 16));
      assertTrue((pixel >>> 24) <= config.alpha(LcdScreenFilter.Control.FROST));
      alphas.add(pixel >>> 24);
    }
    assertTrue(alphas.size() > 4);
    assertEquals(0, config.withControl(LcdScreenFilter.Control.STRENGTH, 0).frostArgb(1, 2));
    assertEquals(0f, config.withControl(LcdScreenFilter.Control.GLASS_THICKNESS, 0).glassEdgePixels(), 0f);
    assertTrue(config.withControl(LcdScreenFilter.Control.GLASS_THICKNESS, 100).glassEdgePixels() <= 7f);
  }

  @Test public void grayscaleOpticalTexturesDoNotReintroduceColoredGrid() {
    LcdScreenFilter config = LcdScreenFilter.preset("glass").withStyle("grayscale");
    for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
      for (int pixel : new int[] {config.gridArgb(x, y), config.frostArgb(x, y), config.noiseArgb(x, y)}) {
        assertEquals((pixel >>> 16) & 255, (pixel >>> 8) & 255);
        assertEquals((pixel >>> 8) & 255, pixel & 255);
      }
    }
  }

  @Test public void allocationFreeMaterialPaletteMatchesContentMatrix() {
    for (String style : new String[] {"grayscale", "green", "amber", "nokia"}) {
      LcdScreenFilter filter = LcdScreenFilter.preset("glass").withStyle(style);
      float[] matrix = LcdContentColor.matrix(style, 100);
      for (int r = 0; r <= 255; r += 17) for (int g = 0; g <= 255; g += 17)
        for (int b = 0; b <= 255; b += 17) {
          int rgb = (r << 16) | (g << 8) | b;
          assertEquals(LcdContentColor.transformArgb(0xff000000 | rgb, matrix) & 0xffffff,
              filter.opticalRgb(rgb));
        }
    }
  }

  private static int chroma(int argb) {
    int r = (argb >>> 16) & 255, g = (argb >>> 8) & 255, b = argb & 255;
    return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
  }
  private static double luminance(int argb) {
    return ((argb >>> 16) & 255) * .2126 + ((argb >>> 8) & 255) * .7152 + (argb & 255) * .0722;
  }
}
