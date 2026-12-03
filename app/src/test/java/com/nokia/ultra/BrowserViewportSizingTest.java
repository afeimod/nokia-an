package com.nokia.ultra;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Verifies the renderer-to-LCD contract without constructing a View or requiring Android runtime.
 */
public class BrowserViewportSizingTest {
  @Test
  public void deviceDensityKeepsViewportAt352CssPixels() {
    for (float density : new float[] {1f, 2f, 3f}) {
      int renderWidth = BrowserPanel.ViewportSizing.renderSize(352, density);
      assertEquals(352f, renderWidth / density, 0.001f);
      assertEquals(352f, renderWidth * (1f / density), 0.001f);
    }
  }

  @Test
  public void resizedAndRepeatedMeasurementsStartFromLogicalSize() {
    for (float density : new float[] {1f, 2f, 3f}) {
      assertEquals(Math.round(352 * density), BrowserPanel.ViewportSizing.renderSize(352, density));
      assertEquals(Math.round(416 * density), BrowserPanel.ViewportSizing.renderSize(416, density));
      assertEquals(Math.round(352 * density), BrowserPanel.ViewportSizing.renderSize(352, density));
      assertEquals(Math.round(240 * density), BrowserPanel.ViewportSizing.renderSize(240, density));
    }
  }

  @Test
  public void malformedAndExtremeDensityCannotProduceUnboundedRenderSurfaces() {
    for (float invalid :
        new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f, -3f}) {
      assertEquals(1f, BrowserPanel.ViewportSizing.density(invalid), 0f);
      assertEquals(352, BrowserPanel.ViewportSizing.renderSize(352, invalid));
    }
    assertEquals(0.5f, BrowserPanel.ViewportSizing.density(0.1f), 0f);
    assertEquals(6f, BrowserPanel.ViewportSizing.density(100f), 0f);
    assertEquals(176, BrowserPanel.ViewportSizing.renderSize(352, 0.1f));
    assertEquals(2112, BrowserPanel.ViewportSizing.renderSize(352, 100f));
  }

  @Test
  public void zeroOrInvalidLogicalSizesNeverBecomeNegative() {
    assertEquals(0, BrowserPanel.ViewportSizing.renderSize(0, 3f));
    assertEquals(0, BrowserPanel.ViewportSizing.renderSize(-1, 3f));
    assertEquals(1, BrowserPanel.ViewportSizing.renderSize(1, 0.5f));
  }
}
