package com.nokia.ultra;

import static org.junit.Assert.*;

import com.nokia.ultra.wie.WieKey;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public final class PortableKeyMappingTest {
  private static final String[] PLATFORMS = {"KOREAN", "FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"};

  private static Map<String, PortableKeyMapping.Target> targets(String platform) {
    Map<String, PortableKeyMapping.Target> result = new LinkedHashMap<>();
    for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) {
      assertNull(platform + ": duplicate target " + target.id, result.put(target.id, target));
      assertFalse(target.id, target.label.isEmpty());
    }
    return result;
  }

  private static void assertTarget(String platform, String id, String label, int bit) {
    PortableKeyMapping.Target target = targets(platform).get(id);
    assertNotNull(platform + ": " + id, target);
    assertEquals(id, label, target.label);
    assertEquals(platform + ": " + id, 1 << bit, target.bits);
  }

  @Test public void everyHandsetControlHasItsOwnCanonicalBindingAndLabel() {
    Set<String> expected = new HashSet<>(Arrays.asList(
        "UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT", "CALL", "END",
        "CLEAR", "MENU", "POWER", "EDIT", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
        "*", "#", "CAMERA", "PROFILE", "MEDIA", "MEDIA_PREVIOUS", "MEDIA_NEXT", "VOLUME_UP", "VOLUME_DOWN"));
    Set<String> seen = new HashSet<>();
    for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) {
      assertTrue(control.id, expected.contains(control.id) && seen.add(control.id));
      assertFalse(control.id, control.label.isEmpty());
      assertEquals(control.label, PortableKeyMapping.label(control.id));
    }
    assertEquals(expected, seen);
    for (String platform : PLATFORMS) {
      PortableKeyMapping mapping = new PortableKeyMapping(platform);
      assertEquals(expected, mapping.bindings().keySet());
      assertEquals("MENU", mapping.targetId("MENU"));
      assertEquals(platform.equals("KOREAN") ? "END" : "MENU", mapping.targetId("END"));
      assertEquals(platform.equals("KOREAN") ? "CLEAR" : "MENU", mapping.targetId("CLEAR"));
    }
  }

  @Test public void koreanCatalogueUsesAllRealReferenceButtonsAndStableHostBits() {
    String[] order = {"5", "1", "SOFT_LEFT", "OK", "UP", "DOWN", "LEFT", "RIGHT", "0", "2",
        "CALL", "END", "SOFT_RIGHT", "6", "3", "4", "7", "8", "9", "*", "#", "CLEAR"};
    Map<String, PortableKeyMapping.Target> catalogue = targets("KOREAN");
    assertEquals(24, catalogue.size());
    PortableKeyMapping mapping = new PortableKeyMapping("KOREAN");
    int combined = 0;
    for (int bit = 0; bit < order.length; bit++) {
      assertEquals(order[bit], 1 << bit, catalogue.get(order[bit]).bits);
      assertEquals(order[bit], order[bit], mapping.targetId(order[bit]));
      assertEquals(order[bit], 1 << bit, mapping.bits(order[bit]));
      combined |= mapping.bits(order[bit]);
    }
    assertEquals((1 << 22) - 1, combined);
    assertEquals(1 << 11, mapping.bits("POWER"));
    assertEquals(0, mapping.bits("MENU"));
    assertEquals(0, mapping.bits("VOLUME_UP"));
    assertEquals(0, mapping.bits("VOLUME_DOWN"));
    assertFalse(catalogue.containsKey("VOLUME_UP"));
    assertFalse(catalogue.containsKey("VOLUME_DOWN"));
  }

  @Test public void everyBodyKeyReachesItsNamedReferenceJniCodeOnEveryHandset() {
    PortableKeyMapping mapping = new PortableKeyMapping("KOREAN");
    for (HandsetModel model : HandsetModel.all()) {
      if (model.isFrameless() || model.isNokia700()) continue;
      for (WieKey key : WieKey.values()) {
        // QD's distinct check-mark key needs its own physical point; its rocker has no center.
        float[] bounds = model.isQd() && key == WieKey.OK
            ? model.keyBounds("OK", 451, 523) : model.keyBounds(key.targetId, 0, 0);
        if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) {
          assertTrue(model.id + ": missing keypad/navigation key " + key.targetId,
              key == WieKey.CALL || key == WieKey.END || key == WieKey.CLEAR);
          continue;
        }
        float x = (bounds[0] + bounds[2]) / 2, y = (bounds[1] + bounds[3]) / 2;
        if (model.isE71() && (key.targetId.equals("SOFT_LEFT") || key.targetId.equals("SOFT_RIGHT")
            || key.targetId.equals("CALL") || key.targetId.equals("END"))) {
          x = "SOFT_LEFT".equals(key.targetId) || "CALL".equals(key.targetId) ? 70 : 775;
          y = "SOFT_LEFT".equals(key.targetId) || "SOFT_RIGHT".equals(key.targetId) ? 950 : 1115;
        }
        String control = model.keyAt(x, y);
        assertEquals(model.id + ": " + key.targetId, key.targetId, control);
        assertEquals(model.id + ": " + control, key.bits, mapping.bits(control));
      }
    }
    // Independent ABI expectations for the reported misplaced controls.
    assertEquals(1 << 13, mapping.bits("6"));
    assertEquals(14, WieKey.NUM6.nativeCode);
    assertEquals(11, WieKey.NUM3.nativeCode);
    assertEquals(13, WieKey.NUM5.nativeCode);
    assertEquals(17, WieKey.NUM9.nativeCode);
    assertEquals(4, WieKey.OK.nativeCode);
  }

  @Test public void koreanSavedSemanticBindingsSurviveMigrationIncludingCompensationChoices() {
    PortableKeyMapping mapping = new PortableKeyMapping("KOREAN");
    Map<String, String> saved = new LinkedHashMap<>(mapping.bindings());
    saved.put("6", "OK");
    saved.put("3", "UP");
    saved.put("5", "RIGHT");
    saved.put("9", "DOWN");
    saved.put("UP", "6");
    saved.put("SOFT_LEFT", "NONE");
    saved.put("CLEAR", "MENU");
    mapping.restore(saved);
    assertEquals(saved, mapping.bindings());
    PortableKeyMapping restored = new PortableKeyMapping("KOREAN");
    restored.restore(mapping.bindings());
    assertEquals(saved, restored.bindings());
    assertEquals("OK", saved.get("6")); // No mutation of the saved snapshot.
  }

  @Test public void unsupportedLegacyVolumeTargetsFallBackWithoutGuessingCallOrEnd() {
    Map<String, String> legacy = new LinkedHashMap<>();
    legacy.put("CALL", "VOLUME_UP");
    legacy.put("POWER", "VOLUME_DOWN");
    legacy.put("6", "VOLUME_UP");
    legacy.put("UP", "VOLUME_DOWN");
    legacy.put("MEDIA", "VOLUME_UP");
    legacy.put("END", "MENU");
    legacy.put("CLEAR", "MENU");
    legacy.put("1", "BAD_TARGET");
    legacy.put("UNKNOWN", "OK");
    legacy.put("3", "LEFT");
    PortableKeyMapping mapping = new PortableKeyMapping("KOREAN");
    mapping.restore(legacy);
    assertEquals("CALL", mapping.targetId("CALL"));
    assertEquals("END", mapping.targetId("POWER"));
    assertEquals("6", mapping.targetId("6"));
    assertEquals("UP", mapping.targetId("UP"));
    assertEquals("NONE", mapping.targetId("MEDIA"));
    assertEquals("MENU", mapping.targetId("END"));
    assertEquals("MENU", mapping.targetId("CLEAR"));
    assertEquals("1", mapping.targetId("1"));
    assertEquals("LEFT", mapping.targetId("3"));
    PortableKeyMapping roundTrip = new PortableKeyMapping("KOREAN");
    roundTrip.restore(mapping.bindings());
    assertEquals(mapping.bindings(), roundTrip.bindings());
    assertEquals("VOLUME_UP", legacy.get("6"));
  }

  @Test public void consoleCataloguesContainOnlyNativePlatformButtons() {
    Set<String> basic = new HashSet<>(Arrays.asList("NONE", "MENU", "UP", "DOWN", "LEFT", "RIGHT",
        "A", "B", "SELECT", "START"));
    for (String platform : new String[] {"FC", "GB", "GBC", "GBA", "SFC"}) {
      Set<String> expected = new HashSet<>(basic);
      expected.add("A+B");
      if (platform.equals("GBA") || platform.equals("SFC")) expected.addAll(Arrays.asList("L", "R", "L+R"));
      if (platform.equals("SFC")) expected.addAll(Arrays.asList("X", "Y", "X+Y"));
      if (platform.equals("MD")) expected.addAll(Arrays.asList("A+B+C", "X+Y+Z"));
      if (platform.equals("PCE")) expected.add("I+II");
      assertEquals(platform, expected, targets(platform).keySet());
      assertTarget(platform, "A", "A", 8);
      assertTarget(platform, "B", "B", 0);
      assertTarget(platform, "SELECT", "Select", 2);
      assertTarget(platform, "START", "Start", 3);
      assertTarget(platform, "UP", "上 ↑", 4);
      assertTarget(platform, "DOWN", "下 ↓", 5);
      assertTarget(platform, "LEFT", "左 ←", 6);
      assertTarget(platform, "RIGHT", "右 →", 7);
    }
    assertTarget("SFC", "Y", "Y", 1);
    assertTarget("SFC", "X", "X", 9);
    assertTarget("SFC", "L", "L", 10);
    assertTarget("SFC", "R", "R", 11);
    assertTarget("GBA", "L", "L", 10);
    assertTarget("GBA", "R", "R", 11);
  }

  @Test public void megaDriveAndPcEngineNamesMatchActualShippedLibretroDescriptors() {
    assertEquals(new HashSet<>(Arrays.asList("NONE", "MENU", "UP", "DOWN", "LEFT", "RIGHT",
        "A", "B", "C", "X", "Y", "Z", "MODE", "START", "A+B+C", "X+Y+Z")), targets("MD").keySet());
    String[] md = {"B", "A", "MODE", "START", "UP", "DOWN", "LEFT", "RIGHT", "C", "Y", "X", "Z"};
    String[] pce = {"II", "III", "SELECT", "RUN", "UP", "DOWN", "LEFT", "RIGHT", "I", "IV", "V", "VI"};
    assertEquals(new HashSet<>(Arrays.asList("NONE", "MENU", "UP", "DOWN", "LEFT", "RIGHT",
        "I", "II", "III", "IV", "V", "VI", "RUN", "SELECT", "I+II")), targets("PCE").keySet());
    for (int bit = 0; bit < 12; bit++) {
      assertEquals(md[bit], 1 << bit, targets("MD").get(md[bit]).bits);
      assertEquals(pce[bit], 1 << bit, targets("PCE").get(pce[bit]).bits);
    }
    assertEquals("Mode", targets("MD").get("MODE").label);
    assertEquals("Start", targets("MD").get("START").label);
    for (String id : new String[] {"I", "II", "III", "IV", "V", "VI"})
      assertEquals(id, targets("PCE").get(id).label);
    assertEquals("Run", targets("PCE").get("RUN").label);
    assertEquals("Select", targets("PCE").get("SELECT").label);
  }

  @Test public void everyGameTargetIsReachableByDefaultWithoutExtraAccessoryKeys() {
    List<String> regularBody = Arrays.asList("UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT",
        "CALL", "END", "MENU", "POWER", "CLEAR", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#");
    for (String platform : PLATFORMS) {
      PortableKeyMapping mapping = new PortableKeyMapping(platform);
      Set<String> reachable = new HashSet<>();
      for (String control : regularBody) reachable.add(mapping.targetId(control));
      int bits = 0;
      for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) {
        if (target.bits == 0 || target.id.contains("+")) continue;
        assertTrue(platform + ": unreachable " + target.id, reachable.contains(target.id));
        assertEquals(platform + ": duplicate bit " + target.id, 0, bits & target.bits);
        bits |= target.bits;
      }
      assertEquals("MENU", mapping.targetId("MENU"));
    }
    for (String platform : new String[] {"FC", "GB", "GBC", "GBA", "SFC"}) {
      PortableKeyMapping mapping = new PortableKeyMapping(platform);
      assertEquals("A", mapping.targetId("OK"));
      assertEquals("A", mapping.targetId("5"));
      assertEquals("B", mapping.targetId("0"));
      assertEquals("SELECT", mapping.targetId("*"));
      assertEquals("START", mapping.targetId("#"));
      if (platform.equals("SFC")) {
        assertEquals("Y", mapping.targetId("1"));
        assertEquals("X", mapping.targetId("3"));
      }
      if (platform.equals("SFC") || platform.equals("GBA")) {
        assertEquals("L", mapping.targetId("7"));
        assertEquals("R", mapping.targetId("9"));
      }
    }
  }

  @Test public void platformComboTargetsExposeNativeButtonBitmasks() {
    assertEquals((1 << 8) | 1, targets("FC").get("A+B").bits);
    assertEquals((1 << 8) | 1, targets("GBC").get("A+B").bits);
    assertEquals((1 << 8) | 1, targets("SFC").get("A+B").bits);
    assertEquals((1 << 9) | (1 << 1), targets("SFC").get("X+Y").bits);
    assertEquals((1 << 10) | (1 << 11), targets("GBA").get("L+R").bits);
    assertEquals((1 << 0) | (1 << 1) | (1 << 8), targets("MD").get("A+B+C").bits);
    assertEquals((1 << 9) | (1 << 10) | (1 << 11), targets("MD").get("X+Y+Z").bits);
    assertEquals((1 << 8) | 1, targets("PCE").get("I+II").bits);
  }

  @Test public void everyTargetCanBeAssignedToEveryBodyControlIncludingShortSystemKeys() {
    for (String platform : PLATFORMS) {
      PortableKeyMapping untouched = new PortableKeyMapping(platform);
      Map<String, String> defaults = untouched.bindings();
      PortableKeyMapping mapping = new PortableKeyMapping(platform);
      for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) {
        for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) {
          assertTrue(platform + ": " + control.id + " -> " + target.id, mapping.set(control.id, target.id));
          assertEquals(target.id, mapping.targetId(control.id));
          assertEquals(target.bits, mapping.bits(control.id));
          for (String other : defaults.keySet()) if (!other.equals(control.id))
            assertEquals(other, defaults.get(other), mapping.targetId(other));
        }
        mapping.reset();
      }
      assertEquals(defaults, untouched.bindings());
      assertEquals(defaults, mapping.bindings());
    }
  }

  @Test public void aliasesResolveToCanonicalBindingsAndSnapshotsCanRoundTrip() {
    String[][] aliases = {{" center ", "OK"}, {"select", "OK"}, {"dpad-up", "UP"},
        {"softleft", "SOFT_LEFT"}, {"SOFTRIGHT", "SOFT_RIGHT"}, {"endcall", "END"},
        {"backspace", "CLEAR"}, {"pencil", "EDIT"}, {"num5", "5"}, {"star", "*"},
        {"pound", "#"}, {"playpause", "MEDIA"}, {"previous", "MEDIA_PREVIOUS"},
        {"media_previous", "MEDIA_PREVIOUS"}, {"next", "MEDIA_NEXT"},
        {"volumeup", "VOLUME_UP"}, {"volume_down", "VOLUME_DOWN"}};
    PortableKeyMapping mapping = new PortableKeyMapping(" sfc ");
    for (String[] pair : aliases) {
      assertTrue(pair[0], mapping.set(pair[0], "R"));
      assertEquals(pair[0], "R", mapping.targetId(pair[1]));
      assertEquals(1 << 11, mapping.bits(pair[0]));
      assertEquals(PortableKeyMapping.label(pair[1]), PortableKeyMapping.label(pair[0]));
    }
    Map<String, String> snapshot = mapping.bindings();
    PortableKeyMapping restored = new PortableKeyMapping("SFC");
    for (Map.Entry<String, String> binding : snapshot.entrySet())
      assertTrue(restored.set(binding.getKey(), binding.getValue()));
    assertEquals(snapshot, restored.bindings());
    mapping.reset();
    assertEquals("R", snapshot.get("OK"));
    assertEquals("A", mapping.targetId("OK"));
    try {
      snapshot.put("OK", "NONE");
      fail("Persistence snapshots must not allow modifying the model");
    } catch (UnsupportedOperationException expected) { }
  }

  @Test public void unknownControlsTargetsAndPlatformsCannotCorruptBindings() {
    PortableKeyMapping mapping = new PortableKeyMapping("GB");
    Map<String, String> before = mapping.bindings();
    for (String control : new String[] {null, "", " ", "UNKNOWN", "A"}) {
      assertFalse(mapping.set(control, "A"));
      assertEquals("NONE", mapping.targetId(control));
      assertEquals(0, mapping.bits(control));
      assertEquals("", PortableKeyMapping.label(control));
    }
    for (String target : new String[] {null, "", "a", " A ", "L", "X", "III", "MODE", "UNKNOWN"})
      assertFalse(String.valueOf(target), mapping.set("UP", target));
    assertEquals(before, mapping.bindings());
    for (String platform : new String[] {null, "", "UNKNOWN", "WIE", "NES"}) {
      assertTrue(PortableKeyMapping.targets(platform).isEmpty());
      try {
        new PortableKeyMapping(platform);
        fail("Unknown platform should be rejected: " + platform);
      } catch (IllegalArgumentException expected) { }
    }
    assertTrue(mapping.set("UP", "MENU"));
    assertEquals("MENU", mapping.targetId("UP"));
    assertEquals(0, mapping.bits("UP"));
    assertTrue(mapping.set("UP", "NONE"));
    assertEquals("NONE", mapping.targetId("UP"));
    assertEquals(0, mapping.bits("UP"));
  }

  @Test public void diagonalDirectionOwnersCombineAndReleaseIndependentlyForAllPortableProfiles() {
    for (String profile : new String[] {"KOREAN", "FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"}) {
      PortableKeyMapping mapping = new PortableKeyMapping(profile);
      int upLeft = mapping.bits("UP") | mapping.bits("LEFT");
      assertTrue(profile, mapping.bits("UP") != 0);
      assertTrue(profile, mapping.bits("LEFT") != 0);
      PortableKeyMapping.HeldButtons held = new PortableKeyMapping.HeldButtons();
      assertEquals(profile, mapping.bits("UP"), held.press("diagonal:up", mapping.bits("UP")));
      assertEquals(profile, upLeft, held.press("diagonal:left", mapping.bits("LEFT")));
      assertEquals(profile, mapping.bits("LEFT"), held.release("diagonal:up"));
      assertEquals(profile, 0, held.release("diagonal:left"));
    }
  }
  @Test public void heldOwnersRetainSharedAliasesAndOverlappingChordsUntilEachReleases() {
    PortableKeyMapping.HeldButtons held = new PortableKeyMapping.HeldButtons();
    int a = 1 << 8, up = 1 << 4, b = 1;
    assertEquals(0, held.bits());
    assertEquals(a, held.press("body:OK", a));
    assertEquals(a, held.press("body:5", a));
    assertEquals(a, held.release("body:OK"));
    assertEquals(a | up, held.press("hardware:up", up));
    assertEquals(a | up | b, held.press("chord", a | b));
    assertEquals(a | up | b, held.release("body:5"));
    assertEquals(a | b, held.release("hardware:up"));
    assertEquals(0, held.release("chord"));
    assertEquals(0, held.release("unknown"));
  }

  @Test public void repeatedOwnerPressReplacesItsChordAndClearDropsAllStaleOwners() {
    PortableKeyMapping.HeldButtons held = new PortableKeyMapping.HeldButtons();
    assertEquals(3, held.press("one", 3));
    assertEquals(3, held.press("one", 3));
    assertEquals(5, held.press("one", 5));
    assertEquals(7, held.press("two", 2));
    assertEquals(2, held.press("one", 0));
    assertEquals(2, held.press(null, 32));
    assertEquals(2, held.press(" ", 32));
    assertEquals(2, held.release(null));
    assertEquals(0, held.clear());
    assertEquals(0, held.bits());
    assertEquals(0, held.release("two"));
    assertEquals(1 << 20, held.press("new-session", 1 << 20));
    assertEquals(0, held.clear());
  }
}
