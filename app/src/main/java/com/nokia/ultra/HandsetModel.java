package com.nokia.ultra;

import java.util.Locale;

/** Image-space geometry in original asset pixels, independent of Android density. */
public final class HandsetModel {
  public static final HandsetModel ULTRA =
      new HandsetModel("ULTRA", "Nokia Ultra", "nokia-ultra-body.webp", 851, 1847,
          119, 220, 612, 808, null);
  // Each rocker moves as a single piece, including its pivot and the opposite arm.
  private static final Region N88_CROSS = polygon("", 170,1229, 214,1229, 223,1238,
      223,1286, 230,1293, 283,1293, 291,1303, 291,1340, 281,1349, 230,1349,
      223,1356, 223,1404, 215,1413, 170,1413, 162,1404, 162,1356, 155,1349,
      103,1349, 94,1340, 94,1304, 102,1293, 155,1293, 162,1286, 162,1238);
  // A thumb spans two arms at the inner corners. Only the raised cross moves.
  private static final Region N88_CROSS_TOUCH = polygon("", 161,1228, 224,1228,
      291,1293, 291,1349, 224,1414, 161,1414, 94,1349, 94,1293);
  private static final Region N88_RING = polygon("", 387,1222, 515,1222, 538,1225,
      558,1237, 569,1253, 573,1266, 573,1398, 569,1412, 558,1428, 538,1440,
      515,1443, 387,1443, 364,1440, 344,1428, 333,1412, 329,1398, 329,1266,
      333,1253, 344,1237, 364,1225);
  private static final Region N88_CENTER = polygon("OK", 417,1290, 485,1290,
      498,1295, 503,1308, 503,1355, 498,1368, 485,1373, 417,1373,
      404,1368, 399,1355, 399,1308, 404,1295);

  /** Nokia N88 candy-bar skin supplied for the Ultra handset family. */
  public static final HandsetModel N88 =
      new HandsetModel("n88", "Nokia N88", "nokia-n88-body.png", 900, 1978,
          128, 229, 644, 857, n88Geometry());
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
  // Separators in nokia-e71-body.png. The chrome ring moves as one part around OK.
  private static final Region E71_RING = polygon("PAD", 353,935, 491,935, 506,940,
      520,953, 529,976, 529,1092, 523,1109, 511,1123, 490,1133,
      351,1133, 332,1125, 319,1111, 314,1092, 314,976, 319,956, 333,942);
  private static final Region E71_OK = polygon("OK", 365,975, 474,975, 482,984,
      482,1078, 474,1086, 365,1086, 355,1077, 355,985);
  public static final HandsetModel E71 =
      new HandsetModel("e71", "Nokia E71 · E72i 固件", "nokia-e71-body.png", 846, 1859,
          46, 303, 754, 577, e71Geometry());
  public static final HandsetModel N97 =
      new HandsetModel("n97", "Nokia N97", "nokia-n97-body.webp", 900, 1978,
          90, 337, 720, 1280, n97Geometry());

