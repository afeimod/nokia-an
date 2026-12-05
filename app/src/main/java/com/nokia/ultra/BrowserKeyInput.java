package com.nokia.ultra;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tracks input by its phone button, so remapping and overlapping bindings cannot leave keys held. */
final class BrowserKeyInput {
  static final class Stroke {
    final BrowserKeyboard.Key key;
    final boolean down;
    final boolean repeat;
    final long downTime;
    final long eventTime;
    final int metaState;
    final boolean fnLock;

    Stroke(BrowserKeyboard.Key key, boolean down, boolean repeat, long downTime,
        long eventTime, int metaState, boolean fnLock) {
      this.key = key;
      this.down = down;
      this.repeat = repeat;
      this.downTime = downTime;
      this.eventTime = eventTime;
      this.metaState = metaState;
      this.fnLock = fnLock;
    }
  }

  private static final class Press {
    final BrowserKeyboard.Key key;
    final long downTime;
    Press(BrowserKeyboard.Key key, long time) { this.key = key; this.downTime = time; }
  }

  private final Map<String, Press> held = new LinkedHashMap<>();
  private boolean capsLock;
  private boolean numLock = true;
  private boolean scrollLock;
  private boolean fnLock;

  boolean hasSource(String source) { return held.containsKey(source); }
  boolean isEmpty() { return held.isEmpty(); }
  List<String> sources() { return new ArrayList<>(held.keySet()); }
  void clear() { held.clear(); }

  Stroke change(String source, BrowserKeyboard.Key target, boolean down,
      boolean repeating, int externalMeta, long now) {
    Press press = held.get(source);
    if (down) {
      if (press != null) {
        return repeating ? stroke(press, true, true, externalMeta, now) : null;
      }
      if (target == null) return null;
      Press shared = null;
      for (Press current : held.values()) if (current.key.code.equals(target.code)) { shared = current; break; }
      press = shared == null ? new Press(target, now) : shared;
      held.put(source, press);
      if (shared != null) return null;
      if (target.code.equals("CapsLock")) capsLock = !capsLock;
      if (target.code.equals("NumLock")) numLock = !numLock;
      if (target.code.equals("ScrollLock")) scrollLock = !scrollLock;
      if (target.code.equals("FnLock")) fnLock = !fnLock;
      return stroke(press, true, false, externalMeta, now);
    }
    if (press == null) return null;
    held.remove(source);
    return contains(press.key.code) ? null : stroke(press, false, false, externalMeta, now);
  }

  private boolean contains(String code) {
    for (Press press : held.values()) if (press.key.code.equals(code)) return true;
    return false;
  }

  private Stroke stroke(Press press, boolean down, boolean repeat, int externalMeta, long now) {
    int meta = externalMeta | press.key.metaState;
    if (capsLock) meta |= KeyEvent.META_CAPS_LOCK_ON;
    if (numLock) meta |= KeyEvent.META_NUM_LOCK_ON;
    if (scrollLock) meta |= KeyEvent.META_SCROLL_LOCK_ON;
    if (fnLock) meta |= KeyEvent.META_FUNCTION_ON;
    for (Press current : held.values()) {
      meta |= current.key.metaState;
      switch (current.key.code) {
        case "ShiftLeft": meta |= KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON; break;
        case "ShiftRight": meta |= KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_RIGHT_ON; break;
        case "ControlLeft": meta |= KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON; break;
        case "ControlRight": meta |= KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_RIGHT_ON; break;
        case "AltLeft": meta |= KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON; break;
        case "AltRight": meta |= KeyEvent.META_ALT_ON | KeyEvent.META_ALT_RIGHT_ON; break;
        case "MetaLeft": meta |= KeyEvent.META_META_ON | KeyEvent.META_META_LEFT_ON; break;
        case "MetaRight": meta |= KeyEvent.META_META_ON | KeyEvent.META_META_RIGHT_ON; break;
        case "Fn": meta |= KeyEvent.META_FUNCTION_ON; break;
        default: break;
      }
    }
    return new Stroke(press.key, down, repeat, press.downTime, now, meta, fnLock);
  }
}
