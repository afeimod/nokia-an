package com.nokia.ultra;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class GameGraphicsSettingsTest {
  private SharedPreferences preferences(Map<String, Object> values) {
    SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class},
        (proxy, method, args) -> {
          if ("putString".equals(method.getName()) || "putInt".equals(method.getName())) {
            values.put((String) args[0], args[1]);
            return proxy;
          }
          if ("apply".equals(method.getName())) return null;
          throw new AssertionError(method.getName());
        });
    return (SharedPreferences) Proxy.newProxyInstance(
        getClass().getClassLoader(), new Class<?>[] {SharedPreferences.class},
        (proxy, method, args) -> {
          if ("edit".equals(method.getName())) return editor;
          if ("getString".equals(method.getName())) {
            Object value = values.get(args[0]);
            return value == null ? args[1] : (String) value;
          }
          if ("getInt".equals(method.getName())) {
            Object value = values.get(args[0]);
            return value == null ? args[1] : (Integer) value;
          }
          throw new AssertionError(method.getName());
        });
  }

  @Test public void defaultsPreserveOriginalPresentation() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    for (boolean javaGame : new boolean[] {false, true}) {
      assertEquals("linear", settings.getFilter(javaGame));
      assertEquals(1, settings.getUpscale(javaGame));
    }
  }

  @Test public void enginesAndEffectsPersistIndependently() {
    Map<String, Object> values = new HashMap<>();
    SharedPreferences prefs = preferences(values);
    GameGraphicsSettings settings = new GameGraphicsSettings(prefs);
    settings.setFilter(true, "sharp");
    settings.setUpscale(true, 4);
    settings.setFilter(false, "crt");
    settings.setUpscale(false, 2);
    GameGraphicsSettings reloaded = new GameGraphicsSettings(prefs);
    assertEquals("sharp", reloaded.getFilter(true));
    assertEquals(4, reloaded.getUpscale(true));
    assertEquals("crt", reloaded.getFilter(false));
    assertEquals(2, reloaded.getUpscale(false));
    reloaded.setUpscale(true, 1);
    assertEquals("sharp", reloaded.getFilter(true));
    assertEquals("crt", reloaded.getFilter(false));
    assertEquals(2, reloaded.getUpscale(false));
  }

  @Test public void malformedAndUnsupportedValuesRecoverSafely() {
    Map<String, Object> values = new HashMap<>();
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(values));
    values.put("java_filter", 4);
    values.put("sis_upscale", "4");
    values.put("sis_filter", "unsupported");
    values.put("java_upscale", Integer.MAX_VALUE);
    assertEquals("linear", settings.getFilter(true));
    assertEquals("linear", settings.getFilter(false));
    assertEquals(1, settings.getUpscale(true));
    assertEquals(1, settings.getUpscale(false));
    settings.setFilter(true, null);
    settings.setUpscale(false, -1);
    assertEquals("linear", settings.getFilter(true));
    assertEquals(1, settings.getUpscale(false));
  }

  @Test public void pixelFilterFactorsAreIndependentFromRasterResolution() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    assertEquals(12, GameGraphicsPolicy.filters().size());
    for (String prefix : new String[] {"hq", "xbr"}) {
      for (int factor = 2; factor <= 4; factor++) {
        String filter = prefix + factor + "x";
        settings.setFilter(true, filter);
        settings.setUpscale(true, 3);
        assertEquals(factor, GameGraphicsPolicy.filterScale(settings.getFilter(true)));
        assertEquals(3, settings.getUpscale(true));
        assertEquals(1, settings.getUpscale(false));
        assertFalse(GameGraphicsPolicy.filterDescription(filter).isEmpty());
      }
    }
    for (String filter : new String[] {"scanlines", "dot", "crt"}) {
      assertEquals(filter, GameGraphicsPolicy.normalizeFilter(filter));
      assertEquals(1, GameGraphicsPolicy.filterScale(filter));
    }
  }

  @Test public void compositeFiltersPersistInOrderAndIndependently() {
    Map<String, Object> values = new HashMap<>();
    SharedPreferences prefs = preferences(values);
    GameGraphicsSettings settings = new GameGraphicsSettings(prefs);
    settings.setFilter(true, " HQ2X + sharp + crt ");
    settings.setFilter(false, "linear+dot");
    settings.setUpscale(true, 4);
    GameGraphicsSettings restored = new GameGraphicsSettings(prefs);
    assertEquals("hq2x+sharp+crt", restored.getFilter(true));
    assertEquals("linear+dot", restored.getFilter(false));
    assertEquals(4, restored.getUpscale(true));
    assertEquals(1, restored.getUpscale(false));
    assertEquals(2, GameGraphicsPolicy.filterScale(restored.getFilter(true)));
    assertEquals("HQX 2× → 清晰锐化 → CRT 细栅格", GameGraphicsPolicy.filterLabel(restored.getFilter(true)));
    assertEquals(4, GameGraphicsPolicy.filterScale("hq2x+xbr4x"));
    assertNotEquals(GameGraphicsPolicy.filterLabel("sharp+linear"),
        GameGraphicsPolicy.filterLabel("linear+sharp"));
  }

  @Test public void malformedCompositeNeverPartiallyApplies() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    for (String invalid : new String[] {"", "hq2x+", "+dot", "sharp++crt", "hq2x+unknown",
        "hq2x+sharp+dot+crt", "nearest,crt"}) {
      settings.setFilter(true, invalid);
      assertEquals(invalid, "linear", settings.getFilter(true));
    }
    for (String preset : GameGraphicsPolicy.compositePresets()) {
      settings.setFilter(true, preset);
      assertEquals(preset, settings.getFilter(true));
      assertTrue(GameGraphicsPolicy.filterDescription(preset).contains("层"));
    }
  }

  @Test public void allVisibleChoicesRoundTripWithoutChangingOtherEngine() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    for (String filter : GameGraphicsPolicy.filters()) {
      settings.setFilter(true, filter);
      assertEquals(filter, settings.getFilter(true));
      assertEquals("linear", settings.getFilter(false));
      assertFalse(GameGraphicsPolicy.filterLabel(filter).isEmpty());
      for (int scale = 1; scale <= 4; scale++) {
        settings.setUpscale(true, scale);
        assertEquals(scale, settings.getUpscale(true));
        assertEquals(1, settings.getUpscale(false));
        assertFalse(GameGraphicsPolicy.upscaleLabel(scale).isEmpty());
      }
    }
  }
}
