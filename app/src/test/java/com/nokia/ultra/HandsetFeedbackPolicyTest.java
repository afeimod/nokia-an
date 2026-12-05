package com.nokia.ultra;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HandsetFeedbackPolicyTest {
  @Test
  public void poweredIdleHandsetAllowsKeySound() {
    assertTrue(HandsetFeedbackPolicy.allowKeySound(true, false, false));
  }

  @Test
  public void softwareAndGamesMuteHandsetKeySoundForEveryPowerAndBootState() {
    for (boolean powered : new boolean[] {false, true}) {
      for (boolean booting : new boolean[] {false, true}) {
        assertFalse(HandsetFeedbackPolicy.allowKeySound(powered, booting, true));
      }
    }
  }

  @Test
  public void powerOffOrBootingSuppressesKeySoundWithoutSoftware() {
    assertFalse(HandsetFeedbackPolicy.allowKeySound(false, false, false));
    assertFalse(HandsetFeedbackPolicy.allowKeySound(false, true, false));
    assertFalse(HandsetFeedbackPolicy.allowKeySound(true, true, false));
  }

  @Test
  public void softwareMuteStillAllowsEnabledVibration() {
    assertFalse(HandsetFeedbackPolicy.allowKeySound(true, false, true));
    assertTrue(HandsetFeedbackPolicy.allowHaptics(true));
  }

  @Test
  public void disabledVibrationBlocksHapticsEvenWhenKeySoundIsAllowed() {
    assertTrue(HandsetFeedbackPolicy.allowKeySound(true, false, false));
    assertFalse(HandsetFeedbackPolicy.allowHaptics(false));
  }

  @Test
  public void builtInApplicationsRetainConfiguredKeySoundsWithoutExternalRuntime() {
    boolean external = HandsetFeedbackPolicy.externalSoftwareActive(false, false);
    assertFalse(external);
    assertTrue(HandsetFeedbackPolicy.allowKeySound(true, false, external));
  }

  @Test
  public void onlyNativeAndJavaRuntimeActivitySuppressesShellKeySounds() {
    assertTrue(HandsetFeedbackPolicy.externalSoftwareActive(true, false));
    assertTrue(HandsetFeedbackPolicy.externalSoftwareActive(false, true));
    assertTrue(HandsetFeedbackPolicy.externalSoftwareActive(true, true));
    for (boolean nativeRunning : new boolean[] {false, true}) {
      for (boolean javaRunning : new boolean[] {false, true}) {
        boolean external = HandsetFeedbackPolicy.externalSoftwareActive(nativeRunning, javaRunning);
        assertTrue(
            HandsetFeedbackPolicy.allowKeySound(true, false, external)
                == (!nativeRunning && !javaRunning));
      }
    }
  }

  @Test
  public void softwareMuteAndDisabledVibrationSuppressBothFeedbackTypes() {
    assertFalse(HandsetFeedbackPolicy.allowKeySound(true, false, true));
    assertFalse(HandsetFeedbackPolicy.allowHaptics(false));
  }
}
