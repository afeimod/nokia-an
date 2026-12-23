package com.nokia.ultra;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LcdGesturePolicyTest {
  @Test public void edgeGesturesMapToBackHomeAndTasks() {
    assertEquals(LcdGesturePolicy.Gesture.BACK,
        LcdGesturePolicy.classify(12, 180, 100, 183, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.BACK,
        LcdGesturePolicy.classify(348, 180, 260, 180, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.HOME,
        LcdGesturePolicy.classify(180, 630, 180, 540, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.TASKS,
        LcdGesturePolicy.classify(180, 10, 180, 100, 360, 640, 28, 64));
  }

  @Test public void gesturesRequireEdgeOriginDistanceAndClearDominantAxis() {
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(80, 180, 180, 180, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(10, 180, 50, 181, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(10, 180, 90, 250, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(180, 300, 180, 220, 360, 640, 28, 64));
  }

  @Test public void policyUsesLogicalPixelsAndRejectsMultipointerSequences() {
    assertEquals(LcdGesturePolicy.Gesture.BACK,
        LcdGesturePolicy.classify(12, 180, 76, 180, 360, 640, 28, 64, 1));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(12, 180, 76, 180, 360, 640, 28, 64, 2));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(-1, 180, 76, 180, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(Float.NaN, 180, 76, 180, 360, 640, 28, 64));
  }

  @Test public void edgeGestureStreamCannotResumeAfterMultipointerCancellation() {
    LcdGesturePolicy.Sequence sequence = new LcdGesturePolicy.Sequence();
    sequence.begin(12, 180, 360, 640, 1);
    sequence.cancel();
    assertEquals(LcdGesturePolicy.Gesture.NONE, sequence.move(100, 180, 360, 640, 1));

    sequence.begin(12, 180, 360, 640, 1);
    assertEquals(LcdGesturePolicy.Gesture.NONE, sequence.move(40, 180, 360, 640, 2));
    assertEquals(LcdGesturePolicy.Gesture.NONE, sequence.move(100, 180, 360, 640, 1));
  }

  @Test public void sequenceClaimsOnlyOneGesture() {
    LcdGesturePolicy.Sequence sequence = new LcdGesturePolicy.Sequence();
    sequence.begin(12, 180, 360, 640, 1);
    assertEquals(LcdGesturePolicy.Gesture.BACK, sequence.move(100, 180, 360, 640, 1));
    assertEquals(LcdGesturePolicy.Gesture.NONE, sequence.move(140, 180, 360, 640, 1));
  }

  @Test public void edgeOriginsAndThresholdAreInclusiveInLogicalCoordinates() {
    assertEquals(LcdGesturePolicy.Gesture.BACK,
        LcdGesturePolicy.classify(28, 180, 92, 180, 360, 640, 28, 64));
    assertEquals(LcdGesturePolicy.Gesture.NONE,
        LcdGesturePolicy.classify(29, 180, 93, 180, 360, 640, 28, 64));
  }
}
