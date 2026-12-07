package com.nokia.ultra;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * Independent N-Gage QD / S60v1 LCD. All coordinates are 176 x 208 logical pixels.
 * The host supplies the real catalogue and status, and owns all feature routing.
 * System entries should be supplied in this order: arena, contacts, calendar,
 * phone, messages, web, extras, tools; append only genuinely installed QD games.
 * This View never creates installed games or displays an S60v3 feature page.
 * Public methods, including drawChrome, are UI-thread methods.
 */
public final class QdShellView extends View {
  public static final int LOGICAL_WIDTH = 176, LOGICAL_HEIGHT = 208;
  public static final int CONTENT_TOP = 44, CONTENT_BOTTOM = 191;
  public static final String ARENA = "arena", CONTACTS = "contacts", CALENDAR = "calendar",
      PHONE = "phone", MESSAGES = "messages", WEB = "web", EXTRAS = "extras", TOOLS = "tools";

  public interface Listener {
    /** Open the host-owned system feature or actual installed game's stable key. */
    void onOpen(String key);
    /** Show host-owned options for the selection; null when the menu is empty. */
    void onOptions(String selectedKey);
    /** Host owns navigation back from the current folder/root menu. */
    void onExit();
  }

  public static final class Entry {
    public final String title, key;
    public final Bitmap icon;
    /** Icons are borrowed, never mutated/recycled; null uses original vector artwork. */
    public Entry(String title, String key, Bitmap icon) {
      this.title = title == null ? "" : title;
      this.key = key == null ? "" : key.trim();
      this.icon = icon;
    }
  }

  private static final int INK = 0xff302737, CHROME = 0xffd5cfe9, BODY = 0xffcdc7e0;
  private final Listener listener;
  private final QdShellPolicy navigation = new QdShellPolicy();
  private final Paint paint = new Paint(0);
  private final RectF bounds = new RectF();
  private final Path path = new Path();
  private final HashSet<String> held = new HashSet<>();
  private final HashMap<Character, Bitmap> glyphs = new HashMap<>();
  private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
  private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
  private final Bitmap wallpaper;
  private byte[] font;
  private Entry[] entries = new Entry[0];
  private String time = "", date = "", operator = "", folderTitle = "功能表";
  private int signalBars = -1, batteryBars = -1;
  private int touchTarget = -1;
  private String touchKey;
  private float touchStartY, scrollY;
  private boolean touchCancelled, touchGesture, firstCatalogue = true;

  public QdShellView(Context context, Listener listener) {
    super(context);
    if (listener == null) throw new IllegalArgumentException("QD listener is required");
    this.listener = listener;
    wallpaper = makeWallpaper();
    // Reuse the project's existing 16-pixel Chinese bitmap font, not screenshot text.
    try (InputStream stream = context.getAssets().open("mrp/fs/mythroad/system/gb16.uc2");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
      byte[] block = new byte[8192]; int count;
      while ((count = stream.read(block)) != -1) bytes.write(block, 0, count);
      if (bytes.size() == 65536 * 32) font = bytes.toByteArray();
    } catch (IOException ignored) { /* Android's font is a readable asset fallback. */ }
    paint.setAntiAlias(false);
    paint.setFilterBitmap(false);
    setFocusable(true);
    setFocusableInTouchMode(true);
    setContentDescription("N-Gage QD，方向键选择功能，确认打开，菜单键切换待机和功能表");
  }

  /** Snapshot a complete ordered catalogue. Empty/duplicate keys and null entries are ignored. */
  public void setEntries(List<Entry> value) {
    String selected = getSelectedKey();
    ArrayList<Entry> snapshot = new ArrayList<>();
    HashSet<String> keys = new HashSet<>();
    if (value != null) for (Entry entry : value) {
      if (entry != null && !entry.key.isEmpty() && keys.add(entry.key)) snapshot.add(entry);
    }
    entries = snapshot.toArray(new Entry[0]);
    navigation.setCount(entries.length);
    if (firstCatalogue && entries.length > 0) {
      navigation.select(Math.min(1, entries.length - 1));
      firstCatalogue = false;
    }
    if (selected != null) for (int i = 0; i < entries.length; i++) {
      if (selected.equals(entries[i].key)) { navigation.select(i); break; }
    }
    cancelTouch();
    invalidate();
  }

