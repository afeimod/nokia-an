package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;
import javax.microedition.lcdui.RenderScalePolicy;
import javax.microedition.lcdui.graphics.PresentationPolicy;

public class HighResolutionScaleTest {
  @Test public void eightXAllowedByJavaAndSISPresentationPolicies() {
    for (int scale = 1; scale <= 8; scale++) {
      assertEquals(scale, RenderScalePolicy.validate(scale));
      PresentationPolicy policy = new PresentationPolicy("nearest", scale);
      assertEquals(scale, policy.upscale);
      assertArrayEquals(new int[] {240 * scale, 320 * scale},
          PresentationPolicy.intermediateSize(240, 320, scale, 4096));
      assertEquals(scale, GameGraphicsPolicy.normalizeUpscale(scale));
    }
    assertEquals(2, GameGraphicsPolicy.normalizeUpscale(9));
  }

  @Test public void memoryAndTextureLimitsLowerEffectiveJavaScaleSafely() {
    int scale = RenderScalePolicy.effectiveScale(240, 320, 8, 4096, 8L * 1024 * 1024);
    assertEquals(8, scale);
    int[] capped = PresentationPolicy.intermediateSize(240, 320, 8, 1024);
    assertTrue(capped[0] <= 1024 && capped[1] <= 1024);
    assertTrue((long) capped[0] * capped[1] <= PresentationPolicy.MAX_INTERMEDIATE_PIXELS);
  }
}
