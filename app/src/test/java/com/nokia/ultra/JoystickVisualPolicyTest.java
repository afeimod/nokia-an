package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class JoystickVisualPolicyTest {
  @Test public void clampsPuckCenterInsideOuterRingAndPreservesDirection() {
    float[] diagonal = JoystickVisualPolicy.clampCenter(100, 100, 300, 300, 100, 30);
    assertEquals(70, (float) Math.hypot(diagonal[0] - 100, diagonal[1] - 100), .0001f);
    assertEquals((float) Math.sqrt(.5), (diagonal[0] - 100) / 70f, .0001f);
    assertEquals((float) Math.sqrt(.5), (diagonal[1] - 100) / 70f, .0001f);
  }

  @Test public void leavesInteriorAndCenterTouchesWhereTheyWere() {
    float[] center = JoystickVisualPolicy.clampCenter(100, 100, 100, 100, 100, 30);
    assertEquals(100, center[0], 0);
    assertEquals(100, center[1], 0);
    float[] inside = JoystickVisualPolicy.clampCenter(100, 100, 140, 120, 100, 30);
    assertEquals(140, inside[0], 0);
    assertEquals(120, inside[1], 0);
  }
}
