package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class FormNavigationTest {
  @Test
  public void horizontalMovesWrapWithinEachRow() {
    assertArrayEquals(new int[] {0, 2}, FormNavigation.move(new int[] {3}, 0, 0, "LEFT"));
    assertArrayEquals(new int[] {0, 0}, FormNavigation.move(new int[] {3}, 0, 2, "RIGHT"));
    assertArrayEquals(new int[] {1, 0}, FormNavigation.move(new int[] {4, 1}, 1, 0, "LEFT"));
    assertArrayEquals(new int[] {1, 0}, FormNavigation.move(new int[] {4, 1}, 1, 0, "RIGHT"));
  }

  @Test
  public void verticalMovesMapRelativeColumnAcrossDifferentWidthsAndWrapRows() {
    int[] rowSizes = {4, 2, 8};
    assertArrayEquals(new int[] {1, 1}, FormNavigation.move(rowSizes, 0, 3, "DOWN"));
    assertArrayEquals(new int[] {0, 3}, FormNavigation.move(rowSizes, 1, 1, "UP"));
    assertArrayEquals(new int[] {2, 0}, FormNavigation.move(rowSizes, 0, 0, "UP"));
    assertArrayEquals(new int[] {0, 3}, FormNavigation.move(rowSizes, 2, 7, "DOWN"));
  }

  @Test
  public void fieldRowAndNarrowButtonRowRemainReachableInBothDirections() {
    int[] rowSizes = {4, 2};
    int[] button = FormNavigation.move(rowSizes, 0, 3, "DOWN");
    assertArrayEquals(new int[] {1, 1}, button);
    assertArrayEquals(new int[] {0, 3}, FormNavigation.move(rowSizes, button[0], button[1], "UP"));
  }

  @Test
  public void inputsClampToValidRowAndColumnBeforeNavigation() {
    int[] rowSizes = {3, 5};
    assertArrayEquals(
        new int[] {0, 2}, FormNavigation.move(rowSizes, -100, Integer.MAX_VALUE, "unknown"));
    assertArrayEquals(
        new int[] {1, 0},
        FormNavigation.move(rowSizes, Integer.MAX_VALUE, Integer.MIN_VALUE, "unknown"));
    // Clamp to the first control, then move right to the second control.
    assertArrayEquals(new int[] {0, 1}, FormNavigation.move(rowSizes, -1, -10, "RIGHT"));
    assertArrayEquals(
        new int[] {1, 4},
        FormNavigation.move(rowSizes, Integer.MAX_VALUE, Integer.MAX_VALUE, null));
  }

  @Test
  public void unknownDirectionsKeepClampedPositionAndAcceptMixedCaseDirections() {
    int[] rowSizes = {3, 5};
    assertArrayEquals(new int[] {1, 2}, FormNavigation.move(rowSizes, 1, 2, "unknown"));
    assertArrayEquals(new int[] {1, 2}, FormNavigation.move(rowSizes, 1, 2, null));
    assertArrayEquals(new int[] {0, 1}, FormNavigation.move(rowSizes, 0, 0, "rIgHt"));
  }

  @Test
  public void noRowsReturnSentinel() {
    assertArrayEquals(new int[] {-1, -1}, FormNavigation.move(null, 0, 0, "RIGHT"));
    assertArrayEquals(new int[] {-1, -1}, FormNavigation.move(new int[0], 0, 0, "DOWN"));
  }

  @Test
  public void everyRowMustHavePositiveWidth() {
    assertThrows(
        IllegalArgumentException.class, () -> FormNavigation.move(new int[] {2, 0}, 0, 0, "RIGHT"));
    assertThrows(
        IllegalArgumentException.class, () -> FormNavigation.move(new int[] {-1}, 0, 0, "RIGHT"));
  }
}