  /** Host-formatted strings; bars are 0..7 or -1 for unknown. No status is invented. */
  public void setStatus(String time, String date, String operator, int signalBars, int batteryBars) {
    this.time = clean(time); this.date = clean(date); this.operator = clean(operator);
    this.signalBars = QdShellPolicy.bars(signalBars);
    this.batteryBars = QdShellPolicy.bars(batteryBars);
    invalidate();
  }

  public void showStandby() { navigation.showStandby(); cancelTouch(); invalidate(); }
  public void showMenu() { showFolder("功能表"); }
  /** Reuse the same S60v1 grid for a host-owned subfolder without changing routing. */
  public void showFolder(String title) {
    folderTitle = clean(title); navigation.showMenu(); cancelTouch(); invalidate();
  }
  public boolean isMenuVisible() { return navigation.menu; }
  public String getSelectedKey() { return entries.length == 0 ? null : entries[navigation.selected].key; }
  public int getSelectedIndex() { return entries.length == 0 ? -1 : navigation.selected; }
  public int getFirstVisibleRow() { return navigation.firstRow; }
  /** Restore an existing host key; unknown keys leave the current selection unchanged. */
  public boolean selectKey(String key) {
    for (int i = 0; i < entries.length; i++) if (entries[i].key.equals(key)) {
      navigation.select(i); cancelTouch(); invalidate(); return true;
    }
    return false;
  }

  /**
   * Feed one down and matching up: UP/DOWN/LEFT/RIGHT/CENTER/SOFT_LEFT/SOFT_RIGHT/MENU.
   * Repeated downs are consumed once per press. Unknown keys return false.
   * Standby softkeys open contacts/messages, CENTER opens the menu. Menu left
   * softkey requests options, CENTER opens the selected real entry, right/MENU
   * requests host navigation back without changing the current folder.
   */
  public boolean handleKey(String key, boolean down) {
    if (!knownKey(key)) return false;
    if (!down) { held.remove(key); return true; }
    if (!held.add(key)) return true;
    cancelTouch();
    if ("MENU".equals(key)) {
      if (navigation.menu) listener.onExit(); else showMenu();
    } else if (!navigation.menu) {
      if ("SOFT_LEFT".equals(key)) listener.onOpen(CONTACTS);
      else if ("SOFT_RIGHT".equals(key)) listener.onOpen(MESSAGES);
      else if ("CENTER".equals(key)) showMenu();
    } else if ("SOFT_LEFT".equals(key)) listener.onOptions(getSelectedKey());
    else if ("SOFT_RIGHT".equals(key)) listener.onExit();
    else if ("CENTER".equals(key)) openSelection();
    else if ("UP".equals(key)) navigation.move(0, -1);
    else if ("DOWN".equals(key)) navigation.move(0, 1);
    else if ("LEFT".equals(key)) navigation.move(-1, 0);
    else if ("RIGHT".equals(key)) navigation.move(1, 0);
    invalidate(); return true;
  }

  /** Clear held keys when the host changes LCD ownership or loses input focus. */
  public void cancelInput() { held.clear(); cancelTouch(); invalidate(); }
  @Override protected void onDetachedFromWindow() { cancelInput(); super.onDetachedFromWindow(); }
  @Override public boolean onKeyDown(int code, KeyEvent event) {
    String key = androidKey(code);
    return key == null ? super.onKeyDown(code, event) : handleKey(key, true);
  }
  @Override public boolean onKeyUp(int code, KeyEvent event) {
    String key = androidKey(code);
    return key == null ? super.onKeyUp(code, event) : handleKey(key, false);
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    canvas.drawColor(0xff19131e);
    float scale = scale();
    if (scale <= 0) return;
    int save = canvas.save();
    canvas.translate((getWidth() - LOGICAL_WIDTH * scale) / 2f,
        (getHeight() - LOGICAL_HEIGHT * scale) / 2f);
    canvas.scale(scale, scale);
    if (navigation.menu) {
      drawChrome(canvas, folderTitle, "选项", "退出");
      drawGrid(canvas);
    } else drawStandby(canvas);
    canvas.restoreToCount(save);
  }

