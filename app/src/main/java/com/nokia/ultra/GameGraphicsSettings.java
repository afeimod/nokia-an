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
      return GameGraphicsPolicy.normalizeFilter(preferences.getString(key(javaGame, "filter"), "linear"));
    } catch (ClassCastException malformed) {
      return "linear";
    }
  }

  public int getUpscale(boolean javaGame) {
    try {
      return GameGraphicsPolicy.normalizeUpscale(preferences.getInt(key(javaGame, "upscale"), 1));
    } catch (ClassCastException malformed) {
      return 1;
    }
  }

  public void setFilter(boolean javaGame, String filter) {
    preferences.edit().putString(key(javaGame, "filter"), GameGraphicsPolicy.normalizeFilter(filter)).apply();
  }

  public void setUpscale(boolean javaGame, int scale) {
    preferences.edit().putInt(key(javaGame, "upscale"), GameGraphicsPolicy.normalizeUpscale(scale)).apply();
  }

  public void applyJava() {
    Canvas.setPresentationGraphicsOverride(getFilter(true), getUpscale(true));
  }

  private static String key(boolean javaGame, String setting) {
    return (javaGame ? "java_" : "sis_") + setting;
  }
}
