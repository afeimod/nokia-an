package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class PortableFramePlacementTest {
  @Test public void defaultPlacementKeepsNativeCenteredOffset() {
    assertEquals(0f, PortableFramePlacement.verticalOffset(.5f, false), 0f);
    assertEquals(0f, PortableFramePlacement.verticalOffset(1f, false), 0f);
  }

  @Test public void topAlignmentMovesNativeAspectFrameToViewportTop() {
    float scaleY = .5f;
    float offset = PortableFramePlacement.verticalOffset(scaleY, true);
    assertEquals(1f, scaleY + offset, 0f);
    assertEquals(0f, -scaleY + offset, 0f);
  }

  @Test public void invalidScaleDoesNotProduceNonFiniteOffset() {
    assertEquals(0f, PortableFramePlacement.verticalOffset(Float.NaN, true), 0f);
  }
}
