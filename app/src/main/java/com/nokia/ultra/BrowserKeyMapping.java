package com.nokia.ultra;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Individual handset bindings; an empty target retains that button's phone action. */
final class BrowserKeyMapping {
  static final class Control {
    final String id;
    final String label;
    final String defaultKey;

    Control(String id, String label, String defaultKey) {
      this.id = id;
      this.label = label;
      this.defaultKey = defaultKey;
    }
  }

  private static final List<Control> CONTROLS;
  static {
    List<Control> controls = new ArrayList<>();
    controls.add(new Control("UP", "方向上 ↑", "ArrowUp"));
    controls.add(new Control("DOWN", "方向下 ↓", "ArrowDown"));
    controls.add(new Control("LEFT", "方向左 ←", "ArrowLeft"));
    controls.add(new Control("RIGHT", "方向右 →", "ArrowRight"));
    controls.add(new Control("OK", "确认 / OK", "Enter"));
    controls.add(new Control("SOFT_LEFT", "左软键", ""));
    controls.add(new Control("SOFT_RIGHT", "右软键", ""));
    controls.add(new Control("CALL", "拨号 / 接听键", ""));
    controls.add(new Control("END", "挂机键", ""));
    controls.add(new Control("CLEAR", "删除 / C 键", "Backspace"));
    controls.add(new Control("MENU", "菜单键（短按）", ""));
    controls.add(new Control("POWER", "电源键（短按）", ""));
    for (char digit : "1234567890".toCharArray())
      controls.add(new Control(String.valueOf(digit), "数字 " + digit, "Digit" + digit));
    controls.add(new Control("*", "星号 *", "NumpadMultiply"));
    controls.add(new Control("#", "井号 #", "Hash"));
    controls.add(new Control("CAMERA", "拍照键", ""));
    controls.add(new Control("PROFILE", "情景模式键", ""));
    controls.add(new Control("MEDIA", "音乐 / 播放键", ""));
    controls.add(new Control("MEDIA_PREVIOUS", "上一曲键", ""));
    controls.add(new Control("MEDIA_NEXT", "下一曲键", ""));
    CONTROLS = Collections.unmodifiableList(controls);
  }

  private final Map<String, String> bindings = new LinkedHashMap<>();

  BrowserKeyMapping(int legacyProfile) {
    reset();
    if (legacyProfile == 2) {
      bindings.put("SOFT_LEFT", "F1");
      bindings.put("SOFT_RIGHT", "F2");
    }
  }

  static List<Control> controls() { return CONTROLS; }

  static String canonicalControl(String control) {
    if (control == null) return null;
    String id = control.trim().toUpperCase(Locale.ROOT);
    if (id.equals("CENTER") || id.equals("SELECT")) id = "OK";
    if (id.equals("BACKSPACE")) id = "CLEAR";
    if (id.equals("STAR")) id = "*";
    if (id.equals("POUND")) id = "#";
    for (Control candidate : CONTROLS) if (candidate.id.equals(id)) return id;
    return null;
  }

  static String label(String control) {
    String id = canonicalControl(control);
    for (Control candidate : CONTROLS) if (candidate.id.equals(id)) return candidate.label;
    return "";
  }

  String targetId(String control) {
    String id = canonicalControl(control);
    return id == null ? "" : bindings.get(id);
  }

  BrowserKeyboard.Key target(String control) { return BrowserKeyboard.find(targetId(control)); }

  boolean set(String control, String keyId) {
    String id = canonicalControl(control);
    if (id == null || keyId == null || (!keyId.isEmpty() && BrowserKeyboard.find(keyId) == null))
      return false;
    bindings.put(id, keyId);
    return true;
  }

  void reset() {
    bindings.clear();
    for (Control control : CONTROLS) bindings.put(control.id, control.defaultKey);
  }

  static String controlForEvent(int code) {
    switch (code) {
      case KeyEvent.KEYCODE_DPAD_UP: return "UP";
      case KeyEvent.KEYCODE_DPAD_DOWN: return "DOWN";
      case KeyEvent.KEYCODE_DPAD_LEFT: return "LEFT";
      case KeyEvent.KEYCODE_DPAD_RIGHT: return "RIGHT";
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_DPAD_CENTER: return "OK";
      case KeyEvent.KEYCODE_DEL: return "CLEAR";
      case KeyEvent.KEYCODE_STAR: return "*";
      case KeyEvent.KEYCODE_POUND: return "#";
      case KeyEvent.KEYCODE_SOFT_LEFT: return "SOFT_LEFT";
      case KeyEvent.KEYCODE_SOFT_RIGHT: return "SOFT_RIGHT";
      case KeyEvent.KEYCODE_CALL: return "CALL";
      case KeyEvent.KEYCODE_ENDCALL: return "END";
      case KeyEvent.KEYCODE_MENU: return "MENU";
      case KeyEvent.KEYCODE_POWER: return "POWER";
      case KeyEvent.KEYCODE_CAMERA: return "CAMERA";
      case KeyEvent.KEYCODE_SETTINGS: return "PROFILE";
      case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "MEDIA";
      case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return "MEDIA_PREVIOUS";
      case KeyEvent.KEYCODE_MEDIA_NEXT: return "MEDIA_NEXT";
      default:
        return code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9
            ? String.valueOf((char) ('0' + code - KeyEvent.KEYCODE_0)) : null;
    }
  }
}
