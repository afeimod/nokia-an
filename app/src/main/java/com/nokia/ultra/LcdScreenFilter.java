package com.nokia.ultra;

/** Immutable LCD content-color and optical-surface settings; no Android dependency. */
public final class LcdScreenFilter {
  public static final String OFF = "off", TFT = "tft", IPS = "ips", STN = "stn", CUSTOM = "custom";
  public static final String GLASS = "glass", GREEN_LCD = "green-lcd", AMBER_LCD = "amber-lcd",
      NOKIA_LCD = "nokia-lcd";
  public static final String ORIGINAL = "original", GRAYSCALE = "grayscale", LOW_COLOR = "low-color",
      GREEN = "green", AMBER = "amber", NOKIA = "nokia";

  public enum Control {
    STRENGTH("总强度", 0, 100),
    PIXEL_GRID("RGB 像素栅格", 0, 100),
    SCANLINES("扫描纹理", 0, 100),
    BACKLIGHT("背光雾感", 0, 100),
    WARMTH("冷暖色调", -100, 100),
    VIGNETTE("边缘暗角", 0, 100),
    GLARE("表面反光", 0, 100),
    PITCH("纹理间距", 1, 4),
    GLASS_THICKNESS("玻璃厚度", 0, 100),
    FROST("磨砂微纹", 0, 100),
    NOISE("细噪点", 0, 100);

    public final String label;
    public final int min, max;
    Control(String label, int min, int max) { this.label = label; this.min = min; this.max = max; }
    public int normalize(int value) { return Math.max(min, Math.min(max, value)); }
  }

  public final boolean enabled;
  public final String preset, style;
  public final int strength, pixelGrid, scanlines, backlight, warmth, vignette, glare, pitch;
  public final int glassThickness, frost, noise;

  /** Legacy storage/constructor: retains original colors and adds no new material layers. */
  public LcdScreenFilter(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch) {
    this(enabled, preset, strength, pixelGrid, scanlines, backlight, warmth, vignette, glare, pitch,
        ORIGINAL, 0, 0, 0);
  }

  public LcdScreenFilter(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch,
      String style, int glassThickness, int frost, int noise) {
    this.enabled = enabled;
    String normalizedPreset = normalizePreset(preset);
    this.preset = enabled && OFF.equals(normalizedPreset) ? CUSTOM : normalizedPreset;
    this.style = normalizeStyle(style);
    this.strength = Control.STRENGTH.normalize(strength);
    this.pixelGrid = Control.PIXEL_GRID.normalize(pixelGrid);
    this.scanlines = Control.SCANLINES.normalize(scanlines);
    this.backlight = Control.BACKLIGHT.normalize(backlight);
    this.warmth = Control.WARMTH.normalize(warmth);
    this.vignette = Control.VIGNETTE.normalize(vignette);
    this.glare = Control.GLARE.normalize(glare);
    this.pitch = Control.PITCH.normalize(pitch);
    this.glassThickness = Control.GLASS_THICKNESS.normalize(glassThickness);
    this.frost = Control.FROST.normalize(frost);
    this.noise = Control.NOISE.normalize(noise);
  }

  public static String[] presetIds() {
    return new String[] {OFF, TFT, IPS, STN, GLASS, GREEN_LCD, AMBER_LCD, NOKIA_LCD};
  }

  public static String[] styleIds() {
    return new String[] {ORIGINAL, GRAYSCALE, LOW_COLOR, GREEN, AMBER, NOKIA};
  }

  public static String normalizeStyle(String key) {
    if (key == null) return ORIGINAL;
    String normalized = key.trim().toLowerCase(java.util.Locale.ROOT);
    return GRAYSCALE.equals(normalized) || LOW_COLOR.equals(normalized) || GREEN.equals(normalized)
        || AMBER.equals(normalized) || NOKIA.equals(normalized) ? normalized : ORIGINAL;
  }

  public static String styleLabel(String key) {
    switch (normalizeStyle(key)) {
      case GRAYSCALE: return "黑白";
      case LOW_COLOR: return "低彩";
      case GREEN: return "绿色单色";
      case AMBER: return "琥珀单色";
      case NOKIA: return "早期诺基亚";
      default: return "原彩";
    }
  }

  public static LcdScreenFilter normalize(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch) {
    return new LcdScreenFilter(enabled, preset, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch);
  }

  public static LcdScreenFilter normalize(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch,
      String style, int glassThickness, int frost, int noise) {
    return new LcdScreenFilter(enabled, preset, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch, style, glassThickness, frost, noise);
  }

  /** Reset means disabled, not a barely-visible enabled effect. */
  public static LcdScreenFilter defaults() {
    return new LcdScreenFilter(false, OFF, 65, 35, 12, 8, 6, 18, 10, 1);
  }

