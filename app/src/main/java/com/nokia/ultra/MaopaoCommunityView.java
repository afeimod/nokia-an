package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Calendar;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Screenshot-based, LCD-only rendition of the classic blue Maopao community interface.
 * Coordinates are 240x320 logical pixels; the handset owns display scaling.
 * Entries and their status come only from the host. There is no network, invented
 * catalogue, rating, download counter or simulated download progress here.
 * All public methods are called on the Android UI thread.
 */
public final class MaopaoCommunityView extends View {
  public interface Listener {
    void onImport();
    void onRun(String id);
    void onRemove(String id);
    void onExit();
    void onHelp();
    void onGraphicsSettings();
  }

  public static final class Entry {
    public final String id, title, detail;
    public final boolean installed, running;
    public Entry(String id, String title, String detail) {
      this(id, title, detail, true, false);
    }
    public Entry(String id, String title, String detail, boolean installed, boolean running) {
      this.id = id == null ? "" : id;
      this.title = title == null || title.trim().isEmpty() ? "未命名 MRP" : title;
      this.detail = detail == null ? "" : detail;
      this.installed = installed;
      this.running = installed && running;
    }
  }

  private static final int BLUE = 0xff204b71, INK = 0xff000000, WHITE = 0xffffffff;
  private static final int PALE = 0xffd0e2fa, LINE = 0xffffce32, MUTED = 0xff253956;
  private static final int LIST_TOP = 64, ROW_HEIGHT = 29, FOOTER_TOP = 296;
  private static final Entry[] EMPTY = new Entry[0];
  private static final String[] HOME_LABELS = {"我的应用", "植物僵尸", "跑跑卡丁", "冒泡网游",
      "QQ", "游戏中心", "冒泡书城", "狩猎传说", "斗地主"};
  private static final String[] HOME_ICONS = {"appbox", "pvz", "kart", "netgame", "qq", "gamepad", "book", "hunt", "landlord"};
  private static final String[] TABS = {"热门", "最新", "分类", "我的"};
  private static final String[] TAB_ICONS = {"tab-star", "tab-new", "tab-category", "tab-mine"};
  private static final String[] CATEGORIES = {"全部本地 MRP", "已安装应用", "正在运行", "导入 MRP 安装包"};
  private static final int MENU_TOP = 134, MENU_ROW_HEIGHT = 31, MENU_VISIBLE_ROWS = 5;
  private static final String[] MENU_LABELS = {"导入安装包", "我的应用", "游戏中心", "下载管理", "滤镜与分辨率", "使用帮助"};
  private final Listener listener;
  private final MaopaoCommunityPolicy navigation = new MaopaoCommunityPolicy();
  private final Paint paint = new Paint(0);
  private final RectF rect = new RectF();
  private final SparseBooleanArray held = new SparseBooleanArray();
  private final HashMap<String, Bitmap> artwork = new HashMap<>();
  private final HashMap<Character, Bitmap> glyphs = new HashMap<>();
  private byte[] font;
  private final Typeface regular = Typeface.create("monospace", Typeface.NORMAL);
  private final Typeface bold = Typeface.create("monospace", Typeface.BOLD);
  private Entry[] entries = EMPTY, visible = EMPTY;
  private String[] rowTitles = new String[0], rowDetails = new String[0];
  private Entry detail;
  private String detailTitle = "", detailText = "", shortcutTitle = "";
  private int detailAction, removeAction, touchHit = -1;
  private int categoryFilter;
  private boolean splash = true;
  private final long splashStarted = System.nanoTime();

