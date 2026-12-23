package com.nokia.ultra;

/** Pure image-space motion shared by the handset renderer and geometry regression tests. */
public final class HandsetPressMotion {
  public static final long PRESS_MILLIS = 75;
  public static final long RELEASE_MILLIS = 210;

  private HandsetPressMotion() {}

  public static float pressAmount(long elapsed) {
    float t = clamp(elapsed / (float) PRESS_MILLIS);
    float remaining = 1 - t;
    return 1 - remaining * remaining * remaining;
  }

  public static float releaseAmount(long elapsed) {
    float t = clamp(elapsed / (float) RELEASE_MILLIS);
    return 1 - t * t * (3 - 2 * t);
  }

  /** Clockwise corner coordinates: top-left, top-right, bottom-right, bottom-left. */
  public static float[] corners(float[] bounds) {
    requireBounds(bounds);
    return new float[] {
      bounds[0], bounds[1], bounds[2], bounds[1],
      bounds[2], bounds[3], bounds[0], bounds[3]
    };
  }

  /**
   * Tilt the complete physical rocker. The pressed edge recedes and narrows more than the
   * opposite edge; all four corners move, with the same strength for every direction.
   * The resulting convex quad stays inside the original pad, clear of neighboring keys.
   */
  public static float[] rockerCorners(float[] bounds, String direction, float amount) {
    float[] result = corners(bounds);
    int dx = "LEFT".equals(direction) ? 1 : "RIGHT".equals(direction) ? -1 : 0;
    int dy = "UP".equals(direction) ? 1 : "DOWN".equals(direction) ? -1 : 0;
    if (dx == 0 && dy == 0) return result;
    float strength = clamp(amount);
    float cx = (bounds[0] + bounds[2]) * .5f;
    float cy = (bounds[1] + bounds[3]) * .5f;
    float shortSide = Math.min(bounds[2] - bounds[0], bounds[3] - bounds[1]);
    for (int i = 0; i < 4; i++) {
      int nx = (i == 0 || i == 3) ? -1 : 1;
      int ny = i < 2 ? -1 : 1;
      float edge = (nx * dx + ny * dy + 1) * .5f;
      float inset = shortSide * (.003f + .019f * edge) * strength;
      float shift = shortSide * .004f * strength;
      result[i * 2] = cx + (result[i * 2] - cx) - nx * inset + dx * shift;
      result[i * 2 + 1] = cy + (result[i * 2 + 1] - cy) - ny * inset + dy * shift;
    }
    return result;
  }

  /** Inset and lower the key face while keeping the original body outline as its bevel. */
  public static float[] faceBounds(float[] bounds, float amount) {
    requireBounds(bounds);
    float strength = clamp(amount);
    float inset = Math.min(bounds[2] - bounds[0], bounds[3] - bounds[1]) * .055f * strength;
    float drop = Math.min(bounds[2] - bounds[0], bounds[3] - bounds[1]) * .035f * strength;
    float left = bounds[0] + inset, top = bounds[1] + inset + drop;
    float right = bounds[2] - inset, bottom = bounds[3] - inset + drop;
    if (right - left < 1 || bottom - top < 1) return bounds.clone();
    return new float[] {left, top, right, bottom};
  }

  private static float clamp(float value) {
    return Float.isNaN(value) ? 0 : Math.max(0, Math.min(1, value));
  }

  private static void requireBounds(float[] bounds) {
    if (bounds == null || bounds.length != 4)
      throw new IllegalArgumentException("A physical key requires four bounds");
    for (float value : bounds)
      if (Float.isNaN(value) || Float.isInfinite(value))
        throw new IllegalArgumentException("Physical key bounds must be finite");
    if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1])
      throw new IllegalArgumentException("Physical key bounds must have positive area");
  }
}
