package com.nokia.ultra;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;
import java.util.Locale;

/** Shell-only system, bundled SimHei, and app-private custom font choices. */
public final class ThemeTypography {
  private static final String[] KEYS = {"system", "simhei", "sans", "serif", "mono", "rounded", "condensed", "custom"};
  private static final String[] NAMES = {"系统默认", "参考黑体 SimHei", "无衬线黑体", "衬线宋体", "等宽字体", "圆润字体", "紧凑字体", "自定义字体"};
  private static final String[] FAMILIES = {null, null, "sans-serif", "serif", "monospace", "sans-serif-rounded", "sans-serif-condensed", null};

  private ThemeTypography() {}

  public static int count() { return KEYS.length; }
  public static String[] names() { return NAMES.clone(); }
  public static String key(int index) { return KEYS[index >= 0 && index < KEYS.length ? index : 0]; }
  public static String name(String key) { return NAMES[indexOf(key)]; }

  public static int indexOf(String key) {
    if (key != null) {
      String value = key.trim().toLowerCase(Locale.ROOT);
      for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(value)) return i;
    }
    return 0;
  }

  public static String normalizeKey(String key) { return KEYS[indexOf(key)]; }

  private static final java.util.Map<String, Typeface> CACHE = new java.util.HashMap<>();

  /** Shared reference font matches the browser's AnwindWeb asset; custom is app-private. */
  public static synchronized Typeface load(Context context, String key) {
    String normalized = normalizeKey(key);
    Typeface cached = CACHE.get(normalized);
    if (cached != null) return cached;
    try {
      Typeface face;
      if ("simhei".equals(normalized) && context != null) {
        face = Typeface.createFromAsset(context.getAssets(), "browser/anwind-ruffle/simhei.ttf");
      } else if ("custom".equals(normalized) && context != null) {
        java.io.File file = new java.io.File(context.getFilesDir(), "theme-font.bin");
        if (!file.isFile()) return Typeface.DEFAULT;
        face = Typeface.createFromFile(file);
      } else {
        String family = FAMILIES[indexOf(normalized)];
        face = family == null ? Typeface.DEFAULT : Typeface.create(family, Typeface.NORMAL);
      }
      if (face != null) {
        CACHE.put(normalized, face);
        return face;
      }
    } catch (RuntimeException error) {
      android.util.Log.w("ThemeTypography", "Unable to load shell font " + normalized, error);
    }
    // Do not cache failures: replacing an invalid/missing custom font can recover next time.
    return Typeface.DEFAULT;
  }

  public static synchronized void clearCache() { CACHE.clear(); }

  /** Does not alter WebView contents, game canvases, or a TextView's bold/italic styling. */
  public static void apply(View root, String key) {
    if (root == null || root instanceof WebView) return;
    if (root instanceof TextView) {
      TextView text = (TextView) root;
      Typeface previous = text.getTypeface();
      int style = previous == null ? Typeface.NORMAL : previous.getStyle();
      text.setTypeface(load(root.getContext(), key), style);
    }
    if (root instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) root;
      for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i), key);
    }
  }
}
