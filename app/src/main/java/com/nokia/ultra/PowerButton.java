package com.nokia.ultra;

/** One hold produces at most one power action; early release/move cancels it. */
final class PowerButton {
  static final long HOLD_MILLIS = 1000;
  private long started;
  private boolean down, fired;

  void press(long now) {
    started = now;
    down = true;
    fired = false;
  }

  boolean fire(long now) {
    if (!down || fired || now - started < HOLD_MILLIS) return false;
    fired = true;
    return true;
  }

  void cancel() {
    down = false;
  }

  float progress(long now) {
    return down ? Math.min(1, Math.max(0, (now - started) / (float) HOLD_MILLIS)) : 0;
  }

  boolean consumed() {
    return fired;
  }
}
