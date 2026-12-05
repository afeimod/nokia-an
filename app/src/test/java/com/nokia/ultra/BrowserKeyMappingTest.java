package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class BrowserKeyMappingTest {
  private static Map<String, String> defaults() {
    Map<String, String> result = new LinkedHashMap<>();
    result.put("UP", "ArrowUp");
    result.put("DOWN", "ArrowDown");
    result.put("LEFT", "ArrowLeft");
    result.put("RIGHT", "ArrowRight");
    result.put("OK", "Enter");
    result.put("SOFT_LEFT", "");
    result.put("SOFT_RIGHT", "");
    result.put("CALL", "");
    result.put("END", "");
    result.put("CLEAR", "Backspace");
    result.put("MENU", "");
    result.put("POWER", "");
    for (char digit : "1234567890".toCharArray()) {
      result.put(String.valueOf(digit), "Digit" + digit);
    }
    result.put("*", "NumpadMultiply");
    result.put("#", "Hash");
    result.put("CAMERA", "");
    result.put("PROFILE", "");
    result.put("MEDIA", "");
    result.put("MEDIA_PREVIOUS", "");
    result.put("MEDIA_NEXT", "");
    return result;
  }

  private static void assertDefaults(BrowserKeyMapping mapping) {
    for (Map.Entry<String, String> entry : defaults().entrySet()) {
      assertEquals(entry.getKey(), entry.getValue(), mapping.targetId(entry.getKey()));
      assertSame(entry.getKey(), BrowserKeyboard.find(entry.getValue()),
          mapping.target(entry.getKey()));
    }
  }

  @Test
  public void everyHandsetControlHasAnExplicitIndependentDefault() {
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    Map<String, String> expected = defaults();
    Set<String> seen = new HashSet<>();
    assertEquals(29, BrowserKeyMapping.controls().size());
    for (BrowserKeyMapping.Control control : BrowserKeyMapping.controls()) {
      assertTrue("Unexpected or duplicate control: " + control.id,
          expected.containsKey(control.id) && seen.add(control.id));
      assertEquals(control.id, expected.get(control.id), control.defaultKey);
      assertFalse(control.id, control.label.isEmpty());
      assertEquals(control.label, BrowserKeyMapping.label(control.id));
      if (!control.defaultKey.isEmpty()) {
        assertNotNull(control.id, BrowserKeyboard.find(control.defaultKey));
      }
    }
    assertEquals(expected.keySet(), seen);
    assertDefaults(mapping);
  }

  @Test
  public void changingOneControlNeverChangesAnotherControlOrAnotherMapping() {
    BrowserKeyMapping untouched = new BrowserKeyMapping(0);
    for (String changed : defaults().keySet()) {
      BrowserKeyMapping mapping = new BrowserKeyMapping(0);
      assertTrue(changed, mapping.set(changed, "KeyZ"));
      for (Map.Entry<String, String> entry : defaults().entrySet()) {
        assertEquals(changed + " must not change " + entry.getKey(),
            changed.equals(entry.getKey()) ? "KeyZ" : entry.getValue(),
            mapping.targetId(entry.getKey()));
      }
      assertTrue(changed, mapping.set(changed, ""));
      assertEquals("", mapping.targetId(changed));
      assertNull(mapping.target(changed));
    }
    assertDefaults(untouched);
  }

  @Test
  public void anyCatalogueKeyCanBeAssignedWithoutRestrictingFunctionOrDomOnlyKeys() {
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    for (BrowserKeyboard.Key key : BrowserKeyboard.keys()) {
      assertTrue(key.id, mapping.set("UP", key.id));
      assertEquals(key.id, mapping.targetId("UP"));
      assertSame(key.id, key, mapping.target("UP"));
      assertEquals("ArrowDown", mapping.targetId("DOWN"));
    }
    assertTrue(mapping.set("POWER", "F24"));
    assertEquals("F24", mapping.targetId("POWER"));
    assertTrue(mapping.set("CALL", "BrowserBack"));
    assertEquals("BrowserBack", mapping.targetId("CALL"));
  }

  @Test
  public void aliasesTrimAndCanonicalizeOnlyTheHandsetControlIdentity() {
    String[][] aliases = {
        {" up ", "UP"}, {"center", "OK"}, {" select ", "OK"},
        {"backspace", "CLEAR"}, {" STAR ", "*"}, {"pound", "#"},
        {"soft_left", "SOFT_LEFT"}, {" media_previous ", "MEDIA_PREVIOUS"}
    };
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    for (String[] alias : aliases) {
      assertEquals(alias[0], alias[1], BrowserKeyMapping.canonicalControl(alias[0]));
      assertEquals(BrowserKeyMapping.label(alias[1]), BrowserKeyMapping.label(alias[0]));
      assertTrue(alias[0], mapping.set(alias[0], "KeyA"));
      assertEquals("KeyA", mapping.targetId(alias[1]));
      assertSame(BrowserKeyboard.find("KeyA"), mapping.target(alias[0]));
      mapping.reset();
    }
  }

  @Test
  public void invalidControlsAndTargetsAreRejectedWithoutChangingExistingBindings() {
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    assertTrue(mapping.set("UP", "KeyA"));
    for (String control : new String[] {null, "", " ", "UNKNOWN", "KeyA"}) {
      assertNull(BrowserKeyMapping.canonicalControl(control));
      assertEquals("", BrowserKeyMapping.label(control));
      assertEquals("", mapping.targetId(control));
      assertNull(mapping.target(control));
      assertFalse(mapping.set(control, "KeyB"));
    }
    for (String target : new String[] {null, "UnknownKey", "keya", " KeyA ", "A"}) {
      assertFalse(String.valueOf(target), mapping.set("UP", target));
      assertEquals("KeyA", mapping.targetId("UP"));
    }
    assertTrue("An empty target explicitly retains the handset action", mapping.set("UP", ""));
    assertNull(mapping.target("UP"));
  }

  @Test
  public void resetRestoresEveryControlIncludingAnUnboundPhoneAction() {
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    for (String id : defaults().keySet()) assertTrue(mapping.set(id, "F24"));
    mapping.reset();
    assertDefaults(mapping);
    assertTrue(mapping.set("UP", ""));
    assertTrue(mapping.set("SOFT_LEFT", "KeyA"));
    mapping.reset();
    assertDefaults(mapping);
  }

  @Test
  public void onlyLegacyProfileTwoMigratesSoftKeysAndResetRestoresStandardDefaults() {
    for (int legacy : new int[] {-1, 0, 1, 3, Integer.MAX_VALUE}) {
      assertDefaults(new BrowserKeyMapping(legacy));
    }
    BrowserKeyMapping migrated = new BrowserKeyMapping(2);
    for (Map.Entry<String, String> entry : defaults().entrySet()) {
      String expected = entry.getKey().equals("SOFT_LEFT") ? "F1"
          : entry.getKey().equals("SOFT_RIGHT") ? "F2" : entry.getValue();
      assertEquals(entry.getKey(), expected, migrated.targetId(entry.getKey()));
    }
    assertEquals(KeyEvent.KEYCODE_F1, migrated.target("SOFT_LEFT").androidCode);
    assertEquals(KeyEvent.KEYCODE_F2, migrated.target("SOFT_RIGHT").androidCode);
    migrated.reset();
    assertDefaults(migrated);
  }

  @Test
  public void androidEventsResolveTheSourceControlBeforeApplyingItsBinding() {
    int[] codes = {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DEL,
        KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_SOFT_LEFT,
        KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL,
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_CAMERA,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_NEXT
    };
    String[] ids = {
        "UP", "DOWN", "LEFT", "RIGHT", "OK", "OK", "CLEAR", "*", "#",
        "SOFT_LEFT", "SOFT_RIGHT", "CALL", "END", "MENU", "POWER", "CAMERA",
        "MEDIA", "MEDIA_PREVIOUS", "MEDIA_NEXT"
    };
    for (int i = 0; i < codes.length; i++) {
      assertEquals(String.valueOf(codes[i]), ids[i], BrowserKeyMapping.controlForEvent(codes[i]));
    }
    for (int digit = 0; digit <= 9; digit++) {
      assertEquals(String.valueOf(digit),
          BrowserKeyMapping.controlForEvent(KeyEvent.KEYCODE_0 + digit));
    }
    for (int code : new int[] {-1, KeyEvent.KEYCODE_UNKNOWN, KeyEvent.KEYCODE_A,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_NUMPAD_0}) {
      assertNull(String.valueOf(code), BrowserKeyMapping.controlForEvent(code));
    }
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    assertTrue(mapping.set("UP", "KeyW"));
    assertEquals("KeyW", mapping.targetId(BrowserKeyMapping.controlForEvent(KeyEvent.KEYCODE_DPAD_UP)));
  }
}
