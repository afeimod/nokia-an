package com.nokia.ultra;

/** Layout proportions measured against the E71's 240 × 180 landscape LCD. */
final class E71Layout {
  static final int WIDTH = 240;
  static final int HEIGHT = 180;
  static final int HEADER = 18;
  static final int FOOTER = 15;
  static final int BODY = HEIGHT - HEADER - FOOTER;
  static final int COLUMNS = 4;
  static final int ROWS = 3;
  static final int SHORTCUTS = 6;
  static final int STANDBY_ROWS = 5;
  static final float CAPTION_START = .68f;

  private E71Layout() {}

  static int edge(int pixels, int coordinate, int extent) {
    return Math.round(pixels * (coordinate / (float) extent));
  }

  static int rowHeight(int viewport, int row) {
    int i = row % ROWS;
    return edge(viewport, i + 1, ROWS) - edge(viewport, i, ROWS);
  }

  static float iconSize(float width, float height, boolean caption) {
    return caption ? Math.min(width * .86f, height * CAPTION_START)
        : Math.min(width, height) * .85f;
  }

  static int calendarWeeks(int first, int days) {
    return (first + days + 6) / 7;
  }

  static int heightPx(int lcdHeight, int units) {
    return Math.max(1, edge(lcdHeight, units, HEIGHT));
  }

  static int messageHeight(int cardHeight, int chrome, int firstButton, int line, int length) {
    int desired = line * (2 + length / 20);
    int limit = Math.min(cardHeight * 3 / 5, cardHeight - chrome - firstButton);
    return Math.max(0, Math.min(desired, limit));
  }

  static float textScale(int width) {
    return Math.max(.60f, Math.min(1.8f, width / 352f));
  }

  static boolean isAgendaEntry(String entry, String date) {
    return entry.startsWith(date + "  ");
  }

  static int moveStandby(int current, int lastShortcut, String direction) {
    int total = SHORTCUTS + STANDBY_ROWS;
    switch (direction) {
      case "LEFT": return current < SHORTCUTS ? (current + SHORTCUTS - 1) % SHORTCUTS : current;
      case "RIGHT": return current < SHORTCUTS ? (current + 1) % SHORTCUTS : current;
      case "UP":
        return current < SHORTCUTS ? total - 1 : current == SHORTCUTS ? lastShortcut : current - 1;
      case "DOWN":
        return current < SHORTCUTS ? SHORTCUTS : current == total - 1 ? lastShortcut : current + 1;
      default: return current;
    }
  }
}
