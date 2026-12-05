package com.nokia.ultra;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import javax.microedition.lcdui.Canvas;

/** Global Java and SIS defaults, independently persisted and applied before each launch. */
public final class GameFrameRateSettings {
  private static final String JAVA_KEY = "java_frame_rate";
  private static final String SIS_KEY = "sis_frame_rate";
  private final SharedPreferences preferences;

  public GameFrameRateSettings(Context context) {
    this(context.getApplicationContext().getSharedPreferences("game_frame_rates", Context.MODE_PRIVATE));
  }

  public GameFrameRateSettings(SharedPreferences preferences) {
    if (preferences == null) throw new IllegalArgumentException("preferences is required");
    this.preferences = preferences;
  }

  public String getJavaMode() { return read(JAVA_KEY); }
  public String getSisMode() { return read(SIS_KEY); }
  public void setJavaMode(String mode) { save(JAVA_KEY, mode); }
  public void setSisMode(String mode) { save(SIS_KEY, mode); }

  private String read(String key) {
    try {
      return GameFrameRatePolicy.normalize(preferences.getString(key, GameFrameRatePolicy.NATIVE));
    } catch (ClassCastException malformed) {
      return GameFrameRatePolicy.NATIVE;
    }
  }

  private void save(String key, String mode) {
    preferences.edit().putString(key, GameFrameRatePolicy.normalize(mode)).apply();
  }

  /** Call immediately before launchInlineMidlet; applies across Canvas.setSettings(). */
  public void applyJava() {
    Canvas.setPresentationFpsOverride(GameFrameRatePolicy.javaPresentationLimit(getJavaMode()));
  }

  /** Call on the serialized runtime worker, after prepare/refresh and before launchApp. */
  public void applySis(EkaRuntime runtime, int appUid) throws IOException {
    if (runtime == null) throw new IllegalArgumentException("runtime is required");
    runtime.applyFrameRate(appUid, getSisMode());
  }

  public void applySis(EkaRuntime runtime, EkaRuntime.App app) throws IOException {
    if (app == null) throw new IllegalArgumentException("app is required");
    applySis(runtime, app.uid);
  }
}
