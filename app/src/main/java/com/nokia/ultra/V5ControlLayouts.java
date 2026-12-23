package com.nokia.ultra;

import java.util.Locale;

/** V5-only normalized controller layouts. Input IDs remain the core's existing bindings. */
public final class V5ControlLayouts {
  public static final String BRICK = "BRICK";
  private static final String[] BASE = {"UP", "DOWN", "LEFT", "RIGHT", "OK", "0", "*", "#"};
  private static final String[] SIX_BUTTON = {
      "UP", "DOWN", "LEFT", "RIGHT", "OK", "0", "*", "#", "1", "3", "7", "9"};
  private static final String[] SHOULDER_BUTTONS = {
      "UP", "DOWN", "LEFT", "RIGHT", "OK", "0", "*", "#", "7", "9"};

  private V5ControlLayouts() { }

  public static String normalize(String profile) {
    if (profile == null) return "";
    String value = profile.trim().toUpperCase(Locale.ROOT);
    if ("NES".equals(value) || "FDS".equals(value)) return "FC";
    if ("MEGA DRIVE".equals(value) || "GENESIS".equals(value)) return "MD";
    if ("PC ENGINE".equals(value) || "TURBOGRAFX-16".equals(value)) return "PCE";
    return value;
  }

  public static boolean isConsole(String profile) {
    switch (normalize(profile)) {
      case "FC": case "SFC": case "GB": case "GBC": case "GBA": case "MD": case "PCE":
        return true;
      default: return false;
    }
  }

  public static boolean isBrick(String profile) { return BRICK.equals(normalize(profile)); }

  public static boolean isConsoleButtonProfile(String profile) { return isConsole(profile); }

  /** Semantic visual families used by the V5-only canvas renderer. */
  public static String visualFamily(String profile) {
    switch (normalize(profile)) {
      case "FC": return "classic-8bit";
      case "SFC": return "snes-six-button";
      case "GB": return "gameboy";
      case "GBC": return "gameboy-color";
      case "GBA": return "gameboy-advance";
      case "MD": return "mega-drive-six-button";
      case "PCE": return "pc-engine-six-button";
      default: return "";
    }
  }

  /** Button face color per profile and logical V5 key; independent of Android UI classes. */
  public static int buttonColor(String profile, String key) {
    String system = normalize(profile);
    String control = key == null ? "" : key;
    if ("MD".equals(system)) {
      if ("OK".equals(control)) return 0xffdf2428;
      if ("0".equals(control)) return 0xff2187d2;
      if ("1".equals(control)) return 0xffebd63a;
      if ("3".equals(control)) return 0xffdf2428;
      if ("7".equals(control)) return 0xfff5f0e5;
      if ("9".equals(control)) return 0xff2187d2;
      return 0xff354458;
    }
    if ("PCE".equals(system)) {
      if ("OK".equals(control)) return 0xffec3535;
      if ("0".equals(control)) return 0xffe88a25;
      if ("1".equals(control)) return 0xffeecf37;
      if ("3".equals(control)) return 0xff5dba65;
      if ("7".equals(control)) return 0xff3b8dcc;
      if ("9".equals(control)) return 0xffa964c9;
      return 0xff384651;
    }
    if ("SFC".equals(system)) {
      if ("OK".equals(control)) return 0xff8e51bb;
      if ("0".equals(control)) return 0xffe53935;
      if ("1".equals(control)) return 0xffffd438;
      if ("3".equals(control)) return 0xff3a9de0;
      return 0xff43515e;
    }
    if ("GBA".equals(system)) {
      if ("OK".equals(control)) return 0xff813cc0;
      if ("0".equals(control)) return 0xffc63d57;
      if ("7".equals(control)) return 0xff435d75;
      if ("9".equals(control)) return 0xff435d75;
      return 0xff394a5c;
    }
    if ("GBC".equals(system)) {
      if ("OK".equals(control)) return 0xff8245bd;
      if ("0".equals(control)) return 0xffd93854;
      return 0xff455568;
    }
    if ("GB".equals(system)) {
      if ("OK".equals(control)) return 0xff6d356c;
      if ("0".equals(control)) return 0xff4a304c;
      return 0xff495566;
    }
    // FC's original controller is a dark wine-purple pad and red action buttons.
    if ("OK".equals(control)) return 0xffc92938;
    if ("0".equals(control)) return 0xffbc2636;
    return 0xff514051;
  }

  public static int dpadColor(String profile) {
    switch (normalize(profile)) {
      case "FC": return 0xff514051;
      case "GB": return 0xff515565;
      case "GBC": return 0xff455568;
      case "GBA": return 0xff364758;
      case "SFC": return 0xff565c64;
      case "MD": return 0xff31404f;
      case "PCE": return 0xff3a4d58;
      default: return 0xff354451;
    }
  }

