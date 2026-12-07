package com.nokia.ultra;

/** Pure presentation geometry. All dimensions here are host pixels, never guest screen modes. */
final class SisPresentationMath {
  static final long MAX_FBO_PIXELS = 4L * 1024 * 1024;

  private SisPresentationMath() {}

  /** Layout, requested backing, and actual EGL window are independent coordinate spaces. */
  static final class OutputGeometry {
    private int localWidth;
    private int localHeight;
    int requestedWidth;
    int requestedHeight;
    int windowWidth = 1;
    int windowHeight = 1;

    OutputGeometry(int width, int height) { setLayoutSize(width, height); }

    void setLayoutSize(int width, int height) {
      localWidth = Math.max(1, width);
      localHeight = Math.max(1, height);
    }

    boolean requestBacking(float scaleX, float scaleY) {
      int[] size = physicalOutputSize(localWidth, localHeight, scaleX, scaleY);
      boolean changed = requestedWidth != size[0] || requestedHeight != size[1];
      requestedWidth = size[0];
      requestedHeight = size[1];
      return changed;
    }

    void setWindowSize(int width, int height) {
      windowWidth = Math.max(1, width);
      windowHeight = Math.max(1, height);
    }

    int[] viewport(int sourceWidth, int sourceHeight) {
      return viewport(sourceWidth, sourceHeight, false);
    }

    int[] viewport(int sourceWidth, int sourceHeight, boolean stretch) {
      return presentationViewport(windowWidth, windowHeight, sourceWidth, sourceHeight, 1f, 1f, stretch);
    }
  }

  static int clampUpscale(int upscale) {
    return Math.max(1, Math.min(4, upscale));
  }

  static String normalizeFilter(String filter) {
    return GameGraphicsPolicy.normalizeFilter(filter);
  }

  /** Returns no intermediate when disabled or when a source-sized texture exceeds the budget. */
  static int[] intermediateSize(int width, int height, int upscale, int maxTextureSize) {
    if (clampUpscale(upscale) == 1 || width <= 0 || height <= 0 || maxTextureSize <= 0)
      return new int[] {0, 0};
    int factor = clampUpscale(upscale);
    long w = (long) width * factor, h = (long) height * factor;
    if (w > maxTextureSize || h > maxTextureSize || w * h > MAX_FBO_PIXELS)
      return new int[] {0, 0};
    return new int[] {(int) w, (int) h};
  }

  static float validScale(float scale) {
    return Float.isNaN(scale) || Float.isInfinite(scale) || scale <= 0 ? 1f : scale;
  }

  /** Output backing uses final LCD pixels; no render/filter multiplier participates here. */
  static int[] physicalOutputSize(int localWidth, int localHeight, float scaleX, float scaleY) {
    return new int[] {Math.max(1, Math.round(Math.max(1, localWidth) * validScale(scaleX))),
        Math.max(1, Math.round(Math.max(1, localHeight) * validScale(scaleY)))};
  }

  /** Shared GPU/fallback/input extent; full LCD stretches each axis independently. */
  static int[] presentationViewport(int outputWidth, int outputHeight, int sourceWidth, int sourceHeight,
      float scaleX, float scaleY, boolean stretch) {
    return stretch ? new int[] {0, 0, Math.max(1, outputWidth), Math.max(1, outputHeight)}
        : fitViewport(outputWidth, outputHeight, sourceWidth, sourceHeight, scaleX, scaleY);
  }

  /** GL bottom-left viewport, fitting in physical pixels before undoing the host's scale. */
  static int[] fitViewport(int outputWidth, int outputHeight, int sourceWidth, int sourceHeight,
      float scaleX, float scaleY) {
    int width = Math.max(1, outputWidth);
    int height = Math.max(1, outputHeight);
    double sx = validScale(scaleX);
    double sy = validScale(scaleY);
    double fit = Math.min(width * sx / Math.max(1, sourceWidth),
        height * sy / Math.max(1, sourceHeight));
    int fittedWidth = Math.min(width, Math.max(1, (int) Math.round(sourceWidth * fit / sx)));
    int fittedHeight = Math.min(height, Math.max(1, (int) Math.round(sourceHeight * fit / sy)));
    return new int[] {(width - fittedWidth) / 2, (height - fittedHeight) / 2,
        fittedWidth, fittedHeight};
  }
}