  public static String normalizePreset(String key) {
    if (key == null) return OFF;
    String normalized = key.trim().toLowerCase(java.util.Locale.ROOT);
    return TFT.equals(normalized) || IPS.equals(normalized) || STN.equals(normalized)
        || GLASS.equals(normalized) || GREEN_LCD.equals(normalized) || AMBER_LCD.equals(normalized)
        || NOKIA_LCD.equals(normalized) || CUSTOM.equals(normalized) ? normalized : OFF;
  }

  public static String presetLabel(String key) {
    switch (normalizePreset(key)) {
      case TFT: return "经典 TFT";
      case IPS: return "柔和 IPS";
      case STN: return "复古 STN";
      case GLASS: return "厚玻璃 TFT";
      case GREEN_LCD: return "绿色单色 LCD";
      case AMBER_LCD: return "琥珀单色 LCD";
      case NOKIA_LCD: return "早期诺基亚 LCD";
      case CUSTOM: return "自定义";
      default: return "关闭";
    }
  }

  /** A fresh value, suitable for persistence; old presets retain their old optical values. */
  public static LcdScreenFilter preset(String key) {
    switch (normalizePreset(key)) {
      case TFT: return new LcdScreenFilter(true, TFT, 65, 48, 16, 12, 8, 24, 14, 1);
      case IPS: return new LcdScreenFilter(true, IPS, 45, 16, 3, 5, 0, 10, 8, 1);
      case STN: return new LcdScreenFilter(true, STN, 75, 35, 44, 24, 50, 36, 18, 2);
      case GLASS: return new LcdScreenFilter(true, GLASS, 72, 30, 10, 8, 4, 20, 38, 1,
          ORIGINAL, 62, 14, 16);
      case GREEN_LCD: return new LcdScreenFilter(true, GREEN_LCD, 100, 22, 18, 2, 0, 15, 12, 1,
          GREEN, 32, 10, 14);
      case AMBER_LCD: return new LcdScreenFilter(true, AMBER_LCD, 100, 14, 24, 2, 0, 20, 12, 1,
          AMBER, 38, 8, 16);
      case NOKIA_LCD: return new LcdScreenFilter(true, NOKIA_LCD, 100, 36, 22, 4, 0, 22, 20, 2,
          NOKIA, 52, 18, 18);
      case CUSTOM: return defaults().withEnabled(true).withControl(Control.STRENGTH, 65);
      default: return defaults();
    }
  }

  public LcdScreenFilter withEnabled(boolean enabled) {
    return new LcdScreenFilter(enabled, preset, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch, style, glassThickness, frost, noise);
  }

  public LcdScreenFilter withStyle(String style) {
    return new LcdScreenFilter(enabled, CUSTOM, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch, style, glassThickness, frost, noise);
  }

  /** Adjusting a control keeps every other value and labels the result as custom. */
  public LcdScreenFilter withControl(Control control, int value) {
    if (control == null) return this;
    return new LcdScreenFilter(enabled, CUSTOM,
        control == Control.STRENGTH ? value : strength,
        control == Control.PIXEL_GRID ? value : pixelGrid,
        control == Control.SCANLINES ? value : scanlines,
        control == Control.BACKLIGHT ? value : backlight,
        control == Control.WARMTH ? value : warmth,
        control == Control.VIGNETTE ? value : vignette,
        control == Control.GLARE ? value : glare,
        control == Control.PITCH ? value : pitch, style,
        control == Control.GLASS_THICKNESS ? value : glassThickness,
        control == Control.FROST ? value : frost,
        control == Control.NOISE ? value : noise);
  }

  public int value(Control control) {
    switch (control) {
      case STRENGTH: return strength;
      case PIXEL_GRID: return pixelGrid;
      case SCANLINES: return scanlines;
      case BACKLIGHT: return backlight;
      case WARMTH: return warmth;
      case VIGNETTE: return vignette;
      case GLARE: return glare;
      case PITCH: return pitch;
      case GLASS_THICKNESS: return glassThickness;
      case FROST: return frost;
      case NOISE: return noise;
      default: throw new IllegalArgumentException("Unknown LCD control");
    }
  }

  /** Bounded source-over surface opacities. Content conversion is separate from these overlays. */
  public int alpha(Control control) {
    if (!enabled || strength == 0) return 0;
    int maximum;
    switch (control) {
      case PIXEL_GRID: maximum = 36; break;
      case SCANLINES: maximum = 38; break;
      case BACKLIGHT: maximum = 32; break;
      case WARMTH: maximum = 38; break;
      case VIGNETTE: maximum = 65; break;
      case GLARE: maximum = 44; break;
      case GLASS_THICKNESS: maximum = 54; break;
      case FROST: maximum = 24; break;
      case NOISE: maximum = 22; break;
      default: return 0;
    }
    return (Math.abs(value(control)) * strength * maximum + 5000) / 10000;
  }