  /**
   * Shared QD chrome for independent feature Views. Canvas must already use
   * 176x208 coordinates. Clears the LCD, paints header/status/footer, and leaves
   * [0,CONTENT_TOP,176,CONTENT_BOTTOM) for the host's QD content. It never draws
   * an S60v3 screen or routes a feature. Call before drawing feature content.
   */
  public void drawChrome(Canvas canvas, String title, String leftSoftkey, String rightSoftkey) {
    fill(canvas, 0, 0, 176, 208, BODY);
    gradient(canvas, 0, 0, 176, 30, 0xffe2ddf2, 0xffcec6e2);
    drawHeaderMark(canvas);
    text(canvas, fitted(clean(title), 103, 15), 57, 23, 15, INK, false, Paint.Align.LEFT);
    drawUpload(canvas, 168, 12);
    drawStatusStrip(canvas, 30);
    drawFooter(canvas, clean(leftSoftkey), clean(rightSoftkey), false);
  }

  private void drawStandby(Canvas canvas) {
    fill(canvas, 0, 0, 176, 208, CHROME);
    gradient(canvas, 0, 0, 176, 31, 0xffe2def3, 0xffd8d1eb);
    text(canvas, fitted(time, 133, 16), 25, 29, 16, 0xff15101d, true, Paint.Align.LEFT);
    drawBattery(canvas, 166, 2, batteryBars);
    drawStatusStrip(canvas, 31);
    text(canvas, fitted(date, 116, 11), 136, 44, 11, 0xfff8f5ff, false, Paint.Align.RIGHT);
    gradient(canvas, 0, 46, 176, 59, 0xffeee8f3, 0xffc5bbd8);
    text(canvas, fitted(operator, 165, 11), 172, 58, 11, INK, false, Paint.Align.RIGHT);
    bounds.set(3, 60, 174, 191);
    canvas.drawBitmap(wallpaper, null, bounds, paint);
    border(canvas, 2, 59, 175, 192, 0xfff4edff);
    drawWordmark(canvas, 12, 120);
    drawFooter(canvas, "名片夹", "信息", true);
  }

  private void drawStatusStrip(Canvas canvas, int top) {
    fill(canvas, 0, top, 176, top + 15, 0xffe8e4f2);
    fill(canvas, 1, top + 1, 58, top + 14, 0xffbab3ce);
    gradient(canvas, 59, top + 1, 172, top + 14, 0xff5d526d, 0xff22172d);
    // A narrow original maroon motif follows the old active-app strip.
    fill(canvas, 59, top + 11, 172, top + 13, 0xff603841);
    fill(canvas, 59, top + 12, 172, top + 13, 0xffa16c6a);
    drawSignal(canvas, 4, top + 2, signalBars);
    if (navigation.menu) drawBattery(canvas, 166, top + 2, batteryBars, true);
  }

  private void drawFooter(Canvas canvas, String left, String right, boolean standby) {
    gradient(canvas, 0, CONTENT_BOTTOM, 176, 208, 0xffe5dff1, 0xffcec5e1);
    fill(canvas, 0, CONTENT_BOTTOM, 176, CONTENT_BOTTOM + 1, 0xffeee9f6);
    if (touchTarget == -2) fill(canvas, 0, 193, 70, 208, 0xffb5a5c9);
    if (touchTarget == -3) fill(canvas, 116, 193, 176, 208, 0xffb5a5c9);
    text(canvas, fitted(left, 76, 13), 2, 206, 13, INK, false, Paint.Align.LEFT);
    text(canvas, fitted(right, 66, 13), 174, 206, 13, INK, false, Paint.Align.RIGHT);
    if (!standby && navigation.canScrollDown()) triangle(canvas, 86, 199, 4, false, INK);
    else if (!standby && navigation.canScrollUp()) triangle(canvas, 86, 198, 4, true, INK);
  }

