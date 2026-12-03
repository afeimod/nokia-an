package com.nokia.ultra;

/** Pure-Java gating and migration policy for app-owned sound effects. */
final class NokiaSoundPolicy {
  private NokiaSoundPolicy() {}

  /** Uses stored choices when present; otherwise uses the upgrade/fresh-install default. */
  static boolean readPreference(boolean present, boolean storedValue, boolean defaultValue) {
    return present ? storedValue : defaultValue;
  }

  /**
   * The master flag and one category flag gate only this app's own sound effects. System audio
   * conditions are supplied by the Android adapter; they are never overridden here.
   */
  static boolean allows(
      boolean masterEnabled,
      boolean categoryEnabled,
      boolean appMuted,
      boolean activityResumed,
      boolean systemAllowsAudio) {
    return masterEnabled && categoryEnabled && !appMuted && activityResumed && systemAllowsAudio;
  }

  /** Returns true only for an immediately repeated event; callers drop it, never queue it. */
  static boolean isWithinDebounce(long nowMs, long previousMs, long minimumIntervalMs) {
    return previousMs >= 0 && nowMs >= previousMs && nowMs - previousMs < minimumIntervalMs;
  }
}
