package com.nokia.ultra;

/** Edge swipe thresholds and direction classification for the touch LCD. */
public final class LcdGesturePolicy {
  public enum Gesture { NONE, BACK, HOME, TASKS }
  // Coordinates arrive after the parent's transform, so these are LCD pixels, never device dp.
  public static final float EDGE = 28f;
  public static final float THRESHOLD = 64f;
  private LcdGesturePolicy() {}

  /** Tracks eligibility for one DOWN ... UP stream; cancellation is sticky until the next DOWN. */
  static final class Sequence {
    private float startX, startY;
    private boolean eligible;

    void begin(float x, float y, float width, float height, int pointerCount) {
      startX = x;
      startY = y;
      eligible = pointerCount == 1 && finite(x) && finite(y) && width > 0 && height > 0
          && x >= 0 && x <= width && y >= 0 && y <= height
          && (x <= EDGE || x >= width - EDGE || y <= EDGE || y >= height - EDGE);
    }

    void cancel() { eligible = false; }

    Gesture move(float x, float y, float width, float height, int pointerCount) {
      if (pointerCount != 1) cancel();
      if (!eligible) return Gesture.NONE;
      Gesture result = classify(startX, startY, x, y, width, height, EDGE, THRESHOLD, pointerCount);
      if (result != Gesture.NONE) cancel(); // A stream can claim at most one navigation action.
      return result;
    }
  }

  public static Gesture classify(float startX, float startY, float endX, float endY,
      float width, float height, float edge, float threshold) {
    return classify(startX, startY, endX, endY, width, height, edge, threshold, 1);
  }

  /** Multi-pointer sequences are never eligible to become system-edge gestures. */
  public static Gesture classify(float startX, float startY, float endX, float endY,
      float width, float height, float edge, float threshold, int pointerCount) {
    if (pointerCount != 1 || !finite(startX) || !finite(startY) || !finite(endX) || !finite(endY)
        || !(width > 0) || !(height > 0) || !(edge >= 0) || !(threshold > 0)
        || startX < 0 || startX > width || startY < 0 || startY > height) return Gesture.NONE;
    float dx = endX - startX, dy = endY - startY;
    if (Math.abs(dx) >= threshold && Math.abs(dx) >= Math.abs(dy) * 1.25f) {
      if (startX <= edge && dx > 0 || startX >= width - edge && dx < 0) return Gesture.BACK;
    }
    if (Math.abs(dy) >= threshold && Math.abs(dy) >= Math.abs(dx) * 1.25f) {
      if (startY >= height - edge && dy < 0) return Gesture.HOME;
      if (startY <= edge && dy > 0) return Gesture.TASKS;
    }
    return Gesture.NONE;
  }

  private static boolean finite(float value) {
    return !Float.isNaN(value) && !Float.isInfinite(value);
  }
}
