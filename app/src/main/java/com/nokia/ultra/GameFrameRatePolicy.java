package com.nokia.ultra;

/** Shared, Android-independent mode semantics for the Java and SIS settings. */
public final class GameFrameRatePolicy {
  public static final String NATIVE = "native";
  public static final String FPS_30 = "30";
  public static final String FPS_60 = "60";
  public static final String UNLIMITED = "unlimited";
  public static final int SIS_MAX_FPS = 255;

  private GameFrameRatePolicy() {}

  public static String normalize(String mode) {
    return FPS_30.equals(mode) || FPS_60.equals(mode) || UNLIMITED.equals(mode) ? mode : NATIVE;
  }

  /** -1 follows the original JL-Mod profile; 0 removes its presentation cap. */
  public static int javaPresentationLimit(String mode) {
    switch (normalize(mode)) {
      case FPS_30: return 30;
      case FPS_60: return 60;
      case UNLIMITED: return 0;
      default: return -1;
    }
  }

  /** -1 restores the original compat fps; pinned EKA supports only 1..255. */
  public static int sisRefreshRate(String mode) {
    switch (normalize(mode)) {
      case FPS_30: return 30;
      case FPS_60: return 60;
      case UNLIMITED: return SIS_MAX_FPS;
      default: return -1;
    }
  }
}