  public static final HandsetModel NOKIA_700 =
      new HandsetModel("nokia-700", "诺基亚 700 V5 · Vertu", "vertu-700-body-source.webp", 845, 1862,
          65, 270, 714, 1252, vertu700Geometry());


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
    return new HandsetModel[] {ULTRA, N88, N79, N5730, N5320, N82, NGAGE_QD, E71, FRAMELESS};
  }

  public static HandsetModel[] forEdition(boolean v5) {
    return v5 ? new HandsetModel[] {N97, NOKIA_700} : all();
  }

  public static HandsetModel restore(String value, boolean v5) {
    HandsetModel saved = fromId(value);
    HandsetModel[] models = forEdition(v5);
    for (HandsetModel model : models) if (model == saved) return model;
    return models[0];
  }

  /** Unknown or absent preference values retain the original model. */
  public static HandsetModel fromId(String value) {
    if (value == null) return ULTRA;
    String normalized = value.trim().toLowerCase(Locale.ROOT);
    normalized = normalized.replaceFirst("^nokia[ _-]*", "");
    if (normalized.equals("frameless")) return FRAMELESS;
    if (normalized.equals("n79") || normalized.equals("79")) return N79;
    if (normalized.equals("n88") || normalized.equals("88")) return N88;
    if (normalized.equals("n5730") || normalized.equals("5730")) return N5730;
    if (normalized.equals("n5320") || normalized.equals("5320")) return N5320;
    if (normalized.equals("n82") || normalized.equals("82")) return N82;
    if (normalized.equals("n97") || normalized.equals("97")) return N97;
    if (normalized.equals("e71") || normalized.equals("rm530")) return E71;

    if (normalized.equals("nokia700") || normalized.equals("700") || normalized.equals("nokia-700"))
      return NOKIA_700;
    String compact = normalized.replaceAll("[ _-]", "");
    if (compact.equals("ngageqd") || compact.equals("ngage") || compact.equals("qd"))
      return NGAGE_QD;
    return ULTRA;
  }

  /** Body orientation and guest LCD orientation are deliberately independent. */
  public boolean isLandscapeBody() { return width > height; }

  /** S60v1 QD profile; all existing handset profiles retain their current behavior. */
  public boolean isFrameless() { return this == FRAMELESS; }

  public boolean isE71() { return this == E71; }

  String startupVideoAsset() {
    return isE71() ? "video/nokia-e71-startup.mp4" : "video/nokia-startup.mp4";
  }

  public boolean isN88() { return this == N88; }

  /** E71 keeps its portrait handset artwork but fixes the LCD's guest content to landscape. */
  public boolean prefersLandscapeLcd() { return this == E71; }

  public boolean isNokia700() { return this == NOKIA_700 || this == N97; }

  public boolean usesVirtualControls() { return isFrameless() || isNokia700(); }

  public boolean isQd() { return this == NGAGE_QD; }

  /** Return a logical key, or the empty string for body/LCD pixels. */
  public String keyAt(float x, float y) {
    if (geometry == null) {
      String key = KeyMap.at(x, y);
      if (isDirection(key)) {
        float[] pad = ultraPad();
        if (!insideEllipse(x, y, pad)) return "";
        float dx = x - centerX(pad), dy = y - centerY(pad);
        return EightWayDirectionPolicy.key(dx, dy, 30f, .58f);
      }
      return key;
    }
    if (Float.isNaN(x) || Float.isInfinite(x) || Float.isNaN(y) || Float.isInfinite(y)
        || x < 0 || y < 0 || x >= width || y >= height) return "";
    if (x >= lcdLeft && x <= lcdLeft + lcdWidth
        && y >= lcdTop && y <= lcdTop + lcdHeight) return "";
    if (isN88() && y < 1100) {
      if (x < 64 && y >= 670 && y <= 875) return "MENU";
      if (x < 64 && y >= 958 && y <= 1045) return "CAMERA";
      if (x >= 836 && y >= 358 && y <= 575) return "VOLUME_UP";
      if (x >= 836 && y >= 695 && y <= 852) return "VOLUME_DOWN";
      return "";
    }
    if (isN88()) {
      if (N88_CROSS_TOUCH.contains(x, y))
        return EightWayDirectionPolicy.key(x - 192.5f, y - 1321, 15, .52f);
      if (N88_RING.contains(x, y)) {
        if (N88_CENTER.contains(x, y)) return "OK";
        return directionAtPad(x, y);
      }
    }
    if (this == N97) {
      // The handset artwork contains very narrow side buttons; use generous source-space
      // touch targets while retaining the traced artwork bounds for press animation.
      for (String key : new String[] {"MENU", "CALL", "END"})
        if (inside(x, y, n97TouchBounds(key))) return key;
      return "";
    }
    if (isQd()) {
      // QD has a single rocker with a blank central recess. Its silver check-mark
      // key is a distinct OK target outside the rocker; do not invent a center button.
      for (Region region : geometry.controls) {
        if (region.contains(x, y)) return region.key;
      }
      if (insidePad(x, y)) return directionAtPad(x, y);
      return "";
    }
    if (isE71() && E71_RING.contains(x, y)) {
      if (E71_OK.contains(x, y)) return "OK";
      if (x >= 351 && x <= 486 && y >= 971 && y <= 1091) return "";
      return directionAtPad(x, y);
    }
    for (Region region : geometry.controls) {
      if (region.contains(x, y)) return region.key;
    }
    if (isNokia700() || isN88() || isE71()) return "";
    if (inside(x, y, geometry.ok) && (!geometry.circularPad || insideEllipse(x, y, geometry.ok)))
      return "OK";
    if (insidePad(x, y)) return directionAtPad(x, y);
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
    if (isN88()) {
      if (wholePadFeedback(key)) {
        String direction = physicalDirection(key, x, y);
        if (n88CrossAt(x, y)) {
          switch (direction) {
            case "UP": return rect(162,1229,223,1293);
            case "DOWN": return rect(162,1349,223,1413);
            case "LEFT": return rect(94,1293,162,1349);
            case "RIGHT": return rect(223,1293,291,1349);
            default: return copy(N88_CROSS.bounds);
          }
        }
        return isDirection(direction) ? directionBounds(direction) : copy(N88_RING.bounds);
      }
      Region cap = controlRegion(key, x, y, true);
      return cap == null ? emptyBounds() : copy(cap.bounds);
    }
    // Keep virtual keys off the body, even when they share a label with a physical key.
    Region selected = controlRegion(key, x, y, this == N97 && key.equals(keyAt(x, y)));
    if (selected != null) return copy(selected.bounds);
    if (isNokia700()) return emptyBounds();
    if (key.equals("OK")) return isQd() ? emptyBounds() : copy(geometry.ok);
    Region physical = controlRegion(key, x, y, true);
    if (physical != null) return copy(physical.bounds);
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
    if (wholePadFeedback(key)) {
      if (isN88() && n88CrossAt(x, y)) return copy(N88_CROSS.bounds);
      if (isE71()) return rockerFeedbackBounds();
      return this == ULTRA ? ultraPad() : copy(geometry.pad);
    }
    if (isE71() && e71SidePanel(key) != null) return polygonBounds(e71SideOutline(key));
    String e71Cap = isE71() ? e71LayeredCap(key) : null;
    if (e71Cap != null) {
      Region cap = controlRegion(e71Cap, x, y, true);
      if (cap != null) return copy(cap.bounds);
    }
    if (this == ULTRA && key != null && key.length() == 1 && "123456789*0#".contains(key)) {
      // The touch grid extends into the seams. Keep the sloping bottom row off the bezel.
      int index = "123456789*0#".indexOf(key);
      int col = index % 3, row = index / 3;
      int[] left = {105, 319, 544}, right = {299, 524, 746};
      int[] top = {1350, 1448, 1547, 1647}, bottom = {1431, 1530, 1628, 1731};
      return rect(left[col], top[row], right[col], bottom[row]);
    }
    return keyBounds(key, x, y);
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
    if (wholePadFeedback(key)) {
      if (isN88()) return (n88CrossAt(x, y) ? N88_CROSS : N88_RING).outline.clone();
      if (isE71()) return rockerFeedbackOutline();
      if (isQd()) return new float[] {296,252, 349,252, 361,262, 361,300,
          376,317, 415,317, 432,330, 438,351, 437,381, 423,398, 380,398,
          361,416, 361,462, 349,477, 295,477, 282,465, 282,418, 267,402,
          223,402, 209,392, 201,374, 202,340, 215,320, 267,318, 284,301, 284,266};
      return new float[0];
    }
    if (isN88()) {
      Region cap = controlRegion(key, x, y, true);
      return cap == null ? new float[0] : cap.outline.clone();
    }
    if (this == ULTRA && "OK".equals(key))
      return roundedCap(key, 130,1144,218,1232,44).outline;
    if (this == ULTRA && "*".equals(key)) return new float[] {116,1647, 299,1647,
        299,1731, 152,1726, 130,1718, 117,1702};
    if (this == ULTRA && "#".equals(key)) return new float[] {544,1647, 735,1647,
        734,1702, 721,1718, 699,1726, 544,1731};
    if ((this == N5730 || this == N79) && ("*".equals(key) || "#".equals(key))) {
      float[] b = keyBounds(key, x, y);
      float l = b[0], t = b[1], r = b[2], bottom = b[3];
      float curve = this == N5730 ? 106 : 80;
      if ("*".equals(key)) return new float[] {l,t, r,t, r,bottom, l+curve,bottom,
          l+curve*.5f,bottom-12, l+16,bottom-32, l+4,t+24};
      return new float[] {l,t, r,t, r-4,t+24, r-16,bottom-32,
          r-curve*.5f,bottom-12, r-curve,bottom, l,bottom};
    }
    if (isE71() && e71SidePanel(key) != null) return e71SideOutline(key);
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
    if (geometry == null) return new float[0];
    String e71Cap = isE71() ? e71LayeredCap(key) : null;
    if (e71Cap != null) {
      Region cap = controlRegion(e71Cap, x, y, true);
      return cap == null || cap.outline == null ? new float[0] : cap.outline.clone();
    }
    Region region = controlRegion(key, x, y, false);
    if (region == null && (!"OK".equals(key) || isE71())) region = controlRegion(key, x, y, true);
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

  private static float[] e71SideOutline(String key) {
    switch (key) {
      case "SOFT_LEFT": return new float[] {46,932,302,932,307,940,307,970,302,978,46,978,41,970,41,940};
      case "SOFT_RIGHT": return new float[] {542,932,812,932,817,940,817,970,812,978,542,978,537,970,537,940};
      case "CALL": return new float[] {46,1088,302,1088,307,1095,307,1127,302,1134,46,1134,41,1127,41,1095};
      case "END": return new float[] {542,1088,812,1088,817,1095,817,1127,812,1134,542,1134,537,1127,537,1095};
      default: return emptyBounds();
    }
  }
  private static float[] polygonBounds(float[] points) {
    float l=Float.POSITIVE_INFINITY,t=l,r=Float.NEGATIVE_INFINITY,b=r;
    for(int i=0;i+1<points.length;i+=2){l=Math.min(l,points[i]);r=Math.max(r,points[i]);t=Math.min(t,points[i+1]);b=Math.max(b,points[i+1]);}
    return new float[]{l,t,r,b};
  }
  private static String e71SidePanel(String key) {
    return "SOFT_LEFT".equals(key) || "SOFT_RIGHT".equals(key) || "CALL".equals(key) || "END".equals(key) ? key : null;
  }

  private static String e71LayeredCap(String key) {
    if (key == null) return null;
    switch (key) {
      case "1": return "R";
      case "2": return "T";
      case "3": return "Z";
      case "*": return "U";
      case "4": return "F";
      case "5": return "G";
      case "6": return "H";
      case "#": return "J";
      case "7": return "V";
      case "8": return "B";
      case "9": return "N";
      case "0": return "M";
      case "+": return "I";
      case "-": return "K";
      default: return null;
    }
  }

  private String directionAtPad(float x, float y) {
    float dx = x - centerX(geometry.ok), dy = y - centerY(geometry.ok);
    float deadZone = Math.min(geometry.ok[2] - geometry.ok[0],
        geometry.ok[3] - geometry.ok[1]) * .48f;
    return EightWayDirectionPolicy.key(dx, dy, deadZone, .58f);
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

  public boolean wholePadFeedback(String key) {
    return !usesVirtualControls() && (isDirection(key) || EightWayDirectionPolicy.isChord(key));
  }

  /** Recover the source direction before LCD rotation or menu axis selection. */
  public String physicalDirection(String key, float x, float y) {
    String physical = keyAt(x, y);
    return wholePadFeedback(physical) ? physical : key;
  }

  public float[] rockerFeedbackBounds() {
    return isE71() ? copy(E71_RING.bounds) : emptyBounds();
  }

  public boolean hasRockerCenter(float x, float y) {
    return !isQd() && !(isN88() && n88CrossAt(x, y));
  }

  /** Center-select cap is a hole in the animated rocker ring. */
  public float[] rockerFeedbackHoleOutline() {
    return isE71() ? E71_OK.outline.clone() : emptyBounds();
  }

  public float[] rockerFeedbackOutline() {
    return isE71() ? E71_RING.outline.clone() : emptyBounds();
  }

  public boolean usesEndAsPower() { return isE71() || isNokia700() || isN88(); }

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

  private static boolean n88CrossAt(float x, float y) {
    // The cross is the default guide and hardware-key anchor.
    return !inside(x, y, N88_RING.bounds);
  }

  private static Geometry n88Geometry() {
    // Source pixels of the 900 x 1978 artwork. Keep the hit and moving faces together.
    java.util.ArrayList<Region> keys = new java.util.ArrayList<>();
    keys.add(roundedCap("SOFT_LEFT", 90, 1150, 296, 1199, 22));
    keys.add(roundedCap("SOFT_RIGHT", 604, 1150, 810, 1199, 22));
    keys.add(roundedCap("CLEAR", 406, 1135, 494, 1204, 35));
    keys.add(roundedCap("CALL", 94, 1444, 301, 1487, 20));
    keys.add(roundedCap("END", 599, 1444, 806, 1487, 20));

    // The four unmarked side buttons have wider touch targets than their visible rims.
    keys.add(roundedCap("MENU", 2, 670, 16, 875, 7));
    keys.add(roundedCap("CAMERA", 2, 958, 16, 1045, 7));
    keys.add(roundedCap("VOLUME_UP", 888, 358, 899, 575, 6));
    keys.add(roundedCap("VOLUME_DOWN", 888, 695, 899, 852, 6));

    keys.add(N88_CENTER);

    // Put keypad faces first so a hardware pulse without a touch point uses the keypad.
    int[] left = {78, 341, 583}, right = {319, 560, 823};
    int[] top = {1520, 1612, 1704, 1799}, bottom = {1598, 1688, 1779, 1873};
    for (int row = 0; row < 4; row++) for (int col = 0; col < 3; col++) {
      String key = String.valueOf("123456789*0#".charAt(row * 3 + col));
      if (key.equals("*")) keys.add(polygon(key, 80,1795, 319,1800, 319,1874,
          162,1874, 123,1870, 102,1859, 89,1844, 80,1820));
      else if (key.equals("#")) keys.add(polygon(key, 583,1800, 821,1795, 821,1820,
          812,1844, 799,1859, 778,1870, 739,1874, 583,1874));
      else keys.add(roundedCap(key, left[col], top[row], right[col], bottom[row], 8));
    }
    // A, B, X, Y share keypad events, never their physical press outlines.
    keys.add(roundedCap("5", 618, 1234, 702, 1318, 42));
    keys.add(roundedCap("8", 730, 1237, 814, 1321, 42));
    keys.add(roundedCap("*", 619, 1338, 703, 1422, 42));
    keys.add(roundedCap("#", 730, 1338, 814, 1422, 42));
    return new Geometry(N88_RING.bounds, N88_CENTER.bounds, 48,
        new float[0], new float[0], keys.toArray(new Region[0]));
  }

  private static Region roundedCap(String key, float left, float top, float right, float bottom,
      float radius) {
    float rx = Math.min(radius, (right - left) / 2), ry = Math.min(radius, (bottom - top) / 2);
    float[] outline = new float[4 * 9 * 2];
    int i = 0;
    for (int corner = 0; corner < 4; corner++) {
      float cx = corner == 0 || corner == 3 ? right - rx : left + rx;
      float cy = corner < 2 ? bottom - ry : top + ry;
      for (int step = 0; step <= 8; step++) {
        double angle = (corner * 8 + step) * Math.PI / 16;
        outline[i++] = cx + rx * (float) Math.cos(angle);
        outline[i++] = cy + ry * (float) Math.sin(angle);
      }
    }
    return polygon(key, outline);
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

  /** Expanded N97 tactile hit targets in original artwork pixels; empty for unrelated controls. */
  public float[] touchBounds(String key) {
    if (this == N97) return n97TouchBounds(key);
    return emptyBounds();
  }

  private static float[] n97TouchBounds(String key) {
    switch (key == null ? "" : key) {
      case "MENU": return new float[] {70, 1695, 238, 1880};
      case "CALL": return new float[] {292, 1685, 424, 1880};
      case "END": return new float[] {480, 1685, 614, 1880};
      default: return emptyBounds();
    }
  }

  private static Geometry n97Geometry() {
    return new Geometry(new float[0], new float[0], 0, new float[0], new float[0],
        new Region[] {
          // Trace the raised cap and curved handset-shaped call/end controls in the source artwork.
          polygon("MENU", 98,1791, 164,1739, 178,1735, 193,1739, 204,1750,
              208,1765, 205,1779, 194,1792, 130,1836, 116,1838, 103,1832, 95,1819, 94,1805),
          polygon("CALL", 376,1737, 376,1748, 362,1752, 358,1759, 358,1815,
              362,1822, 376,1826, 376,1838, 359,1836, 347,1830, 341,1819,
              340,1757, 346,1745, 359,1739),
          polygon("END", 527,1736, 543,1739, 555,1746, 560,1758, 561,1817,
              557,1829, 545,1836, 527,1838, 527,1826, 541,1822, 545,1816,
              545,1759, 541,1752, 527,1748)
        });
  }

  private static Geometry e71Geometry() {
    java.util.ArrayList<Region> keys = new java.util.ArrayList<>();
    // Each soft/call key wraps around the two shortcuts beside it. Preserve the central
    // horizontal seam and the vertical rails between the shortcuts and the chrome ring.
    keys.add(polygon("SOFT_LEFT", 33,933, 314,933, 311,953, 307,974, 121,974,
        111,982, 106,998, 106,1031, 33,1031));
    keys.add(polygon("SOFT_RIGHT", 529,933, 812,933, 812,1031, 738,1031, 738,998,
        733,982, 721,974, 537,974, 533,953));
    keys.add(polygon("CALL", 33,1040, 106,1040, 106,1071, 112,1085, 124,1092,
        307,1092, 310,1110, 314,1131, 33,1131));
    keys.add(polygon("END", 738,1040, 812,1040, 812,1131, 529,1131, 533,1110,
        537,1093, 720,1093, 732,1085, 738,1071));
    keys.add(polygon("HOME", 126,982, 205,982, 205,1083, 126,1083, 115,1071, 115,995));
    keys.add(polygon("MENU", 215,982, 307,982, 307,1083, 215,1083));
    keys.add(polygon("CONTACTS", 537,982, 628,982, 628,1083, 537,1083));
    keys.add(polygon("MESSAGES", 638,982, 716,982, 729,995, 729,1071, 716,1083, 638,1083));
    keys.add(E71_OK);

    // Test the printed numeric layer before its letter. Both animate the same keycap.
    String[] overlays = {"1","2","3","*","+", "4","5","6","#","-", "7","8","9","0"};
    int[] overlayTop = {1147, 1265, 1379};
    for (int i = 0; i < overlays.length; i++) {
      int x = 272 + 78 * (i % 5), y = overlayTop[i / 5];
      keys.add(region(overlays[i], x, y, x + 64, y + 36));
    }
    // The seams bow down towards the middle. Store the upper and lower edges per column.
    int[] left = {33,112,190,269,347,426,505,583,661,739};
    int[] right = {104,182,260,339,418,496,575,652,731,811};
    int[][] top = {{1139,1139,1140,1140,1140,1140,1140,1140,1140,1139},
        {1252,1254,1255,1256,1256,1256,1256,1255,1255,1253},
        {1365,1368,1370,1371,1372,1372,1371,1370,1369,1367}};
    int[][] bottom = {{1243,1245,1246,1248,1248,1248,1248,1247,1246,1245},
        {1356,1359,1360,1363,1365,1364,1363,1362,1361,1357},
        {1467,1473,1476,1478,1480,1480,1479,1476,1475,1469}};
    String[][] rows = {{"Q","W","E","R","T","Z","U","I","O","P"},
        {"A","S","D","F","G","H","J","K","L","CLEAR"},
        {"Y","X","C","V","B","N","M",";",":","ENTER"}};
    for (int row = 0; row < rows.length; row++) {
      for (int col = 0; col < left.length; col++) {
        int l = left[col], r = right[col], t = top[row][col], b = bottom[row][col];
        int drift = row == 2 ? (col < 3 ? 2 : col > 6 ? -2 : 0) : 0;
        keys.add(polygon(rows[row][col], l+4,t, r-4,t, r,t+5, r+drift,b-5,
            r+drift-4,b, l+drift+4,b, l+drift,b-5, l,t+5));
      }
    }
    keys.add(polygon("FN", 38,1475, 109,1479, 116,1587, 85,1584, 68,1573, 48,1535));
    keys.add(polygon("SHIFT", 117,1481, 185,1483, 193,1592, 125,1588));
    keys.add(polygon("AT", 193,1484, 263,1486, 267,1595, 200,1593));
    keys.add(polygon("SPACE", 271,1487, 399,1488, 573,1487, 570,1596, 416,1599, 275,1596));
    keys.add(polygon("&", 581,1486, 651,1484, 646,1593, 577,1596));
    keys.add(polygon("!", 659,1483, 728,1481, 721,1588, 653,1592));
    keys.add(polygon("CTRL", 736,1480, 807,1476, 799,1530, 778,1572, 754,1586, 728,1587));
    return new Geometry(E71_RING.bounds, E71_OK.bounds, 24,
        new float[0], new float[0], keys.toArray(new Region[0]));
  }

  private static Geometry vertu700Geometry() {
    return new Geometry(new float[0], new float[0], 0, new float[0], new float[0],
        new Region[] {
          // Android virtual navigation icons, left-to-right: Back, Home, Menu.
          polygon("BACK", 214, 1528, 286, 1528, 286, 1572, 214, 1572),
          polygon("HOME", 390, 1528, 460, 1528, 460, 1572, 390, 1572),
          polygon("MENU", 558, 1528, 630, 1528, 630, 1572, 558, 1572),
          // Physical keys: exact red reference-mask polygons, left-to-right.
          polygon("BACK", 172, 1580, 317, 1603, 317, 1637, 172, 1613),
          polygon("HOME", 348, 1607, 493, 1604, 493, 1641, 430, 1653, 348, 1641),
          polygon("MENU", 526, 1602, 673, 1572, 673, 1612, 532, 1641),
          // Upper-right square leather key is the long-press power/hang-up key.
          polygon("END", 704, 58, 786, 58, 786, 210, 704, 210)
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
      // Respect the traced silhouette, including concave handset-shaped keys.
      boolean inside = false;
      for (int i = 0, j = outline.length - 2; i < outline.length; j = i, i += 2) {
        float xi = outline[i], yi = outline[i + 1];
        float xj = outline[j], yj = outline[j + 1];
        float cross = (xj - xi) * (y - yi) - (yj - yi) * (x - xi);
        if (Math.abs(cross) < .001f && x >= Math.min(xi, xj) && x <= Math.max(xi, xj)
            && y >= Math.min(yi, yj) && y <= Math.max(yi, yj)) return true;
        if ((yi > y) != (yj > y)
            && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
      }
      return inside;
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
