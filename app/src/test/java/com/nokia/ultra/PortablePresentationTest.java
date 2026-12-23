package com.nokia.ultra;

import static org.junit.Assert.*;
import javax.microedition.lcdui.graphics.PresentationPolicy;
import org.junit.Test;

public class PortablePresentationTest {
  @Test public void selectedScaleChangesActualDestinationRaster() {
    for (int scale = 1; scale <= 8; scale++) {
      assertArrayEquals(new int[]{240 * scale, 320 * scale}, PortablePresentation.size(240, 320, scale, 4096));
      assertArrayEquals(new int[]{256 * scale, 224 * scale}, PortablePresentation.size(256, 224, scale, 4096));
    }
  }

  @Test public void selectedScaleChangesTextureViewBackingInsteadOfScalingBackIntoLogicalBuffer() {
    int[] one = PortablePresentation.outputSize(352, 416, 1, 4096);
    int[] two = PortablePresentation.outputSize(352, 416, 2, 4096);
    int[] four = PortablePresentation.outputSize(352, 416, 4, 4096);
    assertArrayEquals(new int[] {352, 416}, one);
    assertArrayEquals(new int[] {704, 832}, two);
    assertArrayEquals(new int[] {1408, 1664}, four);
    int[] capped = PortablePresentation.outputSize(352, 416, 4, 1024);
    assertTrue(capped[0] <= 1024 && capped[1] <= 1024);
  }

  @Test public void capsTextureDimensionAndEightMegapixelBudget() {
    int[] dimension = PortablePresentation.size(240, 320, 8, 1024);
    assertArrayEquals(new int[]{768, 1024}, dimension);
    int[] budget = PortablePresentation.size(1024, 1024, 4, 8192);
    assertArrayEquals(new int[]{2896, 2896}, budget);
    int[] large = PortablePresentation.size(Integer.MAX_VALUE, Integer.MAX_VALUE, 4, 4096);
    assertTrue((long) large[0] * large[1] <= PresentationPolicy.MAX_INTERMEDIATE_PIXELS);
    assertTrue(large[0] <= 4096 && large[1] <= 4096);
  }

  @Test public void boundedSizingPreservesAspectWithinRounding() {
    int[] size = PortablePresentation.size(720, 576, 4, 2048);
    assertTrue((long) size[0] * size[1] <= PresentationPolicy.MAX_INTERMEDIATE_PIXELS);
    assertEquals(720.0 / 576, (double) size[0] / size[1], .002);
  }

  @Test public void stagingRetainsTopRowAtTextureVZero() {
    float[] vertices = PortablePresentation.stagingVertices();
    for (int i = 0; i < 4; i++) {
      float y = vertices[i * 4 + 1], v = vertices[i * 4 + 3];
      assertEquals((y + 1) / 2, v, 0); // FBO storage maps bottom to v=0.
      assertEquals(-y, 1 - 2 * v, 0); // Final top-first quad reverses geometry, not image.
    }
    assertArrayEquals(new float[]{-1, -1, 0, 0, -1, 1, 0, 1, 1, -1, 1, 0, 1, 1, 1, 1}, vertices, 0);
  }

  @Test public void nativeAspectSurvivesNonuniformHandsetLcdScaling() {
    for (float ratio : new float[]{.6f, 1f, 1.4f}) {
      float[] fit = PortablePresentation.fit(352, 416, 240f / 320, ratio);
      assertEquals(240f / 320, 352f * ratio * fit[0] / (416 * fit[1]), .0001f);
      assertTrue(fit[0] <= 1 && fit[1] <= 1);
    }
    float[] landscape = PortablePresentation.fit(416, 352, 4f / 3, 1.3f);
    assertEquals(4f / 3, 416f * 1.3f * landscape[0] / (352 * landscape[1]), .0001f);
  }

  @Test public void rejectsInvalidPresentationDimensions() {
    try { PortablePresentation.size(0, 240, 2, 4096); fail(); }
    catch (IllegalArgumentException expected) { }
    try { PortablePresentation.size(240, 320, 9, 4096); fail(); }
    catch (IllegalArgumentException expected) { }
  }
}
