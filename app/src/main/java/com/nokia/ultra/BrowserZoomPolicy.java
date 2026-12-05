package com.nokia.ultra;

/** Android-free zoom bounds and pinch arbitration shared by the wrapper and JVM tests. */
public final class BrowserZoomPolicy {
  public static final float MIN_ZOOM = 0.25f;
  public static final float MAX_ZOOM = 10f;
  public static final float PINCH_INTENT_RATIO = 0.05f;
  public static final float RESTRICTED_ZOOM_OUT_RATIO = 0.85f;
  private static final float MIN_RENDERER_DENSITY = 0.5f;
  private static final float MAX_RENDERER_DENSITY = 6f;

  private BrowserZoomPolicy() {}

  public static float clampZoom(float zoom) {
    if (Float.isNaN(zoom)) return 1f;
    if (zoom == Float.POSITIVE_INFINITY) return MAX_ZOOM;
    if (zoom == Float.NEGATIVE_INFINITY) return MIN_ZOOM;
    return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
  }

  public static float normalizeRendererDensity(float density) {
    if (!isFinite(density) || density <= 0f) return 1f;
    return Math.max(MIN_RENDERER_DENSITY, Math.min(MAX_RENDERER_DENSITY, density));
  }

  /** Page zoom is entirely a viewport operation; the Android view scale remains density-only. */
  public static float rendererScale(float density) {
    return 1f / normalizeRendererDensity(density);
  }

  public static boolean hasPinchIntent(float baselineDistance, float distance) {
    return isFinite(baselineDistance)
        && isFinite(distance)
        && baselineDistance > 0f
        && distance > 0f
        && Math.abs(distance / baselineDistance - 1f) >= PINCH_INTENT_RATIO;
  }

  /**
   * At 100%, native pinch gets first chance: only a 15% shrink after two stable scale frames is
   * forced. Above or below 100%, viewport mode already owns scale, so any intentional 5% change
   * remains within that mode.
   */
  public static boolean shouldForceViewport(
      float currentZoom,
      float baselineDistance,
      float distance,
      int stableScaleFrames,
      boolean nativeScaleChanged) {
    if (nativeScaleChanged || !hasPinchIntent(baselineDistance, distance)) return false;
    if (Math.abs(clampZoom(currentZoom) - 1f) > 0.001f) return true;
    if (stableScaleFrames < 2) return false;
    float ratio = distance / baselineDistance;
    return ratio < RESTRICTED_ZOOM_OUT_RATIO || ratio > 1f + PINCH_INTENT_RATIO;
  }

  public static float zoomForPinch(float currentZoom, float baselineDistance, float distance) {
    if (!isFinite(baselineDistance) || !isFinite(distance)
        || baselineDistance <= 0f || distance <= 0f) return clampZoom(currentZoom);
    double candidate = (double) clampZoom(currentZoom) * distance / baselineDistance;
    if (candidate > MAX_ZOOM) return MAX_ZOOM;
    if (candidate < MIN_ZOOM) return MIN_ZOOM;
    return clampZoom((float) candidate);
  }

  /** Mirrors the browser reference's per-frame relative 0.2% native scale movement threshold. */
  public static boolean scaleChanged(float oldScale, float newScale) {
    if (!isFinite(oldScale) || !isFinite(newScale) || oldScale <= 0f || newScale <= 0f) return false;
    return Math.abs(oldScale - newScale) > oldScale * 0.002f;
  }

  /** Height/inset changes and zero-sized background layouts must preserve the user's zoom. */
  public static boolean shouldResetForWidth(int stableWidth, int width) {
    return stableWidth > 0 && width > 0 && width != stableWidth;
  }

  public static boolean isFinite(float value) {
    return !Float.isNaN(value) && !Float.isInfinite(value);
  }
}
