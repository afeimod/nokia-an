package com.nokia.ultra;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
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
  private boolean editing, keyGesture, toolbarGesture, ballGesture, ballMoved;
  private String selected = FramelessLayout.LCD;
  private int pointer = -1, corner = -1, ballPointer = -1;
  private float lastX, lastY;
  private final float touchSlop;
  public FramelessView(Context context, FramelessLayout layout, Host host) {
    super(context); this.layout = layout; this.host = host;
    density = getResources().getDisplayMetrics().density;
    touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    setContentDescription("无机身虚拟键；拖动设置悬浮球移动位置，点按编辑屏幕和按键布局");
    setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
  }
  public boolean isEditing() { return editing; }
  public void setEditing(boolean enabled) {
    if (enabled == editing) return;
    host.beginEditing(); editing = enabled; pointer = -1; keyGesture = false;
    ballGesture = false; ballPointer = -1; toolbarGesture = false;
    if (!enabled) host.saveLayout();
    invalidate();
  }
  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    // A rotation changes the pointer coordinate space; it must never turn a drag into a click.
    ballGesture = false; ballPointer = -1; pointer = -1; toolbarGesture = false;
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
  @Override protected void onDraw(Canvas c) {
    if (!host.enabled()) return;
    if (!host.contentFullscreen() || editing) for (String key : FramelessLayout.KEYS) {
      FramelessLayout.Item item = layout.item(key);
      if (!item.visible && !editing) continue;
      RectF r = rect(key);
      boolean down = host.keyPressed(key);
      int alpha = Math.round((item.visible ? item.alpha : .15f) * 255);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(Color.argb(Math.min(160, alpha), 0, 0, 0));
      RectF shadow = new RectF(r); shadow.offset(0, 3 * density);
      c.drawRoundRect(shadow, 8 * density, 8 * density, paint);
      paint.setShader(new LinearGradient(0, r.top, 0, r.bottom,
          Color.argb(alpha, down ? 95 : 175, down ? 165 : 196, down ? 220 : 218),
          Color.argb(alpha, down ? 25 : 40, down ? 85 : 52, down ? 130 : 70), Shader.TileMode.CLAMP));
      c.drawRoundRect(r, 8 * density, 8 * density, paint);
      paint.setShader(null); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(density);
      paint.setColor(Color.argb(alpha, 225, 240, 255));
      c.drawRoundRect(r, 8 * density, 8 * density, paint);
      text(c, label(key), r.centerX(), r.centerY(), Math.min(14 * density, r.height() * .4f),
          Color.argb(editing ? 255 : alpha, 255, 255, 255));
    }
    if (editing) {
      RectF r = rect(selected);
      paint.setStyle(Paint.Style.STROKE); paint.setColor(0xff65d8ff); paint.setStrokeWidth(2 * density);
      c.drawRect(r, paint); paint.setStyle(Paint.Style.FILL);
      for (int n = 0; n < 4; n++) c.drawCircle(cx(r, n), cy(r, n), 7 * density, paint);
      text(c, label(selected) + " · 拖动移动 / 四角缩放", getWidth() / 2f,
          Math.min(getHeight() - 12 * density, r.bottom + 17 * density), 12 * density, Color.WHITE);
      paint.setColor(0xee172c3b); c.drawRect(0, 0, getWidth(), barHeight(), paint);
      text(c, "完成", getWidth() / 6f, barHeight() / 2, 14 * density, Color.WHITE);
      text(c, "按键设置", getWidth() / 2f, barHeight() / 2, 14 * density, Color.WHITE);
      text(c, "重置", getWidth() * 5 / 6f, barHeight() / 2, 14 * density, Color.WHITE);
    } else if (!host.pureVideoFullscreen()) drawSettingsBall(c);
  }
  private float barHeight() { return 40 * density; }
  private static float cx(RectF r, int c) { return c == 0 || c == 3 ? r.left : r.right; }
  private static float cy(RectF r, int c) { return c < 2 ? r.top : r.bottom; }
  private int findCorner(float x, float y) {
    RectF r = rect(selected);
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
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      ballGesture = !editing && !host.pureVideoFullscreen()
          && ballRect().contains(e.getX(), e.getY());
      if (ballGesture) {
        ballMoved = false; ballPointer = e.getPointerId(0); lastX = e.getX(); lastY = e.getY();
        return true;
      }
      toolbarGesture = editing && e.getY() < barHeight();
      if (toolbarGesture) return true;
      if (!editing) {
        if (host.contentFullscreen()) return false;
        keyGesture = !layout.keyAt(e.getX() / getWidth(), e.getY() / getHeight(), false).isEmpty();
        if (!keyGesture) return false;
      } else {
        pointer = e.getPointerId(0); lastX = e.getX(); lastY = e.getY();
        corner = findCorner(lastX, lastY);
        if (corner < 0) {
          String hit = layout.keyAt(lastX / getWidth(), lastY / getHeight(), true);
          if (!hit.isEmpty()) selected = hit;
          else if (rect(FramelessLayout.LCD).contains(lastX, lastY)) selected = FramelessLayout.LCD;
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
              layout.reset(); selected = FramelessLayout.LCD; changed();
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
        if (corner < 0) layout.move(selected, dx, dy); else layout.resize(selected, corner, dx, dy);
        lastX = x; lastY = y; host.geometryChanged(); invalidate();
      }
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        || (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == pointer)) {
      pointer = -1; host.saveLayout();
    }
    return true;
  }
  private void changed() { host.geometryChanged(); host.saveLayout(); invalidate(); }
  private void showSettings() {
    String[] choices = {"选择单个键 / 显示隐藏", "全部显示", "全部隐藏", "当前键透明度", "全部按键透明度"};
    new AlertDialog.Builder(getContext()).setTitle("虚拟键设置 · " + label(selected))
        .setItems(choices, (d, which) -> {
          if (which == 0) chooseKey();
          else if (which == 1 || which == 2) { layout.setAllVisible(which == 1); changed(); }
          else if (which == 3 && FramelessLayout.LCD.equals(selected)) chooseKey();
          else showOpacity(which == 4);
        }).setNegativeButton("返回编辑", null).show();
  }
  private void chooseKey() {
    String[] labels = new String[FramelessLayout.KEYS.length];
    boolean[] checked = new boolean[labels.length];
    for (int n = 0; n < labels.length; n++) {
      labels[n] = label(FramelessLayout.KEYS[n]); checked[n] = layout.item(FramelessLayout.KEYS[n]).visible;
    }
    new AlertDialog.Builder(getContext()).setTitle("勾选显示；选择后可拖动 / 调透明度")
        .setMultiChoiceItems(labels, checked, (d, n, visible) -> {
          selected = FramelessLayout.KEYS[n]; layout.setVisible(selected, visible); changed();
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
        if (user) { if (all) layout.setAllAlpha(progress / 100f); else layout.setAlpha(selected, progress / 100f); changed(); }
      }
      public void onStartTrackingTouch(SeekBar s) { }
      public void onStopTrackingTouch(SeekBar s) { }
    });
    new AlertDialog.Builder(getContext()).setTitle(all ? "全部按键透明度" : label(selected) + "透明度")
        .setView(body).setPositiveButton("完成", null).show();
  }
  @Override public boolean performClick() { super.performClick(); return true; }
}
