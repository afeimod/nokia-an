package com.nokia.ultra;

/** Monotonic-clock stability filter for LCD-only automatic rotation. */
public final class LcdAutoRotationPolicy {
  public static final long STABLE_MILLIS = 800;
  public static final long MIN_INTERVAL_MILLIS = 1400;

  private int rotation;
  private int candidate = -1;
  private long candidateSince;
  private long lastCommitAt = -1;
  private long lastObservedAt = -1;

  public void reset(int currentRotation) {
    rotation = LcdDisplayPolicy.normalizeRotation(currentRotation);
    candidate = -1;
    candidateSince = 0;
    lastCommitAt = -1;
    lastObservedAt = -1;
  }

  /** Unknown/diagonal readings cancel the pending turn instead of completing a stale one. */
  public int update(int orientation, long now) {
    now = checkedTime(now);
    if (orientation < 0) {
      candidate = -1;
      return rotation;
    }
    int proposed = LcdDisplayPolicy.sensorRotation(orientation, rotation);
    if (proposed == rotation) {
      candidate = -1;
    } else if (proposed != candidate) {
      candidate = proposed;
      candidateSince = now;
    }
    return settle(now);
  }

  /** Allows a steady, unchanged angle to settle even when Android sends no new angle event. */
  public int settle(long now) {
    now = checkedTime(now);
    if (candidate >= 0 && nextDelayMillis(now) == 0) {
      rotation = candidate;
      candidate = -1;
      lastCommitAt = now;
    }
    return rotation;
  }

  /** Returns -1 without a candidate, otherwise the delay until the sole pending commit. */
  public long nextDelayMillis(long now) {
    now = Math.max(0, now);
    if (candidate < 0) return -1;
    long stableRemaining = Math.max(0, STABLE_MILLIS - (now - candidateSince));
    long intervalRemaining =
        lastCommitAt < 0 ? 0 : Math.max(0, MIN_INTERVAL_MILLIS - (now - lastCommitAt));
    return Math.max(stableRemaining, intervalRemaining);
  }

  private long checkedTime(long now) {
    now = Math.max(0, now);
    if (lastObservedAt >= 0 && now < lastObservedAt) {
      candidate = -1;
      lastCommitAt = -1;
    }
    lastObservedAt = now;
    return now;
  }
}
