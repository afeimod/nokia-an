package com.nokia.ultra;

/** Normalized clip-space placement for native-aspect frames within a larger LCD viewport. */
final class PortableFramePlacement {
  private PortableFramePlacement() {}

  static float verticalOffset(float fittedScaleY, boolean topAligned) {
    if (!Float.isFinite(fittedScaleY) || fittedScaleY < 0f) return 0f;
    return topAligned ? 1f - Math.min(1f, fittedScaleY) : 0f;
  }
}
