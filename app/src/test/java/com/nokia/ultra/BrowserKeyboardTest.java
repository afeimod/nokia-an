package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Catalog and DOM identity tests; no Android runtime or WebView is needed. */
public class BrowserKeyboardTest {
  @Test
  public void includesEveryAnsi104KeyAndTheIso105thKey() {
    Set<String> required = new HashSet<>();
    for (char c = 'A'; c <= 'Z'; c++) required.add("Key" + c);
    for (int i = 0; i <= 9; i++) required.add("Digit" + i);
    for (int i = 1; i <= 12; i++) required.add("F" + i);
    for (int i = 0; i <= 9; i++) required.add("Numpad" + i);
    required.addAll(Arrays.asList(
        "Backquote", "Minus", "Equal", "BracketLeft", "BracketRight", "Backslash",
        "Semicolon", "Quote", "Comma", "Period", "Slash",
        "Escape", "Tab", "CapsLock", "Backspace", "Enter", "Space",
        "ShiftLeft", "ShiftRight", "ControlLeft", "ControlRight", "AltLeft", "AltRight",
        "MetaLeft", "MetaRight", "ContextMenu",
        "Insert", "Delete", "Home", "End", "PageUp", "PageDown",
        "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight",
        "NumLock", "NumpadDivide", "NumpadMultiply", "NumpadSubtract", "NumpadAdd",
        "NumpadDecimal", "NumpadEnter", "PrintScreen", "ScrollLock", "Pause"));
    assertEquals("ANSI 104 inventory itself must be complete", 104, required.size());
    required.add("IntlBackslash");
    for (String id : required) {
      BrowserKeyboard.Key key = BrowserKeyboard.find(id);
      assertNotNull(id, key);
      assertEquals(id, key.id);
      assertEquals(id, key.code);
    }
  }

  @Test
  public void catalogHasUniqueIdsAndValidImmutablePhysicalDescriptors() throws Exception {
    assertTrue("includes extended PC keyboards, not just ANSI", BrowserKeyboard.keys().size() >= 170);
    Set<String> ids = new HashSet<>();
    Set<String> codes = new HashSet<>();
    for (BrowserKeyboard.Key key : BrowserKeyboard.keys()) {
      assertTrue("duplicate id: " + key.id, ids.add(key.id));
      assertFalse(key.id.isEmpty());
      assertFalse(key.label.isEmpty());
      assertFalse(key.category.isEmpty());
      assertFalse(key.key.isEmpty());
      assertFalse(key.code.isEmpty());
      assertTrue(key.id, key.location >= 0 && key.location <= 3);
      assertTrue(key.id, key.androidCode == -1 || key.androidCode > 0);
      assertTrue(key.id, key.keyCode >= 0);
      assertSame(key.id, key, BrowserKeyboard.find(key.id));
      if (!key.id.equals("Hash")) {
        assertEquals(key.id, key.code);
        assertEquals(key.id, 0, key.metaState);
        assertTrue("duplicate physical code: " + key.code, codes.add(key.code));
      }
    }
    assertTrue(Modifier.isFinal(BrowserKeyboard.class.getModifiers()));
    assertFalse(Modifier.isPublic(BrowserKeyboard.class.getModifiers()));
    assertTrue(Modifier.isFinal(BrowserKeyboard.Key.class.getModifiers()));
    assertTrue(Modifier.isStatic(BrowserKeyboard.Key.class.getModifiers()));
    for (Field field : BrowserKeyboard.Key.class.getDeclaredFields()) {
      assertTrue(field.getName(), Modifier.isFinal(field.getModifiers()));
    }
    assertNull(BrowserKeyboard.find(null));
    assertNull(BrowserKeyboard.find(""));
    assertNull(BrowserKeyboard.find("NONE"));
    assertNull(BrowserKeyboard.find("Keya"));
    assertNull(BrowserKeyboard.find("not-a-key"));
  }

