package com.nokia.ultra;

/** Pure-Java navigation for six horizontal shortcuts, the calendar, and help. */
final class HomeNavigation {
  private HomeNavigation() {}

  /** Invalid selection indices are clamped before applying the requested move. */
  static int move(int selected, int rememberedShortcut, String direction) {
    int current = Math.max(0, Math.min(7, selected));
    int shortcut = Math.max(0, Math.min(5, rememberedShortcut));
    String key = direction == null ? "" : direction.toUpperCase(java.util.Locale.ROOT);
    if ("LEFT".equals(key)) return current < 6 ? (current + 5) % 6 : current;
    if ("RIGHT".equals(key)) return current < 6 ? (current + 1) % 6 : current;
    if ("DOWN".equals(key)) return current < 6 ? 6 : current == 6 ? 7 : shortcut;
    if ("UP".equals(key)) return current < 6 ? 7 : current == 7 ? 6 : shortcut;
    return current;
  }
}
