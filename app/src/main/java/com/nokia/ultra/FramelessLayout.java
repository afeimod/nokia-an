package com.nokia.ultra;

import java.util.LinkedHashMap;
import java.util.Map;

/** Normalized, persisted geometry. Independent of display size, density and LCD rotation. */
public final class FramelessLayout {
  public static final String LCD = "LCD";
  public static final String[] KEYS = {"SOFT_LEFT", "SOFT_RIGHT", "UP", "LEFT", "OK", "RIGHT",
      "DOWN", "MENU", "CALL", "END", "CLEAR", "POWER", "1", "2", "3", "4", "5", "6",
      "7", "8", "9", "*", "0", "#"};
  public static final float MIN_SIZE = .035f;
  public static final class Item {
    public float left, top, width, height, alpha;
    public boolean visible, visibilityCustomized;
    Item(float left, float top, float width, float height, float alpha, boolean visible) {
      this(left, top, width, height, alpha, visible, false);
    }
    Item(float left, float top, float width, float height, float alpha, boolean visible,
        boolean visibilityCustomized) {
      this.left = left; this.top = top; this.width = width; this.height = height;
      this.alpha = alpha; this.visible = visible; this.visibilityCustomized = visibilityCustomized;
      normalize();
    }
    void normalize() {
      width = clamp(width, MIN_SIZE, 1); height = clamp(height, MIN_SIZE, 1);
      left = clamp(left, 0, 1 - width); top = clamp(top, 0, 1 - height);
      alpha = clamp(alpha, 0, 1);
    }
    public float[] pixels(float width, float height) {
      return new float[] {left * width, top * height, (left + this.width) * width,
          (top + this.height) * height};
    }
  }
  private final LinkedHashMap<String, Item> items = new LinkedHashMap<>();
  // Fractions of the available travel range keep the entire settings ball reachable at any size.
  private float settingsX = 1, settingsY;
  public FramelessLayout() { reset(false); }
  public FramelessLayout(boolean nokia700) { reset(nokia700); }
  public Item item(String key) { return items.get(key); }
  public void reset() { reset(false); }
  public void reset(boolean nokia700) {
    settingsX = 1; settingsY = 0;
    items.clear();
    items.put(LCD, new Item(.1f, .055f, .8f, .44f, 1, true));
    put("SOFT_LEFT", .02f, .515f, .19f, .055f);
    put("SOFT_RIGHT", .79f, .515f, .19f, .055f);
    put("UP", .285f, .515f, .13f, .055f);
    put("LEFT", .15f, .578f, .13f, .055f);
    put("OK", .285f, .578f, .13f, .055f);
    put("RIGHT", .42f, .578f, .13f, .055f);
    put("DOWN", .285f, .641f, .13f, .055f);
    put("MENU", .02f, .641f, .12f, .055f);
    put("CALL", .57f, .578f, .12f, .055f);
    put("END", .71f, .578f, .12f, .055f);
    put("CLEAR", .85f, .578f, .13f, .055f);
    put("POWER", .79f, .641f, .19f, .055f);
    for (int i = 0; i < 12; i++)
      put(String.valueOf("123456789*0#".charAt(i)), .08f + (i % 3) * .3f,
          .712f + (i / 3) * .065f, .24f, .055f);
    if (nokia700) {
      // Coordinates are local to the 360×640 RM-670 LCD viewport.
      items.put(LCD, new Item(0, 0, 1, 1, 1, true));
      for (String key : KEYS) {
        Item item = item(key);
        if (item != null) item.visible = false;
      }
      // V5 defaults represent touch-screen game controls, positioned strictly inside the
      // RM-670 LCD aperture. Extra keys stay hidden, but are arranged inside the LCD for editing.
      String digits = "123456789*0#";
      for (int n = 0; n < digits.length(); n++)
        place(String.valueOf(digits.charAt(n)), .53f + (n % 3) * .15f,
            .45f + (n / 3) * .06f, .13f, .052f, false);
      place("CALL", .53f, .70f, .13f, .045f, false);
      place("END", .83f, .70f, .13f, .045f, false);
      place("CLEAR", .68f, .70f, .13f, .045f, false);
      place("POWER", .79f, .56f, .10f, .027f, false);
      place("UP", .16f, .75f, .13f, .06f, true);
      place("LEFT", .03f, .81f, .13f, .06f, true);
      place("OK", .49f, .74f, .12f, .085f, false);
      place("RIGHT", .29f, .81f, .13f, .06f, true);
      place("DOWN", .16f, .87f, .13f, .06f, true);
      place("SOFT_LEFT", .02f, .934f, .21f, .035f, true);
      place("SOFT_RIGHT", .77f, .934f, .21f, .035f, true);
      place("MENU", .388f, .934f, .16f, .035f, true);
    }
  }
  private void place(String key, float x, float y, float w, float h, boolean visible) {
    Item old = item(key);
    items.put(key, new Item(x, y, w, h, old == null ? .42f : old.alpha, visible));
  }
  private void put(String key, float x, float y, float w, float h) {
    items.put(key, new Item(x, y, w, h, .64f, true));
  }
  /** Game pixels fill the LCD; V5 controls are a separate overlay above that surface. */
  public void resetGame(int width, int height, int sourceWidth, int sourceHeight, boolean controls) {
    reset(true);
    items.put(LCD, new Item(0, 0, 1, 1, 1, true));
    String digits = "123456789*0#";
    for (int n = 0; n < digits.length(); n++)
      place(String.valueOf(digits.charAt(n)), .54f + n % 3 * .15f,
          .65f + n / 3 * .075f, .13f, .065f, false);
    place("UP", .17f, .65f, .14f, .085f, true);
    place("LEFT", .02f, .74f, .14f, .085f, true);
    place("OK", .49f, .74f, .12f, .085f, false);
    place("RIGHT", .32f, .74f, .14f, .085f, true);
    place("DOWN", .17f, .83f, .14f, .085f, true);
    place("SOFT_LEFT", .02f, .94f, .26f, .055f, true);
    place("SOFT_RIGHT", .72f, .94f, .26f, .055f, true);
    place("MENU", .38f, .94f, .24f, .055f, true);
    // Optional system keys share the same lower control band and do not cover the guest screen.
    place("CALL", .02f, .65f, .13f, .065f, false);
    place("END", .32f, .65f, .13f, .065f, false);
    place("CLEAR", .02f, .83f, .13f, .065f, false);
    place("POWER", .32f, .83f, .13f, .065f, false);
  }