  public MaopaoCommunityView(Context context, Listener listener) {
    super(context);
    if (listener == null) throw new IllegalArgumentException("Community listener is required");
    this.listener = listener;
    for (String name : new String[] {"appbox", "pvz", "kart", "netgame", "qq", "gamepad", "book", "hunt", "landlord",
        "package", "splash-mark", "header-logo", "title", "selection", "tab-star", "tab-new", "tab-category", "tab-mine",
        "tab-active", "list-frame", "row-active", "plus", "minus", "scroll-up", "scroll-down", "clock", "list-package"}) {
      try (InputStream stream = context.getAssets().open("maopao/" + name + ".png")) {
        Bitmap bitmap = BitmapFactory.decodeStream(stream);
        if (bitmap != null) artwork.put(name, bitmap);
      } catch (IOException ignored) { /* Missing art never blocks access to installed packages. */ }
    }
    try (InputStream stream = context.getAssets().open("mrp/fs/mythroad/system/gb16.uc2");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
      byte[] block = new byte[8192]; int count;
      while ((count = stream.read(block)) != -1) bytes.write(block, 0, count);
      if (bytes.size() == 65536 * 32) font = bytes.toByteArray();
    } catch (IOException ignored) { /* System text is a fallback for damaged assets only. */ }
    postDelayed(() -> { splash = false; invalidate(); }, 1500);
    paint.setAntiAlias(false);
    paint.setFilterBitmap(false);
    setFocusable(true);
    setFocusableInTouchMode(true);
    setContentDescription("冒泡社区，本地 MRP 应用；方向键选择，5或确认打开，左软键选择，右软键返回");
  }

  /** Snapshot the actual local catalogue; duplicate/empty IDs are ignored. No caller list is retained. */
  public void setEntries(List<Entry> value) {
    ArrayList<Entry> snapshot = new ArrayList<>();
    HashSet<String> ids = new HashSet<>();
    int installed = 0;
    if (value != null) for (Entry entry : value) {
      if (entry == null || entry.id.trim().isEmpty() || !ids.add(entry.id)) continue;
      snapshot.add(entry);
      if (entry.installed) installed++;
    }
    entries = snapshot.toArray(EMPTY);

    if (detail != null) {
      Entry replacement = find(detail.id);
      if (replacement == null) {
        detail = null;
        if (navigation.page == MaopaoCommunityPolicy.REMOVE) navigation.back();
        if (navigation.page == MaopaoCommunityPolicy.DETAIL) navigation.back();
      } else setDetail(replacement);
    }
    rebuildRows();
    invalidate();
  }

  /** Return true after stepping back inside the community; false at its home page. */
  public boolean back() {
    touchHit = -1;
    if (!navigation.back()) return false;
    rebuildRows(); invalidate(); return true;
  }

  /** Host sends one down and matching up. Android repeat downs do not trigger duplicate actions. */
  public boolean keyDown(int code) {
    int action = actionForKey(code);
    if (action == 0) return false;
    if (held.get(code)) return true;
    held.put(code, true);
    if (splash) { splash = false; invalidate(); return true; }
    if (action == 5 && code == KeyEvent.KEYCODE_SOFT_LEFT && navigation.page == MaopaoCommunityPolicy.HOME) {
      open(MaopaoCommunityPolicy.MENU); return true;
    }
    if (action == 6) { if (!back()) listener.onExit(); return true; }
    if (navigation.page == MaopaoCommunityPolicy.HOME) {
      if (action == 1) navigation.homeMove(0, -1);
      else if (action == 2) navigation.homeMove(0, 1);
      else if (action == 3) navigation.homeMove(-1, 0);
      else if (action == 4) navigation.homeMove(1, 0);
      else activateHome();
    } else if (navigation.page == MaopaoCommunityPolicy.DETAIL) {
      if (action <= 4) detailAction = 1 - detailAction;
      else activateDetail();
    } else if (navigation.page == MaopaoCommunityPolicy.REMOVE) {
      if (action <= 4) removeAction = 1 - removeAction;
      else activateRemove();
    } else if (navigation.page == MaopaoCommunityPolicy.ABOUT) {
      if (action == 5) listener.onHelp();
    } else if (navigation.page == MaopaoCommunityPolicy.MENU) {
      if (action == 1 || action == 2) moveMenu(action == 1 ? -1 : 1);
      else if (action == 5) activateMenu();
    } else if (navigation.page == MaopaoCommunityPolicy.NOT_INSTALLED) {
      if (action == 5) listener.onImport();
    } else if (navigation.page == MaopaoCommunityPolicy.DOWNLOADS) {
      if (action == 5) listener.onImport();
    } else {
      if ((action == 3 || action == 4) && navigation.page == MaopaoCommunityPolicy.CENTER) {
        navigation.selectTab(navigation.tab + (action == 3 ? -1 : 1));
        rebuildRows();
      } else if (action == 1 || action == 2) navigation.moveRow(action == 1 ? -1 : 1, rowCount());
      else if (action == 5) activateRow();
    }
    invalidate(); return true;
  }

