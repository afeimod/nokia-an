package com.nokia.ultra;

/** Fits a measured glyph box into one independent text band without cutting its ascent/descent. */
public final class LcdTextPolicy {
  private LcdTextPolicy() {}

  public static float fit(
      float requested,
      float measuredWidth,
      float measuredHeight,
      float availableWidth,
      float availableHeight) {
    if (!(requested > 0) || Float.isNaN(requested) || Float.isInfinite(requested)) return 1;
    if (!(availableWidth > 0) || !(availableHeight > 0)) return 1;
    float ratio = 1;
    if (measuredWidth > 0) ratio = Math.min(ratio, availableWidth / measuredWidth);
    if (measuredHeight > 0) ratio = Math.min(ratio, availableHeight / measuredHeight);
    return Math.max(.5f, requested * ratio);
  }
}
