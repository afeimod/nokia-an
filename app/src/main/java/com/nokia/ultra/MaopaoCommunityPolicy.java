package com.nokia.ultra;

/** Pure navigation state for the LCD-only community. No online catalogue is inferred. */
final class MaopaoCommunityPolicy {
  static final int HOME = 0, CENTER = 1, DOWNLOADS = 2, INSTALLED = 3,
      RECENT = 4, ABOUT = 5, DETAIL = 6, REMOVE = 7, NOT_INSTALLED = 8, MENU = 9;
  static final int HOME_COUNT = 9, TABS = 4, VISIBLE_ROWS = 8;
  int page = HOME, homeIndex = 4, tab, row, firstRow;
  private int parent = INSTALLED, parentRow, parentFirst;

  void homeMove(int dx, int dy) {
    int x = homeIndex % 3, y = homeIndex / 3;
    homeIndex = floorMod(y + dy, 3) * 3 + floorMod(x + dx, 3);
  }
  void open(int next) { page = next; row = firstRow = 0; }
  void selectHome(int index) { if (index >= 0 && index < HOME_COUNT) homeIndex = index; }
  void selectTab(int next) { tab = floorMod(next, TABS); row = firstRow = 0; }
  void moveRow(int delta, int count) {
    if (count <= 0) { row = firstRow = 0; return; }
    row = floorMod(row + delta, count);
    reveal(count);
  }
  void selectRow(int index, int count) {
    row = count <= 0 ? 0 : Math.max(0, Math.min(index, count - 1));
    reveal(count);
  }
  void clamp(int count) { selectRow(row, count); }
  private void reveal(int count) {
    firstRow = Math.max(0, Math.min(firstRow, Math.max(0, count - VISIBLE_ROWS)));
    if (row < firstRow) firstRow = row;
    if (row >= firstRow + VISIBLE_ROWS) firstRow = row - VISIBLE_ROWS + 1;
  }
  void detail() {
    parent = page; parentRow = row; parentFirst = firstRow;
    page = DETAIL;
  }
  void confirmRemove() { if (page == DETAIL) page = REMOVE; }
  boolean back() {
    if (page == HOME) return false;
    if (page == REMOVE) page = DETAIL;
    else if (page == DETAIL) { page = parent; row = parentRow; firstRow = parentFirst; }
    else open(HOME);
    return true;
  }
  private static int floorMod(int value, int modulus) {
    int result = value % modulus;
    return result < 0 ? result + modulus : result;
  }
}