  public boolean keyUp(int code) {
    if (actionForKey(code) == 0) return false;
    held.delete(code); return true;
  }

  private static int actionForKey(int code) {
    switch (code) {
      case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_2: return 1;
      case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_8: return 2;
      case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_4: return 3;
      case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_6: return 4;
      case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_NUMPAD_ENTER: case KeyEvent.KEYCODE_5: case KeyEvent.KEYCODE_SOFT_LEFT: return 5;
      case KeyEvent.KEYCODE_SOFT_RIGHT: case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_DEL: return 6;
      default: return 0;
    }
  }

  private Entry find(String id) {
    for (Entry entry : entries) if (entry.id.equals(id)) return entry;
    return null;
  }
  private void open(int page) {
    navigation.open(page); categoryFilter = 0; rebuildRows(); invalidate();
  }
  private void activateHome() {
    if (navigation.homeIndex == 0) { open(MaopaoCommunityPolicy.INSTALLED); return; }
    if (navigation.homeIndex == 5) { navigation.selectTab(0); open(MaopaoCommunityPolicy.CENTER); return; }
    shortcutTitle = HOME_LABELS[navigation.homeIndex];
    for (Entry entry : entries) {
      String title = entry.title.replace(" ", "");
      if (title.contains(shortcutTitle) || (navigation.homeIndex == 1 && title.contains("植物大战僵尸"))) {
        setDetail(entry); detailAction = removeAction = 0; navigation.detail(); invalidate(); return;
      }
    }
    open(MaopaoCommunityPolicy.NOT_INSTALLED);
  }
  // The popup keeps its original five-row frame; the full-page lists use eight.
  private void moveMenu(int delta) {
    selectMenuRow((navigation.row + delta + MENU_LABELS.length) % MENU_LABELS.length);
  }
  private void selectMenuRow(int index) {
    navigation.row = Math.max(0, Math.min(index, MENU_LABELS.length - 1));
    revealMenuRow();
  }
  private void scrollMenu(int delta) {
    selectMenuRow(delta < 0 ? navigation.firstRow - 1 : navigation.firstRow + MENU_VISIBLE_ROWS);
  }
  private void revealMenuRow() {
    navigation.firstRow = Math.max(0, Math.min(navigation.firstRow, Math.max(0, MENU_LABELS.length - MENU_VISIBLE_ROWS)));
    if (navigation.row < navigation.firstRow) navigation.firstRow = navigation.row;
    if (navigation.row >= navigation.firstRow + MENU_VISIBLE_ROWS)
      navigation.firstRow = navigation.row - MENU_VISIBLE_ROWS + 1;
  }
  private void activateMenu() {
    switch (navigation.row) {
      case 0: listener.onImport(); break;
      case 1: open(MaopaoCommunityPolicy.INSTALLED); break;
      case 2: navigation.selectTab(0); open(MaopaoCommunityPolicy.CENTER); break;
      case 3: open(MaopaoCommunityPolicy.DOWNLOADS); break;
      case 4: listener.onGraphicsSettings(); break;
      case 5: listener.onHelp(); break;
      default: break;
    }
  }
  private boolean categories() {
    return navigation.page == MaopaoCommunityPolicy.CENTER && navigation.tab == 2;
  }
  private int rowCount() { return categories() ? CATEGORIES.length : visible.length + 1; }
  private void rebuildRows() {
    ArrayList<Entry> result = new ArrayList<>();
    for (Entry entry : entries) {
      if (navigation.page == MaopaoCommunityPolicy.RECENT && !entry.running) continue;
      if (categoryFilter == 1 && !entry.installed) continue;
      if (categoryFilter == 2 && !entry.running) continue;
      if (navigation.page == MaopaoCommunityPolicy.CENTER && navigation.tab == 3 && !entry.installed) continue;
      result.add(entry);
    }
    visible = result.toArray(EMPTY);
    rowTitles = new String[visible.length]; rowDetails = new String[visible.length];
    for (int i = 0; i < visible.length; i++) {
      rowTitles[i] = fitted(visible[i].title, 181, 16, false);
      String description = visible[i].detail.trim().isEmpty() ? "本地 MRP 应用" : visible[i].detail;
      rowDetails[i] = fitted(description, 164, 10, false);
    }

    if (navigation.page == MaopaoCommunityPolicy.MENU) selectMenuRow(navigation.row);
    else navigation.clamp(rowCount());
  }
  private void activateRow() {
    if (categories()) {
      if (navigation.row == 3) { listener.onImport(); return; }
      categoryFilter = navigation.row;
      navigation.open(MaopaoCommunityPolicy.INSTALLED);
      rebuildRows(); return;
    }
    if (navigation.row >= visible.length) { listener.onImport(); return; }
    setDetail(visible[navigation.row]);
    detailAction = removeAction = 0;
    navigation.detail();
  }
  private void setDetail(Entry value) {
    detail = value;
    detailTitle = fitted(value.title, 204, 17, true);
    detailText = fitted(value.detail.trim().isEmpty() ? "本地 MRP 应用" : value.detail, 208, 12, false);
  }
  private void activateDetail() {
    if (detail == null) { back(); return; }
    if (detailAction == 1) {
      removeAction = 1; navigation.confirmRemove();
    } else if (detail.installed) listener.onRun(detail.id);
    else listener.onImport();
  }
  private void activateRemove() {
    if (removeAction == 0 && detail != null) {
      String id = detail.id;
      // The host owns deletion, errors and refresh. Keep the entry until setEntries confirms it.
      navigation.back(); listener.onRemove(id);
    } else navigation.back();
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int saved = canvas.save();
    canvas.scale(getWidth() / 240f, getHeight() / 320f);
    canvas.drawColor(WHITE);
    if (splash) {
      canvas.drawColor(0xff000000);
      image(canvas, "splash-mark", 75, 60, 165, 150);
      text(canvas, "正在加载数据", 120, 297, 16, WHITE, false, Paint.Align.CENTER);
      int dots = (int) ((System.nanoTime() - splashStarted) / 180000000L % 4);
      for (int dot = 0; dot < dots; dot++) fill(canvas, 170 + dot * 5, 293, 172 + dot * 5, 295, WHITE);
      canvas.restoreToCount(saved);
      postInvalidateDelayed(120);
      return;
    }
    if (navigation.page == MaopaoCommunityPolicy.HOME) drawHome(canvas);
    else if (navigation.page == MaopaoCommunityPolicy.ABOUT) drawAbout(canvas);
    else if (navigation.page == MaopaoCommunityPolicy.DOWNLOADS) drawDownloads(canvas);
    else if (navigation.page == MaopaoCommunityPolicy.DETAIL || navigation.page == MaopaoCommunityPolicy.REMOVE)
      drawDetail(canvas);
    else if (navigation.page == MaopaoCommunityPolicy.NOT_INSTALLED) drawShortcut(canvas);
    else if (navigation.page == MaopaoCommunityPolicy.MENU) drawMenu(canvas);
    else drawList(canvas);
    drawHeader(canvas);
    drawFooter(canvas);
    canvas.restoreToCount(saved);
    postInvalidateDelayed(1000);
  }

