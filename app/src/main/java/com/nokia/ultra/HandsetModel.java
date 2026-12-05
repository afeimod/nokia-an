package com.nokia.ultra;

import java.util.Locale;

/** Image-space geometry in original asset pixels, independent of Android density. */
public final class HandsetModel {
  public static final HandsetModel ULTRA =
      new HandsetModel("ULTRA", "Nokia Ultra", "nokia-ultra-body.webp", 851, 1847,
          119, 220, 612, 808, null);
  public static final HandsetModel N79 =
      new HandsetModel("N79", "Nokia N79", "nokia-n79-body.png", 838, 1877,
          103, 198, 632, 850, n79Geometry());
  public static final HandsetModel N5730 =
      new HandsetModel("5730", "Nokia 5730 XpressMusic", "nokia-5730-body.png", 838, 1877,
          104, 332, 632, 848, n5730Geometry());
  public static final HandsetModel N5320 =
      new HandsetModel("5320", "Nokia 5320 XpressMusic", "nokia-5320-body.png", 836, 1880,
          122, 181, 592, 780, n5320Geometry());

  public final String id;
  public final String label;
  public final String assetName;
  public final int width;
  public final int height;
  public final int lcdLeft;
  public final int lcdTop;
  public final int lcdWidth;
  public final int lcdHeight;
  private final Geometry geometry;

  private HandsetModel(String id, String label, String assetName, int width, int height,
      int lcdLeft, int lcdTop, int lcdWidth, int lcdHeight, Geometry geometry) {
    this.id = id;
    this.label = label;
    this.assetName = assetName;
    this.width = width;
    this.height = height;
    this.lcdLeft = lcdLeft;
    this.lcdTop = lcdTop;
    this.lcdWidth = lcdWidth;
    this.lcdHeight = lcdHeight;
    this.geometry = geometry;
  }

  /** Stable picker order; callers own the returned array. */
  public static HandsetModel[] all() {
    return new HandsetModel[] {ULTRA, N79, N5730, N5320};
  }

  /** Unknown or absent preference values retain the original model. */
  public static HandsetModel fromId(String value) {
    if (value == null) return ULTRA;
    String normalized = value.trim().toLowerCase(Locale.ROOT);
    normalized = normalized.replaceFirst("^nokia[ _-]*", "");
    if (normalized.equals("n79") || normalized.equals("79")) return N79;
    if (normalized.equals("n5730") || normalized.equals("5730")) return N5730;
    if (normalized.equals("n5320") || normalized.equals("5320")) return N5320;
    return ULTRA;
  }

  /** Return a logical key, or the empty string for body/LCD pixels. */
  public String keyAt(float x, float y) {
    if (geometry == null) return KeyMap.at(x, y);
    if (Float.isNaN(x) || Float.isInfinite(x) || Float.isNaN(y) || Float.isInfinite(y)
        || x < 0 || y < 0 || x >= width || y >= height) return "";
    if (x >= lcdLeft && x <= lcdLeft + lcdWidth
        && y >= lcdTop && y <= lcdTop + lcdHeight) return "";
    if (inside(x, y, geometry.ok)) return "OK";
    if (inside(x, y, geometry.pad)) {
      float dx = x - centerX(geometry.ok);
      float dy = y - centerY(geometry.ok);
      return Math.abs(dx) > Math.abs(dy)
          ? (dx < 0 ? "LEFT" : "RIGHT") : (dy < 0 ? "UP" : "DOWN");
    }
    for (Region region : geometry.controls) {
      if (inside(x, y, region.bounds)) return region.key;
    }
    for (int row = 0; row < 4; row++) {
      for (int col = 0; col < 3; col++) {
        // Shared grid edges belong to the following row/column, without overlapping hit areas.
        if (x >= geometry.columns[col] && x < geometry.columns[col + 1]
            && y >= geometry.rows[row] && y < geometry.rows[row + 1]) {
          return String.valueOf("123456789*0#".charAt(row * 3 + col));
        }
      }
    }
    return "";
  }

