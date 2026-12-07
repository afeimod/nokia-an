package com.nokia.ultra;

/** Geometry for the content only. The physical handset always remains portrait. */
public final class LcdDisplayPolicy {
  public static final int PORTRAIT_WIDTH = 352;
  public static final int PORTRAIT_HEIGHT = 416;
  public static final String DEFAULT_MODE = "portrait";

  private LcdDisplayPolicy() {}

  public static String normalizeMode(String mode) {
    return "auto".equals(mode) || "portrait".equals(mode) || "landscape".equals(mode)
        || "landscape-reverse".equals(mode) ? mode : DEFAULT_MODE;
  }

  public static int sensorRotation(int orientation, int previous) {
    if (orientation < 0) return normalizeRotation(previous);
    int degrees = ((orientation % 360) + 360) % 360;
    int current = normalizeRotation(previous);
    int nearest = ((degrees + 45) / 90 * 90) % 360;
    int distance = Math.abs(degrees - nearest);
    distance = Math.min(distance, 360 - distance);
    // Enter a new direction only close to its axis; diagonal hand motion keeps the current view.
    return distance <= 18 ? nearest : current;
  }

  public static int rotation(String mode, int sensor) {
    switch (normalizeMode(mode)) {
      case "portrait":
        return 0;
      case "landscape":
        return 90;
      case "landscape-reverse":
        return 270;
      default:
        // Sensor angles describe the handset's turn; content counter-rotates to stay upright.
        return (360 - normalizeRotation(sensor)) % 360;
    }
  }

  public static int normalizeRotation(int value) {
    return value == 90 || value == 180 || value == 270 ? value : 0;
  }

  public static int width(int rotation) {
    return rotation % 180 == 0 ? 352 : 416;
  }

  public static int height(int rotation) {
    return rotation % 180 == 0 ? 416 : 352;
  }

  /** Returns scaleX, scaleY, translationX, translationY for a pivot at the content origin. */
  public static float[] transform(int rotation, float left, float top, float width, float height) {
    int angle = normalizeRotation(rotation);
    if (!(width > 0)
        || !(height > 0)
        || Float.isNaN(width)
        || Float.isInfinite(width)
        || Float.isNaN(height)
        || Float.isInfinite(height)) return new float[] {1, 1, left, top};
    switch (angle) {
      case 90:
        return new float[] {height / 416f, width / 352f, left + width, top};
      case 180:
        return new float[] {width / 352f, height / 416f, left + width, top + height};
      case 270:
        return new float[] {height / 416f, width / 352f, left, top + height};
      default:
        return new float[] {width / 352f, height / 416f, left, top};
    }
  }

  /** The portrait hardware arrows follow the currently visible content axes. */
  public static String direction(String key, int rotation) {
    String[] order = {"UP", "RIGHT", "DOWN", "LEFT"};
    for (int i = 0; i < order.length; i++)
      if (order[i].equals(key)) return order[(i - normalizeRotation(rotation) / 90 + 4) % 4];
    return key;
  }
}
