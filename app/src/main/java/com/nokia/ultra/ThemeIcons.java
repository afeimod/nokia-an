package com.nokia.ultra;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.util.LruCache;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;

/** The original icon set plus opt-in, pre-rendered S60 colorways; never tints a shared bitmap. */
public final class ThemeIcons {
  public static final String CLASSIC = "classic";
  public static final String DEEP_BLUE = "deep-blue";
  public static final String VIOLET = "violet";
  private static final String[] STYLE_KEYS = {CLASSIC, DEEP_BLUE, VIOLET};
  private static final String[] DISPLAY_NAMES = {"经典原色", "冰蓝钢色", "紫晶铜色"};
  private static final String TAG = "ThemeIcons";
  private static final Map<String, String> iconFiles = new HashMap<>();
  private static final Map<String, String> knownFiles = new HashMap<>();
  private static boolean manifestLoaded;
  private static final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
          return value.getAllocationByteCount();
        }
      };

  private ThemeIcons() {}

  public static String[] styleKeys() {
    return STYLE_KEYS.clone();
  }

  public static String[] displayNames() {
    return DISPLAY_NAMES.clone();
  }

  public static String defaultStyleForTheme(int theme) {
    return normalizeStyle(ShellThemes.iconStyle(theme));
  }

  /** Unknown/null styles deliberately retain the original default artwork. */
  public static String normalizeStyle(String key) {
    if (key == null) return CLASSIC;
    String normalized = key.trim().toLowerCase(Locale.ROOT);
    for (String style : STYLE_KEYS) if (style.equals(normalized)) return style;
    return CLASSIC;
  }

  /**
   * Accepts a Chinese manifest key ("信息"), canonical slug ("messages"), or filename
   * ("messages.png"). Returns the requested style, then the untouched original, then null so the
   * caller can retain its existing glyph fallback. Unknown keys and paths never open arbitrary
   * assets. Cached bitmaps are shared: callers must not mutate or recycle them.
   */
  public static synchronized Bitmap load(Context context, String styleKey, String iconKey) {
    if (context == null || iconKey == null) return null;
    AssetManager assets = context.getApplicationContext().getAssets();
    loadManifest(assets);
    String file = iconFiles.get(iconKey);
    if (file == null) file = knownFiles.get(iconKey);
    if (file == null) return null;
    String style = normalizeStyle(styleKey);
    String cacheKey = style + "/" + file;
    Bitmap hit = cache.get(cacheKey);
    if (hit != null && !hit.isRecycled()) return hit;
    Bitmap bitmap =
        CLASSIC.equals(style) ? null : decode(assets, "icons-themes/" + style + "/" + file);
    if (bitmap == null) {
      String originalKey = CLASSIC + "/" + file;
      bitmap = cache.get(originalKey);
      if (bitmap == null || bitmap.isRecycled()) {
        if ("nesstation-original.png".equals(file)) {
          android.graphics.drawable.Drawable drawable = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.nesstation_icon);
          if (drawable != null) {
            bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            drawable.setBounds(0, 0, 192, 192);
            drawable.draw(new android.graphics.Canvas(bitmap));
          }
        } else bitmap = decode(assets, "icons/" + file);
        if (bitmap != null) cache.put(originalKey, bitmap);
      }
    }
    if (bitmap != null) cache.put(cacheKey, bitmap);
    return bitmap;
  }

  /** Drops references only; displayed/caller-held bitmaps remain valid. */
  public static synchronized void clearCache() {
    cache.evictAll();
  }

  private static void loadManifest(AssetManager assets) {
    if (manifestLoaded) return;
    try (Reader reader = new InputStreamReader(assets.open("icons/manifest.json"), "UTF-8")) {
      StringBuilder text = new StringBuilder();
      char[] buffer = new char[2048];
      int count;
      while ((count = reader.read(buffer)) != -1) text.append(buffer, 0, count);
      JSONObject manifest = new JSONObject(text.toString());
      Iterator<String> keys = manifest.keys();
      while (keys.hasNext()) {
        String key = keys.next();
        String file = manifest.optString(key);
        if (!file.matches("[a-z0-9][a-z0-9-]*\\.png")) continue;
        iconFiles.put(key, file);
        knownFiles.put(file, file);
        knownFiles.put(file.substring(0, file.length() - 4), file);
      }
      manifestLoaded = true;
    } catch (Exception error) {
      // Do not cache a failed manifest read: a later call can retry after an asset failure.
      Log.w(TAG, "Unable to read original icon manifest", error);
    }
  }

  private static Bitmap decode(AssetManager assets, String path) {
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inScaled = false;
    try (InputStream input = assets.open(path)) {
      return BitmapFactory.decodeStream(input, null, options);
    } catch (IOException | RuntimeException error) {
      Log.w(TAG, "Unable to read icon " + path, error);
      return null;
    }
  }
}