  private void drawHeader(Canvas canvas) {
    gradient(canvas, 0, 0, 240, 24, 0xff66666d, 0xff00000b, 0xff001c89);
    image(canvas, "header-logo", 0, 0, 30, 24);
    image(canvas, "title", 30, 2, 176, 22);
  }
  private void drawHome(Canvas canvas) {
    fill(canvas, 0, 24, 232, FOOTER_TOP, 0xff244c70);
    for (int i = 0; i < HOME_LABELS.length; i++) {
      int x = 45 + (i % 3) * 70, y = 50 + (i / 3) * 82;
      if (i == navigation.homeIndex) image(canvas, "selection", x - 30, y - 6, x + 30, y + 65);
      image(canvas, HOME_ICONS[i], x - 24, y, x + 24, y + 46);
      text(canvas, HOME_LABELS[i], x, y + 59, 12, WHITE, false, Paint.Align.CENTER);
    }
    scrollbar(canvas, 0, 1, 1, 24, FOOTER_TOP);
  }
  private void drawTabs(Canvas canvas) {
    fill(canvas, 0, 24, 240, 64, 0xff000000);
    for (int i = 0; i < 4; i++) {
      int x = 28 + i * 58;
      if (navigation.tab == i) image(canvas, "tab-active", x - 23, 25, x + 23, 64);
      else gradient(canvas, i * 58 + 56, 27, i * 58 + 58, 62, 0xff02060a, 0xff153873, 0xff000000);
      image(canvas, TAB_ICONS[i], x - 9, 28, x + 9, 44);
      text(canvas, TABS[i], x, 56, 12, WHITE, false, Paint.Align.CENTER);
    }
  }
  private void drawList(Canvas canvas) {
    fill(canvas, 0, 24, 240, FOOTER_TOP, 0xff000000);
    drawTabs(canvas);
    int count = rowCount();
    fill(canvas, 0, LIST_TOP, 222, FOOTER_TOP, 0xfff1f1ff);
    for (int slot = 0; slot < MaopaoCommunityPolicy.VISIBLE_ROWS; slot++) {
      int index = navigation.firstRow + slot, y = LIST_TOP + slot * ROW_HEIGHT;
      fill(canvas, 2, y, 221, y + ROW_HEIGHT, slot % 2 == 0 ? 0xfff1f1ff : 0xffcfe2fb);
      if (index >= count) continue;
      boolean selected = index == navigation.row;
      if (selected) {
        gradient(canvas, 2, y, 222, y + ROW_HEIGHT, 0xffffad22, 0xfffff2a4, 0xffffc913);
        border(canvas, 2, y, 222, y + ROW_HEIGHT, 0xffe78d18);
      }
      image(canvas, "list-package", 8, y + 3, 47, y + 26);
      String title = categories() ? CATEGORIES[index] : index == visible.length ? "导入 MRP 安装包" : rowTitles[index];
      text(canvas, title, 50, y + 22, 16, INK, false);
    }
    image(canvas, "list-frame", 0, LIST_TOP, 223, FOOTER_TOP);
    scrollbar(canvas, navigation.firstRow, count, MaopaoCommunityPolicy.VISIBLE_ROWS, LIST_TOP, FOOTER_TOP);
  }
  private void drawDownloads(Canvas canvas) {
    int tab = navigation.tab;
    navigation.tab = 3; drawTabs(canvas); navigation.tab = tab;
    fill(canvas, 0, 64, 240, FOOTER_TOP, 0xffcedff7);
    image(canvas, "row-active", 0, 64, 240, 93);
    image(canvas, "minus", 5, 70, 22, 87);
    text(canvas, "下载中(0)", 24, 85, 16, INK, false);
    text(canvas, "本机无下载任务", 12, 116, 14, INK, false);
    gradient(canvas, 0, 150, 240, 177, 0xffc8dcf6, 0xff88b5ed, 0xff7caceb);
    image(canvas, "plus", 5, 155, 22, 172);
    text(canvas, "已下载(0)", 24, 171, 16, INK, false);
    button(canvas, "导入本地 MRP", 32, 224, 208, 257, true);
  }
  private void drawShortcut(Canvas canvas) {
    fill(canvas, 0, 24, 240, FOOTER_TOP, 0xff244c70);
    image(canvas, HOME_ICONS[navigation.homeIndex], 96, 67, 144, 113);
    text(canvas, shortcutTitle, 120, 142, 16, WHITE, false, Paint.Align.CENTER);
    text(canvas, "本机未安装", 120, 175, 16, WHITE, false, Paint.Align.CENTER);
    text(canvas, "请导入对应 MRP 安装包", 120, 197, 12, WHITE, false, Paint.Align.CENTER);
    button(canvas, "导入安装包", 32, 224, 208, 257, true);
  }
  private void drawMenu(Canvas canvas) {
    drawHome(canvas);
    fill(canvas, 3, 132, 163, 292, 0xffe6efff);
    border(canvas, 3, 132, 163, 292, 0xffffc825);
    for (int slot = 0; slot < MENU_VISIBLE_ROWS; slot++) {
      int index = navigation.firstRow + slot, y = MENU_TOP + slot * MENU_ROW_HEIGHT;
      if (index >= MENU_LABELS.length) break;
      if (navigation.row == index) fill(canvas, 5, y, 161, y + MENU_ROW_HEIGHT - 1, 0xffffd638);
      text(canvas, MENU_LABELS[index], 12, y + 22, 16, INK, false);
    }
    if (navigation.firstRow > 0) image(canvas, "scroll-up", 149, 135, 157, 145);
    if (navigation.firstRow + MENU_VISIBLE_ROWS < MENU_LABELS.length)
      image(canvas, "scroll-down", 149, 277, 157, 287);
  }
  private void drawAbout(Canvas canvas) {
    subhead(canvas, "关于冒泡社区");
    image(canvas, "header-logo", 96, 72, 144, 112);
    text(canvas, "冒泡社区 · 本地 MRP", 120, 147, 16, INK, false, Paint.Align.CENTER);
    text(canvas, "安装、运行本机 MRP 应用", 120, 185, 12, INK, false, Paint.Align.CENTER);
    button(canvas, "按键与使用帮助", 32, 244, 208, 277, true);
  }
  private void scrollbar(Canvas canvas, int first, int count, int shown, int top, int bottom) {
    fill(canvas, 232, top, 240, bottom, 0xff000000);
    image(canvas, "scroll-up", 232, top + 5, 240, top + 15);
    image(canvas, "scroll-down", 232, bottom - 15, 240, bottom - 5);
    int start = top + 20, end = bottom - 20;
    float length = Math.max(12, (end - start) * Math.min(1f, shown / (float) Math.max(1, count)));
    float offset = count <= shown ? 0 : (end - start - length) * first / (count - shown);
    fill(canvas, 232, start + offset, 240, start + offset + length, 0xff63738b);
  }
  private void drawDetail(Canvas canvas) {
    subhead(canvas, navigation.page == MaopaoCommunityPolicy.REMOVE ? "删除应用" : "应用详情");
    if (detail == null) return;
    drawIcon(canvas, 3, 98, 69, 44);
    text(canvas, detailTitle, 120, 137, 17, INK, true, Paint.Align.CENTER);
    text(canvas, detailText, 120, 160, 12, MUTED, false, Paint.Align.CENTER);
    text(canvas, detail.running ? "状态：正在运行" : detail.installed ? "状态：已安装到本机" : "状态：待安装",
        120, 184, 12, BLUE, false, Paint.Align.CENTER);
    if (navigation.page == MaopaoCommunityPolicy.REMOVE) {
      text(canvas, "确认删除此本地应用？", 120, 213, 13, INK, true, Paint.Align.CENTER);
      button(canvas, "确认删除", 15, 232, 113, 266, removeAction == 0);
      button(canvas, "取消", 127, 232, 225, 266, removeAction == 1);
    } else {
      button(canvas, detail.installed ? detail.running ? "返回运行" : "启动应用" : "导入安装包",
          24, 209, 216, 241, detailAction == 0);
      button(canvas, "删除本地应用", 24, 249, 216, 281, detailAction == 1);
    }
  }
  private void subhead(Canvas canvas, String value) {
    fill(canvas, 0, 24, 240, 61, 0xffd0e2fa);
    text(canvas, value, 9, 50, 16, INK, false);
  }
  private void drawFooter(Canvas canvas) {
    gradient(canvas, 0, FOOTER_TOP, 240, 320, 0xff000000, 0xff000719, 0xff00008b);
    text(canvas, "菜单", 3, 314, 16, WHITE, false);
    Calendar now = Calendar.getInstance();
    String clock = String.format(java.util.Locale.ROOT, "%02d:%02d", now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
    image(canvas, "clock", 88, 298, 108, 319);
    text(canvas, clock, 110, 314, 16, WHITE, false);
    text(canvas, navigation.page == MaopaoCommunityPolicy.HOME ? "退出" : "返回", 237, 314,
        16, WHITE, false, Paint.Align.RIGHT);
  }
  private void button(Canvas canvas, String value, float left, float top, float right, float bottom, boolean selected) {
    fill(canvas, left, top, right, bottom, selected ? 0xffd3eaff : 0xfff0f6fc);
    border(canvas, left, top, right, bottom, selected ? 0xff2486db : LINE);
    text(canvas, value, (left + right) / 2, (top + bottom) / 2 + 4, 13, BLUE, selected, Paint.Align.CENTER);
  }

  private void drawIcon(Canvas canvas, int kind, float x, float y, float size) {
    image(canvas, kind == 4 ? "appbox" : "package", x, y, x + size, y + size);
  }
  private void image(Canvas canvas, String name, float left, float top, float right, float bottom) {
    Bitmap bitmap = artwork.get(name);
    if (bitmap == null) return;
    rect.set(left, top, right, bottom);
    canvas.drawBitmap(bitmap, null, rect, paint);
  }
  private void gradient(Canvas canvas, float left, float top, float right, float bottom, int a, int b, int c) {
    paint.setShader(new LinearGradient(0, top, 0, bottom, new int[] {a,b,c}, null, Shader.TileMode.CLAMP));
    canvas.drawRect(left, top, right, bottom, paint); paint.setShader(null);
  }
  private float textWidth(String value, float size) {
    float width = 0;
    for (int i = 0; i < value.length(); i++) width += value.charAt(i) < 128 ? size / 2 : size;
    return width;
  }
  private String fitted(String value, float width, float size, boolean strong) {
    String line = value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
    if (textWidth(line, size) <= width) return line;
    int count = 0;
    while (count < line.length() && textWidth(line.substring(0, count + 1) + "…", size) <= width) count++;
    return line.substring(0, count) + "…";
  }
  private void fill(Canvas canvas, float left, float top, float right, float bottom, int color) {
    paint.setColor(color); paint.setStyle(Paint.Style.FILL); canvas.drawRect(left, top, right, bottom, paint);
  }
  private void border(Canvas canvas, float left, float top, float right, float bottom, int color) {
    paint.setColor(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1);
    canvas.drawRect(left + .5f, top + .5f, right - .5f, bottom - .5f, paint); paint.setStyle(Paint.Style.FILL);
  }
  private void configure(float size, int color, boolean strong, Paint.Align align) {
    paint.setTypeface(strong ? bold : regular); paint.setTextSize(size); paint.setTextAlign(align);
    paint.setStyle(Paint.Style.FILL); paint.setColor(color);
  }
  private void text(Canvas canvas, String value, float x, float y, float size, int color, boolean strong) {
    text(canvas, value, x, y, size, color, strong, Paint.Align.LEFT);
  }
  private void text(Canvas canvas, String value, float x, float y, float size, int color, boolean strong, Paint.Align align) {
    configure(size, color, strong, align);
    if (font == null) { canvas.drawText(value, x, y, paint); return; }
    float width = textWidth(value, size);
    if (align == Paint.Align.CENTER) x -= width / 2;
    else if (align == Paint.Align.RIGHT) x -= width;
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      Bitmap bitmap = glyphs.get(ch);
      if (bitmap == null) {
        int[] pixels = new int[256];
        for (int row = 0; row < 16; row++) for (int column = 0; column < 16; column++) {
          int offset = ch * 32 + row * 2 + column / 8;
          if ((font[offset] & (128 >> (column % 8))) != 0) pixels[row * 16 + column] = WHITE;
        }
        bitmap = Bitmap.createBitmap(pixels, 16, 16, Bitmap.Config.ARGB_8888);
        glyphs.put(ch, bitmap);
      }
      // The original font stores ASCII in the left half of each 16-pixel cell.
      int cell = ch < 128 ? 8 : 16;
      rect.set(x, y - size, x + cell * size / 16, y);
      paint.setColor(color);
      // Glyph alpha is shared; use a color filter so text keeps each page's original ink.
      paint.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
      canvas.drawBitmap(bitmap, new Rect(0, 0, cell, 16), rect, paint);
      paint.setColorFilter(null);
      x += cell * size / 16;
    }
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (splash) { if (action == MotionEvent.ACTION_UP) { splash = false; invalidate(); } return true; }
    if (getWidth() <= 0 || getHeight() <= 0) return false;
    int hit = hit(event.getX() * 240f / getWidth(), event.getY() * 320f / getHeight());
    if (action == MotionEvent.ACTION_DOWN) { touchHit = hit; return hit >= 0; }
    if (action == MotionEvent.ACTION_CANCEL) { touchHit = -1; return true; }
    if (action == MotionEvent.ACTION_MOVE) { if (hit != touchHit) touchHit = -1; return true; }
    if (action != MotionEvent.ACTION_UP) return touchHit >= 0;
    int pressed = touchHit; touchHit = -1;
    if (pressed < 0 || pressed != hit) return true;
    performClick();
    if (hit == 400) { keyDown(KeyEvent.KEYCODE_SOFT_LEFT); keyUp(KeyEvent.KEYCODE_SOFT_LEFT); }
    else if (hit == 401) { if (!back()) listener.onExit(); }
    else if (hit >= 100 && hit < 109) { navigation.selectHome(hit - 100); activateHome(); }
    else if (hit >= 200 && hit < 204) { navigation.selectTab(hit - 200); rebuildRows(); }
    else if (hit >= 300 && hit < 308) {
      navigation.selectRow(navigation.firstRow + hit - 300, rowCount()); activateRow();
    } else if (hit == 500 || hit == 501) { detailAction = hit - 500; activateDetail(); }
    else if (hit == 600 || hit == 601) { removeAction = hit - 600; activateRemove(); }
    else if (hit >= 800 && hit < 800 + MENU_LABELS.length) {
      selectMenuRow(hit - 800); activateMenu();
    } else if (hit == 900 || hit == 901) scrollMenu(hit == 900 ? -1 : 1);
    else if (hit == 700) listener.onImport();
    else if (hit == 701) listener.onHelp();
    invalidate(); return true;
  }
  private int hit(float x, float y) {
    if (x < 0 || x >= 240 || y < 0 || y >= 320) return -1;
    if (y >= FOOTER_TOP) return x < 80 ? 400 : x >= 160 ? 401 : -1;
    if (navigation.page == MaopaoCommunityPolicy.HOME) {
      if (y < 44 || y >= 290 || x >= 220) return -1;
      int column = Math.max(0, Math.min(2, ((int) x - 10) / 70)), row = ((int) y - 44) / 82;
      return row < 3 ? 100 + row * 3 + column : -1;
    }
    if ((navigation.page == MaopaoCommunityPolicy.CENTER || navigation.page == MaopaoCommunityPolicy.INSTALLED || navigation.page == MaopaoCommunityPolicy.RECENT) && y >= 24 && y < 64) return 200 + (int) x / 60;
    if (navigation.page == MaopaoCommunityPolicy.MENU) {
      if (x < 3 || x > 163 || y < MENU_TOP || y >= MENU_TOP + MENU_VISIBLE_ROWS * MENU_ROW_HEIGHT) return -1;
      if (x >= 145 && x <= 161) {
        if (y < 150 && navigation.firstRow > 0) return 900;
        if (y >= 273 && navigation.firstRow + MENU_VISIBLE_ROWS < MENU_LABELS.length) return 901;
      }
      int index = navigation.firstRow + ((int) y - MENU_TOP) / MENU_ROW_HEIGHT;
      return index < MENU_LABELS.length ? 800 + index : -1;
    }
    if (navigation.page == MaopaoCommunityPolicy.NOT_INSTALLED || navigation.page == MaopaoCommunityPolicy.DOWNLOADS)
      return x >= 32 && x <= 208 && y >= 224 && y <= 257 ? 700 : -1;
    if (navigation.page == MaopaoCommunityPolicy.ABOUT)
      return x >= 32 && x <= 208 && y >= 244 && y <= 277 ? 701 : -1;
    if (navigation.page == MaopaoCommunityPolicy.DETAIL) {
      if (x < 24 || x > 216) return -1;
      return y >= 209 && y <= 241 ? 500 : y >= 249 && y <= 281 ? 501 : -1;
    }
    if (navigation.page == MaopaoCommunityPolicy.REMOVE) {
      if (y < 232 || y > 266) return -1;
      return x >= 15 && x <= 113 ? 600 : x >= 127 && x <= 225 ? 601 : -1;
    }
    if (y >= LIST_TOP && y < LIST_TOP + ROW_HEIGHT * MaopaoCommunityPolicy.VISIBLE_ROWS) {
      int slot = ((int) y - LIST_TOP) / ROW_HEIGHT;
      return navigation.firstRow + slot < rowCount() ? 300 + slot : -1;
    }
    return -1;
  }
  @Override public boolean performClick() { super.performClick(); return true; }
  @Override protected void onDetachedFromWindow() { held.clear(); touchHit = -1; super.onDetachedFromWindow(); }
}