  /** The displayed semantic label for a built-in mapping; custom host labels take priority. */
  public static String semanticLabel(String profile, String key) {
    String system = normalize(profile);
    if ("UP".equals(key)) return "▲";
    if ("DOWN".equals(key)) return "▼";
    if ("LEFT".equals(key)) return "◀";
    if ("RIGHT".equals(key)) return "▶";
    if ("OK".equals(key)) return "A";
    if ("0".equals(key)) return "PCE".equals(system) ? "II" : "B";
    if ("1".equals(key)) return "MD".equals(system) ? "X" : "PCE".equals(system) ? "III" : "Y";
    if ("3".equals(key)) return "MD".equals(system) ? "C" : "PCE".equals(system) ? "IV" : "X";
    if ("7".equals(key)) return "MD".equals(system) ? "Y" : "PCE".equals(system) ? "V" : "L";
    if ("9".equals(key)) return "MD".equals(system) ? "Z" : "PCE".equals(system) ? "VI" : "R";
    if ("*".equals(key)) return "MD".equals(system) ? "MODE" : "SEL";
    if ("#".equals(key)) return "PCE".equals(system) ? "RUN" : "START";
    return key;
  }

  /** Complete edit-time controls supported by the platform; host filters unavailable bindings. */
  public static String[] consoleKeys(String profile) {
    switch (normalize(profile)) {
      case "FC": case "GB": case "GBC": return BASE.clone();
      case "GBA": return SHOULDER_BUTTONS.clone();
      case "SFC": case "MD": case "PCE": return SIX_BUTTON.clone();
      default: return new String[0];
    }
  }

  /** Editor controls are limited to keys the active runtime currently exposes. */
  public static String[] editorKeys(String profile, String[] runtimeKeys) {
    if (runtimeKeys == null || runtimeKeys.length == 0)
      return isConsole(profile) ? consoleKeys(profile) : new String[0];
    if (!isConsole(profile)) return runtimeKeys.clone();
    java.util.ArrayList<String> result = new java.util.ArrayList<>();
    for (String key : consoleKeys(profile)) {
      for (String runtimeKey : runtimeKeys) {
        if (key.equals(runtimeKey)) { result.add(key); break; }
      }
    }
    return result.toArray(new String[0]);
  }

  /** Candidate default controls, excluding digits that the selected core cannot receive. */
  public static String[] consoleDefaults(String profile) { return consoleKeys(profile); }

  /** Place a square-pixel four-way pad; normalized rectangles differ by orientation. */
  public static void fitDirectionPad(FramelessLayout layout, int viewportWidth, int viewportHeight) {
    if (layout == null || viewportWidth <= 0 || viewportHeight <= 0) return;
    float cellPx = Math.max(36f, Math.min(viewportWidth, viewportHeight) * .13f);
    float cellW = Math.min(.16f, cellPx / viewportWidth);
    float cellH = Math.min(.28f, cellPx / viewportHeight);
    float cx = .20f, cy = .78f;
    place(layout, "UP", cx - cellW / 2f, cy - 1.5f * cellH, cellW, cellH);
    place(layout, "LEFT", cx - 1.5f * cellW, cy - cellH / 2f, cellW, cellH);
    place(layout, "RIGHT", cx + .5f * cellW, cy - cellH / 2f, cellW, cellH);
    place(layout, "DOWN", cx - cellW / 2f, cy + .5f * cellH, cellW, cellH);
  }

  /** Landscape-specific pad geometry keeps the d-pad visually square on a 640×360 LCD. */
  public static void applyLandscapePadGeometry(FramelessLayout layout) {
    if (layout == null) return;
    place(layout, "UP", .145f, .590f, .105f, .185f);
    place(layout, "LEFT", .040f, .775f, .105f, .185f);
    place(layout, "RIGHT", .250f, .775f, .105f, .185f);
    place(layout, "DOWN", .145f, .850f, .105f, .110f);
    place(layout, "OK", .430f, .765f, .085f, .170f);
  }

