package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.Random;
import org.junit.Test;

public class PlaybackPolicyTest {
  @Test
  public void queueModesChooseExpectedNextIndex() {
    assertEquals(2, PlaybackPolicy.nextIndex(1, 4, PlaybackPolicy.Mode.LIST_LOOP, new Random(1)));
    assertEquals(0, PlaybackPolicy.nextIndex(3, 4, PlaybackPolicy.Mode.LIST_LOOP, new Random(1)));
    assertEquals(2, PlaybackPolicy.nextIndex(2, 4, PlaybackPolicy.Mode.SINGLE_LOOP, new Random(1)));
    assertEquals(-1, PlaybackPolicy.nextIndex(3, 4, PlaybackPolicy.Mode.SEQUENTIAL, new Random(1)));
    assertEquals(3, PlaybackPolicy.nextIndex(2, 4, PlaybackPolicy.Mode.SEQUENTIAL, new Random(1)));
    assertEquals(-1, PlaybackPolicy.nextIndex(0, 0, PlaybackPolicy.Mode.LIST_LOOP, new Random(1)));
  }

  @Test
  public void previousAndManualNavigationRemainUsableInSingleLoop() {
    assertEquals(
        1, PlaybackPolicy.previousIndex(2, 4, PlaybackPolicy.Mode.SINGLE_LOOP, new Random(1)));
    assertEquals(
        3, PlaybackPolicy.previousIndex(0, 4, PlaybackPolicy.Mode.LIST_LOOP, new Random(1)));
    assertEquals(
        3, PlaybackPolicy.manualNextIndex(2, 4, PlaybackPolicy.Mode.SINGLE_LOOP, new Random(1)));
    assertEquals(
        3, PlaybackPolicy.manualNextIndex(3, 4, PlaybackPolicy.Mode.SEQUENTIAL, new Random(1)));
  }

  @Test
  public void shuffleNeverRepeatsCurrentTrackUnlessQueueHasOneItem() {
    assertNotEquals(2, PlaybackPolicy.nextIndex(2, 5, PlaybackPolicy.Mode.SHUFFLE, new Random(5)));
    assertEquals(0, PlaybackPolicy.nextIndex(0, 1, PlaybackPolicy.Mode.SHUFFLE, new Random(5)));
  }

  @Test
  public void seekTargetsAreOverflowSafeAndClamped() {
    assertEquals(0L, PlaybackPolicy.seekTarget(3000, 10000, -10000));
    assertEquals(10000L, PlaybackPolicy.seekTarget(9000, 10000, 10000));
    assertEquals(Long.MAX_VALUE, PlaybackPolicy.seekTarget(Long.MAX_VALUE - 1, -1, 5));
    assertEquals(0L, PlaybackPolicy.clampPosition(-1, 100));
    assertEquals(20L, PlaybackPolicy.clampPosition(100, 20));
    assertEquals(12L, PlaybackPolicy.clampPosition(12, -1));
  }

  @Test
  public void timeFormattingIncludesHoursWhenNeeded() {
    assertEquals("0:00", PlaybackPolicy.formatTime(0));
    assertEquals("1:05", PlaybackPolicy.formatTime(65000));
    assertEquals("1:02:03", PlaybackPolicy.formatTime(3723000));
    assertEquals("0:00", PlaybackPolicy.formatTime(-10));
  }
}
