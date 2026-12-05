package com.nokia.ultra;

import static org.junit.Assert.*;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class GameFrameRateSettingsTest {
  private SharedPreferences preferences(Map<String, Object> values) {
    SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class},
        (proxy, method, args) -> {
          if (method.getName().equals("putString")) { values.put((String) args[0], args[1]); return proxy; }
          if (method.getName().equals("apply")) return null;
          throw new AssertionError(method.getName());
        });
    return (SharedPreferences) Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] {SharedPreferences.class},
        (proxy, method, args) -> {
          if (method.getName().equals("edit")) return editor;
          if (method.getName().equals("getString")) {
            Object value = values.get(args[0]);
            return value == null ? args[1] : (String) value;
          }
          throw new AssertionError(method.getName());
        });
  }

  @Test public void independentSettingsSurviveNewHelperAndMalformedValues() {
    Map<String, Object> values = new HashMap<>();
    SharedPreferences prefs = preferences(values);
    GameFrameRateSettings settings = new GameFrameRateSettings(prefs);
    assertEquals("native", settings.getJavaMode());
    assertEquals("native", settings.getSisMode());
    settings.setJavaMode("30");
    settings.setSisMode("unlimited");
    GameFrameRateSettings reloaded = new GameFrameRateSettings(prefs);
    assertEquals("30", reloaded.getJavaMode());
    assertEquals("unlimited", reloaded.getSisMode());
    reloaded.setSisMode("native");
    assertEquals("30", reloaded.getJavaMode());
    reloaded.setJavaMode("broken");
    assertEquals("native", reloaded.getJavaMode());
    values.put("sis_frame_rate", 60);
    assertEquals("native", reloaded.getSisMode());
  }
}
