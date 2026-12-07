package com.nokia.ultra;

import android.view.KeyEvent;

/** Android handset keys to the original Mythroad MR_KEY enumeration. */
final class MrpRuntimeKeys {
  private MrpRuntimeKeys() {}

  static int map(int key) {
    if (key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9) return key - KeyEvent.KEYCODE_0;
    switch (key) {
      case KeyEvent.KEYCODE_STAR: return 10;
      case KeyEvent.KEYCODE_POUND: return 11;
      case KeyEvent.KEYCODE_DPAD_UP: return 12;
      case KeyEvent.KEYCODE_DPAD_DOWN: return 13;
      case KeyEvent.KEYCODE_DPAD_LEFT: return 14;
      case KeyEvent.KEYCODE_DPAD_RIGHT: return 15;
      case KeyEvent.KEYCODE_ENDCALL: return 16;
      case KeyEvent.KEYCODE_SOFT_LEFT: return 17;
      case KeyEvent.KEYCODE_SOFT_RIGHT: case KeyEvent.KEYCODE_BACK: return 18;
      case KeyEvent.KEYCODE_CALL: return 19;
      case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: return 20;
      case KeyEvent.KEYCODE_VOLUME_UP: return 21;
      case KeyEvent.KEYCODE_VOLUME_DOWN: return 22;
      case KeyEvent.KEYCODE_DEL: case KeyEvent.KEYCODE_FORWARD_DEL: return 23;
      case KeyEvent.KEYCODE_BUTTON_A: return 24;
      case KeyEvent.KEYCODE_BUTTON_B: return 25;
      case KeyEvent.KEYCODE_CAMERA: return 26;
      default: return -1;
    }
  }
}
