package com.nokia.ultra;

/**
 * Stable, Android-free shell palette catalog. Indices 0..2 preserve the original preferences.
 *
 * <p>The 5320-inspired entries are original reference adaptations, not firmware theme
 * reproductions. Colors are opaque Android-compatible ARGB ints. Asset paths are relative to
 * AssetManager's root; an empty backgroundAsset means retain the existing gradient. User-selected
 * backdrops take priority.
 */
public final class ShellThemes {
  public static final int LEGACY_COUNT = 3;
  public static final int BACKGROUND_WIDTH = 352;
  public static final int BACKGROUND_HEIGHT = 416;

  private static final Entry[] ENTRIES = {
    new Entry("经典蓝绿", 0xff0754a5, 0xff65c69b, 0xffb6ebdb, 0xffffffff, 0xff00346e, "classic", ""),
    new Entry("深海蓝", 0xff031a3c, 0xff164869, 0xff78cedc, 0xffffffff, 0xff001d3b, "deep-blue", ""),
    new Entry("紫罗兰", 0xff382050, 0xff8c5889, 0xffefbadc, 0xffffffff, 0xff3a1245, "violet", ""),
    new Entry(
        "声波石墨·参考适配",
        0xff161b22,
        0xff363c44,
        0xffe1c4c5,
        0xffffffff,
        0xff36191c,
        "classic",
        "shell-themes/sound-wave-graphite.png"),
    new Entry(
        "焰橙六边·参考适配",
        0xff36170d,
        0xff733519,
        0xffffd6a9,
        0xffffffff,
        0xff441d0b,
        "classic",
        "shell-themes/ember-hexagons.png"),
    new Entry(
        "绯红方块·参考适配",
        0xff2c101a,
        0xff672036,
        0xfff7bdc5,
        0xffffffff,
        0xff441321,
        "violet",
        "shell-themes/crimson-cubes.png"),
    new Entry(
        "银灰点阵·参考适配",
        0xffe8e9eb,
        0xffc5c8cc,
        0xffd5d8de,
        0xff222932,
        0xff252b32,
        "deep-blue",
        "shell-themes/silver-dot-matrix.png"),
    new Entry("Blue Luminence 2·网页适配", 0xff03070c, 0xff102239, 0xffa4d3ff, 0xffffffff, 0xff142d48, "deep-blue", "shell-themes/web-blue-luminence.png"),
    new Entry("S1 冰青·网页适配", 0xff030708, 0xff14282b, 0xffb2e2e4, 0xffffffff, 0xff0e2e32, "deep-blue", "shell-themes/web-s1.png"),
    new Entry("S2 琥珀·网页适配", 0xff080604, 0xff302716, 0xfff5dba5, 0xffffffff, 0xff3c2a0a, "classic", "shell-themes/web-s2.png"),
    new Entry("Hitam 石墨·网页适配", 0xff252b34, 0xff171b24, 0xffd6dce4, 0xffffffff, 0xff101d26, "deep-blue", "shell-themes/web-hitam.png"),
    new Entry("WARNA 蓝·网页适配", 0xff07446e, 0xff041531, 0xffbddcff, 0xffffffff, 0xff132e4a, "deep-blue", "shell-themes/web-warna-blue.png"),
    new Entry("WARNA 红·网页适配", 0xff650507, 0xff330305, 0xffffc9c8, 0xffffffff, 0xff4c1318, "violet", "shell-themes/web-warna-red.png"),
    new Entry("New Black 2011·网页适配", 0xff080a09, 0xff111410, 0xfff7d489, 0xffffffff, 0xff3e2c0a, "classic", "shell-themes/web-new-black.png"),
    new Entry("Blue Star·网页适配", 0xff063147, 0xff042036, 0xffa4e8ff, 0xffffffff, 0xff06384d, "deep-blue", "shell-themes/web-blue-star.png"),
    new Entry("Hope 蓝光·网页适配", 0xff031b45, 0xff040b1b, 0xffb9daff, 0xffffffff, 0xff133458, "deep-blue", "shell-themes/web-hope.png"),
    new Entry("Leather White·网页适配", 0xffedede6, 0xffe5e5dd, 0xffd5d9d3, 0xff222932, 0xff252b32, "classic", "shell-themes/web-leather-white.png")
  };

  private ShellThemes() {}

  public static int count() {
    return ENTRIES.length;
  }

  /** Invalid persisted indices use the original default; never wrap or select a new theme. */
  public static int normalizeIndex(int index) {
    return index >= 0 && index < ENTRIES.length ? index : 0;
  }

  public static String name(int index) {
    return entry(index).name;
  }

  public static int top(int index) {
    return entry(index).top;
  }

  public static int bottom(int index) {
    return entry(index).bottom;
  }

  public static int accent(int index) {
    return entry(index).accent;
  }

  /** Main text on the gradient or packaged background; the silver theme uses dark text. */
  public static int foreground(int index) {
    return entry(index).foreground;
  }

  /** Text on accent-colored selections and light controls, not on the main background. */
  public static int ink(int index) {
    return entry(index).ink;
  }

  /** One of the existing ThemeIcons style keys, without an Android dependency. */
  public static String iconStyle(int index) {
    return entry(index).iconStyle;
  }

  public static String backgroundAsset(int index) {
    return entry(index).backgroundAsset;
  }

  private static Entry entry(int index) {
    return ENTRIES[normalizeIndex(index)];
  }

  private static final class Entry {
    final String name, iconStyle, backgroundAsset;
    final int top, bottom, accent, foreground, ink;

    Entry(
        String name,
        int top,
        int bottom,
        int accent,
        int foreground,
        int ink,
        String iconStyle,
        String backgroundAsset) {
      this.name = name;
      this.top = top;
      this.bottom = bottom;
      this.accent = accent;
      this.foreground = foreground;
      this.ink = ink;
      this.iconStyle = iconStyle;
      this.backgroundAsset = backgroundAsset;
    }
  }
}
