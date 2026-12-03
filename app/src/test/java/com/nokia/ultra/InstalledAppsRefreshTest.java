package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public final class InstalledAppsRefreshTest {
  @Test
  public void normalListReloadAndResumeNeverResetGuest() {
    InstalledAppsRefresh state = new InstalledAppsRefresh();
    assertFalse(
        state.refreshWhenIdle(
            true,
            () -> {
              throw new AssertionError("unexpected reset");
            }));
    assertFalse(state.isPending());
  }

  @Test
  public void installationRefreshWaitsForIdleAndRunsOnlyOnce() {
    InstalledAppsRefresh state = new InstalledAppsRefresh();
    state.installationAttempted();
    int[] resets = {0};
    InstalledAppsRefresh.Refresh reset =
        () -> {
          resets[0]++;
          return true;
        };
    assertFalse(state.refreshWhenIdle(false, reset));
    assertTrue(state.isPending());
    assertEquals(0, resets[0]);
    assertTrue(state.refreshWhenIdle(true, reset));
    assertFalse(state.refreshWhenIdle(true, reset));
    assertEquals(1, resets[0]);
    assertFalse(state.isPending());
  }

  @Test
  public void failedNativeRefreshRemainsPendingForNextIdleReload() {
    InstalledAppsRefresh state = new InstalledAppsRefresh();
    state.installationAttempted();
    assertFalse(state.refreshWhenIdle(true, () -> false));
    assertTrue(state.isPending());
    assertTrue(state.refreshWhenIdle(true, () -> true));
    assertFalse(state.isPending());
  }

  @Test
  public void thrownNativeFailureDoesNotLosePendingRefresh() {
    InstalledAppsRefresh state = new InstalledAppsRefresh();
    state.installationAttempted();
    try {
      state.refreshWhenIdle(
          true,
          () -> {
            throw new IllegalStateException("JNI unavailable");
          });
      fail("expected native failure");
    } catch (IllegalStateException expected) {
      assertTrue(state.isPending());
    }
    assertTrue(state.refreshWhenIdle(true, () -> true));
  }

  @Test
  public void multipleInstallAttemptsCoalesceAndNextInstallInvalidatesAgain() {
    InstalledAppsRefresh state = new InstalledAppsRefresh();
    state.installationAttempted();
    state.installationAttempted();
    assertTrue(state.refreshWhenIdle(true, () -> true));
    assertFalse(state.refreshWhenIdle(true, () -> true));
    state.installationAttempted();
    assertTrue(state.refreshWhenIdle(true, () -> true));
  }
}
