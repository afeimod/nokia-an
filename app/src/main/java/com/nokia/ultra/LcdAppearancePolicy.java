package com.nokia.ultra;

/** Corner sizes are guest LCD pixels, independent of handset scale and screen rotation. */
final class LcdAppearancePolicy {
  static final int DEFAULT_RADIUS = 12;
  static final int MAX_RADIUS = 80;

  private LcdAppearancePolicy() {}

  static int normalizeRadius(int radius) {
    return Math.max(0, Math.min(MAX_RADIUS, radius));
  }

  static float radiusForBounds(int radius, int width, int height) {
    return Math.min(normalizeRadius(radius), Math.max(0, Math.min(width, height)) / 2f);
  }
}