  public boolean hasContentTransform() {
    return enabled && strength != 0 && !ORIGINAL.equals(style);
  }

  /** Android-standard matrix (RGB offsets 0..255), fresh copy; identity when disabled/zero/original. */
  public float[] contentColorMatrix() {
    return LcdContentColor.matrix(style, enabled ? strength : 0);
  }

  public boolean isOverlayVisible() {
    if (!enabled || strength == 0) return false;
    return alpha(Control.PIXEL_GRID) != 0 || alpha(Control.SCANLINES) != 0
        || alpha(Control.BACKLIGHT) != 0 || alpha(Control.WARMTH) != 0
        || alpha(Control.VIGNETTE) != 0 || alpha(Control.GLARE) != 0
        || alpha(Control.GLASS_THICKNESS) != 0 || alpha(Control.FROST) != 0
        || alpha(Control.NOISE) != 0;
  }

  public boolean isVisible() { return hasContentTransform() || isOverlayVisible(); }
  public int texturePeriod() { return pitch * 3; }
  public int noisePeriod() { return 32; }
  public int frostPeriod() { return 16; }
  public float glassEdgePixels() { return glassThickness == 0 ? 0 : 1f + glassThickness * .06f; }

  /** Surface tints follow a monochrome style instead of reintroducing RGB color stripes. */
  public int opticalRgb(int rgb) {
    return LcdContentColor.opticalRgb(rgb, style);
  }

  /** A balanced repeating RGB tile in original-color mode; no column is replaced by a seam. */
  public int gridArgb(int x, int y) {
    int alpha = alpha(Control.PIXEL_GRID);
    if (alpha == 0) return 0;
    int period = texturePeriod();
    int px = positiveModulo(x, period), py = positiveModulo(y, period);
    if (py == period - 1) return (alpha / 2) << 24;
    int channel = px / pitch;
    int color = channel == 0 ? 0x00ff7070 : channel == 1 ? 0x0070ff70 : 0x007070ff;
    return (alpha << 24) | opticalRgb(color);
  }

  /** Static paired light/dark grain: deterministic, zero time input, no drifting "TV snow". */
  public int noiseArgb(int x, int y) {
    int alpha = alpha(Control.NOISE);
    if (alpha == 0) return 0;
    int px = positiveModulo(x, noisePeriod()), py = positiveModulo(y, noisePeriod());
    int hash = textureHash(px / 2, py);
    int opacity = (alpha * (64 + (hash & 191)) + 127) / 255;
    boolean light = ((px & 1) ^ ((hash >>> 8) & 1)) == 0;
    return (opacity << 24) | opticalRgb(light ? 0xffffff : 0x000000);
  }

  /** Fine static diffuse coating; this simulates frosted glass, it does not blur/sample the scene. */
  public int frostArgb(int x, int y) {
    int alpha = alpha(Control.FROST);
    if (alpha == 0) return 0;
    int hash = textureHash(positiveModulo(x, frostPeriod()), positiveModulo(y, frostPeriod()));
    int opacity = (alpha * (96 + (hash & 127)) + 127) / 255;
    return (opacity << 24) | opticalRgb(0xfffaf0);
  }

  private static int textureHash(int x, int y) {
    int hash = (x + 1) * 0x45d9f3b ^ (y + 7) * 0x119de1f3;
    hash ^= hash >>> 16;
    hash *= 0x45d9f3b;
    return hash ^ (hash >>> 16);
  }

  private static int positiveModulo(int value, int period) {
    int result = value % period;
    return result < 0 ? result + period : result;
  }

  @Override public boolean equals(Object other) {
    if (this == other) return true;
    if (!(other instanceof LcdScreenFilter)) return false;
    LcdScreenFilter that = (LcdScreenFilter) other;
    return enabled == that.enabled && preset.equals(that.preset) && style.equals(that.style)
        && strength == that.strength && pixelGrid == that.pixelGrid && scanlines == that.scanlines
        && backlight == that.backlight && warmth == that.warmth && vignette == that.vignette
        && glare == that.glare && pitch == that.pitch && glassThickness == that.glassThickness
        && frost == that.frost && noise == that.noise;
  }

  @Override public int hashCode() {
    int hash = enabled ? 1 : 0;
    hash = 31 * hash + preset.hashCode(); hash = 31 * hash + style.hashCode();
    hash = 31 * hash + strength; hash = 31 * hash + pixelGrid; hash = 31 * hash + scanlines;
    hash = 31 * hash + backlight; hash = 31 * hash + warmth; hash = 31 * hash + vignette;
    hash = 31 * hash + glare; hash = 31 * hash + pitch; hash = 31 * hash + glassThickness;
    return 31 * (31 * hash + frost) + noise;
  }
}