  /**
   * Local key/guide rectangle [left, top, right, bottom]. Direction rectangles deliberately
   * remain separate from OK and each other. Use feedbackBounds for physical press animation.
   * x selects the physical segment of split MENU keys. Every call returns a fresh array.
   */
  public float[] keyBounds(String key, float x, float y) {
    if (key == null || key.isEmpty()) return emptyBounds();
    if (geometry == null) return ultraBounds(key, x);
    if (key.equals("OK")) return copy(geometry.ok);
    if (isDirection(key)) return directionBounds(key);
    Region fallback = null;
    for (Region region : geometry.controls) {
      if (!region.key.equals(key)) continue;
      if (inside(x, y, region.bounds)) return copy(region.bounds);
      if (fallback == null) fallback = region;
    }
    if (fallback != null) return copy(fallback.bounds);
    if (key.length() == 1) {
      int i = "123456789*0#".indexOf(key);
      if (i >= 0) {
        int row = i / 3, col = i % 3;
        return new float[] {geometry.columns[col] + 2, geometry.rows[row] + 2,
            geometry.columns[col + 1] - 2, geometry.rows[row + 1] - 2};
      }
    }
    return emptyBounds();
  }

  /** Physical rocker outer edge for every direction; center OK presses remain independent. */
  public float[] feedbackBounds(String key, float x, float y) {
    return wholePadFeedback(key) ? copy(geometry.pad) : keyBounds(key, x, y);
  }

  /** Corner radius of the physical rocker, in original asset pixels. */
  public float directionPadRadius() {
    return geometry == null ? 0 : geometry.padRadius;
  }

  public boolean wholePadFeedback(String key) {
    return geometry != null && isDirection(key);
  }

  public boolean usesEndAsPower() {
    return geometry != null;
  }

  public String powerHint() {
    return usesEndAsPower()
        ? label + " 无独立正面电源键；长按红色挂机键 1 秒开机或打开电源菜单，短按待机/挂机。"
        : "长按方向键右侧方形大键约1秒开机或打开电源菜单。";
  }

  private float[] directionBounds(String key) {
    float[] pad = geometry.pad, ok = geometry.ok;
    float cx = centerX(ok), cy = centerY(ok);
    float half = Math.min(ok[2] - ok[0], ok[3] - ok[1]) / 2 - 5;
    switch (key) {
      case "UP": return new float[] {cx - half, pad[1] + 4, cx + half, ok[1] - 4};
      case "DOWN": return new float[] {cx - half, ok[3] + 4, cx + half, pad[3] - 4};
      case "LEFT": return new float[] {pad[0] + 4, cy - half, ok[0] - 4, cy + half};
      default: return new float[] {ok[2] + 4, cy - half, pad[2] - 4, cy + half};
    }
  }

  private static boolean isDirection(String key) {
    return "UP".equals(key) || "DOWN".equals(key) || "LEFT".equals(key) || "RIGHT".equals(key);
  }

  private static Geometry n79Geometry() {
    return new Geometry(
        rect(278, 1174, 560, 1457), rect(373, 1265, 470, 1366), 78,
        new float[] {48, 296, 543, 791}, new float[] {1459, 1537, 1636, 1732, 1825},
        new Region[] {
          region("SOFT_LEFT", 127, 1205, 238, 1258),
          region("SOFT_RIGHT", 604, 1205, 719, 1258),
          region("MENU", 118, 1271, 266, 1367),
          region("MENU", 48, 1240, 100, 1394),
          region("CLEAR", 579, 1271, 787, 1367),
          region("CALL", 126, 1378, 240, 1420),
          region("POWER", 604, 1378, 719, 1420)
        });
  }

  private static Geometry n5730Geometry() {
    return new Geometry(
        rect(291, 1246, 538, 1474), rect(350, 1305, 479, 1418), 62,
        new float[] {70, 296, 534, 767}, new float[] {1480, 1564, 1653, 1741, 1827},
        new Region[] {
          region("SOFT_LEFT", 155, 1243, 286, 1356),
          region("SOFT_RIGHT", 541, 1243, 675, 1356),
          region("MENU", 70, 1298, 147, 1422),
          region("CLEAR", 683, 1298, 766, 1422),
          region("CALL", 156, 1364, 285, 1472),
          region("POWER", 542, 1364, 675, 1472),
          region("MEDIA_PREVIOUS", 18, 294, 62, 604),
          region("MEDIA", 18, 609, 62, 920),
          region("MEDIA_NEXT", 18, 925, 62, 1235)
        });
  }

