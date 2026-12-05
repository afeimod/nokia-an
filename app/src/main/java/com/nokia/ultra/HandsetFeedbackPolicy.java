package com.nokia.ultra;

/** Independent gates for handset key sounds and the user's vibration preference. */
final class HandsetFeedbackPolicy {
  private HandsetFeedbackPolicy() {}

  static boolean allowKeySound(boolean powered, boolean booting, boolean externalSoftwareActive) {
    return powered && !booting && !externalSoftwareActive;
  }

  static boolean externalSoftwareActive(boolean nativeRunning, boolean javaRunning) {
    // Built-in applications belong to the shell and retain the user's sound settings.
    return nativeRunning || javaRunning;
  }

  static boolean allowHaptics(boolean vibrationEnabled) {
    return vibrationEnabled;
  }
}
