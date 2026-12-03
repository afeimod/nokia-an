package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import org.junit.Test;

public class BrowserKeyMappingTest {
  @Test
  public void standardProfileMapsHandsetNavigationAndDialpadToNativeKeyCodes() {
    assertEquals(KeyEvent.KEYCODE_DPAD_UP, BrowserKeyMapping.codeForControl("UP", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, BrowserKeyMapping.codeForControl("LEFT", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_ENTER, BrowserKeyMapping.codeForControl("OK", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_0, BrowserKeyMapping.codeForControl("0", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_9, BrowserKeyMapping.codeForControl("9", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_STAR, BrowserKeyMapping.codeForControl("*", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_POUND, BrowserKeyMapping.codeForControl("#", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_DEL, BrowserKeyMapping.codeForControl("CLEAR", BrowserKeyMapping.PROFILE_STANDARD));
  }

  @Test
  public void softKeysAreOptInAndMappedToF1AndF2OnlyInFullProfile() {
    assertEquals(-1, BrowserKeyMapping.codeForControl("SOFT_LEFT", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(-1, BrowserKeyMapping.codeForControl("SOFT_RIGHT", BrowserKeyMapping.PROFILE_STANDARD));
    assertEquals(KeyEvent.KEYCODE_F1, BrowserKeyMapping.codeForControl("SOFT_LEFT", BrowserKeyMapping.PROFILE_FULL));
    assertEquals(KeyEvent.KEYCODE_F2, BrowserKeyMapping.codeForControl("SOFT_RIGHT", BrowserKeyMapping.PROFILE_FULL));
    assertTrue(BrowserKeyMapping.codeForEvent(KeyEvent.KEYCODE_SOFT_LEFT, BrowserKeyMapping.PROFILE_FULL, false) == KeyEvent.KEYCODE_F1);
    assertFalse(BrowserKeyMapping.codeForEvent(KeyEvent.KEYCODE_MENU, BrowserKeyMapping.PROFILE_FULL, true) >= 0);
  }

  @Test
  public void disabledMappingLeavesOrdinaryPagesAloneButFlashModeKeepsLegacyKeys() {
    assertEquals(-1, BrowserKeyMapping.codeForControl("UP", BrowserKeyMapping.PROFILE_OFF));
    assertEquals(-1, BrowserKeyMapping.codeForEvent(KeyEvent.KEYCODE_DPAD_UP, BrowserKeyMapping.PROFILE_OFF, false));
    assertEquals(KeyEvent.KEYCODE_DPAD_UP, BrowserKeyMapping.codeForEvent(KeyEvent.KEYCODE_DPAD_UP, BrowserKeyMapping.PROFILE_OFF, true));
    assertEquals(-1, BrowserKeyMapping.codeForControl("UNKNOWN", BrowserKeyMapping.PROFILE_FULL));
  }
}
