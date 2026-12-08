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
    public boolean visible;
    Item(float left, float top, float width, float height, float alpha, boolean visible) {
      this.left = left; this.top = top; this.width = width; this.height = height;
      this.alpha = alpha; this.visible = visible;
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
  public FramelessLayout() { reset(); }
  public Item item(String key) { return items.get(key); }
  public void reset() {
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
  }
  private void put(String key, float x, float y, float w, float h) {
    items.put(key, new Item(x, y, w, h, .64f, true));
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
    Item i = item(key); if (i != null && !LCD.equals(key)) i.visible = visible;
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
    }
    result.append(";SETTINGS,").append(settingsX).append(',').append(settingsY);
    return result.toString();
  }
  public static FramelessLayout decode(String encoded) {
    FramelessLayout layout = new FramelessLayout();
    if (encoded == null || !encoded.startsWith("v1;") || encoded.length() > 12000) return layout;
    for (String row : encoded.substring(3).split(";")) {
      String[] p = row.split(",");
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
