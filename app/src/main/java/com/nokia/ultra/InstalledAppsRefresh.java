package com.nokia.ultra;

/** Tracks SIS registry changes separately from UI-list reloads. No Android or JNI dependency. */
final class InstalledAppsRefresh {
  interface Refresh {
    boolean run();
  }

  private boolean registryDirty;

  /** Even a cancelled/failed native install may have changed files before returning. */
  synchronized void installationAttempted() {
    registryDirty = true;
  }

  /** Clear only after a confirmed refresh; never interrupt a running guest. */
  synchronized boolean refreshWhenIdle(boolean runtimeIdle, Refresh refresh) {
    if (!registryDirty || !runtimeIdle) return false;
    if (!refresh.run()) return false;
    registryDirty = false;
    return true;
  }

  synchronized boolean isPending() {
    return registryDirty;
  }
}
