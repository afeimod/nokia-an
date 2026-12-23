package javax.microedition.m3g;

/** Logical-to-physical raster conversions for Graphics3D targets. */
final class M3gRenderScalePolicy {
  static final int MAX_SCALE = 8;
  static final int MAX_NATIVE_DIMENSION = 4096;

  private M3gRenderScalePolicy() { }

  static int scale(int logicalValue, int scale) {
    if (scale < 1 || scale > MAX_SCALE) throw new IllegalArgumentException("M3G render scale must be 1..8");
    return Math.multiplyExact(logicalValue, scale);
  }

  static boolean fitsNativeTarget(int width, int height) {
    return width > 0 && height > 0
        && width <= MAX_NATIVE_DIMENSION && height <= MAX_NATIVE_DIMENSION;
  }

  static int logicalViewportDimension(int physicalDimension, int scale) {
    if (scale < 1 || scale > MAX_SCALE || physicalDimension < 0 || physicalDimension % scale != 0)
      throw new IllegalArgumentException("Physical viewport must be aligned to render scale");
    return physicalDimension / scale;
  }
}
