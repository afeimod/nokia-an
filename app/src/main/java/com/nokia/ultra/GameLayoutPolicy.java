package com.nokia.ultra;

/** Screen/control defaults in the current, already reflowed LCD coordinate space. */
final class GameLayoutPolicy {
  private GameLayoutPolicy() {}

  static boolean needsJavaKeys(int width, int height) {
    return Math.max(width, height) < 640 && Math.min(width, height) < 360;
  }

  /** Top-aligned square pixels, leaving the bottom control area clear. */
  static float[] defaultScreen(int width, int height, int sourceWidth, int sourceHeight,
      boolean controls) {
    if (!controls) return new float[] {0, 0, 1, 1};
    float availableHeight = height * .60f;
    float scale = Math.min(width / (float) Math.max(1, sourceWidth),
        availableHeight / Math.max(1, sourceHeight));
    float w = Math.max(1, sourceWidth) * scale / Math.max(1, width);
    float h = Math.max(1, sourceHeight) * scale / Math.max(1, height);
    return new float[] {(1 - w) / 2, 0, w, h};
  }

  static String orientation(String value) {
    return "portrait".equals(value) || "landscape".equals(value)
        || "landscape-reverse".equals(value) || "sensor".equals(value) ? value : "auto";
  }

  static int rotation(String mode, int width, int height, int sensorRotation) {
    switch (orientation(mode)) {
      case "portrait": return 0;
      case "landscape": return 90;
      case "landscape-reverse": return 270;
      case "sensor": return LcdDisplayPolicy.rotation("auto", sensorRotation);
      default: return width > height ? 90 : 0;
    }
  }

}
