package com.nokia.ultra;

/** Geometry for the visible V5 joystick puck, clamped so its full body stays inside the well. */
public final class JoystickVisualPolicy {
  private JoystickVisualPolicy() {}
  public static float[] clampCenter(float cx, float cy, float targetX, float targetY,
      float outerRadius, float puckRadius) {
    float maxDistance = Math.max(0f, outerRadius - Math.max(0f, puckRadius));
    float dx = targetX - cx, dy = targetY - cy;
    float distance = (float) Math.hypot(dx, dy);
    if (distance > maxDistance && distance > 0f) {
      float scale = maxDistance / distance;
      dx *= scale; dy *= scale;
    }
    return new float[] {cx + dx, cy + dy};
  }
}
