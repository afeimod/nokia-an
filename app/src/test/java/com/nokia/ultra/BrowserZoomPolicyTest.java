package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure-Java arbitration tests; Android gesture dispatch and Chromium rendering need device tests. */
public class BrowserZoomPolicyTest {
  @Test
  public void zoomBoundsAndMalformedPinchDistancesAreSafe() {
    assertEquals(.25f, BrowserZoomPolicy.clampZoom(-1f), 0f);
    assertEquals(10f, BrowserZoomPolicy.clampZoom(99f), 0f);
    assertEquals(1f, BrowserZoomPolicy.clampZoom(Float.NaN), 0f);
    assertEquals(10f, BrowserZoomPolicy.clampZoom(Float.POSITIVE_INFINITY), 0f);
    assertEquals(.25f, BrowserZoomPolicy.clampZoom(Float.NEGATIVE_INFINITY), 0f);
    assertEquals(2f, BrowserZoomPolicy.zoomForPinch(2f, 0f, 20f), 0f);
    assertEquals(2f, BrowserZoomPolicy.zoomForPinch(2f, 20f, Float.NaN), 0f);
    assertEquals(10f, BrowserZoomPolicy.zoomForPinch(9f, 1f, Float.MAX_VALUE), 0f);
  }

  @Test
  public void stationaryTwoThumbGameInputNeverTakesOverViewport() {
    for (int frame = 0; frame < 100; frame++) {
      assertFalse(BrowserZoomPolicy.hasPinchIntent(100f, 103f));
      assertFalse(BrowserZoomPolicy.shouldForceViewport(.5f, 100f, 103f, frame, false));
      assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 100f, frame, false));
    }
  }

  @Test
  public void nativeScalingGetsPriorityBeforeRestrictedShrinkTakeover() {
    assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 80f, 5, true));
    assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 80f, 1, false));
    assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 90f, 5, false));
    assertTrue(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 84f, 2, false));
  }

  @Test
  public void blockedEnlargementCanTakeOverAfterStableNativeSamples() {
    assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 120f, 1, false));
    assertFalse(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 120f, 5, true));
    assertTrue(BrowserZoomPolicy.shouldForceViewport(1f, 100f, 120f, 2, false));
  }

  @Test
  public void forcedViewportRequiresRenewedPinchIntentOnLaterGestures() {
    assertFalse(BrowserZoomPolicy.shouldForceViewport(.5f, 100f, 104f, 99, false));
    assertTrue(BrowserZoomPolicy.shouldForceViewport(.5f, 100f, 106f, 0, false));
    assertTrue(BrowserZoomPolicy.shouldForceViewport(2f, 100f, 94f, 0, false));
  }

  @Test
  public void separatePinchGesturesDoNotAccumulateZoomDrift() {
    float zoom = 1f;
    for (int i = 0; i < 1000; i++) {
      zoom = BrowserZoomPolicy.zoomForPinch(zoom, 100f, 175f);
      zoom = BrowserZoomPolicy.zoomForPinch(zoom, 175f, 100f);
    }
    assertEquals(1f, zoom, .0002f);
  }

  @Test
  public void rendererTransformOnlyCompensatesDensity() {
    assertEquals(1f, BrowserZoomPolicy.rendererScale(Float.NaN), 0f);
    assertEquals(2f, BrowserZoomPolicy.rendererScale(.1f), 0f);
    assertEquals(1f / 6f, BrowserZoomPolicy.rendererScale(100f), 0f);
    assertEquals(.5f, BrowserZoomPolicy.rendererScale(2f), 0f);
  }

  @Test
  public void relativeNativeScaleThresholdRejectsNoiseAndInvalidValues() {
    assertFalse(BrowserZoomPolicy.scaleChanged(2f, 2.001f));
    assertTrue(BrowserZoomPolicy.scaleChanged(2f, 2.01f));
    assertFalse(BrowserZoomPolicy.scaleChanged(Float.NaN, 2f));
    assertFalse(BrowserZoomPolicy.scaleChanged(2f, 0f));
    assertFalse(BrowserZoomPolicy.hasPinchIntent(0f, 100f));
    assertFalse(BrowserZoomPolicy.hasPinchIntent(100f, Float.POSITIVE_INFINITY));
  }
}