  @Test
  public void lettersAndDigitsHaveUnmodifiedDomValuesAndExactAndroidKeys() {
    for (int i = 0; i < 26; i++) {
      String code = "Key" + (char) ('A' + i);
      identity(code, String.valueOf((char) ('a' + i)), 65 + i, 0, KeyEvent.KEYCODE_A + i);
    }
    for (int i = 0; i < 10; i++) {
      identity("Digit" + i, String.valueOf(i), 48 + i, 0, KeyEvent.KEYCODE_0 + i);
      identity("Numpad" + i, String.valueOf(i), 96 + i, 3, KeyEvent.KEYCODE_NUMPAD_0 + i);
    }
    identity("Space", " ", 32, 0, KeyEvent.KEYCODE_SPACE);
  }

  @Test
  public void allPunctuationUsesItsOwnPhysicalKeyWithoutImplicitShift() {
    String[] codes = { "Backquote", "Minus", "Equal", "BracketLeft", "BracketRight",
        "Backslash", "Semicolon", "Quote", "Comma", "Period", "Slash" };
    String[] values = { "`", "-", "=", "[", "]", "\\", ";", "'", ",", ".", "/" };
    int[] legacy = { 192, 189, 187, 219, 221, 220, 186, 222, 188, 190, 191 };
    int[] android = { KeyEvent.KEYCODE_GRAVE, KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS,
        KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH,
        KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_COMMA,
        KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SLASH };
    for (int i = 0; i < codes.length; i++) identity(codes[i], values[i], legacy[i], 0, android[i]);
  }

  @Test
  public void leftAndRightModifiersHaveDistinctCodesAndLocations() {
    String[] names = { "Shift", "Control", "Alt", "Meta" };
    int[] legacy = { 16, 17, 18, 91 };
    int[] left = { KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_CTRL_LEFT,
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_META_LEFT };
    int[] right = { KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_META_RIGHT };
    for (int i = 0; i < names.length; i++) {
      identity(names[i] + "Left", names[i], legacy[i], 1, left[i]);
      identity(names[i] + "Right", names[i], i == 3 ? 92 : legacy[i], 2, right[i]);
    }
  }

  @Test
  public void pcNavigationNeverUsesAndroidLauncherHomeOrBack() {
    identity("Home", "Home", 36, 0, KeyEvent.KEYCODE_MOVE_HOME);
    identity("End", "End", 35, 0, KeyEvent.KEYCODE_MOVE_END);
    identity("Backspace", "Backspace", 8, 0, KeyEvent.KEYCODE_DEL);
    identity("Delete", "Delete", 46, 0, KeyEvent.KEYCODE_FORWARD_DEL);
    identity("ArrowUp", "ArrowUp", 38, 0, KeyEvent.KEYCODE_DPAD_UP);
    identity("ArrowDown", "ArrowDown", 40, 0, KeyEvent.KEYCODE_DPAD_DOWN);
    identity("ArrowLeft", "ArrowLeft", 37, 0, KeyEvent.KEYCODE_DPAD_LEFT);
    identity("ArrowRight", "ArrowRight", 39, 0, KeyEvent.KEYCODE_DPAD_RIGHT);
    identity("Insert", "Insert", 45, 0, KeyEvent.KEYCODE_INSERT);
    identity("PageUp", "PageUp", 33, 0, KeyEvent.KEYCODE_PAGE_UP);
    identity("PageDown", "PageDown", 34, 0, KeyEvent.KEYCODE_PAGE_DOWN);
    for (BrowserKeyboard.Key key : BrowserKeyboard.keys()) {
      assertTrue(key.id, key.androidCode != KeyEvent.KEYCODE_HOME);
      assertTrue(key.id, key.androidCode != KeyEvent.KEYCODE_BACK);
    }
  }

