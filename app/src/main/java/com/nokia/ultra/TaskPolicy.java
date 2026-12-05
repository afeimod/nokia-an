package com.nokia.ultra;

/** Pure policies shared by the MENU hold gesture and retained-runtime admission checks. */
final class TaskPolicy {
  static final long MENU_HOLD_MILLIS = 600;

  private TaskPolicy() {}

  static boolean isLongMenuPress(long elapsedMillis) {
    return elapsedMillis >= MENU_HOLD_MILLIS;
  }

  /** A recognized hold consumes both the release and the old short-MENU action. */
  static boolean shouldRunShortMenuAction(long elapsedMillis, boolean longPressFired) {
    return !longPressFired && !isLongMenuPress(elapsedMillis);
  }

  /** Only one live Symbian/Java engine session is supported at a time. */
  static boolean canStartRuntime(String requestedId, Iterable<TaskSession> sessions) {
    if (sessions == null) return true;
    for (TaskSession session : sessions) {
      if (session != null && session.isLive() && session.isRuntime()) {
        if (!session.id.equals(requestedId)) return false;
      }
    }
    return true;
  }

  static boolean isRuntimeForeground(TaskSession task, boolean nativeRunning, boolean javaRunning) {
    return task != null
        && task.state() == TaskSession.State.FOREGROUND
        && ((task.kind == TaskSession.Kind.SYMBIAN && nativeRunning)
            || (task.kind == TaskSession.Kind.JAVA && javaRunning));
  }

  static boolean acceptsSessionCallback(
      String expectedId, long expectedGeneration, String currentId, long currentGeneration) {
    return expectedId != null
        && !expectedId.isEmpty()
        && expectedId.equals(currentId)
        && expectedGeneration == currentGeneration;
  }

  static boolean canDeliverInput(TaskSession owner, TaskSession current, long generation) {
    return owner != null
        && owner == current
        && owner.isLive()
        && owner.state() == TaskSession.State.FOREGROUND
        && owner.inputGeneration() == generation;
  }

  /** A disappearing highlighted tile must never retarget C/confirm to a different application. */
  static TaskSession selectedTask(
      java.util.List<TaskSession> snapshot, int index, java.util.Map<String, TaskSession> live) {
    if (snapshot == null || live == null || index < 0 || index >= snapshot.size()) return null;
    TaskSession selected = snapshot.get(index);
    return selected != null && selected.isLive() && live.get(selected.id) == selected
        ? selected
        : null;
  }

  static int moveSelection(int current, int count, int delta) {
    if (count <= 0) return -1;
    int base = current < 0 ? 0 : current;
    return ((base + delta) % count + count) % count;
  }
}