  private void drawGrid(Canvas canvas) {
    int start = navigation.firstRow * 3;
    for (int slot = 0; slot < 9 && start + slot < entries.length; slot++) {
      int index = start + slot, column = slot % 3, row = slot / 3;
      float x = column * (172f / 3), y = CONTENT_TOP + row * 49;
      boolean selected = index == navigation.selected;
      if (selected) {
        fill(canvas, x + 1, y + 1, x + 57, y + 48,
            touchTarget == index ? 0xffa797bd : 0xffdcd6eb);
        border(canvas, x + 1, y + 1, x + 57, y + 48, 0xff766681);
        fill(canvas, x + 2, y + 2, x + 56, y + 3, 0xfff8f1ff);
      }
      Entry entry = entries[index];
      if (entry.icon != null) {
        float aspect = Math.min(39f / entry.icon.getWidth(), 33f / entry.icon.getHeight());
        float w = entry.icon.getWidth() * aspect, h = entry.icon.getHeight() * aspect;
        bounds.set(x + 29 - w / 2, y + 19 - h / 2, x + 29 + w / 2, y + 19 + h / 2);
        canvas.drawBitmap(entry.icon, null, bounds, paint);
      } else drawIcon(canvas, entry.key, x + 9, y + 3);
      if (!ARENA.equals(entry.key)) text(canvas, fitted(clean(entry.title), 55, 11),
          x + 29, y + 46, 11, INK, false, Paint.Align.CENTER);
    }
    if (entries.length == 0) text(canvas, "无应用程序", 88, 119, 12, INK, false, Paint.Align.CENTER);
    if (navigation.rowCount() > 3) {
      fill(canvas, 173, 46, 175, 189, 0xffb4a9c6);
      float height = 143f * 3 / navigation.rowCount();
      float top = 46 + 143f * navigation.firstRow / navigation.rowCount();
      fill(canvas, 173, top, 175, top + height, 0xff66576f);
    }
  }

