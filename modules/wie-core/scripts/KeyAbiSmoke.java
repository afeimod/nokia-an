package com.nokia.ultra;

import com.jjongjjongs.minimobile.NativeBridge;
import com.nokia.ultra.wie.WieCore;
import com.nokia.ultra.wie.WieNative;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Standalone host test: real mapping/facade/adapter, recording substitute only at the JNI boundary. */
public final class KeyAbiSmoke {
  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static void markLoaded(Class<?> type, Object instance) throws Exception {
    Field field = type.getDeclaredField("loaded");
    field.setAccessible(true);
    field.setBoolean(instance, true);
  }

  private static int nativeCode(String target) {
    String[] targets = {"UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT",
        "CLEAR", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#", "CALL", "END"};
    for (int i = 0; i < targets.length; i++) if (target.equals(targets[i])) return i;
    return -1;
  }

  private static void assertEvents(WieCore core, PortableKeyMapping mapping, String control) {
    NativeBridge.keyEvents.clear();
    int bits = mapping.bits(control), code = nativeCode(mapping.targetId(control));
    core.input(bits);
    core.input(bits); // A held key must not enqueue duplicate key downs.
    core.input(0);
    if (code < 0) check(NativeBridge.keyEvents.isEmpty(), control + " unexpectedly reached JNI");
    else check(NativeBridge.keyEvents.equals(Arrays.asList(code + ":1", code + ":0")),
        control + " -> " + mapping.targetId(control) + " sent " + NativeBridge.keyEvents);
  }

  public static void main(String[] args) throws Exception {
    // No native runtime/game package/data directory is created or loaded by this test.
    WieCore core = new WieCore();
    markLoaded(WieCore.class, core);
    markLoaded(WieNative.class, null);
    PortableKeyMapping mapping = new PortableKeyMapping("KOREAN");
    int bodyControls = 0;
    for (HandsetModel model : HandsetModel.all()) {
      if (model.isFrameless()) continue;
      int count = 0;
      for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) {
        // The QD check-mark key is separate from the rocker (whose center is blank).
        float[] bounds = model.isQd() && control.id.equals("OK")
            ? model.keyBounds("OK", 451, 523) : model.keyBounds(control.id, 0, 0);
        if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) {
          int code = nativeCode(control.id);
          check(code < 0 || code == 7 || code >= 20, model.id + " missing keypad/navigation key " + control.id);
          continue;
        }
        String hit = model.keyAt((bounds[0] + bounds[2]) / 2, (bounds[1] + bounds[3]) / 2);
        check(control.id.equals(hit), model.id + " body " + control.id + " hit " + hit);
        assertEvents(core, mapping, hit);
        count++;
      }
      check(count >= 17, model.id + " lacks keypad/navigation coverage: " + count);
      System.out.println(model.id + ": " + count + " body controls reach expected NativeBridge.nativeKey events");
      bodyControls += count;
    }
    int bindings = 0;
    for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) {
      for (PortableKeyMapping.Target target : PortableKeyMapping.targets("KOREAN")) {
        mapping.set(control.id, target.id);
        assertEvents(core, mapping, control.id);
        bindings++;
      }
      mapping.reset();
    }
    Map<String, String> saved = new LinkedHashMap<>();
    saved.put("6", "OK"); saved.put("3", "UP"); saved.put("5", "RIGHT"); saved.put("9", "DOWN");
    saved.put("CALL", "VOLUME_UP"); saved.put("POWER", "VOLUME_DOWN");
    saved.put("CLEAR", "MENU"); saved.put("END", "MENU");
    mapping.restore(saved);
    for (String control : saved.keySet()) assertEvents(core, mapping, control);
    check("OK".equals(mapping.targetId("6")), "Custom numeric compensation was discarded");
    check("MENU".equals(mapping.targetId("CLEAR")), "Saved settings entry was discarded");
    check("CALL".equals(mapping.targetId("CALL")), "Unsupported volume target did not use control default");
    check("END".equals(mapping.targetId("POWER")), "Unsupported volume target did not use control default");
    NativeBridge.keyEvents.clear();
    core.input((1 << 4) | (1 << 13));
    core.input((1 << 4) | (1 << 14));
    core.input(0);
    check(NativeBridge.keyEvents.equals(Arrays.asList("0:1", "14:1", "11:1", "14:0", "0:0", "11:0")),
        "Chord/release emitted wrong JNI events: " + NativeBridge.keyEvents);
    System.out.println(bodyControls + " body controls, " + bindings
        + " remappings, saved-config migration and chord/release: PASS through real WieCore -> WieNative -> NativeBridge");
  }
}
