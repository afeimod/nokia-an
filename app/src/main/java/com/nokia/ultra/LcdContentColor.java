package com.nokia.ultra;

/** Pure-Java RGB color matrices shared by the Canvas renderer and host tests. */
public final class LcdContentColor {
  private LcdContentColor() {}

  /** A fresh Android-compatible 4x5 matrix; strength zero is exactly the identity. */
  public static float[] matrix(String style, int strength) {
    float amount = Math.max(0, Math.min(100, strength)) / 100f;
    float[] result = new float[] {1, 0, 0, 0, 0, 0, 1, 0, 0, 0,
        0, 0, 1, 0, 0, 0, 0, 0, 1, 0};
    String key = LcdScreenFilter.normalizeStyle(style);
    if (amount == 0 || LcdScreenFilter.ORIGINAL.equals(key)) return result;
    float[] target = new float[20];
    target[18] = 1; // Preserve alpha, including transparent child pixels.
    if (LcdScreenFilter.LOW_COLOR.equals(key)) {
      float saturation = .26f;
      float[] luminance = {.2126f, .7152f, .0722f};
      for (int row = 0; row < 3; row++)
        for (int col = 0; col < 3; col++)
          target[row * 5 + col] = luminance[col] * (1 - saturation)
              + (row == col ? saturation : 0);
    } else {
      int dark = darkRgb(key), light = lightRgb(key);
      float[] luminance = {.2126f, .7152f, .0722f};
      for (int row = 0; row < 3; row++) {
        int shift = (2 - row) * 8;
        int low = (dark >>> shift) & 255;
        float slope = (((light >>> shift) & 255) - low) / 255f;
        for (int col = 0; col < 3; col++) target[row * 5 + col] = luminance[col] * slope;
        target[row * 5 + 4] = low;
      }
    }
    // Avoid diagonal cancellation at full strength: grayscale rows must be bit-identical.
    if (amount == 1f) return target;
    for (int i = 0; i < result.length; i++) result[i] += amount * (target[i] - result[i]);
    return result;
  }

  /** Allocation-free palette mapping while constructing the tiny material tiles. Key is normalized. */
  static int opticalRgb(int rgb, String key) {
    if (LcdScreenFilter.ORIGINAL.equals(key) || LcdScreenFilter.LOW_COLOR.equals(key))
      return rgb & 0xffffff;
    int dark = darkRgb(key), light = lightRgb(key), result = 0;
    int red = (rgb >>> 16) & 255, green = (rgb >>> 8) & 255, blue = rgb & 255;
    for (int row = 0; row < 3; row++) {
      int shift = (2 - row) * 8, low = (dark >>> shift) & 255;
      float slope = (((light >>> shift) & 255) - low) / 255f;
      int component = Math.round(.2126f * slope * red + .7152f * slope * green
          + .0722f * slope * blue + low);
      result |= Math.max(0, Math.min(255, component)) << shift;
    }
    return result;
  }

  private static int darkRgb(String key) {
    if (LcdScreenFilter.GREEN.equals(key)) return 0x102410;
    if (LcdScreenFilter.AMBER.equals(key)) return 0x301b05;
    if (LcdScreenFilter.NOKIA.equals(key)) return 0x263610;
    return 0;
  }

  private static int lightRgb(String key) {
    if (LcdScreenFilter.GREEN.equals(key)) return 0xb2cd79;
    if (LcdScreenFilter.AMBER.equals(key)) return 0xffc34b;
    if (LcdScreenFilter.NOKIA.equals(key)) return 0xb4c67c;
    return 0xffffff;
  }

  /** Reference evaluation for tests/tools; the renderer uses a cached GPU Paint, never per-pixel Java. */
  public static int transformArgb(int argb, String style, int strength) {
    return transformArgb(argb, matrix(style, strength));
  }

  public static int transformArgb(int argb, float[] matrix) {
    if (matrix == null || matrix.length != 20) throw new IllegalArgumentException("Expected 4x5 color matrix");
    int red = (argb >>> 16) & 255, green = (argb >>> 8) & 255, blue = argb & 255;
    int alpha = argb >>> 24, output = 0;
    for (int row = 0; row < 4; row++) {
      int offset = row * 5;
      int value = Math.max(0, Math.min(255, Math.round(matrix[offset] * red
          + matrix[offset + 1] * green + matrix[offset + 2] * blue
          + matrix[offset + 3] * alpha + matrix[offset + 4])));
      output |= value << (row == 3 ? 24 : (2 - row) * 8);
    }
    return output;
  }
}
