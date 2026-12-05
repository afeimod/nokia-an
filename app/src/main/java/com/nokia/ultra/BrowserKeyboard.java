package com.nokia.ultra;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** PC keyboard identities for handset mappings, independent of the handset's layout.
 *
 * <p>Printable keys use an unshifted US layout; IntlRo/IntlYen and IME keys retain their
 * Japanese/Korean identities. Numpad digits describe NumLock-on input. Legacy keyCode
 * follows common Chromium/Windows values (0 where there is no portable legacy value).
 * androidCode is -1 when Android has no exact physical key or would perform system
 * navigation instead. Such entries must be delivered through the DOM bridge.
 */
final class BrowserKeyboard {
  static final class Key {
    final String id;
    final String label;
    final String category;
    final String key;
    final String code;
    final int keyCode;
    final int location;
    final int androidCode;
    final int metaState;

    private Key(String id, String label, String category, String key, String code,
        int keyCode, int location, int androidCode, int metaState) {
      this.id = id;
      this.label = label;
      this.category = category;
      this.key = key;
      this.code = code;
      this.keyCode = keyCode;
      this.location = location;
      this.androidCode = androidCode;
      this.metaState = metaState;
    }
  }

  private static final String LETTERS = "字母";
  private static final String DIGITS = "数字";
  private static final String PUNCTUATION = "标点符号";
  private static final String CONTROL = "控制与修饰";
  private static final String NAVIGATION = "光标与导航";
  private static final String NUMPAD = "数字小键盘";
  private static final String FUNCTION = "功能键";
  private static final String INTERNATIONAL = "国际与输入法";
  private static final String MEDIA = "媒体与音量";
  private static final String APPLICATION = "浏览器与应用";
  private static final String EDITING = "扩展编辑";
  private static final String DEVICE = "设备控制";

  private static final Map<String, Key> BY_ID;
  private static final List<Key> KEYS;
  private static final Map<String, List<Key>> BY_CATEGORY;
  private static final String[] CATEGORIES;

