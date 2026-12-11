package com.nokia.ultra;

/** Cursor movement across single-column commands followed by a two-column game grid. */
final class PortableMenuNavigation {
  private PortableMenuNavigation() {}
  static int move(int current, int total, int gridStart, int columns, String direction) {
    if (total <= 0) return 0;
    int index = Math.max(0, Math.min(total - 1, current));
    int start = Math.max(0, Math.min(total, gridStart));
    int width = Math.max(1, columns);
    boolean up = "UP".equals(direction), down = "DOWN".equals(direction);
    int next = index;
    if (index < start || width == 1) {
      if (up || "LEFT".equals(direction)) next--;
      if (down || "RIGHT".equals(direction)) next++;
    } else {
      int cell = index - start;
      int rowStart = start + (cell / width) * width;
      int rowEnd = Math.min(total - 1, rowStart + width - 1);
      if (up) next = cell < width ? start - 1 : index - width;
      else if (down) {
        int lastRowStart = start + ((total - 1 - start) / width) * width;
        next = rowStart >= lastRowStart ? 0 : Math.min(total - 1, index + width);
      }
      else if ("LEFT".equals(direction)) next = index > rowStart ? index - 1 : rowEnd;
      else if ("RIGHT".equals(direction)) next = index < rowEnd ? index + 1 : rowStart;
    }
    if (next < 0) return total - 1;
    if (next >= total) return 0;
    return next;
  }
}