  @Test
  public void numpadEnterEqualCommaAndOperatorsKeepNativeLocation() {
    identity("Enter", "Enter", 13, 0, KeyEvent.KEYCODE_ENTER);
    identity("NumpadEnter", "Enter", 13, 3, KeyEvent.KEYCODE_NUMPAD_ENTER);
    identity("NumpadEqual", "=", 187, 3, KeyEvent.KEYCODE_NUMPAD_EQUALS);
    identity("NumpadComma", ",", 108, 3, KeyEvent.KEYCODE_NUMPAD_COMMA);
    identity("NumpadDecimal", ".", 110, 3, KeyEvent.KEYCODE_NUMPAD_DOT);
    identity("NumpadDivide", "/", 111, 3, KeyEvent.KEYCODE_NUMPAD_DIVIDE);
    identity("NumpadMultiply", "*", 106, 3, KeyEvent.KEYCODE_NUMPAD_MULTIPLY);
    identity("NumpadSubtract", "-", 109, 3, KeyEvent.KEYCODE_NUMPAD_SUBTRACT);
    identity("NumpadAdd", "+", 107, 3, KeyEvent.KEYCODE_NUMPAD_ADD);
    identity("NumpadParenLeft", "(", 0, 3, KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN);
    identity("NumpadParenRight", ")", 0, 3, KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN);
    for (BrowserKeyboard.Key key : BrowserKeyboard.keysInCategory(BrowserKeyboard.find("Numpad0").category)) {
      assertEquals(key.id, 3, key.location);
    }
  }

  @Test
  public void functionKeysIncludeF13ThroughF24WithoutInventedAndroidConstants() {
    for (int i = 1; i <= 24; i++) {
      identity("F" + i, "F" + i, 111 + i, 0, i <= 12 ? KeyEvent.KEYCODE_F1 + i - 1 : -1);
    }
    assertNull(BrowserKeyboard.find("F0"));
    assertNull(BrowserKeyboard.find("F25"));
    identity("PrintScreen", "PrintScreen", 44, 0, KeyEvent.KEYCODE_SYSRQ);
    identity("ScrollLock", "ScrollLock", 145, 0, KeyEvent.KEYCODE_SCROLL_LOCK);
    identity("Pause", "Pause", 19, 0, KeyEvent.KEYCODE_BREAK);
  }

  @Test
  public void internationalKeysDoNotAliasAnsiKeysOrLoseImeCommands() {
    identity("IntlBackslash", "\\", 226, 0, -1);
    identity("IntlRo", "\\", 226, 0, KeyEvent.KEYCODE_RO);
    identity("IntlYen", "¥", 220, 0, KeyEvent.KEYCODE_YEN);
    identity("Convert", "Convert", 28, 0, KeyEvent.KEYCODE_HENKAN);
    identity("NonConvert", "NonConvert", 29, 0, KeyEvent.KEYCODE_MUHENKAN);
    identity("KanaMode", "KanaMode", 21, 0, KeyEvent.KEYCODE_KATAKANA_HIRAGANA);
    identity("Lang1", "HangulMode", 21, 0, -1);
    identity("Lang2", "HanjaMode", 25, 0, -1);
    identity("Lang3", "Katakana", 0, 0, -1);
    identity("Lang4", "Hiragana", 0, 0, -1);
    identity("Lang5", "ZenkakuHankaku", 0, 0, KeyEvent.KEYCODE_ZENKAKU_HANKAKU);
  }