  /** Original vector interpretations of the S60v1 paper/address-book/folder idiom. */
  private void drawIcon(Canvas canvas, String key, float x, float y) {
    int save = canvas.save(); canvas.translate(x, y);
    if (ARENA.equals(key)) {
      polygon(canvas, 0xff355571, 0,3, 13,5, 20,10, 17,14, 5,20, 10,14, 11,10);
      polygon(canvas, 0xff29435f, 21,3, 34,6, 40,11, 32,18, 17,21, 28,13, 29,9);
      text(canvas, "N-GAGE", 20, 28, 9, 0xff22344c, false, Paint.Align.CENTER);
      text(canvas, "A R E N A", 20, 39, 8, 0xff3f2d45, false, Paint.Align.CENTER);
    } else if (CONTACTS.equals(key)) {
      iconShadow(canvas);
      polygon(canvas, 0xff775464, 9,5, 29,0, 30,13, 38,22, 22,30, 13,20);
      polygon(canvas, 0xffe7b1a6, 11,5, 25,2, 21,14, 31,20, 19,27, 13,17);
      polygon(canvas, 0xffffd2b9, 18,4, 25,1, 23,14, 30,17, 18,20, 14,12);
      polygon(canvas, 0xffb37874, 28,4, 33,2, 29,15, 36,19, 30,22, 23,14);
      polygon(canvas, 0xfff5c5b4, 8,8, 12,7, 15,21, 22,26, 17,30, 9,20);
    } else if (CALENDAR.equals(key)) {
      iconShadow(canvas);
      polygon(canvas, 0xff4e394e, 11,0, 31,5, 34,29, 8,24);
      polygon(canvas, 0xffad7472, 28,5, 34,2, 39,26, 31,29);
      polygon(canvas, 0xfff9e4d5, 12,2, 29,7, 28,29, 7,24);
      polygon(canvas, 0xff8c5360, 12,2, 29,7, 28,11, 10,7);
      text(canvas, "1", 18, 25, 20, 0xff392438, true, Paint.Align.CENTER);
    } else if (PHONE.equals(key)) {
      iconShadow(canvas);
      polygon(canvas, 0xff604c68, 4,21, 12,12, 26,3, 35,5, 36,12, 28,12, 26,8, 15,19, 12,22, 15,28, 10,33, 5,29);
      polygon(canvas, 0xffedbbbc, 4,19, 12,10, 25,1, 34,3, 35,9, 28,10, 25,6, 14,17, 11,21, 15,27, 10,31, 5,27);
      polygon(canvas, 0xffffdad0, 7,18, 13,11, 26,2, 32,4, 26,4, 12,17, 10,22);
    } else if (MESSAGES.equals(key)) {
      iconShadow(canvas);
      polygon(canvas, 0xff684451, 5,5, 29,0, 38,24, 16,32);
      polygon(canvas, 0xfff7ded4, 7,6, 28,3, 35,25, 17,29);
      polygon(canvas, 0xffab7775, 7,7, 21,18, 29,4, 27,10, 22,22, 15,18);
      polygon(canvas, 0xff815061, 17,29, 19,16, 21,19, 34,25, 30,25, 21,22, 20,29);
      polygon(canvas, 0xffffeee2, 7,6, 18,14, 28,3, 20,17);
    } else if (WEB.equals(key)) {
      iconShadow(canvas);
      polygon(canvas, 0xff79505b, 4,5, 15,0, 25,5, 34,2, 39,27, 27,33, 16,27, 8,30);
      polygon(canvas, 0xfff5c7ae, 5,5, 15,2, 17,25, 8,28);
      polygon(canvas, 0xffbb7973, 17,3, 25,7, 27,31, 18,26);
      polygon(canvas, 0xffdda28d, 26,7, 34,4, 38,26, 28,30);
      paint.setColor(0xffb07672); canvas.drawCircle(27, 16, 7, paint);
      paint.setColor(0xffe0ad99); canvas.drawCircle(26, 15, 5, paint);
      line(canvas, 25,20, 30,28, 3, 0xff694754);
    } else if (EXTRAS.equals(key) || TOOLS.equals(key)) {
      polygon(canvas, 0xff403b51, 2,6, 11,1, 17,7, 35,9, 31,31, 6,24);
      polygon(canvas, 0xff77748b, 4,8, 11,4, 18,9, 34,11, 29,27, 7,22);
      polygon(canvas, 0xff34364a, 7,10, 31,14, 30,30, 5,23);
      polygon(canvas, 0xffaaa5bc, 10,8, 14,7, 32,11, 30,14);
      line(canvas, 6,22, 29,28, 1, 0xffb5aec3);
    } else {
      // Honest neutral cartridge if an installed game has no icon, never a FIFA badge.
      polygon(canvas, 0xff484153, 7,2, 31,2, 35,7, 35,30, 5,30, 5,6);
      fill(canvas, 9,5, 29,19, 0xffb5a4bd);
      fill(canvas, 11,7, 27,17, 0xff877492);
      fill(canvas, 12,24, 28,29, 0xffc79b86);
      for (int i = 0; i < 5; i++) fill(canvas, 13 + i * 3,25, 14 + i * 3,29, 0xff70576b);
    }
    canvas.restoreToCount(save);
  }

  private void iconShadow(Canvas canvas) {
    gradient(canvas, 0, 7, 40, 30, 0xff9d98b1, 0xffaaa4bc);
    fill(canvas, 0,7, 40,8, 0xffc2bbd3);
  }
  private void drawHeaderMark(Canvas canvas) {
    int save = canvas.save(); canvas.translate(23, 0);
    line(canvas, 1,24, 21,6, 2, 0xff88798f);
    line(canvas, 0,24, 13,28, 2, 0xff775b76);
    polygon(canvas, 0xff663e52, 0,10, 6,3, 11,6, 7,15);
    polygon(canvas, 0xffa97c85, 1,10, 6,5, 8,7, 5,13);
    paint.setColor(0xff73516b); canvas.drawCircle(24, 19, 6, paint);
    paint.setColor(0xffe3dbea); canvas.drawCircle(24, 19, 4, paint);
    line(canvas, 14,5, 23,3, 2, 0xff8b7188);
    line(canvas, 17,9, 26,7, 1, 0xffa18b9c);
    canvas.restoreToCount(save);
  }
  private void drawSignal(Canvas canvas, int x, int y, int bars) {
    fill(canvas, x, y, x + 9, y + 12, 0xffa9a1bc);
    line(canvas, x+2,y+2, x+4,y+5, 1, 0xfff0ecf5);
    line(canvas, x+7,y+2, x+4,y+5, 1, 0xfff0ecf5);
    line(canvas, x+4,y+5, x+4,y+10, 1, 0xfff0ecf5);
    if (bars < 0) { fill(canvas, x+13,y+8,x+19,y+9,0xff8e849e); return; }
    for (int i = 0; i < bars; i++) fill(canvas, x + 11 + i*3, y+10-i, x+13+i*3, y+12, 0xff7c728d);
  }
  private void drawBattery(Canvas canvas, int x, int y, int bars) { drawBattery(canvas, x,y,bars,false); }
  private void drawBattery(Canvas canvas, int x, int y, int bars, boolean small) {
    int step = small ? 1 : 3;
    if (bars < 0) { fill(canvas,x,y+step*3,x+7,y+step*3+1,0xffb39bb6); return; }
    for (int i = 0; i < 7; i++) fill(canvas, x, y + i*step, x+7, y+i*step+step-1+(small?1:0),
        i >= 7-bars ? 0xffa57e91 : 0xffc5b3ca);
  }
  private void drawUpload(Canvas canvas, int x, int y) {
    polygon(canvas, INK, x-4,y+2, x+4,y+2, x+4,y, x+1,y, x+1,y-4,
        x+3,y-4, x,y-7, x-3,y-4, x-1,y-4, x-1,y, x-4,y);
  }

