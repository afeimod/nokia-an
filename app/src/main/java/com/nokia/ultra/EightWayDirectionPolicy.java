package com.nokia.ultra;

/** Maps an analog/virtual rocker position to one or two concurrent direction keys. */
public final class EightWayDirectionPolicy {
  private EightWayDirectionPolicy() {}

  public static String key(float dx, float dy, float deadZone, float diagonalThreshold) {
    if (Float.isNaN(dx) || Float.isInfinite(dx) || Float.isNaN(dy) || Float.isInfinite(dy)
        || Float.isNaN(deadZone) || Float.isInfinite(deadZone)
        || Math.hypot(dx, dy) <= Math.max(0, deadZone)) return "";
    double ax = Math.abs(dx), ay = Math.abs(dy);
    if (ax == 0) return dy < 0 ? "UP" : "DOWN";
    if (ay == 0) return dx < 0 ? "LEFT" : "RIGHT";
    double ratio = ay / ax;
    if (ratio >= Math.max(0.25, diagonalThreshold)
        && ratio <= 1.0 / Math.max(0.25, diagonalThreshold)) {
      return (dy < 0 ? "UP" : "DOWN") + "+" + (dx < 0 ? "LEFT" : "RIGHT");
    }
    return ax > ay ? (dx < 0 ? "LEFT" : "RIGHT") : (dy < 0 ? "UP" : "DOWN");
  }

  public static boolean isChord(String key) {
    if (key == null) return false;
    String[] parts = key.split("\\+", -1);
    return parts.length == 2 && cardinal(parts[0]) && cardinal(parts[1])
        && !parts[0].equals(parts[1]);
  }

  private static boolean cardinal(String value) {
    return "UP".equals(value) || "DOWN".equals(value) || "LEFT".equals(value) || "RIGHT".equals(value);
  }
}