  private static Geometry n5320Geometry() {
    return new Geometry(
        rect(286, 1049, 548, 1314), rect(344, 1111, 494, 1256), 67,
        new float[] {94, 280, 561, 744}, new float[] {1341, 1457, 1572, 1685, 1788},
        new Region[] {
          region("SOFT_LEFT", 187, 1032, 277, 1176),
          region("SOFT_RIGHT", 560, 1032, 648, 1176),
          region("MENU", 95, 1115, 178, 1256),
          region("CLEAR", 662, 1115, 743, 1256),
          region("CALL", 95, 1260, 277, 1323),
          region("POWER", 560, 1260, 743, 1323)
        });
  }

  private static final class Geometry {
    final float[] pad, ok, columns, rows;
    final float padRadius;
    final Region[] controls;

    Geometry(float[] pad, float[] ok, float padRadius, float[] columns, float[] rows,
        Region[] controls) {
      this.pad = pad;
      this.ok = ok;
      this.padRadius = padRadius;
      this.columns = columns;
      this.rows = rows;
      this.controls = controls;
    }
  }

  private static final class Region {
    final String key;
    final float[] bounds;
    Region(String key, float[] bounds) { this.key = key; this.bounds = bounds; }
  }

  private static Region region(String key, float left, float top, float right, float bottom) {
    return new Region(key, rect(left, top, right, bottom));
  }

  private static float[] rect(float left, float top, float right, float bottom) {
    return new float[] {left, top, right, bottom};
  }

  private static float centerX(float[] rect) { return (rect[0] + rect[2]) / 2; }
  private static float centerY(float[] rect) { return (rect[1] + rect[3]) / 2; }

  private static float[] ultraBounds(String key, float x) {
    switch (key) {
      case "POWER":
        return new float[] {355, 1132, 498, 1246};
      case "OK":
        return new float[] {130, 1144, 218, 1232};
      case "UP":
        return new float[] {112, 1066, 236, 1141};
      case "DOWN":
        return new float[] {112, 1235, 236, 1314};
      case "LEFT":
        return new float[] {40, 1140, 128, 1237};
      case "RIGHT":
        return new float[] {220, 1140, 298, 1237};
      case "SOFT_LEFT":
        return new float[] {28, 418, 94, 660};
      case "SOFT_RIGHT":
        return new float[] {760, 419, 821, 538};
      case "END":
        return new float[] {760, 541, 824, 742};
      case "CLEAR":
        return new float[] {760, 747, 826, 880};
      case "MENU":
        return x < 300 ? new float[] {24, 667, 94, 878} : new float[] {565, 1142, 640, 1230};
      case "CAMERA":
        return new float[] {628, 1070, 722, 1154};
      case "PROFILE":
        return new float[] {711, 1142, 794, 1230};
      case "MEDIA":
        return new float[] {632, 1225, 723, 1302};
      default:
        if (key.length() == 1) {
          String keys = "123456789*0#";
          int i = keys.indexOf(key);
          if (i >= 0) {
            int row = i / 3;
            int col = i % 3;
            float[] xs = {95, 309, 538, 752};
            float[] ys = {1342, 1444, 1545, 1644, 1746};
            return new float[] {xs[col] + 2, ys[row] + 2, xs[col + 1] - 2, ys[row + 1] - 2};
          }
        }
        return emptyBounds();
    }
  }

  private static boolean inside(float x, float y, float[] rect) {
    return x >= rect[0] && x <= rect[2] && y >= rect[1] && y <= rect[3];
  }

  private static float[] copy(float[] rect) {
    return new float[] {rect[0], rect[1], rect[2], rect[3]};
  }

  private static float[] emptyBounds() { return new float[] {0, 0, 0, 0}; }
}
