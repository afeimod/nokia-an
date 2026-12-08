package com.nokia.ultra;

import android.content.Context;
import android.content.SharedPreferences;

/** Persistent music-only display and source settings in logical LCD pixels. */
final class TtpodPreferences {
  private final SharedPreferences prefs;
  TtpodPreferences(Context context) { prefs = context.getSharedPreferences("ttpod", Context.MODE_PRIVATE); }
  int fontSize() { return Math.max(12, Math.min(20, prefs.getInt("lyricFont", 16))); }
  boolean showLyrics() { return prefs.getBoolean("showLyrics", true); }
  String source() { return "kuwo".equals(prefs.getString("source", "kuwo")) ? "kuwo" : "meting"; }
  String endpoint() { return prefs.getString("metingEndpoint", "https://api.qijieya.cn/meting/"); }
  void fontSize(int value) { prefs.edit().putInt("lyricFont", Math.max(12, Math.min(20, value))).apply(); }
  void showLyrics(boolean value) { prefs.edit().putBoolean("showLyrics", value).apply(); }
  void source(String value) { prefs.edit().putString("source", value).apply(); }
  void endpoint(String value) { prefs.edit().putString("metingEndpoint", value.trim()).apply(); }
  String importedLyrics(String key) { return prefs.getString("lyrics:" + key, ""); }
  void importedLyrics(String key, String text) { prefs.edit().putString("lyrics:" + key, text).apply(); }
}
