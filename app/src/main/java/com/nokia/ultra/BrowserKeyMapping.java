package com.nokia.ultra;

import android.view.KeyEvent;
import java.util.Locale;

/** Explicit handset-to-WebView key map used by the browser and the physical handset controls. */
final class BrowserKeyMapping {
  static final int PROFILE_OFF = 0;
  static final int PROFILE_STANDARD = 1;
  static final int PROFILE_FULL = 2;

  private BrowserKeyMapping() {}

  static int codeForControl(String control, int profile) {
    if (control == null || profile == PROFILE_OFF) return -1;
    String key = control.trim().toUpperCase(Locale.ROOT);
    switch (key) {
      case "UP":
        return KeyEvent.KEYCODE_DPAD_UP;
      case "DOWN":
        return KeyEvent.KEYCODE_DPAD_DOWN;
      case "LEFT":
        return KeyEvent.KEYCODE_DPAD_LEFT;
      case "RIGHT":
        return KeyEvent.KEYCODE_DPAD_RIGHT;
      case "OK":
      case "CENTER":
      case "SELECT":
        return KeyEvent.KEYCODE_ENTER;
      case "CLEAR":
      case "BACKSPACE":
        return KeyEvent.KEYCODE_DEL;
      case "*":
      case "STAR":
        return KeyEvent.KEYCODE_STAR;
      case "#":
      case "POUND":
        return KeyEvent.KEYCODE_POUND;
      case "SOFT_LEFT":
        return profile == PROFILE_FULL ? KeyEvent.KEYCODE_F1 : -1;
      case "SOFT_RIGHT":
        return profile == PROFILE_FULL ? KeyEvent.KEYCODE_F2 : -1;
      default:
        if (key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9') {
          return KeyEvent.KEYCODE_0 + key.charAt(0) - '0';
        }
        return -1;
    }
  }

  static String keyNameForCode(int keyCode) {
    switch (keyCode) {
      case KeyEvent.KEYCODE_DPAD_UP:
        return "ArrowUp";
      case KeyEvent.KEYCODE_DPAD_DOWN:
        return "ArrowDown";
      case KeyEvent.KEYCODE_DPAD_LEFT:
        return "ArrowLeft";
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        return "ArrowRight";
      case KeyEvent.KEYCODE_DPAD_CENTER:
      case KeyEvent.KEYCODE_ENTER:
        return "Enter";
      case KeyEvent.KEYCODE_DEL:
        return "Backspace";
      case KeyEvent.KEYCODE_STAR:
        return "*";
      case KeyEvent.KEYCODE_POUND:
        return "#";
      case KeyEvent.KEYCODE_F1:
        return "F1";
      case KeyEvent.KEYCODE_F2:
        return "F2";
      default:
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
          return String.valueOf((char) ('0' + keyCode - KeyEvent.KEYCODE_0));
        }
        return null;
    }
  }

  static int codeForEvent(int keyCode, int profile, boolean flashMode) {
    if (keyCode == KeyEvent.KEYCODE_MENU) return -1; // Always retain the host escape/menu key.
    if (keyCode == KeyEvent.KEYCODE_SOFT_LEFT || keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) {
      if (profile != PROFILE_FULL) return -1;
      return keyCode == KeyEvent.KEYCODE_SOFT_LEFT ? KeyEvent.KEYCODE_F1 : KeyEvent.KEYCODE_F2;
    }
    if (profile != PROFILE_OFF) {
      return supportedStandardCode(keyCode) ? keyCode : -1;
    }
    return flashMode && supportedStandardCode(keyCode) ? keyCode : -1;
  }

  private static boolean supportedStandardCode(int keyCode) {
    return (keyCode >= KeyEvent.KEYCODE_DPAD_UP && keyCode <= KeyEvent.KEYCODE_DPAD_RIGHT)
        || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        || keyCode == KeyEvent.KEYCODE_ENTER
        || keyCode == KeyEvent.KEYCODE_DEL
        || keyCode == KeyEvent.KEYCODE_STAR
        || keyCode == KeyEvent.KEYCODE_POUND
        || (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9);
  }

  static String label(int profile) {
    switch (profile) {
      case PROFILE_STANDARD:
        return "标准：方向、OK、数字、*、#、Clear";
      case PROFILE_FULL:
        return "完整：标准键 + 左/右软键 → F1/F2";
      default:
        return "关闭（SWF仍接收方向/数字/确认）";
    }
  }
}
