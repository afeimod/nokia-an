package com.nokia.ultra;

import java.util.LinkedHashMap;
import java.util.Map;

/** Repeats host menu movement only; guest input keeps its own down/up contract. */
final class MenuNavigationRepeat {
  static final long HOLD_DELAY_MS = 350;
  static final long REPEAT_DELAY_MS = 80;

  interface Scheduler {
    void postDelayed(Runnable action, long milliseconds);
    void removeCallbacks(Runnable action);
  }
  interface Host {
    boolean canMove();
    void move(String direction);
  }

  private final Scheduler scheduler;
  private final Host host;
  private final Map<String, String> held = new LinkedHashMap<>();
  private Runnable pending;
  private long generation;
  private String owner = "";

  MenuNavigationRepeat(Scheduler scheduler, Host host) {
    this.scheduler = scheduler;
    this.host = host;
  }

  static boolean isDirection(String key) {
    return "UP".equals(key) || "DOWN".equals(key)
        || "LEFT".equals(key) || "RIGHT".equals(key);
  }

  boolean press(String source, String direction) {
    if (!isDirection(direction) || source == null || !host.canMove()) return false;
    if (held.containsKey(source)) return true;
    stopPending();
    held.put(source, direction);
    owner = source;
    long token = ++generation;
    host.move(direction);
    // Moving can open/close a page, which cancels this gesture synchronously.
    if (token == generation && source.equals(owner) && host.canMove())
      schedule(source, direction, token, HOLD_DELAY_MS);
    return true;
  }

  boolean release(String source) {
    boolean known = held.remove(source) != null;
    if (source != null && source.equals(owner)) {
      stopPending();
      owner = "";
      generation++;
    }
    return known;
  }

  void cancel() {
    stopPending();
    held.clear();
    owner = "";
    generation++;
  }

  private void stopPending() {
    if (pending != null) scheduler.removeCallbacks(pending);
    pending = null;
  }

  private void schedule(String source, String direction, long token, long delay) {
    pending = () -> {
      if (token != generation || !source.equals(owner) || !direction.equals(held.get(source))) return;
      pending = null;
      if (!host.canMove()) { cancel(); return; }
      host.move(direction);
      if (token == generation && source.equals(owner) && host.canMove())
        schedule(source, direction, token, REPEAT_DELAY_MS);
    };
    scheduler.postDelayed(pending, delay);
  }
}