  public static void applyConsoleLandscapeDefaults(FramelessLayout layout, String profile) {
    if (layout == null || !isConsole(profile)) return;
    applyLandscapePadGeometry(layout);
    place(layout, "0", .840f, .790f, .105f, .170f);
    place(layout, "*", .700f, .875f, .105f, .085f);
    place(layout, "#", .840f, .875f, .105f, .085f);
    String system = normalize(profile);
    if ("SFC".equals(system)) {
      place(layout, "1", .835f, .630f, .105f, .125f);
      place(layout, "3", .700f, .630f, .105f, .125f);
      place(layout, "7", .640f, .555f, .125f, .070f);
      place(layout, "9", .825f, .555f, .125f, .070f);
    } else if ("GBA".equals(system)) {
      place(layout, "7", .650f, .610f, .125f, .095f);
      place(layout, "9", .820f, .610f, .125f, .095f);
    } else if ("MD".equals(system) || "PCE".equals(system)) {
      place(layout, "1", .630f, .690f, .105f, .130f);
      place(layout, "3", .835f, .690f, .105f, .130f);
      place(layout, "7", .730f, .615f, .105f, .130f);
      place(layout, "9", .835f, .810f, .105f, .130f);
    }
  }

  /** Connected 8-way D-pad bounds for the current layout. */
  public static float[] directionPadBounds(FramelessLayout layout) {
    if (layout == null) return new float[] {0, 0, 0, 0};
    FramelessLayout.Item up = layout.item("UP"), down = layout.item("DOWN");
    FramelessLayout.Item left = layout.item("LEFT"), right = layout.item("RIGHT");
    if (up == null || down == null || left == null || right == null)
      return new float[] {0, 0, 0, 0};
    float horizontalLeft = left.left, horizontalRight = right.left + right.width;
    float verticalTop = up.top, verticalBottom = down.top + down.height;
    return new float[] {Math.min(horizontalLeft, up.left), Math.min(verticalTop, left.top),
        Math.max(horizontalRight, up.left + up.width), Math.max(verticalBottom, left.top + left.height)};
  }

  /** Joystick regions have a small center deadzone and forgiving invisible outer hit slop. */
  public static final float JOYSTICK_DEAD_ZONE_FRACTION = .04f;
  public static final float JOYSTICK_HIT_RADIUS_SCALE = 1.32f;

  /** Pixel hit test matching the joystick well, including forgiving invisible edge slop. */
  public static boolean directionPadContains(FramelessLayout layout, float x, float y,
      float viewWidth, float viewHeight, boolean joystick) {
    if (layout == null || viewWidth <= 0 || viewHeight <= 0) return false;
    float[] bounds = directionPadBounds(layout);
    float left = bounds[0] * viewWidth, top = bounds[1] * viewHeight;
    float right = bounds[2] * viewWidth, bottom = bounds[3] * viewHeight;
    if (!joystick) return x >= left && x <= right && y >= top && y <= bottom;
    float cx = (left + right) / 2f, cy = (top + bottom) / 2f;
    float radius = Math.min(right - left, bottom - top) / 2f * JOYSTICK_HIT_RADIUS_SCALE;
    float dx = x - cx, dy = y - cy;
    return radius > 0 && dx * dx + dy * dy <= radius * radius;
  }

  /** Direction chosen from joystick geometry; only a compact central deadzone maps to no key. */
  public static String joystickKeyAt(FramelessLayout layout, float nx, float ny,
      float viewWidth, float viewHeight) {
    if (layout == null || viewWidth <= 0 || viewHeight <= 0) return "";
    float[] bounds = directionPadBounds(layout);
    float left = bounds[0] * viewWidth, top = bounds[1] * viewHeight;
    float right = bounds[2] * viewWidth, bottom = bounds[3] * viewHeight;
    float cx = (left + right) / 2f, cy = (top + bottom) / 2f;
    float baseRadius = Math.min(right - left, bottom - top) / 2f;
    float dx = nx * viewWidth - cx, dy = ny * viewHeight - cy;
    float distance = (float) Math.hypot(dx, dy);
    if (baseRadius <= 0 || distance > baseRadius * JOYSTICK_HIT_RADIUS_SCALE) return "";
    float deadZone = baseRadius * JOYSTICK_DEAD_ZONE_FRACTION;
    return EightWayDirectionPolicy.key(dx, dy, deadZone, .58f);
  }

  /** Move all four directional rectangles together, preserving their relative geometry. */
  public static void moveDirectionPad(FramelessLayout layout, float dx, float dy) {
    if (layout == null || !FramelessLayout.finite(dx) || !FramelessLayout.finite(dy)) return;
    float[] bounds = directionPadBounds(layout);
    float clampedX = Math.max(-bounds[0], Math.min(1 - bounds[2], dx));
    float clampedY = Math.max(-bounds[1], Math.min(1 - bounds[3], dy));
    for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT"})
      layout.move(key, clampedX, clampedY);
  }

