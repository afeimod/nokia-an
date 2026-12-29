package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class HandsetPressMotionTest {
  private static final float EPSILON = .001f;

  @Test
  public void pressedKeyFaceStaysInsetAndMovesDownInsideItsPhysicalBounds() {
    float[] bounds = {90, 337, 720, 1280};
    assertArrayEquals(bounds, HandsetPressMotion.faceBounds(bounds, 0), 0f);
    float[] face = HandsetPressMotion.faceBounds(bounds, 1);
    assertTrue(face[0] > bounds[0]);
    assertTrue(face[1] > bounds[1]);
    assertTrue(face[2] < bounds[2]);
    assertTrue(face[3] < bounds[3] + (bounds[2] - bounds[0]) * .04f);
    assertTrue(face[3] > bounds[3] - (bounds[2] - bounds[0]) * .06f);
  }

  @Test
  public void pressAndReleaseAreBoundedMonotonicAndReachExactRest() {
    assertEquals(0, HandsetPressMotion.pressAmount(-1), 0);
    assertEquals(1, HandsetPressMotion.releaseAmount(-1), 0);
    float lastPress = 0, lastRelease = 1;
    for (int i = 0; i <= 300; i++) {
      float press = HandsetPressMotion.pressAmount(i);
      float release = HandsetPressMotion.releaseAmount(i);
      assertTrue(press >= lastPress && press <= 1);
      assertTrue(release <= lastRelease && release >= 0);
      lastPress = press;
      lastRelease = release;
    }
    assertEquals(1, lastPress, 0);
    assertEquals(0, lastRelease, 0);
  }

  @Test
  public void everyDirectionMovesTheWholeRockerWithoutEscapingItsBounds() {
    for (HandsetModel model : HandsetModel.all()) {
      if (!model.wholePadFeedback("UP")) continue;
      float[] bounds = model.feedbackBounds("UP", 0, 0);
      float[] rest = HandsetPressMotion.corners(bounds);
      for (String direction : new String[] {"UP", "DOWN", "LEFT", "RIGHT",
          "UP+LEFT", "UP+RIGHT", "DOWN+LEFT", "DOWN+RIGHT"}) {
        assertArrayEquals(rest, HandsetPressMotion.rockerCorners(bounds, direction, 0), EPSILON);
        for (int step = 1; step <= 10; step++) {
          float[] quad = HandsetPressMotion.rockerCorners(bounds, direction, step / 10f);
          for (int i = 0; i < 4; i++) {
            float x = quad[i * 2], y = quad[i * 2 + 1];
            assertTrue(x >= bounds[0] && x <= bounds[2]);
            assertTrue(y >= bounds[1] && y <= bounds[3]);
            assertTrue(Math.abs(x - rest[i * 2]) + Math.abs(y - rest[i * 2 + 1]) > 0);
            int j = (i + 1) % 4, k = (i + 2) % 4;
            float cross = (quad[j * 2] - x) * (quad[k * 2 + 1] - quad[j * 2 + 1])
                - (quad[j * 2 + 1] - y) * (quad[k * 2] - quad[j * 2]);
            assertTrue("Rocker must remain convex", cross > 0);
          }
        }
      }
    }
  }

  @Test
  public void fourDirectionsHaveExactlyRotationallyEquivalentMotion() {
    float[] bounds = {0, 0, 280, 280};
    float[] up = HandsetPressMotion.rockerCorners(bounds, "UP", 1);
    String[] directions = {"UP", "RIGHT", "DOWN", "LEFT"};
    for (int turn = 0; turn < 4; turn++) {
      float[] actual = HandsetPressMotion.rockerCorners(bounds, directions[turn], 1);
      for (int i = 0; i < 4; i++) {
        float x = up[i * 2], y = up[i * 2 + 1];
        for (int j = 0; j < turn; j++) {
          float oldX = x;
          x = 280 - y;
          y = oldX;
        }
        int target = (i + turn) % 4;
        assertEquals(x, actual[target * 2], EPSILON);
        assertEquals(y, actual[target * 2 + 1], EPSILON);
      }
    }
  }

  @Test
  public void pressedEdgeNarrowsMoreThanRaisedEdge() {
    float[] bounds = {0, 0, 200, 200};
    float[] up = HandsetPressMotion.rockerCorners(bounds, "UP", 1);
    float[] down = HandsetPressMotion.rockerCorners(bounds, "DOWN", 1);
    float[] left = HandsetPressMotion.rockerCorners(bounds, "LEFT", 1);
    float[] right = HandsetPressMotion.rockerCorners(bounds, "RIGHT", 1);
    assertTrue(up[2] - up[0] < up[4] - up[6]);
    assertTrue(down[2] - down[0] > down[4] - down[6]);
    assertTrue(left[7] - left[1] < left[5] - left[3]);
    assertTrue(right[7] - right[1] > right[5] - right[3]);
    float[] diagonal = HandsetPressMotion.rockerCorners(bounds, "UP+LEFT", 1);
    assertEquals(diagonal[0], diagonal[1], EPSILON);
    assertTrue(diagonal[0] > diagonal[3] && diagonal[3] > 200 - diagonal[5]);
  }

  @Test
  public void invalidStrengthIsClampedAndUnknownDirectionDoesNotDeform() {
    float[] bounds = {12, 20, 200, 210};
    float[] rest = HandsetPressMotion.corners(bounds);
    assertArrayEquals(rest, HandsetPressMotion.rockerCorners(bounds, "UP", Float.NaN), EPSILON);
    assertArrayEquals(rest, HandsetPressMotion.rockerCorners(bounds, "UP", -10), EPSILON);
    assertArrayEquals(rest, HandsetPressMotion.rockerCorners(bounds, "OK", 1), EPSILON);
    assertArrayEquals(rest, HandsetPressMotion.rockerCorners(bounds, "VOLUME_UP", 1), EPSILON);
    assertArrayEquals(HandsetPressMotion.rockerCorners(bounds, "UP", 1),
        HandsetPressMotion.rockerCorners(bounds, "UP", Float.POSITIVE_INFINITY), EPSILON);
  }

  @Test(expected = IllegalArgumentException.class)
  public void emptyBoundsCannotReachPerspectiveMapping() {
    HandsetPressMotion.rockerCorners(new float[] {0, 0, 0, 0}, "UP", 1);
  }
}
