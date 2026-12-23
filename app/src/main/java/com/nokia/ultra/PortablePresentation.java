package com.nokia.ultra;

import javax.microedition.lcdui.graphics.PresentationPolicy;

/** Pure presentation geometry: never changes the emulated raster or filter source taps. */
final class PortablePresentation {
  private PortablePresentation() { }

  static int[] size(int nativeWidth, int nativeHeight, int scale, int maxTextureSize) {
    return PresentationPolicy.intermediateSize(nativeWidth, nativeHeight, scale, maxTextureSize);
  }

  /** Size the final window buffer to the selected explicit render scale. */
  static int[] outputSize(int logicalWidth, int logicalHeight, int scale, int maxTextureSize) {
    if (logicalWidth < 1 || logicalHeight < 1 || scale < 1 || maxTextureSize < 1)
      throw new IllegalArgumentException("Invalid presentation dimensions");
    double factor = Math.min((double) scale, Math.min((double) maxTextureSize / logicalWidth,
        (double) maxTextureSize / logicalHeight));
    factor = Math.min(factor, Math.sqrt((double) PresentationPolicy.MAX_INTERMEDIATE_PIXELS
        / ((double) logicalWidth * logicalHeight)));
    return new int[] {Math.max(1, (int) Math.floor(logicalWidth * factor)),
        Math.max(1, (int) Math.floor(logicalHeight * factor))};
  }

  /** Fit in physical pixels, including any nonuniform scaling applied by the handset LCD. */
  static float[] fit(int width, int height, float sourceAspect, float lcdScaleRatio) {
    float screen = (float) width / Math.max(1, height) * lcdScaleRatio;
    if (!(screen > 0) || !(sourceAspect > 0)) return new float[]{1, 1};
    return screen > sourceAspect ? new float[]{sourceAspect / screen, 1}
        : new float[]{1, screen / sourceAspect};
  }

  /** Native bitmap row zero is sampled at v=0 and stored at the FBO bottom (also v=0).
   * A later top-first screen quad maps that same row back to the screen top. */
  static float[] stagingVertices() {
    return new float[]{-1, -1, 0, 0, -1, 1, 0, 1, 1, -1, 1, 0, 1, 1, 1, 1};
  }
}
