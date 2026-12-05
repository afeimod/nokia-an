package com.nokia.ultra;

/** Main-thread state for one shared, revisioned installed-app catalogue load. No Android/JNI. */
final class InstalledCatalogLoadPolicy {
  static final long NO_LOAD = -1;

  enum Completion { PUBLISHED, STALE, FAILED, IGNORED }

  private long revision;
  private long loadedRevision = NO_LOAD;
  private long inFlight = NO_LOAD;
  private long inFlightRevision = NO_LOAD;
  private long nextToken;
  private boolean booted, destroyed;

  /** onCreate prewarming and the first handset boot share the same revision. */
  void boot() {
    if (destroyed) return;
    if (booted) invalidate();
    booted = true;
  }

  void invalidate() {
    if (!destroyed) revision++;
  }

  /** Returns a load token only when no load is in flight and this revision is not cached. */
  long request() {
    if (destroyed || inFlight != NO_LOAD || isCurrent()) return NO_LOAD;
    inFlightRevision = revision;
    inFlight = nextToken++;
    return inFlight;
  }

  /** Stale completions release the slot but may not publish; the caller schedules one follow-up. */
  Completion finish(long token, boolean success) {
    if (destroyed || token == NO_LOAD || token != inFlight) return Completion.IGNORED;
    inFlight = NO_LOAD;
    long completedRevision = inFlightRevision;
    inFlightRevision = NO_LOAD;
    if (completedRevision != revision) return Completion.STALE;
    if (!success) return Completion.FAILED;
    loadedRevision = completedRevision;
    return Completion.PUBLISHED;
  }

  boolean isCurrent() {
    return !destroyed && loadedRevision == revision;
  }

  boolean isLoading() {
    return !destroyed && inFlight != NO_LOAD;
  }

  void destroy() {
    destroyed = true;
    inFlight = NO_LOAD;
  }
}
