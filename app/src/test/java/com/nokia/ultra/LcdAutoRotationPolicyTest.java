package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class LcdAutoRotationPolicyTest {
  @Test
  public void unchangedAngleSettlesOnlyAfterEightHundredMilliseconds() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    assertEquals(0, filter.update(90, 100));
    assertEquals(800, filter.nextDelayMillis(100));
    assertEquals(0, filter.settle(899));
    assertEquals(90, filter.settle(900));
    assertEquals(-1, filter.nextDelayMillis(900));
  }

  @Test
  public void briefAxisCrossingCannotRotate() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    assertEquals(0, filter.update(90, 0));
    assertEquals(0, filter.update(2, 700));
    assertEquals(0, filter.settle(900));
    assertEquals(-1, filter.nextDelayMillis(900));
  }

  @Test
  public void diagonalReadingRestartsTheStabilityWindow() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(90, 0);
    filter.update(55, 700);
    filter.update(90, 750);
    assertEquals(0, filter.settle(800));
    assertEquals(0, filter.settle(1549));
    assertEquals(90, filter.settle(1550));
  }

  @Test
  public void unknownSensorReadingCancelsPendingRotation() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(270, 0);
    assertEquals(0, filter.update(-1, 799));
    assertEquals(0, filter.settle(800));
    assertEquals(-1, filter.nextDelayMillis(800));
    filter.update(270, 900);
    assertEquals(0, filter.settle(1699));
    assertEquals(270, filter.settle(1700));
  }

  @Test
  public void changedCandidateNeedsItsOwnFullWindow() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(90, 0);
    filter.update(270, 799);
    assertEquals(0, filter.settle(800));
    assertEquals(0, filter.settle(1598));
    assertEquals(270, filter.settle(1599));
  }

  @Test
  public void rapidReverseTurnWaitsForMinimumCommitInterval() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(90, 0);
    assertEquals(90, filter.settle(800));
    filter.update(0, 801);
    assertEquals(90, filter.settle(1601));
    assertEquals(599, filter.nextDelayMillis(1601));
    assertEquals(90, filter.settle(2199));
    assertEquals(0, filter.settle(2200));
  }

  @Test
  public void pauseOrModeResetCancelsAnAlreadyDueTimer() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(270, 0);
    filter.reset(0);
    assertEquals(0, filter.settle(2000));
    assertEquals(-1, filter.nextDelayMillis(2000));
    filter.update(270, 2100);
    assertEquals(0, filter.settle(2899));
    assertEquals(270, filter.settle(2900));
    filter.reset(90);
    assertEquals(90, filter.settle(9000));
  }

  @Test
  public void allAxesAndWraparoundUseTheSameStabilityRule() {
    for (int axis : new int[] {0, 90, 180, 270}) {
      LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
      int previous = (axis + 90) % 360;
      filter.reset(previous);
      assertEquals(previous, filter.update(axis, 100));
      assertEquals(previous, filter.settle(899));
      assertEquals(axis, filter.settle(900));
    }
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.reset(90);
    filter.update(359, 0);
    assertEquals(90, filter.update(1, 799));
    assertEquals(0, filter.settle(800));
  }

  @Test
  public void clockRollbackRequiresAFreshStableWindow() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    filter.update(90, 1000);
    assertEquals(0, filter.settle(200));
    assertEquals(-1, filter.nextDelayMillis(200));
    filter.update(90, 300);
    assertEquals(0, filter.settle(1099));
    assertEquals(90, filter.settle(1100));
  }

  @Test
  public void ordinaryHandJitterNeverSchedulesOrChangesTheView() {
    LcdAutoRotationPolicy filter = new LcdAutoRotationPolicy();
    int[] angles = {0, 15, 35, 60, 71, 50, 359, 310, 289, 299, 0};
    for (int i = 0; i < angles.length; i++) {
      assertEquals(0, filter.update(angles[i], i * 1000L));
      assertEquals(-1, filter.nextDelayMillis(i * 1000L));
    }
  }
}
