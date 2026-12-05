package com.nokia.ultra;

/** Theme-backed menu focus colors and geometry, shared with desktop and JVM checks. */
public final class IconSelectionStyle {
  public static final long ENTER_MILLIS = 160;
  public static final long SHIMMER_MILLIS = 2400;

  private IconSelectionStyle() {}

  public static int top(int theme) {
    return mix(ShellThemes.accent(theme), 0xffffffff, .28f);
  }

  public static int bottom(int theme) {
    return mix(ShellThemes.accent(theme), ShellThemes.ink(theme), .08f);
  }

  public static int border(int theme) {
    return mix(ShellThemes.accent(theme), 0xffffffff, .62f);
  }

  public static int foreground(int theme) {
    return ShellThemes.ink(theme);
  }

  /** Full icon-and-caption tile, rather than a baseline indicator; always inside its view. */
  public static float[] bounds(float width, float height, float progress) {
    if (!validSize(width) || !validSize(height)) return new float[] {0, 0, 0, 0};
    float horizontal = Math.min(4f, width * .12f);
    float vertical = Math.min(3f, height * .12f);
    float growth = .94f + .06f * clamp(progress);
    float halfWidth = (width * .5f - horizontal) * growth;
    float halfHeight = (height * .5f - vertical) * growth;
    return new float[] {
      width * .5f - halfWidth, height * .5f - halfHeight,
      width * .5f + halfWidth, height * .5f + halfHeight
    };
  }

  private static boolean validSize(float value) {
    return value > 0f && !Float.isInfinite(value) && !Float.isNaN(value);
  }

  private static float clamp(float value) {
    if (Float.isNaN(value)) return 0f;
    return Math.max(0f, Math.min(1f, value));
  }

  private static int mix(int first, int last, float amount) {
    int color = 0xff000000;
    for (int shift = 0; shift <= 16; shift += 8) {
      int a = (first >>> shift) & 255;
      int b = (last >>> shift) & 255;
      color |= Math.round(a + (b - a) * amount) << shift;
    }
    return color;
  }
}