  @Test
  public void browserCommandsAreDomOnlyAndMediaUsesMatchingAndroidConstants() {
    String[] browser = { "BrowserBack", "BrowserForward", "BrowserRefresh", "BrowserStop",
        "BrowserSearch", "BrowserFavorites", "BrowserHome" };
    for (int i = 0; i < browser.length; i++) identity(browser[i], browser[i], 166 + i, 0, -1);
    identity("AudioVolumeMute", "AudioVolumeMute", 173, 0, KeyEvent.KEYCODE_VOLUME_MUTE);
    identity("AudioVolumeDown", "AudioVolumeDown", 174, 0, KeyEvent.KEYCODE_VOLUME_DOWN);
    identity("AudioVolumeUp", "AudioVolumeUp", 175, 0, KeyEvent.KEYCODE_VOLUME_UP);
    identity("MediaTrackNext", "MediaTrackNext", 176, 0, KeyEvent.KEYCODE_MEDIA_NEXT);
    identity("MediaTrackPrevious", "MediaTrackPrevious", 177, 0, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    identity("MediaStop", "MediaStop", 178, 0, KeyEvent.KEYCODE_MEDIA_STOP);
    identity("MediaPlayPause", "MediaPlayPause", 179, 0, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    identity("MediaSelect", "LaunchMediaPlayer", 181, 0, KeyEvent.KEYCODE_MUSIC);
    identity("LaunchMail", "LaunchMail", 180, 0, KeyEvent.KEYCODE_ENVELOPE);
    identity("LaunchApp1", "LaunchApplication1", 182, 0, -1);
    identity("LaunchApp2", "LaunchApplication2", 183, 0, -1);
    identity("Power", "Power", 0, 0, -1);
    identity("Sleep", "Standby", 95, 0, -1);
    identity("WakeUp", "WakeUp", 0, 0, -1);
  }

  @Test
  public void handsetHashHasAnExplicitShiftWhilePhysicalDigit3DoesNot() {
    BrowserKeyboard.Key hash = BrowserKeyboard.find("Hash");
    assertNotNull(hash);
    assertEquals("Digit3", hash.code);
    assertEquals("#", hash.key);
    assertEquals(51, hash.keyCode);
    assertEquals(0, hash.location);
    assertEquals(KeyEvent.KEYCODE_3, hash.androidCode);
    assertEquals(KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON, hash.metaState);
    assertEquals("3", BrowserKeyboard.find("Digit3").key);
    assertEquals(0, BrowserKeyboard.find("Digit3").metaState);
    assertEquals("*", BrowserKeyboard.find("NumpadMultiply").key);
    assertNull("unmapped selection belongs to the panel, not the catalog", BrowserKeyboard.find("NONE"));
  }

  @Test
  public void categoriesPartitionCatalogAndAllReturnedCollectionsAreProtected() {
    List<BrowserKeyboard.Key> rebuilt = new ArrayList<>();
    Set<String> categories = new HashSet<>();
    String[] original = BrowserKeyboard.categories();
    assertTrue(original.length >= 10);
    for (String category : original) {
      assertTrue(categories.add(category));
      assertTrue("Chinese menu category: " + category, category.matches(".*[\u4e00-\u9fff].*"));
      List<BrowserKeyboard.Key> keys = BrowserKeyboard.keysInCategory(category);
      assertFalse(keys.isEmpty());
      for (BrowserKeyboard.Key key : keys) assertEquals(category, key.category);
      rebuilt.addAll(keys);
      rejectsMutation(() -> keys.add(BrowserKeyboard.find("KeyA")));
      rejectsMutation(() -> keys.remove(0));
      rejectsMutation(() -> keys.set(0, BrowserKeyboard.find("KeyB")));
    }
    assertEquals(BrowserKeyboard.keys(), rebuilt);
    original[0] = "changed";
    assertFalse(BrowserKeyboard.categories()[0].equals("changed"));
    assertArrayEquals(BrowserKeyboard.categories(), BrowserKeyboard.categories());
    rejectsMutation(() -> BrowserKeyboard.keys().clear());
    rejectsMutation(() -> BrowserKeyboard.keys().add(BrowserKeyboard.find("KeyA")));
    assertTrue(BrowserKeyboard.keysInCategory(null).isEmpty());
    assertTrue(BrowserKeyboard.keysInCategory("missing").isEmpty());
    rejectsMutation(() -> BrowserKeyboard.keysInCategory("missing").add(BrowserKeyboard.find("KeyA")));
  }

  private static void identity(String code, String value, int legacy, int location, int android) {
    BrowserKeyboard.Key key = BrowserKeyboard.find(code);
    assertNotNull(code, key);
    assertEquals(code, key.id);
    assertEquals(code, key.code);
    assertEquals(code, value, key.key);
    assertEquals(code, legacy, key.keyCode);
    assertEquals(code, location, key.location);
    assertEquals(code, android, key.androidCode);
    assertEquals(code, 0, key.metaState);
  }

  private static void rejectsMutation(Runnable mutation) {
    try {
      mutation.run();
      fail("catalog collection allowed mutation");
    } catch (UnsupportedOperationException expected) {
      // Expected: callers cannot mutate the shared catalog or its category slices.
    }
  }
}