  public void replaceWith(FramelessLayout source) {
    items.clear();
    for (Map.Entry<String, Item> entry : source.items.entrySet()) {
      Item i = entry.getValue();
      items.put(entry.getKey(), new Item(i.left, i.top, i.width, i.height, i.alpha,
          i.visible, i.visibilityCustomized));
    }
    settingsX = source.settingsX; settingsY = source.settingsY;
  }

  /** Convert portrait V5 defaults to the current LCD-local landscape coordinate axes. */
  public void rotate(int degrees) {
    int turns = ((degrees % 360) + 360) % 360 / 90;
    for (int turn = 0; turn < turns; turn++) {
      for (Item item : items.values()) {
        float left = item.left, top = item.top, width = item.width, height = item.height;
        item.left = top;
        item.top = 1 - left - width;
        item.width = height;
        item.height = width;
        item.normalize();
      }
      float x = settingsX;
      settingsX = settingsY;
      settingsY = 1 - x;
    }
  }

  public void move(String key, float dx, float dy) {
    Item i = item(key); if (i == null || !finite(dx) || !finite(dy)) return;
    i.left += dx; i.top += dy; i.normalize();
  }
  /** Corners: 0=top-left, 1=top-right, 2=bottom-right, 3=bottom-left.
   * Keep the opposite corner fixed even when dragged across it or beyond the viewport. */
  public void resize(String key, int corner, float dx, float dy) {
    Item i = item(key);
    if (i == null || corner < 0 || corner > 3 || !finite(dx) || !finite(dy)) return;
    float r = i.left + i.width, b = i.top + i.height;
    if (corner == 0 || corner == 3) i.left = clamp(i.left + dx, 0, r - MIN_SIZE);
    else r = clamp(r + dx, i.left + MIN_SIZE, 1);
    if (corner == 0 || corner == 1) i.top = clamp(i.top + dy, 0, b - MIN_SIZE);
    else b = clamp(b + dy, i.top + MIN_SIZE, 1);
    i.width = r - i.left; i.height = b - i.top; i.normalize();
  }
  public void setVisible(String key, boolean visible) {
    Item i = item(key);
    if (i != null && !LCD.equals(key)) { i.visible = visible; i.visibilityCustomized = true; }
  }
  public boolean visible(String key, boolean runtimeDefault) {
    Item i = item(key);
    return i != null && (i.visibilityCustomized ? i.visible : i.visible || runtimeDefault);
  }
  public void setAllVisible(boolean visible) { for (String key : KEYS) setVisible(key, visible); }
  public void setAlpha(String key, float alpha) {
    Item i = item(key); if (i != null && !LCD.equals(key)) i.alpha = clamp(alpha, 0, 1);
  }
  public void setAllAlpha(float alpha) { for (String key : KEYS) setAlpha(key, alpha); }
  public String keyAt(float x, float y, boolean includeHidden) {
    if (!finite(x) || !finite(y) || x < 0 || y < 0 || x > 1 || y > 1) return "";
    // Last-drawn key owns an overlap. Hidden controls never intercept normal LCD touches.
    String hit = "";
    for (String key : KEYS) {
      Item i = item(key);
      if ((includeHidden || i.visible) && x >= i.left && x <= i.left + i.width
          && y >= i.top && y <= i.top + i.height) hit = key;
    }
    return hit;
  }
  /** The ball is separate from hideable keys and keeps a fixed touch size in display pixels. */
  public float[] settingsBallBounds(float width, float height, float diameter,
      float insetLeft, float insetTop, float insetRight, float insetBottom) {
    if (!finite(width) || !finite(height) || width <= 0 || height <= 0)
      return new float[] {0, 0, 0, 0};
    float left = clamp(insetLeft, 0, width / 3), right = clamp(insetRight, 0, width / 3);
    float top = clamp(insetTop, 0, height / 3), bottom = clamp(insetBottom, 0, height / 3);
    float size = Math.min(Math.max(1, finite(diameter) ? diameter : 1),
        Math.min(width - left - right, height - top - bottom));
    float x = left + settingsX * (width - left - right - size);
    float y = top + settingsY * (height - top - bottom - size);
    return new float[] {x, y, x + size, y + size};
  }
  public void moveSettingsBall(float dx, float dy, float width, float height, float diameter,
      float insetLeft, float insetTop, float insetRight, float insetBottom) {
    if (!finite(dx) || !finite(dy) || width <= 0 || height <= 0) return;
    float[] bounds = settingsBallBounds(width, height, diameter,
        insetLeft, insetTop, insetRight, insetBottom);
    float size = bounds[2] - bounds[0];
    float travelX = width - clamp(insetLeft, 0, width / 3)
        - clamp(insetRight, 0, width / 3) - size;
    float travelY = height - clamp(insetTop, 0, height / 3)
        - clamp(insetBottom, 0, height / 3) - size;
    if (travelX > 0) settingsX = clamp(settingsX + dx / travelX, 0, 1);
    if (travelY > 0) settingsY = clamp(settingsY + dy / travelY, 0, 1);
  }
  public String encode() {
    StringBuilder result = new StringBuilder("v1");
    for (Map.Entry<String, Item> e : items.entrySet()) {
      Item i = e.getValue();
      result.append(';').append(e.getKey()).append(',').append(i.left).append(',').append(i.top)
          .append(',').append(i.width).append(',').append(i.height).append(',').append(i.alpha)
          .append(',').append(i.visible ? '1' : '0');
      if (i.visibilityCustomized) result.append(";CUSTOM,").append(e.getKey());
    }
    result.append(";SETTINGS,").append(settingsX).append(',').append(settingsY);
    return result.toString();
  }
  public static FramelessLayout decode(String encoded) { return decode(encoded, false); }
  public static FramelessLayout decode(String encoded, boolean nokia700) {
    FramelessLayout layout = new FramelessLayout(nokia700);
    if (encoded == null || !encoded.startsWith("v1;") || encoded.length() > 12000) return layout;
    for (String row : encoded.substring(3).split(";")) {
      String[] p = row.split(",");
      if (p.length == 2 && "CUSTOM".equals(p[0])) {
        Item item = layout.item(p[1]);
        if (item != null) item.visibilityCustomized = true;
        continue;
      }
      if (p.length == 3 && "SETTINGS".equals(p[0])) {
        try {
          float x = Float.parseFloat(p[1]), y = Float.parseFloat(p[2]);
          if (finite(x) && finite(y)) {
            layout.settingsX = clamp(x, 0, 1); layout.settingsY = clamp(y, 0, 1);
          }
        } catch (NumberFormatException ignored) { /* Older or damaged layouts keep the default. */ }
        continue;
      }
      if (p.length != 7 || !layout.items.containsKey(p[0])) continue;
      try {
        float x = Float.parseFloat(p[1]), y = Float.parseFloat(p[2]);
        float w = Float.parseFloat(p[3]), h = Float.parseFloat(p[4]), a = Float.parseFloat(p[5]);
        if (!finite(x) || !finite(y) || !finite(w) || !finite(h) || !finite(a)) continue;
        layout.items.put(p[0], new Item(x, y, w, h, a, LCD.equals(p[0]) || "1".equals(p[6])));
      } catch (NumberFormatException ignored) { /* Keep the default for this control only. */ }
    }
    return layout;
  }
  static boolean finite(float n) { return !Float.isNaN(n) && !Float.isInfinite(n); }
  static float clamp(float n, float min, float max) {
    return finite(n) ? Math.max(min, Math.min(max, n)) : min;
  }
}
