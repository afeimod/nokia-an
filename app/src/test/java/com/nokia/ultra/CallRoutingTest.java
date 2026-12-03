package com.nokia.ultra;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CallRoutingTest {
  @Test
  public void externalChoiceNeverIncludesUltraEvenWhenItIsDefault() {
    assertFalse(
        CallRouting.isExternalDialer(
            "com.nokia.ultra", "com.nokia.ultra", ".MainActivity", true, true));
    assertFalse(
        CallRouting.isExternalDialer(
            "com.nokia.ultra", "com.nokia.ultra", ".DialAlias", true, true));
  }

  @Test
  public void enabledExternalDialerDoesNotRequireUltraDefaultRole() {
    assertTrue(
        CallRouting.isExternalDialer(
            "com.nokia.ultra", "com.android.dialer", ".DialActivity", true, true));
  }

  @Test
  public void unavailableAndPrivateActivitiesCannotBeOffered() {
    assertFalse(
        CallRouting.isExternalDialer(
            "com.nokia.ultra", "com.android.dialer", ".DialActivity", false, true));
    assertFalse(
        CallRouting.isExternalDialer(
            "com.nokia.ultra", "com.android.dialer", ".DialActivity", true, false));
  }

  @Test
  public void incompleteResolverEntriesCannotBeOffered() {
    assertFalse(CallRouting.isExternalDialer("com.nokia.ultra", null, ".DialActivity", true, true));
    assertFalse(CallRouting.isExternalDialer("com.nokia.ultra", "", ".DialActivity", true, true));
    assertFalse(
        CallRouting.isExternalDialer("com.nokia.ultra", "com.android.dialer", null, true, true));
    assertFalse(
        CallRouting.isExternalDialer("com.nokia.ultra", "com.android.dialer", "", true, true));
  }
}
