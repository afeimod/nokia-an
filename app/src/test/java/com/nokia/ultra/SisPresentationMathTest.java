package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SisPresentationMathTest {
  @Test public void startupVideosFitTheLcdAndCompensateForLcdScale() {
    assertArrayEquals(new int[] {0, 10, 320, 219},
        SisPresentationMath.fitViewport(320, 240, 520, 356, 1, 1));
    assertArrayEquals(new int[] {0, 10, 160, 219},
        SisPresentationMath.fitViewport(160, 240, 520, 356, 2, 1));
    assertArrayEquals(new int[] {140, 0, 360, 480},
        SisPresentationMath.fitViewport(640, 480, 516, 688, 1, 1));
    assertArrayEquals(new int[] {0, 0, 480, 640},
        SisPresentationMath.fitViewport(480, 640, 516, 688, 1, 1));
    assertArrayEquals(new int[] {70, 0, 180, 480},
        SisPresentationMath.fitViewport(320, 480, 516, 688, 2, 1));
  }

  @Test public void upscaleActuallyCreatesLargerIntermediate() {
    assertArrayEquals(new int[] {960, 1280},
        SisPresentationMath.intermediateSize(240, 320, 4, 4096));
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(240, 320, 1, 4096));
  }

  @Test public void touchViewportMatchesActualWindowAndMapsProducerPixels() {
    SisPresentationMath.TouchViewport resumed = new SisPresentationMath.TouchViewport(
        1440, 2560, 352, 416, 20, 0, 312, 416);
    float[] bounds = resumed.localBounds(352, 416);
    assertArrayEquals(new float[] {20, 0, 312, 416}, bounds, .001f);
    assertEquals(0, resumed.sourceX(20, bounds));
    assertEquals(720, resumed.sourceX(176, bounds));
    assertEquals(1439, resumed.sourceX(332, bounds));
    assertEquals(1280, resumed.sourceY(208, bounds));

    SisPresentationMath.TouchViewport finalBacking = new SisPresentationMath.TouchViewport(
        1440, 2560, 720, 960, 0, 0, 720, 960);
    float[] full = finalBacking.localBounds(352, 416);
    assertArrayEquals(new float[] {0, 0, 352, 416}, full, .001f);
    assertEquals(720, finalBacking.sourceX(176, full));
    assertEquals(1280, finalBacking.sourceY(208, full));
    assertTrue(resumed.sameGeometry(new SisPresentationMath.TouchViewport(
        1440, 2560, 352, 416, 20, 0, 312, 416)));
    assertTrue(!resumed.sameGeometry(finalBacking));
  }

  @Test public void intermediateHonorsBothMemoryAndDeviceLimits() {
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(1920, 1080, 4, 4096));
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(640, 320, 4, 1024));
    for (int factor = 2; factor <= 4; factor++) {
      int[] size = SisPresentationMath.intermediateSize(240, 320, factor, 4096);
      assertEquals(240 * factor, size[0]);
      assertEquals(320 * factor, size[1]);
      assertTrue((long) size[0] * size[1] <= SisPresentationMath.MAX_FBO_PIXELS);
    }
  }

  @Test public void oversizedSourceUsesDirectPathInsteadOfAllocatingOrDownsampling() {
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(4096, 4096, 2, 8192));
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(3000, 100, 2, 2048));
    assertArrayEquals(new int[] {0, 0},
        SisPresentationMath.intermediateSize(Integer.MAX_VALUE, Integer.MAX_VALUE, 4, 8192));
  }

  @Test public void portraitSourceFitsLandscapeOutputAndCentersBars() {
    assertArrayEquals(new int[] {280, 0, 240, 320},
        SisPresentationMath.fitViewport(800, 320, 240, 320, 1, 1));
    assertArrayEquals(new int[] {0, 280, 320, 240},
        SisPresentationMath.fitViewport(320, 800, 320, 240, 1, 1));
  }

  @Test public void nonuniformLcdAncestorDoesNotIntroduceSecondLetterbox() {
    assertArrayEquals(new int[] {0, 0, 352, 416},
        SisPresentationMath.fitViewport(352, 416, 240, 320, 240f / 352, 320f / 416));
    assertArrayEquals(new int[] {0, 0, 416, 352},
        SisPresentationMath.fitViewport(416, 352, 320, 240, 320f / 416, 240f / 352));
  }

  @Test public void physicalFitCanStillLetterboxWithNonuniformAncestor() {
    int[] viewport = SisPresentationMath.fitViewport(352, 416, 320, 240,
        240f / 352, 320f / 416);
    assertEquals(352, viewport[2]);
    assertEquals(234, viewport[3]);
    assertEquals(91, viewport[1]);
  }

  @Test public void physicalOutputPreservesFinalLcdAspectForEveryRenderScale() {
    int[] output = SisPresentationMath.physicalOutputSize(352, 416,
        3f * 240 / 352, 3f * 320 / 416);
    assertArrayEquals(new int[] {720, 960}, output);
    for (int scale = 1; scale <= 4; scale++)
      assertArrayEquals(new int[] {0, 0, 720, 960},
          SisPresentationMath.fitViewport(output[0], output[1], 240 * scale, 320 * scale, 1, 1));
    int[] landscape = SisPresentationMath.physicalOutputSize(416, 352,
        3f * 320 / 416, 3f * 240 / 352);
    assertArrayEquals(new int[] {960, 720}, landscape);
  }

  @Test public void physicalOutputRejectsInvalidAncestorScales() {
    assertArrayEquals(new int[] {352, 416},
        SisPresentationMath.physicalOutputSize(352, 416, Float.NaN, 0));
    assertArrayEquals(new int[] {1, 1},
        SisPresentationMath.physicalOutputSize(0, -2, Float.POSITIVE_INFINITY, -1));
  }

  @Test public void resumeKeepsLayoutAndBackingSeparateFromTheActualWindow() {
    SisPresentationMath.OutputGeometry geometry = new SisPresentationMath.OutputGeometry(352, 416);
    float scaleX = 720f / 352, scaleY = 960f / 416;
    assertTrue(geometry.requestBacking(scaleX, scaleY));
    geometry.setWindowSize(720, 960);
    int[] before = geometry.viewport(240, 320);
    assertArrayEquals(new int[] {0, 0, 720, 960}, before);
    // TextureView can reset its actual window to local dimensions during background/restore.
    // Requested dimensions remain the same, but the viewport MUST use the smaller real window.
    for (int resume = 0; resume < 10; resume++) {
      geometry.setLayoutSize(352, 416);
      assertEquals(false, geometry.requestBacking(scaleX, scaleY));
      geometry.setWindowSize(352, 416);
      assertArrayEquals(new int[] {20, 0, 312, 416}, geometry.viewport(240, 320));
      assertEquals(720, geometry.requestedWidth);
      assertEquals(960, geometry.requestedHeight);
      // After the swap adopts the reasserted backing, the whole image returns to exactly its
      // original dimensions. No producer factor or physical callback feeds back into layout.
      geometry.setWindowSize(720, 960);
      for (int rasterScale = 1; rasterScale <= 4; rasterScale++)
        assertArrayEquals(before, geometry.viewport(240 * rasterScale, 320 * rasterScale));
    }
  }

  @Test public void rotatedResumeAlsoUsesActualWindowAndNeverCompoundsBacking() {
    SisPresentationMath.OutputGeometry geometry = new SisPresentationMath.OutputGeometry(416, 352);
    for (int resume = 0; resume < 10; resume++) {
      geometry.setLayoutSize(416, 352);
      geometry.requestBacking(960f / 416, 720f / 352);
      assertEquals(960, geometry.requestedWidth);
      assertEquals(720, geometry.requestedHeight);
      geometry.setWindowSize(416, 352);
      assertArrayEquals(new int[] {0, 20, 416, 312}, geometry.viewport(320, 240));
      geometry.setWindowSize(960, 720);
      assertArrayEquals(new int[] {0, 0, 960, 720}, geometry.viewport(320, 240));
    }
  }

  @Test public void stretchUsesActualWindowAcrossRestoreAndCanReturnToFit() {
    SisPresentationMath.OutputGeometry geometry = new SisPresentationMath.OutputGeometry(800, 400);
    geometry.requestBacking(.5f, 2f);
    for (int repeat = 0; repeat < 10; repeat++) {
      geometry.setWindowSize(800, 400);
      assertArrayEquals(new int[] {0, 0, 800, 400}, geometry.viewport(240, 320, true));
      assertArrayEquals(new int[] {250, 0, 300, 400}, geometry.viewport(240, 320, false));
      geometry.setWindowSize(400, 800);
      assertArrayEquals(new int[] {0, 0, 400, 800}, geometry.viewport(240, 320, true));
      assertArrayEquals(new int[] {0, 133, 400, 533}, geometry.viewport(240, 320, false));
    }
    assertEquals(400, geometry.requestedWidth); assertEquals(800, geometry.requestedHeight);
  }

  @Test public void optionsAndInvalidScaleAreBounded() {
    assertEquals(1, SisPresentationMath.clampUpscale(-1));
    assertEquals(8, SisPresentationMath.clampUpscale(Integer.MAX_VALUE));
    assertEquals("nearest", SisPresentationMath.normalizeFilter(null));
    assertEquals("nearest", SisPresentationMath.normalizeFilter("nearest"));
    assertEquals("sharp", SisPresentationMath.normalizeFilter("sharp"));
    assertEquals("crt", SisPresentationMath.normalizeFilter("crt"));
    assertArrayEquals(new int[] {0, 0, 240, 320},
        SisPresentationMath.fitViewport(240, 320, 240, 320, Float.NaN, 0));
  }
}
