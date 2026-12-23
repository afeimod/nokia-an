package com.nokia.ultra;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Shell overlay: normal gestures use the shell's existing multi-contact input routes. */
public final class FramelessView extends View {
  public interface Host {
    boolean enabled();
    default boolean contentFullscreen() { return false; }
    default boolean pureVideoFullscreen() { return false; }
    default boolean nokia700Layout() { return false; }
    default boolean showVirtualKeys() { return true; }
    default String[] virtualKeys() { return FramelessLayout.KEYS; }
    default String virtualKeyLabel(String key) { return label(key); }
    default boolean editableScreen() { return !nokia700Layout(); }
    default void resetLayout() { }
    default String directionPadStyle() { return "separate"; }
    default String controlProfile() { return ""; }
    boolean keyPressed(String key);
    boolean dispatchKeys(MotionEvent event);
    void beginEditing();
    void geometryChanged();
    void saveLayout();
  }
  private final FramelessLayout layout;
  private final Host host;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float density;
  private boolean editing, keyGesture, toolbarGesture, ballGesture, ballMoved, joystickGesture;
  private String selected = FramelessLayout.LCD;
  private int pointer = -1, corner = -1, ballPointer = -1, joystickPointer = -1;
  private float lastX, lastY, joystickX, joystickY;
  private final float touchSlop;
  public FramelessView(Context context, FramelessLayout layout, Host host) {
    super(context); this.layout = layout; this.host = host;
    if (host.nokia700Layout()) selected = "OK";
    density = host.nokia700Layout() ? 1f : getResources().getDisplayMetrics().density;
    touchSlop = host.nokia700Layout() ? 8f : ViewConfiguration.get(context).getScaledTouchSlop();
    setContentDescription(host.nokia700Layout()
        ? "诺基亚 700 LCD 内虚拟按键；游戏运行时显示，设置中可拖动、缩放或隐藏"
        : "无机身虚拟键；拖动设置悬浮球移动位置，点按编辑屏幕和按键布局");
    setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
  }
  public boolean isEditing() { return editing; }
  public void setEditing(boolean enabled) {
    if (enabled && host.nokia700Layout() && !host.editableScreen()) return;
    if (enabled == editing) return;
    host.beginEditing(); editing = enabled; pointer = -1; keyGesture = false;
    joystickGesture = false; joystickPointer = -1;
    ballGesture = false; ballPointer = -1; toolbarGesture = false;
    if (enabled && host.nokia700Layout()) {
      String[] keys = editingKeys();
      selected = keys.length == 0 ? FramelessLayout.LCD : keys[0];
    }
    if (!enabled) host.saveLayout();
    invalidate();
  }
  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    // A rotation changes the pointer coordinate space; it must never turn a drag into a click.
    ballGesture = false; ballPointer = -1; pointer = -1; toolbarGesture = false;
    joystickGesture = false; joystickPointer = -1;
  }
  public static String label(String key) {
    switch (key) {
      case "SOFT_LEFT": return "左软键";
      case "SOFT_RIGHT": return "右软键";
      case "UP": return "▲"; case "DOWN": return "▼";
      case "LEFT": return "◀"; case "RIGHT": return "▶";
      case "OK": return "OK"; case "MENU": return "菜单";
      case "CALL": return "拨号"; case "END": return "挂机";
      case "CLEAR": return "删除"; case "POWER": return "电源";
      case "LCD": return "屏幕";
      default: return key;
    }
  }
  private RectF rect(String key) {
    float[] r = layout.item(key).pixels(getWidth(), getHeight());
    return new RectF(r[0], r[1], r[2], r[3]);
  }

  private String[] editingKeys() {
    String profile = host.controlProfile();
    return host.nokia700Layout() ? V5ControlLayouts.editorKeys(profile, host.virtualKeys())
        : FramelessLayout.KEYS;
  }

  private boolean selectedDirectionGroup() {
    return directionKey(selected) && directionPadVisible(editingKeys());
  }

  private RectF selectionRect() {
    if (selectedDirectionGroup()) {
      float[] b = V5ControlLayouts.directionPadBounds(layout);
      return new RectF(b[0] * getWidth(), b[1] * getHeight(), b[2] * getWidth(), b[3] * getHeight());
    }
    return rect(selected);
  }

  private boolean directionPadHit(float x, float y) {
    return directionPadVisible(editingKeys())
        && V5ControlLayouts.directionPadContains(layout, x, y, getWidth(), getHeight(),
            "joystick".equals(host.directionPadStyle()));
  }

  private void text(Canvas c, String value, float x, float y, float size, int color) {
    paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(color);
    paint.setTextSize(size); paint.setTextAlign(Paint.Align.CENTER);
    c.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2, paint);
  }
  private float[] ballInsets() {
    float edge = 4 * density;
    float left = edge, top = edge, right = edge, bottom = edge;
    WindowInsets insets = getRootWindowInsets();
    if (insets != null) {
      left += insets.getSystemWindowInsetLeft(); top += insets.getSystemWindowInsetTop();
      right += insets.getSystemWindowInsetRight(); bottom += insets.getSystemWindowInsetBottom();
      if (Build.VERSION.SDK_INT >= 28) {
        DisplayCutout cutout = insets.getDisplayCutout();
        if (cutout != null) {
          left = Math.max(left, edge + cutout.getSafeInsetLeft());
          top = Math.max(top, edge + cutout.getSafeInsetTop());
          right = Math.max(right, edge + cutout.getSafeInsetRight());
          bottom = Math.max(bottom, edge + cutout.getSafeInsetBottom());
        }
      }
    }
    return new float[] {left, top, right, bottom};
  }
  private RectF ballRect() {
    float[] insets = ballInsets();
    float[] r = layout.settingsBallBounds(getWidth(), getHeight(), 40 * density,
        insets[0], insets[1], insets[2], insets[3]);
    return new RectF(r[0], r[1], r[2], r[3]);
  }
  private void moveBall(float dx, float dy) {
    float[] insets = ballInsets();
    layout.moveSettingsBall(dx, dy, getWidth(), getHeight(), 40 * density,
        insets[0], insets[1], insets[2], insets[3]);
    invalidate();
  }
  private void drawSettingsBall(Canvas c) {
    RectF r = ballRect();
    // Keep a forgiving hit target while the visible gear stays compact.
    float x = r.centerX(), y = r.centerY(), radius = Math.min(14 * density, r.width() / 2);
    paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(0x80000000);
    c.drawCircle(x, y + 2 * density, radius, paint);
    paint.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0xe65d829e,
        0xe61c3448, Shader.TileMode.CLAMP));
    c.drawCircle(x, y, radius, paint);
    paint.setShader(null); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.2f * density);
    paint.setColor(0xffd4e6f2); c.drawCircle(x, y, radius, paint);
    paint.setStrokeWidth(3 * density); paint.setStrokeCap(Paint.Cap.ROUND);
    float gear = radius * .47f;
    for (int n = 0; n < 8; n++) {
      double angle = n * Math.PI / 4;
      c.drawLine(x + (float) Math.cos(angle) * gear, y + (float) Math.sin(angle) * gear,
          x + (float) Math.cos(angle) * gear * 1.35f,
          y + (float) Math.sin(angle) * gear * 1.35f, paint);
    }
    c.drawCircle(x, y, gear, paint);
    paint.setStrokeWidth(2 * density); c.drawCircle(x, y, gear * .34f, paint);
    paint.setStrokeCap(Paint.Cap.BUTT); paint.setStyle(Paint.Style.FILL);
  }
  public String virtualKeyAt(float nx, float ny) {
    String grouped = directionPadKeyAt(nx, ny);
    if (!grouped.isEmpty()) return grouped;
    String hit = "";
    boolean connectedPad = directionPadVisible(host.virtualKeys());
    for (String key : host.virtualKeys()) {
      if (connectedPad && directionKey(key)) continue;
      FramelessLayout.Item item = layout.item(key);
      boolean visible = host.nokia700Layout() ? layout.visible(key, true)
          : item != null && item.visible;
      if (item != null && visible && nx >= item.left && nx <= item.left + item.width
          && ny >= item.top && ny <= item.top + item.height) hit = key;
    }
    return hit;
  }
  private String hitKeyAt(float x, float y) {
    return virtualKeyAt(x / getWidth(), y / getHeight());
  }
  private static boolean directionKey(String key) {
    return "UP".equals(key) || "DOWN".equals(key) || "LEFT".equals(key) || "RIGHT".equals(key);
  }
  private boolean directionPadVisible(String[] keys) {
    if ("separate".equals(host.directionPadStyle())) return false;
    for (String wanted : new String[] {"UP", "DOWN", "LEFT", "RIGHT"}) {
      boolean found = false;
      for (String key : keys) if (wanted.equals(key)) found = true;
      if (!found || !layout.visible(wanted, true)) return false;
    }
    return true;
  }
  private boolean joystickTouchHit(float x, float y) {
    return directionPadVisible(host.virtualKeys())
        && V5ControlLayouts.directionPadContains(layout, x, y, getWidth(), getHeight(),
            "joystick".equals(host.directionPadStyle()));
  }

  private boolean dispatchJoystickEvent(MotionEvent event, int index) {
    if (index < 0 || getWidth() <= 0 || getHeight() <= 0) return false;
    float[] b = V5ControlLayouts.directionPadBounds(layout);
    float cx = (b[0] + b[2]) * getWidth() / 2f;
    float cy = (b[1] + b[3]) * getHeight() / 2f;
    float radius = Math.min((b[2] - b[0]) * getWidth(),
        (b[3] - b[1]) * getHeight()) / 2f;
    if (radius <= 0) return false;
    float dx = event.getX(index) - cx, dy = event.getY(index) - cy;
    float distance = (float) Math.hypot(dx, dy);
    float max = radius * 1.28f;
    if (distance > max && distance > 0) { dx *= max / distance; dy *= max / distance; }
    MotionEvent routed = MotionEvent.obtain(event);
    routed.offsetLocation(cx + dx - event.getX(index), cy + dy - event.getY(index));
    try { return host.dispatchKeys(routed); }
    finally { routed.recycle(); }
  }

  public boolean joystickHitAt(float nx, float ny) {
    return "joystick".equals(host.directionPadStyle())
        && directionPadVisible(host.virtualKeys())
        && V5ControlLayouts.directionPadContains(layout, nx * getWidth(), ny * getHeight(),
            getWidth(), getHeight(), true);
  }

  public String directionPadKeyAt(float nx, float ny) {
    if (!directionPadVisible(host.virtualKeys())) return "";
    if ("joystick".equals(host.directionPadStyle()))
      return V5ControlLayouts.joystickKeyAt(layout, nx, ny, getWidth(), getHeight());
    FramelessLayout.Item up = layout.item("UP"), down = layout.item("DOWN");
    FramelessLayout.Item left = layout.item("LEFT"), right = layout.item("RIGHT");
    float hLeft = left.left, hRight = right.left + right.width;
    float vTop = up.top, vBottom = down.top + down.height;
    float cx = (hLeft + hRight) / 2f, cy = (vTop + vBottom) / 2f;
    float dx = (nx - cx) * getWidth(), dy = (ny - cy) * getHeight();
    if ("joystick".equals(host.directionPadStyle()))
      return V5ControlLayouts.joystickKeyAt(layout, nx, ny, getWidth(), getHeight());
    float centerDeadZone = Math.min((hRight - hLeft) * getWidth(),
        (vBottom - vTop) * getHeight()) * .12f;
    if (Math.abs(dx) <= centerDeadZone && Math.abs(dy) <= centerDeadZone) return "";
    if (nx < hLeft || nx > hRight || ny < vTop || ny > vBottom) return "";
    String eightWay = EightWayDirectionPolicy.key(dx, dy, centerDeadZone, .58f);
    if (!eightWay.isEmpty()) return eightWay;
    return "";
  }
  private void drawDirectionPad(Canvas canvas, String[] keys) {
    if (!directionPadVisible(keys)) return;
    RectF up = rect("UP"), down = rect("DOWN"), left = rect("LEFT"), right = rect("RIGHT");
    float[] padBounds = V5ControlLayouts.directionPadBounds(layout);
    float cx = (padBounds[0] + padBounds[2]) * getWidth() / 2f;
    float cy = (padBounds[1] + padBounds[3]) * getHeight() / 2f;
    RectF horizontal = new RectF(left.left, left.top, right.right, left.bottom);
    RectF vertical = new RectF(up.left, up.top, up.right, down.bottom);
    RectF bounds = new RectF(Math.min(horizontal.left, vertical.left), Math.min(horizontal.top, vertical.top),
        Math.max(horizontal.right, vertical.right), Math.max(horizontal.bottom, vertical.bottom));
    paint.setStyle(Paint.Style.FILL); paint.setShader(null);
    int baseColor = V5ControlLayouts.dpadColor(host.controlProfile());
    paint.setColor(baseColor);
    if ("joystick".equals(host.directionPadStyle())) {
      float radius = Math.min(bounds.width(), bounds.height()) / 2f;
      // The well is not a button: the deadzone returns no key and has no center click target.
      paint.setColor(withAlpha(baseColor, 0x99));
      canvas.drawCircle(cx, cy + 3 * density, radius, paint);
      paint.setShader(new LinearGradient(0, cy - radius, 0, cy + radius,
          withAlpha(lighten(baseColor), 0xd4), withAlpha(darken(baseColor), 0xd4), Shader.TileMode.CLAMP));
      canvas.drawCircle(cx, cy, radius, paint); paint.setShader(null);
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f * density);
      paint.setColor(0xdde4edf2); canvas.drawCircle(cx, cy, radius, paint);
      text(canvas, "▲", cx, cy - radius * .72f, 12 * density, Color.WHITE);
      text(canvas, "▼", cx, cy + radius * .78f, 12 * density, Color.WHITE);
      text(canvas, "◀", cx - radius * .72f, cy, 12 * density, Color.WHITE);
      text(canvas, "▶", cx + radius * .72f, cy, 12 * density, Color.WHITE);
      float puck = radius * .34f;
      float headX = cx, headY = cy;
      boolean stickActive = false;
      if (joystickGesture && joystickPointer >= 0 && getWidth() > 0 && getHeight() > 0) {
        float[] stickBounds = V5ControlLayouts.directionPadBounds(layout);
        float stickCx = (stickBounds[0] + stickBounds[2]) * getWidth() / 2f;
        float stickCy = (stickBounds[1] + stickBounds[3]) * getHeight() / 2f;
        float dx = joystickX - stickCx, dy = joystickY - stickCy;
        float distance = (float) Math.hypot(dx, dy);
        float max = radius - puck;
        if (distance > max && distance > 0f) { dx *= max / distance; dy *= max / distance; }
        headX = stickCx + dx; headY = stickCy + dy; stickActive = true;
      }
      boolean active = stickActive;
      if (!stickActive && host.keyPressed("LEFT")) { headX -= radius * .42f; active = true; }
      else if (!stickActive && host.keyPressed("RIGHT")) { headX += radius * .42f; active = true; }
      if (!stickActive && host.keyPressed("UP")) { headY -= radius * .42f; active = true; }
      else if (!stickActive && host.keyPressed("DOWN")) { headY += radius * .42f; active = true; }
      if (!stickActive) {
        float[] target = JoystickVisualPolicy.clampCenter(cx, cy, headX, headY, radius, puck);
        headX = target[0]; headY = target[1];
      }
      if (active) {
        paint.setStrokeWidth(Math.max(3 * density, radius * .11f));
        canvas.drawLine(cx, cy, headX, headY, paint);
        paint.setShader(new LinearGradient(headX, headY - radius * .26f,
            headX, headY + radius * .26f, 0xffd8e5ed, 0xff516474, Shader.TileMode.CLAMP));
        canvas.drawCircle(headX, headY, radius * .34f, paint); paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.2f * density);
        paint.setColor(0xffe3edf3); canvas.drawCircle(headX, headY, radius * .34f, paint);
      } else {
        paint.setColor(0xff536675);
        canvas.drawCircle(headX, headY, radius * .34f, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.2f * density);
        paint.setColor(0xffe3edf3); canvas.drawCircle(headX, headY, radius * .34f, paint);
      }
      paint.setStyle(Paint.Style.FILL); return;
    }
    Path shape = new Path(); shape.addRoundRect(horizontal, 5 * density, 5 * density, Path.Direction.CW);
    Path verticalPath = new Path(); verticalPath.addRoundRect(vertical, 5 * density, 5 * density, Path.Direction.CW);
    shape.op(verticalPath, Path.Op.UNION);
    paint.setColor(withAlpha(baseColor, 0x99));
    int save = canvas.save(); canvas.translate(0, 3 * density); canvas.drawPath(shape, paint); canvas.restoreToCount(save);
    paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
        withAlpha(lighten(baseColor), 0xd1), withAlpha(darken(baseColor), 0xd1), Shader.TileMode.CLAMP)); canvas.drawPath(shape, paint); paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.4f * density); paint.setColor(0xdde4edf2);
    canvas.drawPath(shape, paint); paint.setStyle(Paint.Style.FILL);
    text(canvas, "▲", cx, up.centerY(), 13 * density, Color.WHITE);
    text(canvas, "▼", cx, down.centerY(), 13 * density, Color.WHITE);
    text(canvas, "◀", left.centerX(), cy, 13 * density, Color.WHITE);
    text(canvas, "▶", right.centerX(), cy, 13 * density, Color.WHITE);
  }
  private static int withAlpha(int color, int alpha) {
    return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
  }
  private static int lighten(int color) {
    return Color.rgb(Math.min(255, Color.red(color) + 45), Math.min(255, Color.green(color) + 45),
        Math.min(255, Color.blue(color) + 45));
  }
  private static int darken(int color) {
    return Color.rgb(Color.red(color) / 2, Color.green(color) / 2, Color.blue(color) / 2);
  }
  private void drawConsoleFace(Canvas canvas, String family, boolean pill, RectF oval) {
    if (pill) canvas.drawRoundRect(oval, oval.height() * .48f, oval.height() * .48f, paint);
    else if ("snes-six-button".equals(family)) {
      float cut = oval.width() * .22f;
      Path octagon = new Path();
      octagon.moveTo(oval.left + cut, oval.top); octagon.lineTo(oval.right - cut, oval.top);
      octagon.lineTo(oval.right, oval.top + cut); octagon.lineTo(oval.right, oval.bottom - cut);
      octagon.lineTo(oval.right - cut, oval.bottom); octagon.lineTo(oval.left + cut, oval.bottom);
      octagon.lineTo(oval.left, oval.bottom - cut); octagon.lineTo(oval.left, oval.top + cut);
      octagon.close(); canvas.drawPath(octagon, paint);
    } else if ("gameboy-color".equals(family) || "gameboy-advance".equals(family)
        || "mega-drive-six-button".equals(family)) {
      canvas.drawCircle(oval.centerX(), oval.centerY(), Math.min(oval.width(), oval.height()) / 2f, paint);
    } else canvas.drawOval(oval, paint);
  }
  private void drawConsoleButton(Canvas canvas, String profile, String key, String value,
      RectF bounds, boolean down, int alpha) {
    int color = V5ControlLayouts.buttonColor(profile, key);
    String family = V5ControlLayouts.visualFamily(profile);
    float cx = bounds.centerX(), cy = bounds.centerY();
    float diameter = Math.min(bounds.width(), bounds.height()) * .92f;
    RectF faceBounds = new RectF(cx - diameter / 2f, cy - diameter / 2f,
        cx + diameter / 2f, cy + diameter / 2f);
    boolean shoulder = "7".equals(key) || "9".equals(key);
    boolean pill = shoulder || "pc-engine-six-button".equals(family);
    paint.setShader(null); paint.setStyle(Paint.Style.FILL);
    paint.setColor(Color.argb(Math.min(175, alpha), 0, 0, 0));
    RectF shadow = pill ? new RectF(bounds) : new RectF(faceBounds);
    shadow.offset(0, 3 * density); drawConsoleFace(canvas, family, pill, shadow);

    int face = down ? lighten(color) : color;
    paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
        withAlpha(face, alpha), withAlpha(darken(color), alpha), Shader.TileMode.CLAMP));
    RectF paintedFace = new RectF(faceBounds);
    if (down) paintedFace.offset(0, 1.5f * density);
    drawConsoleFace(canvas, family, pill, pill ? bounds : paintedFace);
    paint.setShader(null); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.25f * density);
    paint.setColor(Color.argb(alpha, 238, 242, 246));
    drawConsoleFace(canvas, family, pill, pill ? bounds : paintedFace);
    String text = value;
    if (text == null || text.trim().isEmpty() || label(key).equals(text)
        || ("OK".equals(key) && "确认".equals(text)))
      text = V5ControlLayouts.semanticLabel(profile, key);
    text(canvas, text, cx, cy, Math.min(Math.min(bounds.height() * .46f, bounds.width() * .55f),
        text.length() > 2 ? 12 * density : 16 * density), withAlpha(Color.WHITE, alpha));
    paint.setStyle(Paint.Style.FILL);
  }
  private void drawPhoneButton(Canvas canvas, String key, String value, RectF bounds,
      boolean down, int alpha) {
    paint.setStyle(Paint.Style.FILL); paint.setShader(null);
    paint.setColor(Color.argb(Math.min(160, alpha), 0, 0, 0));
    RectF shadow = new RectF(bounds); shadow.offset(0, 3 * density);
    canvas.drawRoundRect(shadow, 8 * density, 8 * density, paint);
    paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
        Color.argb(alpha, down ? 95 : 175, down ? 165 : 196, down ? 220 : 218),
        Color.argb(alpha, down ? 25 : 40, down ? 85 : 52, down ? 130 : 70), Shader.TileMode.CLAMP));
    canvas.drawRoundRect(bounds, 8 * density, 8 * density, paint);
    paint.setShader(null); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(density);
    paint.setColor(Color.argb(alpha, 225, 240, 255)); canvas.drawRoundRect(bounds, 8 * density, 8 * density, paint);
    text(canvas, value, bounds.centerX(), bounds.centerY(), Math.min(14 * density, bounds.height() * .4f),
        withAlpha(Color.WHITE, editing ? 255 : alpha));
    paint.setStyle(Paint.Style.FILL);
  }

  @Override protected void onDraw(Canvas c) {
    if (!host.enabled()) return;
    boolean showKeys = !host.nokia700Layout() || host.showVirtualKeys() || editing;
    if (showKeys && (!host.contentFullscreen() || editing)) {
      String profile = host.controlProfile();
      boolean consoleProfile = host.nokia700Layout() && V5ControlLayouts.isConsoleButtonProfile(profile);
      String[] keys = editing ? editingKeys() : host.virtualKeys();
      boolean connectedPad = directionPadVisible(keys);
      for (String key : keys) {
        if (connectedPad && directionKey(key)) continue;
        FramelessLayout.Item item = layout.item(key);
        if (item == null) continue;
        boolean visible = host.nokia700Layout() ? layout.visible(key, true) : item.visible;
        if (!visible && !editing) continue;
        RectF r = rect(key);
        boolean down = host.keyPressed(key);
        int alpha = Math.round((visible ? item.alpha : .15f) * 255);
        if (consoleProfile) {
          String value = host.virtualKeyLabel(key);
          drawConsoleButton(c, profile, key, value, r, down, editing ? 255 : alpha);
        } else {
          drawPhoneButton(c, key, editing && !host.nokia700Layout() ? label(key) : host.virtualKeyLabel(key), r, down, alpha);
        }
      }
      if (connectedPad) drawDirectionPad(c, keys);
    }
    if (editing) {
      RectF r = selectionRect();
      paint.setStyle(Paint.Style.STROKE); paint.setColor(0xff65d8ff); paint.setStrokeWidth(2 * density);
      c.drawRect(r, paint); paint.setStyle(Paint.Style.FILL);
      for (int n = 0; n < 4; n++) c.drawCircle(cx(r, n), cy(r, n), 7 * density, paint);
      text(c, (selectedDirectionGroup() ? "方向盘" : editLabel(selected)) + " · 拖动移动 / 四角缩放", getWidth() / 2f,
          Math.min(getHeight() - 12 * density, r.bottom + 17 * density), 12 * density, Color.WHITE);
      paint.setColor(0xee172c3b); c.drawRect(0, 0, getWidth(), barHeight(), paint);
      text(c, "完成", getWidth() / 6f, barHeight() / 2, 14 * density, Color.WHITE);
      text(c, "按键设置", getWidth() / 2f, barHeight() / 2, 14 * density, Color.WHITE);
      text(c, "重置", getWidth() * 5 / 6f, barHeight() / 2, 14 * density, Color.WHITE);
    } else if (!host.nokia700Layout() && host.editableScreen() && !host.pureVideoFullscreen()) drawSettingsBall(c);
  }
  private float barHeight() { return 40 * density; }
  private static float cx(RectF r, int c) { return c == 0 || c == 3 ? r.left : r.right; }
  private static float cy(RectF r, int c) { return c < 2 ? r.top : r.bottom; }
  private int findCorner(float x, float y) {
    RectF r = selectionRect();
    for (int n = 0; n < 4; n++) if (Math.hypot(x - cx(r, n), y - cy(r, n)) < 22 * density) return n;
    return -1;
  }
  private boolean handleBallTouch(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_POINTER_DOWN) ballMoved = true;
    if (action == MotionEvent.ACTION_MOVE && ballPointer >= 0) {
      int index = e.findPointerIndex(ballPointer);
      if (index < 0) { ballMoved = true; ballPointer = -1; }
      else {
        float x = e.getX(index), y = e.getY(index);
        float dx = x - lastX, dy = y - lastY;
        if (ballMoved || Math.hypot(dx, dy) > touchSlop) {
          ballMoved = true; moveBall(dx, dy); lastX = x; lastY = y;
        }
      }
    }
    if (action == MotionEvent.ACTION_POINTER_UP
        && e.getPointerId(e.getActionIndex()) == ballPointer) {
      ballPointer = -1; ballMoved = true; host.saveLayout();
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      boolean click = action == MotionEvent.ACTION_UP && !ballMoved && ballPointer >= 0
          && Math.hypot(e.getX() - lastX, e.getY() - lastY) <= touchSlop
          && ballRect().contains(e.getX(), e.getY());
      ballGesture = false; ballPointer = -1; host.saveLayout();
      if (click) { setEditing(true); performClick(); }
    }
    return true;
  }
  @Override public boolean onTouchEvent(MotionEvent e) {
    if (!host.enabled() || getWidth() == 0 || getHeight() == 0) return false;
    if (host.nokia700Layout() && !editing && !host.showVirtualKeys()) return false;
    int action = e.getActionMasked();
    if (joystickGesture) {
      int index = e.findPointerIndex(joystickPointer);
      if (index >= 0) { joystickX = e.getX(index); joystickY = e.getY(index); }
      if (action == MotionEvent.ACTION_CANCEL || index < 0) {
        if (index >= 0) dispatchJoystickEvent(e, index);
        joystickGesture = false; joystickPointer = -1;
      } else {
        dispatchJoystickEvent(e, index);
        invalidate();
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
            && e.getPointerId(e.getActionIndex()) == joystickPointer) {
          joystickGesture = false; joystickPointer = -1;
        }
      }
      return true;
    }
    if (action == MotionEvent.ACTION_DOWN) {
      ballGesture = !editing && !host.nokia700Layout() && !host.pureVideoFullscreen()
          && ballRect().contains(e.getX(), e.getY());
      if (ballGesture) {
        ballMoved = false; ballPointer = e.getPointerId(0); lastX = e.getX(); lastY = e.getY();
        return true;
      }
      if (!editing && joystickTouchHit(e.getX(), e.getY())) {
        joystickGesture = true; joystickPointer = e.getPointerId(0);
        joystickX = e.getX(); joystickY = e.getY();
        dispatchJoystickEvent(e, 0); invalidate(); return true;
      }
      toolbarGesture = editing && e.getY() < barHeight();
      if (toolbarGesture) return true;
      if (!editing) {
        if (host.contentFullscreen()) return false;
        keyGesture = !hitKeyAt(e.getX(), e.getY()).isEmpty() || directionPadHit(e.getX(), e.getY());
        if (!keyGesture) return false;
      } else {
        pointer = e.getPointerId(0); lastX = e.getX(); lastY = e.getY();
        corner = findCorner(lastX, lastY);
        if (corner < 0) {
          String hit = editingKeyAt(lastX / getWidth(), lastY / getHeight());
          if (directionPadHit(lastX, lastY)) hit = "UP";
          if (!hit.isEmpty()) selected = hit;
          else if (host.editableScreen() && rect(FramelessLayout.LCD).contains(lastX, lastY)) selected = FramelessLayout.LCD;
          else pointer = -1;
        }
        invalidate(); return true;
      }
    }
    if (ballGesture) return handleBallTouch(e);
    if (toolbarGesture) {
      if (action == MotionEvent.ACTION_UP) {
        if (e.getX() < getWidth() / 3f) setEditing(false);
        else if (e.getX() < getWidth() * 2 / 3f) showSettings();
        else new AlertDialog.Builder(getContext()).setTitle("恢复默认屏幕和按键布局？")
            .setNegativeButton("取消", null).setPositiveButton("恢复", (d, w) -> {
              if (host.nokia700Layout()) host.resetLayout(); else layout.reset();
              selected = host.nokia700Layout() ? "OK" : FramelessLayout.LCD; changed();
            }).show();
        toolbarGesture = false; performClick();
      } else if (action == MotionEvent.ACTION_CANCEL) toolbarGesture = false;
      return true;
    }
    if (!editing) {
      if (!keyGesture) return false;
      host.dispatchKeys(e); invalidate();
      if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) keyGesture = false;
      return true;
    }
    if (action == MotionEvent.ACTION_MOVE && pointer >= 0) {
      int index = e.findPointerIndex(pointer);
      if (index >= 0) {
        float x = e.getX(index), y = e.getY(index);
        float dx = (x - lastX) / getWidth(), dy = (y - lastY) / getHeight();
        if (selectedDirectionGroup()) {
          if (corner < 0) V5ControlLayouts.moveDirectionPad(layout, dx, dy);
          else V5ControlLayouts.resizeDirectionPad(layout, corner, dx, dy);
        } else if (corner < 0) layout.move(selected, dx, dy);
        else layout.resize(selected, corner, dx, dy);
        lastX = x; lastY = y; host.geometryChanged(); invalidate();
      }
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        || (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == pointer)) {
      pointer = -1; host.saveLayout();
    }
    return true;
  }
  private String editLabel(String key) {
    return host.nokia700Layout() && V5ControlLayouts.isConsole(host.controlProfile())
        ? V5ControlLayouts.semanticLabel(host.controlProfile(), key) : host.virtualKeyLabel(key);
  }
  private String editingKeyAt(float nx, float ny) {
    if (!host.nokia700Layout()) return layout.keyAt(nx, ny, true);
    String hit = "";
    for (String key : editingKeys()) {
      if (directionPadVisible(editingKeys()) && directionKey(key)) continue;
      FramelessLayout.Item item = layout.item(key);
      if (item != null && nx >= item.left && nx <= item.left + item.width
          && ny >= item.top && ny <= item.top + item.height) hit = key;
    }
    return hit;
  }
  private void changed() { host.geometryChanged(); host.saveLayout(); invalidate(); }
  private void showSettings() {
    String[] choices = {"选择单个键 / 显示隐藏", "全部显示", "全部隐藏", "当前键透明度", "全部按键透明度"};
    new AlertDialog.Builder(getContext()).setTitle("虚拟键设置 · " + editLabel(selected))
        .setItems(choices, (d, which) -> {
          if (which == 0) chooseKey();
          else if (which == 1 || which == 2) {
             for (String key : editingKeys()) layout.setVisible(key, which == 1);
             changed();
           }
          else if (which == 3 && FramelessLayout.LCD.equals(selected)) chooseKey();
          else showOpacity(which == 4);
        }).setNegativeButton("返回编辑", null).show();
  }
  private void chooseKey() {
    String[] keys = editingKeys();
    String[] labels = new String[keys.length];
    boolean[] checked = new boolean[labels.length];
    for (int n = 0; n < labels.length; n++) {
      labels[n] = editLabel(keys[n]); checked[n] = layout.item(keys[n]).visible;
    }
    new AlertDialog.Builder(getContext()).setTitle("勾选显示；选择后可拖动 / 调透明度")
        .setMultiChoiceItems(labels, checked, (d, n, visible) -> {
          selected = keys[n]; layout.setVisible(selected, visible); changed();
        }).setPositiveButton("完成", null).show();
  }
  private void showOpacity(boolean all) {
    LinearLayout body = new LinearLayout(getContext()); body.setOrientation(LinearLayout.VERTICAL);
    int pad = (int) (20 * density); body.setPadding(pad, pad, pad, pad);
    TextView value = new TextView(getContext()); body.addView(value);
    SeekBar seek = new SeekBar(getContext()); seek.setMax(100);
    seek.setProgress(Math.round(layout.item(all ? "OK" : selected).alpha * 100)); body.addView(seek);
    value.setText("透明度 " + seek.getProgress() + "%");
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar s, int progress, boolean user) {
        value.setText("透明度 " + progress + "%");
        if (user) { if (all) { for (String key : editingKeys()) layout.setAlpha(key, progress / 100f); }
          else if (selectedDirectionGroup()) {
            for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT"}) layout.setAlpha(key, progress / 100f);
          } else layout.setAlpha(selected, progress / 100f); changed(); }
      }
      public void onStartTrackingTouch(SeekBar s) { }
      public void onStopTrackingTouch(SeekBar s) { }
    });
    new AlertDialog.Builder(getContext()).setTitle(all ? "全部按键透明度" : editLabel(selected) + "透明度")
        .setView(body).setPositiveButton("完成", null).show();
  }
  @Override public boolean performClick() { super.performClick(); return true; }
}
