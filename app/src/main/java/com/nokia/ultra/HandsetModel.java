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

  public static final HandsetModel N82 =
      new HandsetModel("n82", "Nokia N82", "nokia-n82-body.png", 705, 1579,
          72, 173, 561, 748, n82Geometry());
  public static final HandsetModel FRAMELESS =
      new HandsetModel("frameless", "无机身 · 自由屏幕与虚拟键", "nokia-ultra-body.webp", 851, 1847,
          119, 220, 612, 808, null);
  public static final HandsetModel NGAGE_QD =
      new HandsetModel("ngage-qd", "Nokia N-Gage QD", "nokia-ngage-qd-body.png", 1648, 954,
          563, 164, 525, 593, qdGeometry());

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
    return new HandsetModel[] {ULTRA, N79, N5730, N5320, N82, NGAGE_QD, FRAMELESS};
  }

  /** Unknown or absent preference values retain the original model. */
  public static HandsetModel fromId(String value) {
    if (value == null) return ULTRA;
    String normalized = value.trim().toLowerCase(Locale.ROOT);
    normalized = normalized.replaceFirst("^nokia[ _-]*", "");
    if (normalized.equals("frameless")) return FRAMELESS;
    if (normalized.equals("n79") || normalized.equals("79")) return N79;
    if (normalized.equals("n5730") || normalized.equals("5730")) return N5730;
    if (normalized.equals("n5320") || normalized.equals("5320")) return N5320;
    if (normalized.equals("n82") || normalized.equals("82")) return N82;
    String compact = normalized.replaceAll("[ _-]", "");
    if (compact.equals("ngageqd") || compact.equals("ngage") || compact.equals("qd"))
      return NGAGE_QD;
    return ULTRA;
  }

  /** Body orientation and guest LCD orientation are deliberately independent. */
  public boolean isLandscapeBody() { return width > height; }

  /** S60v1 QD profile; all existing handset profiles retain their current behavior. */
  public boolean isFrameless() { return this == FRAMELESS; }

  public boolean isQd() { return this == NGAGE_QD; }

  /** Return a logical key, or the empty string for body/LCD pixels. */
  public String keyAt(float x, float y) {
    if (geometry == null) {
      String key = KeyMap.at(x, y);
      if (isDirection(key) && !insideEllipse(x, y, ultraPad())) return "";
      return key;
    }
    if (Float.isNaN(x) || Float.isInfinite(x) || Float.isNaN(y) || Float.isInfinite(y)
        || x < 0 || y < 0 || x >= width || y >= height) return "";
    if (x >= lcdLeft && x <= lcdLeft + lcdWidth
        && y >= lcdTop && y <= lcdTop + lcdHeight) return "";
    if (isQd()) {
      // QD has four separate rocker directions and a blank central recess. Its silver check-mark
      // key is a distinct OK target outside the rocker; do not invent a center button.
      for (Region region : geometry.controls) {
        if (region.contains(x, y)) return region.key;
      }
      for (String direction : new String[] {"UP", "RIGHT", "DOWN", "LEFT"}) {
        if (inside(x, y, directionBounds(direction))) return direction;
      }
      return "";
    }
    if (inside(x, y, geometry.ok) && (!geometry.circularPad || insideEllipse(x, y, geometry.ok)))
      return "OK";
    if (insidePad(x, y)) {
      float dx = x - centerX(geometry.ok);
      float dy = y - centerY(geometry.ok);
      return Math.abs(dx) > Math.abs(dy)
          ? (dx < 0 ? "LEFT" : "RIGHT") : (dy < 0 ? "UP" : "DOWN");
    }
    for (Region region : geometry.controls) {
      if (region.contains(x, y)) return region.key;
    }
    for (int row = 0; geometry.rows.length == 5 && row < 4; row++) {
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
   * x/y select the physical segment of repeated MENU, soft-key or confirm targets.
   * Every call returns a fresh array.
   */
  public float[] keyBounds(String key, float x, float y) {
    if (key == null || key.isEmpty()) return emptyBounds();
    if (geometry == null) return ultraBounds(key, x);
    // QD's separate check-mark confirm key shares OK with the rocker center.
    Region selected = controlRegion(key, x, y, false);
    if (selected != null) return copy(selected.bounds);
    if (key.equals("OK")) return isQd() ? emptyBounds() : copy(geometry.ok);
    if (isDirection(key)) return directionBounds(key);
    selected = controlRegion(key, x, y, true);
    if (selected != null) return copy(selected.bounds);
    if (key.length() == 1 && geometry.columns.length == 4) {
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
    if (roundFeedbackControl(key, x)) return ultraRoundBounds(key);
    return wholePadFeedback(key) ? (geometry == null ? ultraPad() : copy(geometry.pad)) : keyBounds(key, x, y);
  }

  /**
   * Optional clockwise physical-key polygon in source pixels. Empty means use a round rectangle.
   * Hit testing and artwork clipping share the same polygon, including the QD's slanted keys.
   */
  public boolean roundFeedbackControl(String key, float x) {
    return this == ULTRA && key != null && isUltraRoundControl(key, x);
  }

  public float[] feedbackOutline(String key, float x, float y) {
    if (key == null) return new float[0];
    if (roundFeedbackControl(key, x)) {
      float[] bounds = ultraRoundBounds(key);
      float[] ellipse = new float[32];
      float cx = centerX(bounds), cy = centerY(bounds);
      float rx = (bounds[2] - bounds[0]) / 2, ry = (bounds[3] - bounds[1]) / 2;
      for (int i = 0; i < 16; i++) {
        double angle = i * Math.PI / 8;
        ellipse[i * 2] = cx + (float) Math.cos(angle) * rx;
        ellipse[i * 2 + 1] = cy + (float) Math.sin(angle) * ry;
      }
      return ellipse;
    }
    if (geometry == null || wholePadFeedback(key)) return new float[0];
    Region region = controlRegion(key, x, y, false);
    if (region == null && !"OK".equals(key)) region = controlRegion(key, x, y, true);
    if (region == null && "OK".equals(key) && geometry.circularPad) {
      float[] circle = new float[32];
      for (int i = 0; i < 16; i++) {
        double angle = i * Math.PI / 8;
        circle[i * 2] = centerX(geometry.ok) + (float) Math.cos(angle)
            * (geometry.ok[2] - geometry.ok[0]) / 2;
        circle[i * 2 + 1] = centerY(geometry.ok) + (float) Math.sin(angle)
            * (geometry.ok[3] - geometry.ok[1]) / 2;
      }
      return circle;
    }
    return region == null || region.outline == null ? new float[0] : region.outline.clone();
  }

  private Region controlRegion(String key, float x, float y, boolean fallback) {
    Region first = null;
    for (Region region : geometry.controls) {
      if (!region.key.equals(key)) continue;
      if (region.contains(x, y)) return region;
      if (first == null) first = region;
    }
    return fallback ? first : null;
  }

  private boolean insidePad(float x, float y) {
    if (!inside(x, y, geometry.pad)) return false;
    if (!geometry.circularPad) return true;
    return insideEllipse(x, y, geometry.pad);
  }

  private static boolean insideEllipse(float x, float y, float[] bounds) {
    float dx = (x - centerX(bounds)) / ((bounds[2] - bounds[0]) / 2);
    float dy = (y - centerY(bounds)) / ((bounds[3] - bounds[1]) / 2);
    return dx * dx + dy * dy <= 1;
  }

  /** Corner radius of the physical rocker, in original asset pixels. */
  public float directionPadRadius() {
    return geometry == null ? (this == ULTRA ? 126 : 0) : geometry.padRadius;
  }

  public boolean circularDirectionPad() { return this == ULTRA; }

  private static float[] ultraPad() { return new float[] {48, 1062, 300, 1310}; }

  public boolean wholePadFeedback(String key) { return (geometry != null || this == ULTRA) && isDirection(key); }

  public boolean usesEndAsPower() {
    return geometry != null;
  }

  public String powerHint() {
    if (isFrameless()) return "长按虚拟电源键约 1 秒开机或打开电源菜单；布局工具栏可调整或显示按键。";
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

  private static Geometry n82Geometry() {
    // Native 705x1579 attachment pixels. LCD excludes the thin black bevel;
    // keypad labels and the narrow metal gaps deliberately remain inert.
    return new Geometry(
        rect(239, 1054, 464, 1263), rect(286, 1092, 417, 1222), 55,
        new float[0], new float[0], new Region[] {
          region("SOFT_LEFT", 87, 1075, 237, 1155),
          region("MENU", 87, 1159, 237, 1240),
          region("SOFT_RIGHT", 466, 1075, 617, 1136),
          region("MEDIA", 494, 1140, 589, 1178),
          region("CLEAR", 466, 1183, 617, 1240),
          polygon("CALL", 15, 1012, 84, 1073, 84, 1240, 15, 1292),
          polygon("POWER", 620, 1073, 690, 1012, 690, 1292, 620, 1240),
          region("1", 109, 1304, 215, 1338),
          region("2", 298, 1304, 405, 1338),
          region("3", 490, 1305, 594, 1338),
          region("4", 109, 1373, 215, 1407),
          region("5", 298, 1373, 405, 1407),
          region("6", 490, 1374, 594, 1407),
          region("7", 109, 1443, 215, 1477),
          region("8", 298, 1443, 405, 1477),
          region("9", 490, 1444, 594, 1477),
          region("*", 109, 1510, 215, 1543),
          region("0", 298, 1510, 405, 1543),
          region("#", 490, 1510, 594, 1543)
        });
  }

  private static Geometry qdGeometry() {
    return new Geometry(
        rect(187, 235, 457, 495), rect(287, 332, 356, 400), 135,
        new float[0], new float[0], new Region[] {
          // Soft-key bars sit beside the call/end keys. The unmarked paddle below
          // the rocker is also a left soft-key target in this artwork.
          polygon("SOFT_LEFT", 378, 708, 432, 697, 481, 744, 437, 764),
          polygon("SOFT_LEFT", 238, 500, 369, 500, 389, 574, 269, 586),
          polygon("SOFT_RIGHT", 1207, 707, 1331, 711, 1328, 752, 1202, 750),
          polygon("MENU", 281, 604, 385, 592, 428, 678, 365, 694, 322, 662),
          polygon("CALL", 286, 738, 357, 714, 423, 770, 375, 793),
          polygon("POWER", 1323, 765, 1380, 722, 1484, 737, 1440, 774, 1354, 800),
          polygon("CLEAR", 1246, 164, 1265, 143, 1430, 207, 1352, 222),
          polygon("EDIT", 1201, 207, 1226, 179, 1327, 224, 1253, 243),
          // The separate silver check-mark key duplicates center-confirm.
          polygon("OK", 451, 477, 477, 485, 496, 509, 499, 534,
              480, 560, 451, 570, 424, 561, 407, 536, 408, 509, 426, 487),
          polygon("1", 1202, 262, 1254, 248, 1305, 351, 1205, 364),
          polygon("2", 1279, 251, 1346, 238, 1418, 340, 1320, 353),
          polygon("3", 1371, 236, 1434, 221, 1528, 329, 1435, 342),
          polygon("4", 1204, 381, 1309, 369, 1322, 466, 1205, 469),
          polygon("5", 1325, 369, 1423, 357, 1448, 460, 1336, 465),
          polygon("6", 1441, 358, 1533, 347, 1570, 455, 1460, 462),
          polygon("7", 1204, 482, 1323, 479, 1306, 575, 1201, 569),
          polygon("8", 1340, 480, 1451, 477, 1435, 580, 1328, 575),
          polygon("9", 1466, 479, 1572, 477, 1552, 587, 1450, 581),
          polygon("*", 1201, 586, 1307, 592, 1264, 682, 1191, 668),
          polygon("0", 1324, 597, 1431, 599, 1388, 704, 1283, 681),
          polygon("#", 1450, 602, 1540, 605, 1467, 714, 1397, 698)
        }, true);
  }

  private static final class Geometry {
    final float[] pad, ok, columns, rows;
    final float padRadius;
    final Region[] controls;
    final boolean circularPad;

    Geometry(float[] pad, float[] ok, float padRadius, float[] columns, float[] rows,
        Region[] controls) {
      this(pad, ok, padRadius, columns, rows, controls, false);
    }

    Geometry(float[] pad, float[] ok, float padRadius, float[] columns, float[] rows,
        Region[] controls, boolean circularPad) {
      this.pad = pad;
      this.ok = ok;
      this.padRadius = padRadius;
      this.columns = columns;
      this.rows = rows;
      this.controls = controls;
      this.circularPad = circularPad;
    }
  }

  private static final class Region {
    final String key;
    final float[] bounds, outline;
    Region(String key, float[] bounds) { this(key, bounds, null); }
    Region(String key, float[] bounds, float[] outline) {
      this.key = key;
      this.bounds = bounds;
      this.outline = outline;
    }
    boolean contains(float x, float y) {
      if (!inside(x, y, bounds)) return false;
      if (outline == null) return true;
      // Every calibrated key is convex. Include its boundary without letting
      // the empty corners of the axis-aligned bounding box become touch targets.
      float sign = 0;
      for (int i = 0; i < outline.length; i += 2) {
        int j = (i + 2) % outline.length;
        float cross = (outline[j] - outline[i]) * (y - outline[i + 1])
            - (outline[j + 1] - outline[i + 1]) * (x - outline[i]);
        if (Math.abs(cross) < .001f) continue;
        if (sign != 0 && (cross > 0) != (sign > 0)) return false;
        sign = cross;
      }
      return true;
    }
  }

  private static Region polygon(String key, float... outline) {
    float left = Float.POSITIVE_INFINITY, top = left;
    float right = Float.NEGATIVE_INFINITY, bottom = right;
    for (int i = 0; i < outline.length; i += 2) {
      left = Math.min(left, outline[i]); top = Math.min(top, outline[i + 1]);
      right = Math.max(right, outline[i]); bottom = Math.max(bottom, outline[i + 1]);
    }
    return new Region(key, rect(left, top, right, bottom), outline);
  }

  private static Region region(String key, float left, float top, float right, float bottom) {
    return new Region(key, rect(left, top, right, bottom));
  }

  private static float[] rect(float left, float top, float right, float bottom) {
    return new float[] {left, top, right, bottom};
  }

  private static float centerX(float[] rect) { return (rect[0] + rect[2]) / 2; }
  private static float centerY(float[] rect) { return (rect[1] + rect[3]) / 2; }

  private static float[] ultraRoundBounds(String key) {
    switch (key) {
      // Physical cap edges in the original 851x1847 artwork, including each raised rim.
      case "MENU": return new float[] {561, 1148, 644, 1230};
      case "CAMERA": return new float[] {638, 1074, 717, 1152};
      case "PROFILE": return new float[] {709, 1148, 791, 1230};
      case "MEDIA": return new float[] {637, 1224, 718, 1300};
      default: return emptyBounds();
    }
  }

  private static boolean isUltraRoundControl(String key, float x) {
    return (key.equals("MENU") && x >= 300)
        || key.equals("CAMERA") || key.equals("PROFILE") || key.equals("MEDIA");
  }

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
            float[] xs = {96, 314, 539};
            float[] rights = {304, 529, 754};
            float[] ys = {1350, 1450, 1550, 1651};
            float[] bottoms = {1440, 1540, 1640, 1747};
            return new float[] {xs[col] + 2, ys[row] + 2, rights[col] - 2, bottoms[row] - 2};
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
