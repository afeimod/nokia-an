package com.nokia.ultra;

/** Pure policy for deciding when a launcher caption should marquee. */
final class IconCaptionPolicy {
  private IconCaptionPolicy() {}

  static boolean shouldScroll(boolean hasCaption, boolean selected, float textWidth, float availableWidth) {
    return hasCaption
        && selected
        && availableWidth > 0f
        && Float.isFinite(textWidth)
        && textWidth > availableWidth;
  }
}
