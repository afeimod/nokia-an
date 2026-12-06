package com.nokia.ultra;

/** Immutable optical LCD surface settings. This does not process or read game/video pixels. */
public final class LcdScreenFilter {
  public static final String OFF = "off", TFT = "tft", IPS = "ips", STN = "stn", CUSTOM = "custom";

  public enum Control {
    STRENGTH("总强度", 0, 100),
    PIXEL_GRID("RGB 像素栅格", 0, 100),
    SCANLINES("扫描纹理", 0, 100),
    BACKLIGHT("背光雾感", 0, 100),
    WARMTH("冷暖色调", -100, 100),
    VIGNETTE("边缘暗角", 0, 100),
    GLARE("表面反光", 0, 100),
    PITCH("纹理间距", 1, 4);

    public final String label;
    public final int min, max;
    Control(String label, int min, int max) { this.label = label; this.min = min; this.max = max; }
    public int normalize(int value) { return Math.max(min, Math.min(max, value)); }
  }

  public final boolean enabled;
  public final String preset;
  public final int strength, pixelGrid, scanlines, backlight, warmth, vignette, glare, pitch;

  public LcdScreenFilter(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch) {
    this.enabled = enabled;
    String normalizedPreset = normalizePreset(preset);
    this.preset = enabled && OFF.equals(normalizedPreset) ? CUSTOM : normalizedPreset;
    this.strength = Control.STRENGTH.normalize(strength);
    this.pixelGrid = Control.PIXEL_GRID.normalize(pixelGrid);
    this.scanlines = Control.SCANLINES.normalize(scanlines);
    this.backlight = Control.BACKLIGHT.normalize(backlight);
    this.warmth = Control.WARMTH.normalize(warmth);
    this.vignette = Control.VIGNETTE.normalize(vignette);
    this.glare = Control.GLARE.normalize(glare);
    this.pitch = Control.PITCH.normalize(pitch);
  }

  public static String[] presetIds() { return new String[] {OFF, TFT, IPS, STN}; }

  public static LcdScreenFilter normalize(boolean enabled, String preset, int strength, int pixelGrid,
      int scanlines, int backlight, int warmth, int vignette, int glare, int pitch) {
    return new LcdScreenFilter(enabled, preset, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch);
  }

  /** Reset means disabled, not a barely-visible enabled effect. */
  public static LcdScreenFilter defaults() {
    return new LcdScreenFilter(false, OFF, 65, 35, 12, 8, 6, 18, 10, 1);
  }

  public static String normalizePreset(String key) {
    if (key == null) return OFF;
    String normalized = key.trim().toLowerCase(java.util.Locale.ROOT);
    return TFT.equals(normalized) || IPS.equals(normalized) || STN.equals(normalized)
        || CUSTOM.equals(normalized) ? normalized : OFF;
  }

  public static String presetLabel(String key) {
    switch (normalizePreset(key)) {
      case TFT: return "经典 TFT";
      case IPS: return "柔和 IPS";
      case STN: return "复古 STN";
      case CUSTOM: return "自定义";
      default: return "关闭";
    }
  }

  /** A fresh value, suitable for persistence; no mutable shared preset object. */
  public static LcdScreenFilter preset(String key) {
    switch (normalizePreset(key)) {
      case TFT: return new LcdScreenFilter(true, TFT, 65, 48, 16, 12, 8, 24, 14, 1);
      case IPS: return new LcdScreenFilter(true, IPS, 45, 16, 3, 5, 0, 10, 8, 1);
      case STN: return new LcdScreenFilter(true, STN, 75, 35, 44, 24, 50, 36, 18, 2);
      case CUSTOM: return defaults().withEnabled(true).withControl(Control.STRENGTH, 65);
      default: return defaults();
    }
  }

  public LcdScreenFilter withEnabled(boolean enabled) {
    return new LcdScreenFilter(enabled, preset, strength, pixelGrid, scanlines, backlight,
        warmth, vignette, glare, pitch);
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
        control == Control.PITCH ? value : pitch);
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
      default: throw new IllegalArgumentException("Unknown LCD control");
    }
  }

  /** Only source-over optical overlays. Even maximum controls cannot obscure the LCD. */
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
      default: return 0;
    }
    return (Math.abs(value(control)) * strength * maximum + 5000) / 10000;
  }

  /** Drawing is also skipped if all rounded layer opacities are zero. */
  public boolean isVisible() {
    if (!enabled || strength == 0) return false;
    return alpha(Control.PIXEL_GRID) != 0 || alpha(Control.SCANLINES) != 0
        || alpha(Control.BACKLIGHT) != 0 || alpha(Control.WARMTH) != 0
        || alpha(Control.VIGNETTE) != 0 || alpha(Control.GLARE) != 0;
  }

  public int texturePeriod() { return pitch * 3; }

  /** A balanced repeating RGB tile; no color column is replaced by a separator. */
  public int gridArgb(int x, int y) {
    int alpha = alpha(Control.PIXEL_GRID);
    if (alpha == 0) return 0;
    int period = texturePeriod();
    int px = x % period, py = y % period;
    if (px < 0) px += period;
    if (py < 0) py += period;
    // One horizontal seam affects each RGB component equally, including at pitch=1.
    if (py == period - 1) return (alpha / 2) << 24;
    int channel = px / pitch;
    int color = channel == 0 ? 0x00ff7070 : channel == 1 ? 0x0070ff70 : 0x007070ff;
    return (alpha << 24) | color;
  }

  @Override public boolean equals(Object other) {
    if (this == other) return true;
    if (!(other instanceof LcdScreenFilter)) return false;
    LcdScreenFilter that = (LcdScreenFilter) other;
    return enabled == that.enabled && preset.equals(that.preset) && strength == that.strength
        && pixelGrid == that.pixelGrid && scanlines == that.scanlines && backlight == that.backlight
        && warmth == that.warmth && vignette == that.vignette && glare == that.glare && pitch == that.pitch;
  }

  @Override public int hashCode() {
    int hash = enabled ? 1 : 0;
    hash = 31 * hash + preset.hashCode();
    hash = 31 * hash + strength; hash = 31 * hash + pixelGrid; hash = 31 * hash + scanlines;
    hash = 31 * hash + backlight; hash = 31 * hash + warmth; hash = 31 * hash + vignette;
    return 31 * (31 * hash + glare) + pitch;
  }
}
