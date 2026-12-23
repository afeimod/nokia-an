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
          if ("putString".equals(method.getName()) || "putInt".equals(method.getName()) || "putBoolean".equals(method.getName())) {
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
          if ("getBoolean".equals(method.getName())) {
            Object value = values.get(args[0]);
            return value == null ? args[1] : (Boolean) value;
          }
          throw new AssertionError(method.getName());
        });
  }

  @Test public void defaultsUseNearestAndTwoTimesRasterWithoutPersisting() {
    Map<String, Object> values = new HashMap<>();
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(values));
    for (boolean javaGame : new boolean[] {false, true}) {
      assertEquals("nearest", settings.getFilter(javaGame));
      assertEquals(2, settings.getUpscale(javaGame));
      assertFalse(settings.isStretch(javaGame));
    }
    assertEquals("nearest", settings.getMrpFilter());
    assertEquals(2, settings.getMrpUpscale());
    assertFalse(settings.isMrpStretch());
    assertTrue(values.isEmpty());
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
    assertEquals("nearest", settings.getFilter(true));
    assertEquals("nearest", settings.getFilter(false));
    assertEquals(2, settings.getUpscale(true));
    assertEquals(2, settings.getUpscale(false));
    settings.setFilter(true, null);
    settings.setUpscale(false, -1);
    assertEquals("nearest", settings.getFilter(true));
    assertEquals(2, settings.getUpscale(false));
  }

  @Test public void lcdMaskFiltersAreAppliedAtFinalOutputResolution() {
    assertEquals("nearest", GameGraphicsPolicy.lcdBufferFilter("crt"));
    assertEquals("crt", GameGraphicsPolicy.lcdOutputFilter("crt"));
    assertEquals("hq2x+sharp", GameGraphicsPolicy.lcdBufferFilter("hq2x+sharp+crt"));
    assertEquals("crt", GameGraphicsPolicy.lcdOutputFilter("hq2x+sharp+crt"));
    assertEquals("linear", GameGraphicsPolicy.lcdBufferFilter("linear+crt"));
    assertEquals("crt", GameGraphicsPolicy.lcdOutputFilter("linear+crt"));
    assertEquals("hq2x", GameGraphicsPolicy.lcdBufferFilter("hq2x+dot"));
    assertEquals("dot", GameGraphicsPolicy.lcdOutputFilter("hq2x+dot"));
    assertEquals("nearest", GameGraphicsPolicy.lcdBufferFilter("nearest"));
    assertEquals("nearest", GameGraphicsPolicy.lcdOutputFilter("nearest"));
    assertEquals("nearest", GameGraphicsPolicy.lcdBufferFilter("scanlines+dot"));
    assertEquals("scanlines+dot", GameGraphicsPolicy.lcdOutputFilter("scanlines+dot"));
  }

  @Test public void portableFilterChoiceRemainsIndependentOfBufferMultiplier() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    String requested = "crt";
    assertEquals(requested, GameGraphicsPolicy.normalizeFilter(requested));
    assertEquals("nearest", GameGraphicsPolicy.lcdBufferFilter(requested));
    assertEquals("crt", GameGraphicsPolicy.lcdOutputFilter(requested));
    assertEquals(1, GameGraphicsPolicy.normalizeUpscale(1));
    for (int scale = 1; scale <= 8; scale++) {
      assertEquals(scale, GameGraphicsPolicy.normalizeUpscale(scale));
      settings.setUpscale(true, scale);
      assertEquals(scale, settings.getUpscale(true));
    }
    assertEquals(2, GameGraphicsPolicy.normalizeUpscale(9));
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
        assertEquals(2, settings.getUpscale(false));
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
    assertEquals(2, restored.getUpscale(false));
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
      assertEquals(invalid, "nearest", settings.getFilter(true));
    }
    for (String preset : GameGraphicsPolicy.compositePresets()) {
      settings.setFilter(true, preset);
      assertEquals(preset, settings.getFilter(true));
      assertTrue(GameGraphicsPolicy.filterDescription(preset).contains("层"));
    }
  }

  @Test public void mrpSettingsRemainIndependentAndRecoverMalformedValues() {
    Map<String, Object> values = new HashMap<>();
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(values));
    assertEquals("nearest", settings.getMrpFilter());
    assertEquals(2, settings.getMrpUpscale());
    settings.setFilter(true, "sharp");
    settings.setUpscale(true, 2);
    settings.setFilter(false, "crt");
    settings.setUpscale(false, 3);
    for (String filter : GameGraphicsPolicy.filters()) {
      settings.setMrpFilter(filter);
      assertEquals(filter, settings.getMrpFilter());
      for (int scale = 1; scale <= 4; scale++) {
        settings.setMrpUpscale(scale);
        assertEquals(scale, settings.getMrpUpscale());
      }
      assertEquals("sharp", settings.getFilter(true));
      assertEquals(2, settings.getUpscale(true));
      assertEquals("crt", settings.getFilter(false));
      assertEquals(3, settings.getUpscale(false));
    }
    settings.setMrpFilter("hq2x+sharp+crt");
    assertEquals("hq2x+sharp+crt", settings.getMrpFilter());
    values.put("mrp_filter", 42);
    values.put("mrp_upscale", "4");
    assertEquals("nearest", settings.getMrpFilter());
    assertEquals(2, settings.getMrpUpscale());
    settings.setMrpFilter("hq2x+unknown");
    settings.setMrpUpscale(999);
    assertEquals("nearest", settings.getMrpFilter());
    assertEquals(2, settings.getMrpUpscale());
  }

  @Test public void savedLegacyChoicesSurviveWithoutMigrationOrWrites() {
    Map<String, Object> values = new HashMap<>();
    values.put("java_filter", "linear"); values.put("java_upscale", 1);
    values.put("sis_filter", "sharp"); values.put("sis_upscale", 4);
    values.put("mrp_filter", "crt"); values.put("mrp_upscale", 3);
    Map<String, Object> original = new HashMap<>(values);
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(values));
    assertEquals("linear", settings.getFilter(true)); assertEquals(1, settings.getUpscale(true));
    assertEquals("sharp", settings.getFilter(false)); assertEquals(4, settings.getUpscale(false));
    assertEquals("crt", settings.getMrpFilter()); assertEquals(3, settings.getMrpUpscale());
    assertEquals(original, values);
  }

  @Test public void stretchChoicesRestoreIndependentlyAndMalformedValuesFit() {
    Map<String, Object> values = new HashMap<>();
    SharedPreferences prefs = preferences(values);
    GameGraphicsSettings settings = new GameGraphicsSettings(prefs);
    settings.setStretch(true, true); settings.setMrpStretch(true);
    GameGraphicsSettings restored = new GameGraphicsSettings(prefs);
    assertTrue(restored.isStretch(true)); assertFalse(restored.isStretch(false));
    assertTrue(restored.isMrpStretch());
    restored.setMrpStretch(false);
    assertTrue(restored.isStretch(true)); assertFalse(restored.isMrpStretch());
    values.put("java_stretch", "true"); values.put("mrp_stretch", 1);
    assertFalse(restored.isStretch(true)); assertFalse(restored.isMrpStretch());
  }

  @Test public void allVisibleChoicesRoundTripWithoutChangingOtherEngine() {
    GameGraphicsSettings settings = new GameGraphicsSettings(preferences(new HashMap<>()));
    for (String filter : GameGraphicsPolicy.filters()) {
      settings.setFilter(true, filter);
      assertEquals(filter, settings.getFilter(true));
      assertEquals("nearest", settings.getFilter(false));
      assertFalse(GameGraphicsPolicy.filterLabel(filter).isEmpty());
      for (int scale = 1; scale <= 4; scale++) {
        settings.setUpscale(true, scale);
        assertEquals(scale, settings.getUpscale(true));
        assertEquals(2, settings.getUpscale(false));
        assertFalse(GameGraphicsPolicy.upscaleLabel(scale).isEmpty());
      }
    }
  }
}
