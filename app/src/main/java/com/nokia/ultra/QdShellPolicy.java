package com.nokia.ultra;

/** Pure, Android-free S60v1 grid navigation. The host owns every catalogue entry. */
final class QdShellPolicy {
  static final int COLUMNS = 3, VISIBLE_ROWS = 3;
  static final int WIDTH = 176, HEIGHT = 208, CONTENT_TOP = 44, CONTENT_BOTTOM = 191;
  boolean menu;
  int selected, firstRow;
  private int count;

  void setCount(int value) {
    count = Math.max(0, value);
    selected = count == 0 ? 0 : Math.max(0, Math.min(selected, count - 1));
    reveal();
  }

  int count() { return count; }
  int rowCount() { return (count + COLUMNS - 1) / COLUMNS; }
  boolean canScrollUp() { return firstRow > 0; }
  boolean canScrollDown() { return firstRow + VISIBLE_ROWS < rowCount(); }
  void showMenu() { menu = true; reveal(); }
  void showStandby() { menu = false; }

  void select(int index) {
    if (index >= 0 && index < count) selected = index;
    reveal();
  }

  /** Left/right traverse actual items; up/down retain the column and wrap real rows. */
  void move(int dx, int dy) {
    if (count == 0) return;
    if (dx != 0) selected = floorMod(selected + dx, count);
    else if (dy != 0) {
      int row = selected / COLUMNS, column = selected % COLUMNS;
      row = floorMod(row + dy, rowCount());
      selected = Math.min(row * COLUMNS + column, count - 1);
    }
    reveal();
  }

  void scroll(int delta) {
    if (count == 0) return;
    int column = selected % COLUMNS;
    int row = Math.max(0, Math.min(selected / COLUMNS + delta, rowCount() - 1));
    select(Math.min(row * COLUMNS + column, count - 1));
  }

  int hit(float x, float y) {
    if (!menu || x < 0 || x >= WIDTH || y < CONTENT_TOP || y >= CONTENT_BOTTOM) return -1;
    // The final four pixels are the scrollbar gutter, never the third column.
    if (x >= WIDTH - 4) return -1;
    int column = Math.min(COLUMNS - 1, (int) (x * COLUMNS / (WIDTH - 4)));
    int row = (int) ((y - CONTENT_TOP) / 49) + firstRow;
    int index = row * COLUMNS + column;
    return index < count ? index : -1;
  }

  private void reveal() {
    int maximum = Math.max(0, rowCount() - VISIBLE_ROWS);
    firstRow = Math.max(0, Math.min(firstRow, maximum));
    int row = selected / COLUMNS;
    if (row < firstRow) firstRow = row;
    else if (row >= firstRow + VISIBLE_ROWS) firstRow = row - VISIBLE_ROWS + 1;
  }

  static int bars(int value) { return value < 0 ? -1 : Math.min(7, value); }
  private static int floorMod(int value, int modulus) {
    int result = value % modulus;
    return result < 0 ? result + modulus : result;
  }
}
