package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public final class JavaLogicalResolutionSettingsTest {
  @Test public void internalResolutionIsIndependentOfRasterUpscaleAndFilter() {
    Map<String,Object> values=new HashMap<>();
    android.content.SharedPreferences prefs=(android.content.SharedPreferences)Proxy.newProxyInstance(
        getClass().getClassLoader(),new Class<?>[]{android.content.SharedPreferences.class},(p,m,a)->{
          if("getInt".equals(m.getName())) return values.containsKey(a[0])?values.get(a[0]):a[1];
          if("getString".equals(m.getName())) return values.containsKey(a[0])?values.get(a[0]):a[1];
          if("edit".equals(m.getName())) return Proxy.newProxyInstance(getClass().getClassLoader(),
              new Class<?>[]{android.content.SharedPreferences.Editor.class},(ep,em,ea)->{
                if("putInt".equals(em.getName())||"putString".equals(em.getName())) {values.put((String)ea[0],ea[1]);return ep;}
                if("apply".equals(em.getName())) return null;
                throw new AssertionError(em.getName());});
          throw new AssertionError(m.getName());});
    GameGraphicsSettings settings=new GameGraphicsSettings(prefs);
    assertEquals(240,settings.getJavaInternalWidth());assertEquals(320,settings.getJavaInternalHeight());
    settings.setJavaInternalSize(176,220);settings.setUpscale(true,4);settings.setFilter(true,"linear");
    assertEquals(176,settings.getJavaInternalWidth());assertEquals(220,settings.getJavaInternalHeight());
    assertEquals(4,settings.getUpscale(true));assertEquals("linear",settings.getFilter(true));
  }

  @Test public void customSizePersistsBothDimensionsInOneApplyAndRestores() {
    Map<String, Object> values = new HashMap<>();
    values.put("java_upscale", 4); values.put("sis_internal_width", 176);
    int[] applies = {0};
    android.content.SharedPreferences prefs = writablePreferences(values, applies);
    GameGraphicsSettings settings = new GameGraphicsSettings(prefs);
    settings.setJavaInternalSize(64, 1280);
    GameGraphicsSettings restored = new GameGraphicsSettings(prefs);
    assertEquals(64, restored.getJavaInternalWidth());
    assertEquals(1280, restored.getJavaInternalHeight());
    assertEquals(1, applies[0]);
    assertEquals(4, values.get("java_upscale"));
    assertEquals(176, values.get("sis_internal_width"));
    settings.setJavaInternalSize(1234, 567);
    assertEquals(1234, restored.getJavaInternalWidth());
    assertEquals(567, restored.getJavaInternalHeight());
    assertEquals(2, applies[0]);
  }

  @Test public void invalidWritesRejectBothDimensionsBeforeEditingPreferences() {
    Map<String, Object> values = new HashMap<>();
    values.put("java_internal_width", 321); values.put("java_internal_height", 567);
    Map<String, Object> before = new HashMap<>(values);
    int[] applies = {0};
    GameGraphicsSettings settings = new GameGraphicsSettings(writablePreferences(values, applies));
    for (int[] invalid : new int[][] {{63, 320}, {240, 63}, {1281, 320}, {240, 1281}}) {
      try {
        settings.setJavaInternalSize(invalid[0], invalid[1]);
        org.junit.Assert.fail("Invalid size was accepted");
      } catch (IllegalArgumentException expected) {
        assertEquals(before, values);
        assertEquals(0, applies[0]);
      }
    }
  }

  private android.content.SharedPreferences writablePreferences(Map<String, Object> values, int[] applies) {
    return (android.content.SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[] {android.content.SharedPreferences.class}, (proxy, method, args) -> {
          if ("getInt".equals(method.getName())) return values.getOrDefault(args[0], args[1]);
          if ("edit".equals(method.getName())) return Proxy.newProxyInstance(getClass().getClassLoader(),
              new Class<?>[] {android.content.SharedPreferences.Editor.class}, (editor, action, data) -> {
                if ("putInt".equals(action.getName())) {
                  values.put((String) data[0], data[1]);
                  return editor;
                }
                if ("apply".equals(action.getName())) { applies[0]++; return null; }
                throw new AssertionError(action.getName());
              });
          throw new AssertionError(method.getName());
        });
  }

  @Test public void invalidResolutionFallsBackToStandardCanvas() {
    Map<String,Object> values=new HashMap<>();values.put("java_internal_width",12);values.put("java_internal_height",4096);
    android.content.SharedPreferences prefs=(android.content.SharedPreferences)Proxy.newProxyInstance(
        getClass().getClassLoader(),new Class<?>[]{android.content.SharedPreferences.class},(p,m,a)->{
          if("getInt".equals(m.getName())) return values.getOrDefault(a[0],a[1]);
          throw new AssertionError(m.getName());});
    GameGraphicsSettings settings=new GameGraphicsSettings(prefs);
    assertEquals(240,settings.getJavaInternalWidth());assertEquals(320,settings.getJavaInternalHeight());
  }
}