  /** Resize the connected pad as a group, keeping each directional rectangle's relative layout. */
  public static void resizeDirectionPad(FramelessLayout layout, int corner, float dx, float dy) {
    if (layout == null || corner < 0 || corner > 3 || !FramelessLayout.finite(dx)
        || !FramelessLayout.finite(dy)) return;
    float[] old = directionPadBounds(layout);
    float oldWidth = old[2] - old[0], oldHeight = old[3] - old[1];
    if (oldWidth <= 0 || oldHeight <= 0) return;
    boolean leftCorner = corner == 0 || corner == 3;
    boolean topCorner = corner == 0 || corner == 1;
    float minScaleX = 0, minScaleY = 0;
    for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT"}) {
      FramelessLayout.Item item = layout.item(key);
      minScaleX = Math.max(minScaleX, FramelessLayout.MIN_SIZE / item.width);
      minScaleY = Math.max(minScaleY, FramelessLayout.MIN_SIZE / item.height);
    }
    float scaleX = leftCorner ? (oldWidth - dx) / oldWidth : (oldWidth + dx) / oldWidth;
    float scaleY = topCorner ? (oldHeight - dy) / oldHeight : (oldHeight + dy) / oldHeight;
    scaleX = FramelessLayout.clamp(scaleX, minScaleX, (leftCorner ? old[2] : 1 - old[0]) / oldWidth);
    scaleY = FramelessLayout.clamp(scaleY, minScaleY, (topCorner ? old[3] : 1 - old[1]) / oldHeight);
    float newLeft = leftCorner ? old[2] - oldWidth * scaleX : old[0];
    float newTop = topCorner ? old[3] - oldHeight * scaleY : old[1];
    for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT"}) {
      FramelessLayout.Item item = layout.item(key);
      item.left = newLeft + (item.left - old[0]) * scaleX;
      item.top = newTop + (item.top - old[1]) * scaleY;
      item.width *= scaleX;
      item.height *= scaleY;
      item.normalize();
    }
  }

  /**
   * Position supported core controls as a controller: left-side connected D-pad, discrete
   * center action key outside it, and system-specific face/utility buttons on the right.
   */
  public static void applyConsoleDefaults(FramelessLayout layout, String profile) {
    if (layout == null || !isConsole(profile)) return;
    resetKeyVisibility(layout);
    String[] keys = consoleKeys(profile);
    for (String key : keys) {
      FramelessLayout.Item item = layout.item(key);
      if (item != null) { item.visible = true; item.visibilityCustomized = false; }
    }
    place(layout, "UP", .155f, .665f, .13f, .078f);
    place(layout, "LEFT", .025f, .743f, .13f, .078f);
    place(layout, "RIGHT", .285f, .743f, .13f, .078f);
    place(layout, "DOWN", .155f, .821f, .13f, .078f);

    // A free-standing A/confirm button is intentionally clear of the d-pad footprint.
    place(layout, "OK", .465f, .764f, .105f, .080f);
    place(layout, "0", .835f, .810f, .125f, .090f);
    place(layout, "*", .665f, .900f, .125f, .068f);
    place(layout, "#", .830f, .900f, .125f, .068f);

    String system = normalize(profile);
    if ("SFC".equals(system)) {
      place(layout, "1", .835f, .675f, .105f, .075f); // Y
      place(layout, "3", .705f, .675f, .105f, .075f); // X
      place(layout, "7", .620f, .622f, .130f, .060f); // L
      place(layout, "9", .820f, .622f, .130f, .060f); // R
    } else if ("GBA".equals(system)) {
      place(layout, "7", .635f, .650f, .135f, .065f); // L
      place(layout, "9", .820f, .650f, .135f, .065f); // R
    } else if ("MD".equals(system)) {
      place(layout, "1", .625f, .680f, .115f, .078f); // X
      place(layout, "3", .835f, .680f, .115f, .078f); // C
      place(layout, "7", .730f, .635f, .115f, .078f); // Y
      place(layout, "9", .835f, .780f, .115f, .078f); // Z
    } else if ("PCE".equals(system)) {
      place(layout, "1", .625f, .680f, .115f, .078f); // III
      place(layout, "3", .835f, .680f, .115f, .078f); // IV
      place(layout, "7", .730f, .635f, .115f, .078f); // V
      place(layout, "9", .835f, .780f, .115f, .078f); // VI
    }
  }

  private static void resetKeyVisibility(FramelessLayout layout) {
    for (String key : FramelessLayout.KEYS) {
      FramelessLayout.Item item = layout.item(key);
      if (item != null) { item.visible = false; item.visibilityCustomized = false; }
    }
  }

  private static void place(FramelessLayout layout, String key,
      float x, float y, float width, float height) {
    FramelessLayout.Item item = layout.item(key);
    if (item == null) return;
    item.left = x; item.top = y; item.width = width; item.height = height;
    item.normalize();
  }
}
