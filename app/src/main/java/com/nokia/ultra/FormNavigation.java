package com.nokia.ultra;

import java.util.Locale;

/** Pure-Java directional navigation for rows of controls with possibly different widths. */
public final class FormNavigation {
  private FormNavigation() {}

  /**
   * Moves within a row horizontally and between adjacent rows vertically. Vertical moves wrap
   * between the first and last rows and preserve the approximate horizontal relative position. The
   * row and column are clamped before navigation.
   *
   * @return the destination as {@code {row, column}}, or {@code {-1, -1}} when there are no rows
   * @throws IllegalArgumentException if any row has a non-positive width
   */
  public static int[] move(int[] rowSizes, int row, int column, String direction) {
    if (rowSizes == null || rowSizes.length == 0) {
      return new int[] {-1, -1};
    }
    for (int size : rowSizes) {
      if (size <= 0) {
        throw new IllegalArgumentException("every row must contain at least one control");
      }
    }

    int currentRow = Math.max(0, Math.min(rowSizes.length - 1, row));
    int currentColumn = Math.max(0, Math.min(rowSizes[currentRow] - 1, column));
    String key = direction == null ? "" : direction.toUpperCase(Locale.ROOT);
    int previousRow;
    switch (key) {
      case "LEFT":
        currentColumn = (currentColumn + rowSizes[currentRow] - 1) % rowSizes[currentRow];
        break;
      case "RIGHT":
        currentColumn = (currentColumn + 1) % rowSizes[currentRow];
        break;
      case "UP":
        previousRow = currentRow;
        currentRow = (currentRow + rowSizes.length - 1) % rowSizes.length;
        currentColumn = mapColumn(currentColumn, rowSizes[previousRow], rowSizes[currentRow]);
        break;
      case "DOWN":
        previousRow = currentRow;
        currentRow = (currentRow + 1) % rowSizes.length;
        currentColumn = mapColumn(currentColumn, rowSizes[previousRow], rowSizes[currentRow]);
        break;
      default:
        break;
    }
    return new int[] {currentRow, currentColumn};
  }

  private static int mapColumn(int column, int sourceSize, int destinationSize) {
    if (sourceSize == 1 || destinationSize == 1) {
      return 0;
    }
    long numerator = (long) column * (destinationSize - 1) + (sourceSize - 1) / 2;
    return (int) (numerator / (sourceSize - 1));
  }
}
