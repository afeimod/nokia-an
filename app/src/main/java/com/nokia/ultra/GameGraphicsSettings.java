package com.nokia.ultra;

import android.content.Context;
import android.content.SharedPreferences;
import javax.microedition.lcdui.Canvas;

/** Java/SIS raster resolution and display filters persist separately and can be applied live. */
public final class GameGraphicsSettings {
  private final SharedPreferences preferences;

  public GameGraphicsSettings(Context context) {
    this(context.getApplicationContext().getSharedPreferences("game_graphics", Context.MODE_PRIVATE));
  }

  public GameGraphicsSettings(SharedPreferences preferences) {
    if (preferences == null) throw new IllegalArgumentException("preferences is required");
    this.preferences = preferences;
  }

  public String getFilter(boolean javaGame) {
    try {
      return GameGraphicsPolicy.normalizeFilter(preferences.getString(key(javaGame, "filter"), "nearest"));
    } catch (ClassCastException malformed) {
      return "nearest";
    }
  }

  public int getUpscale(boolean javaGame) {
    try {
      return GameGraphicsPolicy.normalizeUpscale(preferences.getInt(key(javaGame, "upscale"), 2));
    } catch (ClassCastException malformed) {
      return 2;
    }
  }

  public void setFilter(boolean javaGame, String filter) {
    preferences.edit().putString(key(javaGame, "filter"), GameGraphicsPolicy.normalizeFilter(filter)).apply();
  }

  public void setUpscale(boolean javaGame, int scale) {
    preferences.edit().putInt(key(javaGame, "upscale"), GameGraphicsPolicy.normalizeUpscale(scale)).apply();
  }

  public String getMrpFilter() {
    try {
      return GameGraphicsPolicy.normalizeFilter(preferences.getString("mrp_filter", "nearest"));
    } catch (ClassCastException malformed) {
      return "nearest";
    }
  }

  public int getMrpUpscale() {
    try {
      return GameGraphicsPolicy.normalizeUpscale(preferences.getInt("mrp_upscale", 2));
    } catch (ClassCastException malformed) {
      return 2;
    }
  }

  public void setMrpFilter(String filter) {
    preferences.edit().putString("mrp_filter", GameGraphicsPolicy.normalizeFilter(filter)).apply();
  }

  public void setMrpUpscale(int scale) {
    preferences.edit().putInt("mrp_upscale", GameGraphicsPolicy.normalizeUpscale(scale)).apply();
  }

  public boolean isStretch(boolean javaGame) {
    try {
      return preferences.getBoolean(key(javaGame, "stretch"), false);
    } catch (ClassCastException malformed) {
      return false;
    }
  }

  public void setStretch(boolean javaGame, boolean stretch) {
    preferences.edit().putBoolean(key(javaGame, "stretch"), stretch).apply();
  }

  public boolean isMrpStretch() {
    try {
      return preferences.getBoolean("mrp_stretch", false);
    } catch (ClassCastException malformed) {
      return false;
    }
  }

  public void setMrpStretch(boolean stretch) {
    preferences.edit().putBoolean("mrp_stretch", stretch).apply();
  }

  public void applyJava() {
    Canvas.setPresentationGraphicsOverride(getFilter(true), getUpscale(true));
    Canvas.setPresentationStretch(isStretch(true));
  }

  private static String key(boolean javaGame, String setting) {
    return (javaGame ? "java_" : "sis_") + setting;
  }
}
