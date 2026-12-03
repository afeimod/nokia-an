package com.nokia.ultra;

/** Invalidates callbacks from an earlier selection, even if the same item is selected again. */
final class SelectionState {
  private boolean selected;
  private long generation;

  boolean isSelected() {
    return selected;
  }

  long select(boolean value) {
    if (selected != value) {
      selected = value;
      generation++;
    }
    return generation;
  }

  /**
   * Keeps the selected indicator visible before its decorative focus animation gets a frame.
   * Deselection stays synchronous, while the animation may still grow the highlight afterward.
   */
  float highlightProgress(float animatedProgress) {
    if (!selected) return 0f;
    return Math.max(0.20f, Math.min(1f, animatedProgress));
  }

  boolean acceptsAnimation(long token) {
    return selected && generation == token;
  }

  void detach() {
    selected = false;
    generation++;
  }
}
