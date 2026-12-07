package com.nokia.ultra;

/** Small, Android-free state model for a real retained LCD task. */
final class TaskSession {
  enum Kind {
    BROWSER,
    SYMBIAN,
    JAVA,
    SHELL
  }

  enum State {
    FOREGROUND,
    BACKGROUND,
    EXITED
  }

  final String id;
  final Kind kind;
  private String title;
  private State state;
  private long inputGeneration;
  private boolean launchRequested;

  TaskSession(String id, Kind kind, String title) {
    if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("task id is required");
    if (kind == null) throw new IllegalArgumentException("task kind is required");
    this.id = id;
    this.kind = kind;
    this.title = title == null || title.trim().isEmpty() ? id : title.trim();
    this.state = State.FOREGROUND;
  }

  String title() {
    return title;
  }

  State state() {
    return state;
  }

  boolean isLive() {
    return state != State.EXITED;
  }

  boolean isRuntime() {
    return kind == Kind.SYMBIAN || kind == Kind.JAVA;
  }

  void updateTitle(String value) {
    if (!isLive() || value == null || value.trim().isEmpty()) return;
    title = value.trim();
  }

  /** Surface recreation reuses a live engine; only the initial surface may request launch. */
  boolean requestLaunch() {
    if (!isLive() || !isRuntime() || launchRequested) return false;
    launchRequested = true;
    return true;
  }

  long inputGeneration() { return inputGeneration; }

  void releaseInput() { inputGeneration++; }

  void background() {
    if (isLive()) {
      releaseInput();
      state = State.BACKGROUND;
    }
  }

  void foreground() {
    if (state == State.EXITED) throw new IllegalStateException("exited task cannot be resumed");
    state = State.FOREGROUND;
  }

  void finish() {
    releaseInput();
    state = State.EXITED;
  }
}
