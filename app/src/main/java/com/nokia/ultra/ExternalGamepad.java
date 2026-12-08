package com.nokia.ultra;

/** Android key-code mapping and independent joystick edge state, without Android dependencies. */
public final class ExternalGamepad {
  // Android KeyEvent constants are stable API values. Existing keyboard key codes pass through.
  public static int keyCode(int code) {
    switch (code) {
      case 96: return 23; // A -> OK
      case 97: return 2; // B -> right soft
      case 99: return 1; // X -> left soft
      case 100: return 17; // Y -> star
      case 108: return 82; // START -> menu
      case 109: return 7; // SELECT -> 0
      case 102: return 11; // L1 -> 4
      case 103: return 13; // R1 -> 6
      case 104: return 9; // L2 -> 2
      case 105: return 15; // R2 -> 8
      case 106: return 12; // left thumb -> 5
      case 107: return 18; // right thumb -> pound
      default: return code;
    }
  }
  private int horizontal, vertical;
  public int horizontal() { return horizontal; }
  public int vertical() { return vertical; }
  public void update(float x, float y, float hatX, float hatY) {
    horizontal = direction(Math.abs(hatX) > .5f ? hatX : x, horizontal);
    vertical = direction(Math.abs(hatY) > .5f ? hatY : y, vertical);
  }
  public void reset() { horizontal = vertical = 0; }
  private static int direction(float value, int previous) {
    if (!Float.isFinite(value)) return 0;
    if (value >= .55f) return 1;
    if (value <= -.55f) return -1;
    return Math.abs(value) <= .35f ? 0 : previous;
  }
}
