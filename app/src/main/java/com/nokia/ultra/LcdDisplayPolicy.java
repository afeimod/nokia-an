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

  public static int width(int rotation) { return width(rotation, false, false); }
  public static int height(int rotation) { return height(rotation, false, false); }
  public static int width(int rotation, boolean nokia700) { return width(rotation, nokia700, false); }
  public static int height(int rotation, boolean nokia700) { return height(rotation, nokia700, false); }

  /** Return dynamically sized pixels fitting the E71's 4:3 LCD aperture, not a guest mode. */
  public static int[] fitE71Aspect(int availableWidth, int availableHeight) {
    if (availableWidth <= 0 || availableHeight <= 0) return new int[] {1, 1};
    if (availableWidth / (float) availableHeight > 4f / 3f)
      return new int[] {Math.max(1, Math.round(availableHeight * 4f / 3f)), availableHeight};
    return new int[] {availableWidth, Math.max(1, Math.round(availableWidth * 3f / 4f))};
  }

  public static int width(int rotation, boolean nokia700, boolean e71) {
    // Aspect-only coordinate token for E71. Measured pixels are fitted dynamically in LcdViewportLayout.
    if (e71) return rotation % 180 == 0 ? 4 : 3;
    return rotation % 180 == 0 ? (nokia700 ? 360 : 352) : (nokia700 ? 640 : 416);
  }
  public static int height(int rotation, boolean nokia700, boolean e71) {
    return width(rotation + 90, nokia700, e71);
  }


  /** Returns scaleX, scaleY, translationX, translationY for a pivot at the content origin. */
  public static float[] transform(int rotation, float left, float top, float width, float height) {
    return transform(rotation, left, top, width, height, false);
  }

  /** The LCD aperture is in handset coordinates; fit the rotated bounds, not the unrotated page. */
  public static float[] frame(int rotation, float left, float top, float width, float height,
      boolean nokia700) {
    return frame(rotation, left, top, width, height, nokia700, false);
  }

  public static float[] frame(int rotation, float left, float top, float width, float height,
      boolean nokia700, boolean e71) {
    if (!nokia700 && !e71) return new float[] {left, top, width, height};
    int angle = normalizeRotation(rotation);
    float pageWidth = width(angle, nokia700, e71), pageHeight = height(angle, nokia700, e71);
    float rotatedWidth = angle % 180 == 0 ? pageWidth : pageHeight;
    float rotatedHeight = angle % 180 == 0 ? pageHeight : pageWidth;
    float scale = Math.min(width / rotatedWidth, height / rotatedHeight);
    float fittedWidth = rotatedWidth * scale, fittedHeight = rotatedHeight * scale;
    return new float[] {left + (width - fittedWidth) / 2f,
        top + (height - fittedHeight) / 2f, fittedWidth, fittedHeight};
  }

  public static float[] transform(int rotation, float left, float top, float width, float height,
      boolean nokia700) {
    return transform(rotation, left, top, width, height, nokia700, false);
  }

  public static float[] transform(int rotation, float left, float top, float width, float height,
      boolean nokia700, boolean e71) {
    int angle = normalizeRotation(rotation);
    if (!(width > 0) || !(height > 0) || Float.isNaN(width) || Float.isInfinite(width)
        || Float.isNaN(height) || Float.isInfinite(height)) return new float[] {1, 1, left, top};
    if (e71) {
      float[] aperture = frame(rotation, left, top, width, height, false, true);
      return new float[] {1, 1, aperture[0], aperture[1]};
    }
    if (!nokia700) {
      switch (angle) {
        case 90: return new float[] {height / 416f, width / 352f, left + width, top};
        case 180: return new float[] {width / 352f, height / 416f, left + width, top + height};
        case 270: return new float[] {height / 416f, width / 352f, left, top + height};
        default: return new float[] {width / 352f, height / 416f, left, top};
      }
    }
    float[] frame = frame(angle, left, top, width, height, nokia700, e71);
    left = frame[0]; top = frame[1]; width = frame[2]; height = frame[3];
    float scale = (angle % 180 == 0 ? width : height) / width(angle, nokia700, e71);
    switch (angle) {
      case 90: return new float[] {scale, scale, left + width, top};
      case 180: return new float[] {scale, scale, left + width, top + height};
      case 270: return new float[] {scale, scale, left, top + height};
      default: return new float[] {scale, scale, left, top};
    }
  }

  /** Inverse of the same View transform used to draw the LCD, including reverse landscape. */
  public static float[] contentPoint(int rotation, float x, float y, float[] transform) {
    float px = x - transform[2], py = y - transform[3];
    switch (normalizeRotation(rotation)) {
      case 90: return new float[] {py / transform[0], -px / transform[1]};
      case 180: return new float[] {-px / transform[0], -py / transform[1]};
      case 270: return new float[] {-py / transform[0], px / transform[1]};
      default: return new float[] {px / transform[0], py / transform[1]};
    }
  }

  /** The portrait hardware arrows follow the currently visible content axes. */
  public static String direction(String key, int rotation) {
    if (EightWayDirectionPolicy.isChord(key)) {
      int separator = key.indexOf('+');
      String a = direction(key.substring(0, separator), rotation);
      String b = direction(key.substring(separator + 1), rotation);
      return "UP".equals(a) || "DOWN".equals(a) ? a + "+" + b : b + "+" + a;
    }
    String[] order = {"UP", "RIGHT", "DOWN", "LEFT"};
    for (int i = 0; i < order.length; i++)
      if (order[i].equals(key)) return order[(i - normalizeRotation(rotation) / 90 + 4) % 4];
    return key;
  }
}
