package javax.microedition.lcdui;

/** Monotonic presentation pacing only. Never blocks or advances a game's clock. */
public final class PresentationFrameLimiter {
  private long lastPresentation;
  private boolean hasPresentation;

  public long delayNanos(long now, int fps) {
    if (fps <= 0 || !hasPresentation) return 0;
    long interval = (1_000_000_000L + fps - 1L) / fps;
    long elapsed = now - lastPresentation;
    return elapsed < 0 ? 0 : Math.max(0, interval - elapsed);
  }

  public void presented(long now) {
    lastPresentation = now;
    hasPresentation = true;
  }

  public void reset() {
    hasPresentation = false;
  }
}
