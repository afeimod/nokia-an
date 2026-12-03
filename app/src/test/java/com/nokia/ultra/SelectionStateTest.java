package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SelectionStateTest {
  @Test
  public void selectionHasVisibleHighlightBeforeFirstAnimationFrame() {
    SelectionState item = new SelectionState();
    item.select(true);

    assertEquals(0.20f, item.highlightProgress(0f), 0f);
    assertEquals(0.20f, item.highlightProgress(0.01f), 0f);
    assertEquals(0.65f, item.highlightProgress(0.65f), 0f);
    assertEquals(1f, item.highlightProgress(1.2f), 0f);
  }

  @Test
  public void rapidNavigationKeepsOnlyLatestItemVisibleAndRejectsOldFrames() {
    SelectionState first = new SelectionState();
    SelectionState second = new SelectionState();
    long firstFrame = first.select(true);

    first.select(false);
    second.select(true);
    assertFalse(first.acceptsAnimation(firstFrame));
    assertEquals(0f, first.highlightProgress(1f), 0f);
    assertEquals(0.20f, second.highlightProgress(0f), 0f);

    long secondFrame = second.select(true);
    second.select(false);
    first.select(true);
    assertFalse(second.acceptsAnimation(secondFrame));
    assertEquals(0f, second.highlightProgress(1f), 0f);
    assertEquals(0.20f, first.highlightProgress(0f), 0f);
  }

  @Test
  public void deselectionRemovesMinimumHighlightImmediately() {
    SelectionState item = new SelectionState();
    item.select(true);
    assertEquals(0.20f, item.highlightProgress(0f), 0f);

    item.select(false);
    assertEquals(0f, item.highlightProgress(1f), 0f);
  }

  @Test
  public void deselectionImmediatelyRejectsRunningAnimation() {
    SelectionState item = new SelectionState();
    long frame = item.select(true);
    assertTrue(item.acceptsAnimation(frame));
    item.select(false);
    assertFalse(item.isSelected());
    assertFalse(item.acceptsAnimation(frame));
  }

  @Test
  public void rapidReselectionCannotReviveAnOldAnimation() {
    SelectionState item = new SelectionState();
    long first = item.select(true);
    item.select(false);
    long latest = item.select(true);
    assertFalse(item.acceptsAnimation(first));
    assertTrue(item.acceptsAnimation(latest));
  }

  @Test
  public void repeatedSelectionDoesNotRestartCurrentAnimation() {
    SelectionState item = new SelectionState();
    long frame = item.select(true);
    item.select(true);
    item.select(true);
    assertTrue(item.acceptsAnimation(frame));
  }

  @Test
  public void removedViewsRejectAllPendingFrames() {
    SelectionState item = new SelectionState();
    long frame = item.select(true);
    item.detach();
    assertFalse(item.isSelected());
    assertFalse(item.acceptsAnimation(frame));
    long next = item.select(true);
    assertFalse(item.acceptsAnimation(frame));
    assertTrue(item.acceptsAnimation(next));
  }
}