  /** Original procedural maroon wallpaper: no reference screenshot pixels are used. */
  private static Bitmap makeWallpaper() {
    int w = 176, h = 133;
    int[] pixels = new int[w*h];
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
      double leftGlow = Math.exp(-((x-24)*(x-24)/1600.0 + (y-17)*(y-17)/440.0));
      double rightGlow = Math.exp(-((x-144)*(x-144)/1500.0 + (y-99)*(y-99)/300.0));
      double bottomGlow = Math.exp(-((x-59)*(x-59)/1300.0 + (y-113)*(y-113)/360.0));
      double glow = leftGlow*.85 + rightGlow*.8 + bottomGlow*.7;
      int r = (int)(27 + glow*105), g = (int)(12 + glow*31), b = (int)(28 + glow*36);
      // Interleaved translucent columns resemble the photographed burgundy light field.
      if (y < 40 && x < 100 && ((x/5)%3 == 0)) { r += 13; g += 3; }
      if (y > 87 && y < 124 && (x/9)%4 == 0) { r += 18; g += 5; }
      if (y > 100 && (y%9 < 2)) { r += 8; g += 2; }
      if ((y==19 || y==24 || y==98 || y==116) && x>7 && x<169) r+=10;
      pixels[y*w+x] = 0xff000000 | (Math.min(255,r)<<16) | (Math.min(255,g)<<8) | Math.min(255,b);
    }
    return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
  }

  /** Thin geometric wordmark drawn from original line paths, never a screenshot crop. */
  private void drawWordmark(Canvas canvas, float x, float y) {
    String letters = "NGAGEQD";
    float[] widths = {17,19,18,19,17,20,19};
    float cursor = x;
    for (int i=0;i<letters.length();i++) {
      float w=widths[i], top=y, bottom=y+10;
      int color = i<5 ? 0xffe6c9d8 : 0xffbd8e9c;
      char ch=letters.charAt(i);
      if (ch=='N') { line(canvas,cursor,bottom,cursor,top,2,color); line(canvas,cursor,top,cursor+w,bottom,2,color); line(canvas,cursor+w,bottom,cursor+w,top,2,color); }
      else if (ch=='A') { line(canvas,cursor,bottom,cursor+5,top,2,color); line(canvas,cursor+5,top,cursor+w-5,top,2,color); line(canvas,cursor+w-5,top,cursor+w,bottom,2,color); line(canvas,cursor+3,y+6,cursor+w-3,y+6,2,color); }
      else if (ch=='G') { line(canvas,cursor+w,top,cursor+2,top,2,color); line(canvas,cursor,top+2,cursor,bottom-1,2,color); line(canvas,cursor+1,bottom,cursor+w,bottom,2,color); line(canvas,cursor+w,bottom,cursor+w,y+5,2,color); line(canvas,cursor+w,y+5,cursor+w-8,y+5,2,color); }
      else if (ch=='E') { line(canvas,cursor+w,top,cursor,top,2,color); line(canvas,cursor,top,cursor,bottom,2,color); line(canvas,cursor,bottom,cursor+w,bottom,2,color); line(canvas,cursor,y+5,cursor+w-2,y+5,2,color); }
      else { line(canvas,cursor,top,cursor+w-2,top,1.5f,color); line(canvas,cursor+w,top+2,cursor+w,bottom-2,1.5f,color); line(canvas,cursor+w-2,bottom,cursor,bottom,1.5f,color); line(canvas,cursor,top,cursor,bottom,1.5f,color); if(ch=='Q')line(canvas,cursor+w-6,bottom-3,cursor+w+2,bottom+3,1.5f,color); }
      cursor+=w+4;
      if(i==0) { fill(canvas,cursor-1,y+5,cursor+1,y+7,color); cursor+=3; }
      if(i==4) cursor+=2;
    }
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    float scale = scale(); if (scale <= 0) return false;
    float x=(event.getX()-(getWidth()-176*scale)/2)/scale;
    float y=(event.getY()-(getHeight()-208*scale)/2)/scale;
    int action=event.getActionMasked();
    if (action==MotionEvent.ACTION_DOWN) {
      int target=hit(x,y);
      if (target == -1) return false;
      touchGesture=true; touchCancelled=false; touchTarget=target;
      touchStartY=scrollY=y;
      touchKey=target>=0?entries[target].key:null;
      if (target>=0) navigation.select(target);
      invalidate(); return true;
    }
    if (!touchGesture) return false;
    if (action==MotionEvent.ACTION_CANCEL) { cancelTouch(); invalidate(); return true; }
    if (action==MotionEvent.ACTION_MOVE) {
      if (navigation.menu && touchTarget>=0 && Math.abs(y-touchStartY)>15) {
        touchCancelled=true;
        if (Math.abs(y-scrollY)>24) { navigation.scroll(y<scrollY?1:-1); scrollY=y; }
      } else if (hit(x,y)!=touchTarget) touchCancelled=true;
      invalidate(); return true;
    }
    if (action!=MotionEvent.ACTION_UP) return true;
    int target=touchTarget;
    boolean activate=!touchCancelled && hit(x,y)==target;
    String expected=touchKey;
    cancelTouch();
    if (activate) {
      performClick();
      if (target==-2) tapKey("SOFT_LEFT");
      else if (target==-3) tapKey("SOFT_RIGHT");
      else if (target==-4) { navigation.scroll(1); }
      else if (target==-5) { navigation.scroll(-1); }
      else if (target>=0 && expected!=null && expected.equals(getSelectedKey())) openSelection();
    }
    invalidate(); return true;
  }
  @Override public boolean performClick() { super.performClick(); return true; }
  private void tapKey(String key) { handleKey(key,true); handleKey(key,false); }
  private void openSelection() { String key=getSelectedKey(); if(key!=null)listener.onOpen(key); }
  private int hit(float x,float y) {
    if(x<0 || x>=176 || y<0 || y>=208)return -1;
    if(y>=CONTENT_BOTTOM) return x<73?-2:x>=110?-3:
        navigation.menu&&navigation.canScrollDown()?-4:navigation.menu&&navigation.canScrollUp()?-5:-1;
    return navigation.hit(x,y);
  }
  private void cancelTouch() { touchTarget=-1; touchKey=null; touchCancelled=true; touchGesture=false; }
  private float scale() { return Math.min(getWidth()/176f,getHeight()/208f); }
  private static String clean(String value) { return value==null?"":value.replace('\n',' ').replace('\r',' ').replace('\t',' '); }
  private static boolean knownKey(String key) {
    return "UP".equals(key)||"DOWN".equals(key)||"LEFT".equals(key)||"RIGHT".equals(key)
        ||"CENTER".equals(key)||"SOFT_LEFT".equals(key)||"SOFT_RIGHT".equals(key)||"MENU".equals(key);
  }
  private static String androidKey(int code) {
    switch(code) {
      case KeyEvent.KEYCODE_DPAD_UP:return "UP";
      case KeyEvent.KEYCODE_DPAD_DOWN:return "DOWN";
      case KeyEvent.KEYCODE_DPAD_LEFT:return "LEFT";
      case KeyEvent.KEYCODE_DPAD_RIGHT:return "RIGHT";
      case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_ENTER:return "CENTER";
      case KeyEvent.KEYCODE_SOFT_LEFT:return "SOFT_LEFT";
      case KeyEvent.KEYCODE_SOFT_RIGHT:case KeyEvent.KEYCODE_BACK:return "SOFT_RIGHT";
      case KeyEvent.KEYCODE_MENU:return "MENU";
      default:return null;
    }
  }
  private void triangle(Canvas canvas,float x,float y,float half,boolean up,int color) {
    polygon(canvas,color,x-half,y,x+half,y,x,y+(up?-half:half));
  }
  private void polygon(Canvas canvas,int color,float... points) {
    path.reset(); path.moveTo(points[0],points[1]);
    for(int i=2;i<points.length;i+=2)path.lineTo(points[i],points[i+1]);
    path.close(); paint.setColor(color); paint.setStyle(Paint.Style.FILL);canvas.drawPath(path,paint);
  }
  private void line(Canvas canvas,float x,float y,float xx,float yy,float width,int color) {
    paint.setColor(color);paint.setStrokeWidth(width);paint.setStyle(Paint.Style.STROKE);
    canvas.drawLine(x,y,xx,yy,paint);paint.setStyle(Paint.Style.FILL);
  }
  private void fill(Canvas canvas,float left,float top,float right,float bottom,int color) {
    paint.setColor(color);paint.setStyle(Paint.Style.FILL);canvas.drawRect(left,top,right,bottom,paint);
  }
  private void border(Canvas canvas,float left,float top,float right,float bottom,int color) {
    paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1);
    canvas.drawRect(left+.5f,top+.5f,right-.5f,bottom-.5f,paint);paint.setStyle(Paint.Style.FILL);
  }
  private void gradient(Canvas canvas,float left,float top,float right,float bottom,int a,int b) {
    paint.setShader(new LinearGradient(0,top,0,bottom,a,b,Shader.TileMode.CLAMP));
    canvas.drawRect(left,top,right,bottom,paint);paint.setShader(null);
  }
  private float textWidth(String value,float size) {
    float width=0; for(int i=0;i<value.length();i++)width+=value.charAt(i)<128?size/2:size;
    return width;
  }
  private String fitted(String value,float width,float size) {
    if(textWidth(value,size)<=width)return value;
    int end=0;
    while(end<value.length() && textWidth(value.substring(0,end+1)+"…",size)<=width)end++;
    return value.substring(0,end)+"…";
  }
  private void text(Canvas canvas,String value,float x,float y,float size,int color,boolean strong,Paint.Align align) {
    paint.setColor(color);paint.setTypeface(strong?bold:regular);paint.setTextSize(size);
    paint.setTextAlign(align);paint.setStyle(Paint.Style.FILL);
    if(font==null) {canvas.drawText(value,x,y,paint);return;}
    float width=textWidth(value,size);
    if(align==Paint.Align.CENTER)x-=width/2;else if(align==Paint.Align.RIGHT)x-=width;
    for(int i=0;i<value.length();i++) {
      char ch=value.charAt(i);Bitmap bitmap=glyphs.get(ch);
      if(bitmap==null) {
        int[] pixels=new int[256];
        for(int row=0;row<16;row++)for(int col=0;col<16;col++) {
          int offset=ch*32+row*2+col/8;
          if((font[offset]&(128>>(col%8)))!=0)pixels[row*16+col]=0xffffffff;
        }
        bitmap=Bitmap.createBitmap(pixels,16,16,Bitmap.Config.ARGB_8888);glyphs.put(ch,bitmap);
      }
      int cell=ch<128?8:16;bounds.set(x,y-size,x+cell*size/16,y);
      paint.setColorFilter(new android.graphics.PorterDuffColorFilter(color,android.graphics.PorterDuff.Mode.SRC_IN));
      canvas.drawBitmap(bitmap,new Rect(0,0,cell,16),bounds,paint);paint.setColorFilter(null);
      x+=cell*size/16;
    }
  }
}
