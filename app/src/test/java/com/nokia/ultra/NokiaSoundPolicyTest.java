package com.nokia.ultra;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NokiaSoundPolicyTest {
  @Test
  public void freshMasterDefaultsOnButStoredLegacyOffRemainsOff() {
    assertTrue(NokiaSoundPolicy.readPreference(false, false, true));
    assertFalse(NokiaSoundPolicy.readPreference(true, false, true));
    assertTrue(NokiaSoundPolicy.readPreference(true, true, false));
  }

  @Test
  public void categorySwitchesAreIndependentOfMasterAndEachOther() {
    assertTrue(NokiaSoundPolicy.allows(true, true, false, true, true));
    assertFalse(NokiaSoundPolicy.allows(true, false, false, true, true));
    assertFalse(NokiaSoundPolicy.allows(false, true, false, true, true));
  }

  @Test
  public void appMutePauseAndSystemQuietEachSuppressSound() {
    assertFalse(NokiaSoundPolicy.allows(true, true, true, true, true));
    assertFalse(NokiaSoundPolicy.allows(true, true, false, false, true));
    assertFalse(NokiaSoundPolicy.allows(true, true, false, true, false));
  }

  @Test
  public void duplicateClicksAreDroppedWithoutQueuingOrBlockingLaterClicks() {
    assertFalse(NokiaSoundPolicy.isWithinDebounce(100, -1, 35));
    assertTrue(NokiaSoundPolicy.isWithinDebounce(120, 100, 35));
    assertFalse(NokiaSoundPolicy.isWithinDebounce(135, 100, 35));
    assertFalse(NokiaSoundPolicy.isWithinDebounce(90, 100, 35));
  }
}
