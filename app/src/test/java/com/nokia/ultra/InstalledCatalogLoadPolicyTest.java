package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public final class InstalledCatalogLoadPolicyTest {
  @Test
  public void coldStartFirstBootAndAllPagesShareOneLoad() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long cold = state.request();
    assertNotEquals(InstalledCatalogLoadPolicy.NO_LOAD, cold);
    state.boot();
    assertTrue(state.isLoading());
    for (int i = 0; i < 20; i++) assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
    assertEquals(InstalledCatalogLoadPolicy.Completion.PUBLISHED, state.finish(cold, true));
    assertTrue(state.isCurrent());
    assertFalse(state.isLoading());
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
  }

  @Test
  public void laterHandsetBootCreatesOneNewRevisionWithoutDuplicatingInFlightWork() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    state.boot();
    long first = state.request();
    state.finish(first, true);
    state.boot();
    assertFalse(state.isCurrent());
    long reboot = state.request();
    assertNotEquals(first, reboot);
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
    assertEquals(InstalledCatalogLoadPolicy.Completion.PUBLISHED, state.finish(reboot, true));
    assertTrue(state.isCurrent());
  }

  @Test
  public void invalidationsDuringLoadCoalesceAndOldResultCannotPublish() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long old = state.request();
    state.invalidate();
    state.invalidate();
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
    assertEquals(InstalledCatalogLoadPolicy.Completion.STALE, state.finish(old, true));
    assertFalse(state.isCurrent());
    long followUp = state.request();
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
    assertEquals(InstalledCatalogLoadPolicy.Completion.PUBLISHED, state.finish(followUp, true));
    assertTrue(state.isCurrent());
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
  }

  @Test
  public void failureReleasesSlotForExplicitRetryWithoutCachingFailure() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long failed = state.request();
    assertEquals(InstalledCatalogLoadPolicy.Completion.FAILED, state.finish(failed, false));
    assertFalse(state.isCurrent());
    assertFalse(state.isLoading());
    long retry = state.request();
    assertNotEquals(InstalledCatalogLoadPolicy.NO_LOAD, retry);
    assertNotEquals(failed, retry);
    assertEquals(InstalledCatalogLoadPolicy.Completion.IGNORED, state.finish(failed, true));
    assertTrue(state.isLoading());
    assertEquals(InstalledCatalogLoadPolicy.Completion.PUBLISHED, state.finish(retry, true));
  }

  @Test
  public void staleFailureStillRequestsLatestRevisionInsteadOfCachingAnError() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long old = state.request();
    state.invalidate();
    assertEquals(InstalledCatalogLoadPolicy.Completion.STALE, state.finish(old, false));
    assertNotEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
  }

  @Test
  public void lateOrDuplicateCompletionCannotReleaseAnotherLoad() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long first = state.request();
    state.invalidate();
    state.finish(first, true);
    long next = state.request();
    assertEquals(InstalledCatalogLoadPolicy.Completion.IGNORED, state.finish(first, true));
    assertTrue(state.isLoading());
    assertEquals(InstalledCatalogLoadPolicy.Completion.PUBLISHED, state.finish(next, true));
  }

  @Test
  public void destroyRejectsQueuedRequestsAndAllLateCompletions() {
    InstalledCatalogLoadPolicy state = new InstalledCatalogLoadPolicy();
    long queued = state.request();
    state.destroy();
    state.boot();
    state.invalidate();
    assertEquals(InstalledCatalogLoadPolicy.NO_LOAD, state.request());
    assertEquals(InstalledCatalogLoadPolicy.Completion.IGNORED, state.finish(queued, true));
    assertFalse(state.isCurrent());
    assertFalse(state.isLoading());
  }
}