  static {
    Builder b = new Builder();
    for (int i = 0; i < 26; i++) {
      char upper = (char) ('A' + i);
      b.add(LETTERS, "Key" + upper, String.valueOf(upper),
          String.valueOf((char) ('a' + i)), 65 + i, 0, KeyEvent.KEYCODE_A + i);
    }
    for (int i = 0; i < 10; i++) {
      b.add(DIGITS, "Digit" + i, String.valueOf(i), String.valueOf(i),
          48 + i, 0, KeyEvent.KEYCODE_0 + i);
    }

    b.add(PUNCTUATION, "Backquote", "` / ~", "`", 192, 0, KeyEvent.KEYCODE_GRAVE);
    b.add(PUNCTUATION, "Minus", "- / _", "-", 189, 0, KeyEvent.KEYCODE_MINUS);
    b.add(PUNCTUATION, "Equal", "= / +", "=", 187, 0, KeyEvent.KEYCODE_EQUALS);
    b.add(PUNCTUATION, "BracketLeft", "[ / {", "[", 219, 0, KeyEvent.KEYCODE_LEFT_BRACKET);
    b.add(PUNCTUATION, "BracketRight", "] / }", "]", 221, 0, KeyEvent.KEYCODE_RIGHT_BRACKET);
    b.add(PUNCTUATION, "Backslash", "\\ / |", "\\", 220, 0, KeyEvent.KEYCODE_BACKSLASH);
    b.add(PUNCTUATION, "Semicolon", "; / :", ";", 186, 0, KeyEvent.KEYCODE_SEMICOLON);
    b.add(PUNCTUATION, "Quote", "' / \"", "'", 222, 0, KeyEvent.KEYCODE_APOSTROPHE);
    b.add(PUNCTUATION, "Comma", ", / <", ",", 188, 0, KeyEvent.KEYCODE_COMMA);
    b.add(PUNCTUATION, "Period", ". / >", ".", 190, 0, KeyEvent.KEYCODE_PERIOD);
    b.add(PUNCTUATION, "Slash", "/ / ?", "/", 191, 0, KeyEvent.KEYCODE_SLASH);
    // Convenience identity: preserves a handset # without pretending it is unshifted Digit3.
    b.add(new Key("Hash", "# 井号", PUNCTUATION, "#", "Digit3", 51, 0,
        KeyEvent.KEYCODE_3, KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON));

    b.add(CONTROL, "Escape", "Esc 退出", "Escape", 27, 0, KeyEvent.KEYCODE_ESCAPE);
    b.add(CONTROL, "Tab", "Tab 制表", "Tab", 9, 0, KeyEvent.KEYCODE_TAB);
    b.add(CONTROL, "CapsLock", "Caps 大写锁定", "CapsLock", 20, 0, KeyEvent.KEYCODE_CAPS_LOCK);
    b.add(CONTROL, "Backspace", "退格 Backspace", "Backspace", 8, 0, KeyEvent.KEYCODE_DEL);
    b.add(CONTROL, "Enter", "回车 Enter", "Enter", 13, 0, KeyEvent.KEYCODE_ENTER);
    b.add(CONTROL, "Space", "空格 Space", " ", 32, 0, KeyEvent.KEYCODE_SPACE);
    b.add(CONTROL, "ShiftLeft", "左 Shift", "Shift", 16, 1, KeyEvent.KEYCODE_SHIFT_LEFT);
    b.add(CONTROL, "ShiftRight", "右 Shift", "Shift", 16, 2, KeyEvent.KEYCODE_SHIFT_RIGHT);
    b.add(CONTROL, "ControlLeft", "左 Ctrl", "Control", 17, 1, KeyEvent.KEYCODE_CTRL_LEFT);
    b.add(CONTROL, "ControlRight", "右 Ctrl", "Control", 17, 2, KeyEvent.KEYCODE_CTRL_RIGHT);
    b.add(CONTROL, "AltLeft", "左 Alt", "Alt", 18, 1, KeyEvent.KEYCODE_ALT_LEFT);
    b.add(CONTROL, "AltRight", "右 Alt", "Alt", 18, 2, KeyEvent.KEYCODE_ALT_RIGHT);
    b.add(CONTROL, "MetaLeft", "左 Win / Meta", "Meta", 91, 1, KeyEvent.KEYCODE_META_LEFT);
    b.add(CONTROL, "MetaRight", "右 Win / Meta", "Meta", 92, 2, KeyEvent.KEYCODE_META_RIGHT);
    b.add(CONTROL, "ContextMenu", "菜单 Menu", "ContextMenu", 93, 0, KeyEvent.KEYCODE_MENU);
    b.add(CONTROL, "Fn", "Fn 功能修饰", "Fn", 0, 0, KeyEvent.KEYCODE_FUNCTION);
    b.add(CONTROL, "FnLock", "Fn 锁定", "FnLock", 0, 0, -1);

    b.add(NAVIGATION, "ArrowUp", "↑ 上", "ArrowUp", 38, 0, KeyEvent.KEYCODE_DPAD_UP);
    b.add(NAVIGATION, "ArrowDown", "↓ 下", "ArrowDown", 40, 0, KeyEvent.KEYCODE_DPAD_DOWN);
    b.add(NAVIGATION, "ArrowLeft", "← 左", "ArrowLeft", 37, 0, KeyEvent.KEYCODE_DPAD_LEFT);
    b.add(NAVIGATION, "ArrowRight", "→ 右", "ArrowRight", 39, 0, KeyEvent.KEYCODE_DPAD_RIGHT);
    b.add(NAVIGATION, "Insert", "Insert 插入", "Insert", 45, 0, KeyEvent.KEYCODE_INSERT);
    b.add(NAVIGATION, "Delete", "Delete 删除", "Delete", 46, 0, KeyEvent.KEYCODE_FORWARD_DEL);
    // KEYCODE_HOME means Android's launcher, not the PC Home key.
    b.add(NAVIGATION, "Home", "Home 行首", "Home", 36, 0, KeyEvent.KEYCODE_MOVE_HOME);
    b.add(NAVIGATION, "End", "End 行尾", "End", 35, 0, KeyEvent.KEYCODE_MOVE_END);
    b.add(NAVIGATION, "PageUp", "Page Up 上页", "PageUp", 33, 0, KeyEvent.KEYCODE_PAGE_UP);
    b.add(NAVIGATION, "PageDown", "Page Down 下页", "PageDown", 34, 0, KeyEvent.KEYCODE_PAGE_DOWN);

    for (int i = 0; i < 10; i++) {
      b.add(NUMPAD, "Numpad" + i, "小键盘 " + i, String.valueOf(i),
          96 + i, 3, KeyEvent.KEYCODE_NUMPAD_0 + i);
    }
    b.add(NUMPAD, "NumLock", "Num Lock 数字锁", "NumLock", 144, 3, KeyEvent.KEYCODE_NUM_LOCK);
    b.add(NUMPAD, "NumpadDivide", "小键盘 /", "/", 111, 3, KeyEvent.KEYCODE_NUMPAD_DIVIDE);
    b.add(NUMPAD, "NumpadMultiply", "小键盘 *", "*", 106, 3, KeyEvent.KEYCODE_NUMPAD_MULTIPLY);
    b.add(NUMPAD, "NumpadSubtract", "小键盘 -", "-", 109, 3, KeyEvent.KEYCODE_NUMPAD_SUBTRACT);
    b.add(NUMPAD, "NumpadAdd", "小键盘 +", "+", 107, 3, KeyEvent.KEYCODE_NUMPAD_ADD);
    b.add(NUMPAD, "NumpadDecimal", "小键盘 .", ".", 110, 3, KeyEvent.KEYCODE_NUMPAD_DOT);
    b.add(NUMPAD, "NumpadEnter", "小键盘回车", "Enter", 13, 3, KeyEvent.KEYCODE_NUMPAD_ENTER);
    b.add(NUMPAD, "NumpadEqual", "小键盘 =", "=", 187, 3, KeyEvent.KEYCODE_NUMPAD_EQUALS);
    b.add(NUMPAD, "NumpadComma", "小键盘 ,", ",", 108, 3, KeyEvent.KEYCODE_NUMPAD_COMMA);
    b.add(NUMPAD, "NumpadParenLeft", "小键盘 (", "(", 0, 3, KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN);
    b.add(NUMPAD, "NumpadParenRight", "小键盘 )", ")", 0, 3, KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN);
    b.add(NUMPAD, "NumpadBackspace", "小键盘退格", "Backspace", 8, 3, -1);
    b.add(NUMPAD, "NumpadClear", "小键盘清除", "Clear", 12, 3, -1);
    b.add(NUMPAD, "NumpadClearEntry", "小键盘清除输入", "Clear", 12, 3, -1);
    b.add(NUMPAD, "NumpadHash", "小键盘 #", "#", 0, 3, -1);
    b.add(NUMPAD, "NumpadStar", "电话小键盘 *", "*", 0, 3, -1);
    b.add(NUMPAD, "NumpadMemoryAdd", "小键盘记忆加", "MemoryAdd", 0, 3, -1);
    b.add(NUMPAD, "NumpadMemoryClear", "小键盘清除记忆", "MemoryClear", 0, 3, -1);
    b.add(NUMPAD, "NumpadMemoryRecall", "小键盘读取记忆", "MemoryRecall", 0, 3, -1);
    b.add(NUMPAD, "NumpadMemoryStore", "小键盘存储记忆", "MemoryStore", 0, 3, -1);
    b.add(NUMPAD, "NumpadMemorySubtract", "小键盘记忆减", "MemorySubtract", 0, 3, -1);

    for (int i = 1; i <= 24; i++) {
      b.add(FUNCTION, "F" + i, "F" + i, "F" + i, 111 + i, 0,
          i <= 12 ? KeyEvent.KEYCODE_F1 + i - 1 : -1);
    }
    b.add(FUNCTION, "PrintScreen", "Print 截屏", "PrintScreen", 44, 0, KeyEvent.KEYCODE_SYSRQ);
    b.add(FUNCTION, "ScrollLock", "Scroll 滚动锁", "ScrollLock", 145, 0, KeyEvent.KEYCODE_SCROLL_LOCK);
    b.add(FUNCTION, "Pause", "Pause 暂停", "Pause", 19, 0, KeyEvent.KEYCODE_BREAK);

    // IntlBackslash is the extra ISO key, not the ANSI Backslash key.
    b.add(INTERNATIONAL, "IntlBackslash", "ISO \\ / |", "\\", 226, 0, -1);
    b.add(INTERNATIONAL, "IntlRo", "日文 ろ", "\\", 226, 0, KeyEvent.KEYCODE_RO);
    b.add(INTERNATIONAL, "IntlYen", "日文 ¥ / |", "¥", 220, 0, KeyEvent.KEYCODE_YEN);
    b.add(INTERNATIONAL, "Convert", "変換 Convert", "Convert", 28, 0, KeyEvent.KEYCODE_HENKAN);
    b.add(INTERNATIONAL, "NonConvert", "無変換 NonConvert", "NonConvert", 29, 0, KeyEvent.KEYCODE_MUHENKAN);
    b.add(INTERNATIONAL, "KanaMode", "かな Kana", "KanaMode", 21, 0, KeyEvent.KEYCODE_KATAKANA_HIRAGANA);
    b.add(INTERNATIONAL, "Lang1", "韩文 Hangul", "HangulMode", 21, 0, -1);
    b.add(INTERNATIONAL, "Lang2", "汉字 Hanja", "HanjaMode", 25, 0, -1);
    b.add(INTERNATIONAL, "Lang3", "片假名 Katakana", "Katakana", 0, 0, -1);
    b.add(INTERNATIONAL, "Lang4", "平假名 Hiragana", "Hiragana", 0, 0, -1);
    b.add(INTERNATIONAL, "Lang5", "全角 / 半角", "ZenkakuHankaku", 0, 0, KeyEvent.KEYCODE_ZENKAKU_HANKAKU);

    b.add(MEDIA, "AudioVolumeMute", "静音", "AudioVolumeMute", 173, 0, KeyEvent.KEYCODE_VOLUME_MUTE);
    b.add(MEDIA, "AudioVolumeDown", "音量 -", "AudioVolumeDown", 174, 0, KeyEvent.KEYCODE_VOLUME_DOWN);
    b.add(MEDIA, "AudioVolumeUp", "音量 +", "AudioVolumeUp", 175, 0, KeyEvent.KEYCODE_VOLUME_UP);
    b.add(MEDIA, "MediaPlayPause", "播放 / 暂停", "MediaPlayPause", 179, 0, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    b.add(MEDIA, "MediaStop", "停止播放", "MediaStop", 178, 0, KeyEvent.KEYCODE_MEDIA_STOP);
    b.add(MEDIA, "MediaTrackNext", "下一曲", "MediaTrackNext", 176, 0, KeyEvent.KEYCODE_MEDIA_NEXT);
    b.add(MEDIA, "MediaTrackPrevious", "上一曲", "MediaTrackPrevious", 177, 0, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    b.add(MEDIA, "MediaSelect", "媒体播放器", "LaunchMediaPlayer", 181, 0, KeyEvent.KEYCODE_MUSIC);
    b.add(MEDIA, "MediaRecord", "录制", "MediaRecord", 0, 0, KeyEvent.KEYCODE_MEDIA_RECORD);
    b.add(MEDIA, "MediaRewind", "快退", "MediaRewind", 0, 0, KeyEvent.KEYCODE_MEDIA_REWIND);
    b.add(MEDIA, "MediaFastForward", "快进", "MediaFastForward", 0, 0, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
    b.add(MEDIA, "Eject", "弹出光盘", "Eject", 0, 0, KeyEvent.KEYCODE_MEDIA_EJECT);

    // Browser commands are DOM-only: Android Back/Home/Explorer/Search can leave the page.
    b.add(APPLICATION, "BrowserBack", "浏览器后退", "BrowserBack", 166, 0, -1);
    b.add(APPLICATION, "BrowserForward", "浏览器前进", "BrowserForward", 167, 0, -1);
    b.add(APPLICATION, "BrowserRefresh", "浏览器刷新", "BrowserRefresh", 168, 0, -1);
    b.add(APPLICATION, "BrowserStop", "停止加载", "BrowserStop", 169, 0, -1);
    b.add(APPLICATION, "BrowserSearch", "浏览器搜索", "BrowserSearch", 170, 0, -1);
    b.add(APPLICATION, "BrowserFavorites", "浏览器收藏", "BrowserFavorites", 171, 0, -1);
    b.add(APPLICATION, "BrowserHome", "浏览器主页", "BrowserHome", 172, 0, -1);
    b.add(APPLICATION, "LaunchMail", "邮件", "LaunchMail", 180, 0, KeyEvent.KEYCODE_ENVELOPE);
    b.add(APPLICATION, "LaunchApp1", "应用 1 / 我的电脑", "LaunchApplication1", 182, 0, -1);
    b.add(APPLICATION, "LaunchApp2", "应用 2 / 计算器", "LaunchApplication2", 183, 0, -1);

    b.add(EDITING, "Again", "重做 Again", "Again", 0, 0, -1);
    b.add(EDITING, "Undo", "撤销 Undo", "Undo", 0, 0, -1);
    b.add(EDITING, "Cut", "剪切 Cut", "Cut", 0, 0, KeyEvent.KEYCODE_CUT);
    b.add(EDITING, "Copy", "复制 Copy", "Copy", 0, 0, KeyEvent.KEYCODE_COPY);
    b.add(EDITING, "Paste", "粘贴 Paste", "Paste", 0, 0, KeyEvent.KEYCODE_PASTE);
    b.add(EDITING, "Find", "查找 Find", "Find", 0, 0, -1);
    b.add(EDITING, "Open", "打开 Open", "Open", 0, 0, -1);
    b.add(EDITING, "Props", "属性 Props", "Props", 0, 0, -1);
    b.add(EDITING, "Select", "选择 Select", "Select", 41, 0, -1);
    b.add(EDITING, "Help", "帮助 Help", "Help", 47, 0, KeyEvent.KEYCODE_HELP);

    b.add(DEVICE, "Power", "电源 Power", "Power", 0, 0, -1);
    b.add(DEVICE, "Sleep", "睡眠 Sleep", "Standby", 95, 0, -1);
    b.add(DEVICE, "WakeUp", "唤醒 Wake", "WakeUp", 0, 0, -1);

    BY_ID = Collections.unmodifiableMap(new LinkedHashMap<>(b.byId));
    KEYS = Collections.unmodifiableList(new ArrayList<>(b.byId.values()));
    Map<String, List<Key>> categories = new LinkedHashMap<>();
    for (Key key : KEYS) {
      List<Key> list = categories.get(key.category);
      if (list == null) {
        list = new ArrayList<>();
        categories.put(key.category, list);
      }
      list.add(key);
    }
    Map<String, List<Key>> immutableCategories = new LinkedHashMap<>();
    for (Map.Entry<String, List<Key>> entry : categories.entrySet()) {
      immutableCategories.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
    }
    BY_CATEGORY = Collections.unmodifiableMap(immutableCategories);
    CATEGORIES = categories.keySet().toArray(new String[0]);
  }

  private BrowserKeyboard() {}

  static Key find(String id) { return BY_ID.get(id); }

  static List<Key> keys() { return KEYS; }

  static String[] categories() { return CATEGORIES.clone(); }

  static List<Key> keysInCategory(String category) {
    List<Key> keys = BY_CATEGORY.get(category);
    return keys == null ? Collections.emptyList() : keys;
  }

  private static final class Builder {
    final Map<String, Key> byId = new LinkedHashMap<>();

    void add(String category, String code, String label, String key, int keyCode,
        int location, int androidCode) {
      add(new Key(code, label, category, key, code, keyCode, location, androidCode, 0));
    }

    void add(Key key) {
      if (byId.put(key.id, key) != null) throw new IllegalStateException("Duplicate key: " + key.id);
    }
  }
}
