package com.nokia.ultra;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

/** Touch-first Belle-style application grid, independent of any firmware SIS catalog. */
public final class BelleAppsView extends View {
  public interface Host {
    void onOpen(String appName);
    default Bitmap iconFor(String appName) { return null; }
    default void onOptions() { }
    default void onBack() { }
    default int[] signalLevels() { return new int[] {-1}; }
  }
  public static final class App {
    public final String title, label, group;
    App(String title, String label) { this.title = title; this.label = label; this.group = ""; }
  }
  private static final App[] CATALOG = {
      new App("文件管理", "文件管理"), new App("工具", "工具"), new App("信息", "信息"),
      new App("播放器", "音乐"), new App("备忘录", "备忘录"), new App("主题与背景", "主题"),
      new App("时钟", "时钟"), new App("帮助", "使用指南"), new App("冒泡社区", "社交网络"),
      new App("照相", "照相机"), new App("相册", "相册"), new App("视频", "视频"),
      new App("拨号", "电话"), new App("名片夹", "名片夹"), new App("浏览器", "网络浏览器"),
      new App("日历", "日历"), new App("计算器", "计算器"), new App("设置", "设置"),
      new App("游戏", "游戏"), new App("小型主机", "小型主机"), new App("砖块模拟器", "砖块模拟器"),
      new App("韩版模拟器", "韩版模拟器"), new App("贪吃蛇", "贪吃蛇")
  };
  private final Host host;
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF box = new RectF();
  private final float slop = 8f;
  private int background = 0xff151c20, accent = 0xff35a9cb, foreground = Color.WHITE;
  private int wallpaperStyle;
  private boolean inheritBackdrop;
  private android.graphics.Bitmap customWallpaper;
  private float downX, downY, scale, ox, oy, scrollY, logicalWidth=360, logicalHeight=640;
  private int columns = 3, pressed = -1;
  private boolean dragging;
  private float lastTouchY;
  private final Handler clockHandler = new Handler(Looper.getMainLooper());
  private final Runnable clockRefresh = new Runnable() {
    @Override public void run() {
      if (!isAttachedToWindow()) return;
      invalidate();
      clockHandler.postDelayed(this, 5_000L);
    }
  };

  public BelleAppsView(Context context, Host host) {
    super(context); this.host = host;
    setFocusable(true); setClickable(true); setContentDescription("诺基亚 700 应用程序菜单");
  }
  public static App[] catalog() { return CATALOG.clone(); }
  public void setThemeColors(int background, int accent, int foreground) {
    this.background = background; this.accent = accent; this.foreground = foreground; invalidate();
  }
  /** 0=abstract Belle, 1=dark, 2=blue gradient. */
  public void setWallpaperStyle(int style) { wallpaperStyle = Math.max(0, Math.min(2, style)); invalidate(); }
  public void setCustomWallpaper(android.graphics.Bitmap bitmap) { customWallpaper = bitmap; invalidate(); }
  public void setInheritBackdrop(boolean inherit) { inheritBackdrop = inherit; invalidate(); }
  public void setFilter(String group) { scrollY = 0; pressed = -1; invalidate(); }
  private List<App> visibleApps() {
    List<App> apps = new ArrayList<>(CATALOG.length);
    java.util.Collections.addAll(apps, CATALOG);
    return apps;
  }
  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    clockHandler.removeCallbacks(clockRefresh);
    clockRefresh.run();
  }

  @Override protected void onDetachedFromWindow() {
    clockHandler.removeCallbacks(clockRefresh);
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas c) {
    super.onDraw(c);
    if (getWidth() <= 0 || getHeight() <= 0) return;
    logicalWidth = getWidth() > getHeight() ? 640 : 360;
    logicalHeight = logicalWidth * (getHeight() / (float) getWidth());
    scale = getWidth() / logicalWidth; ox = 0; oy = 0;
    int save = c.save(); c.scale(scale, scale);
    if (!inheritBackdrop) {
      int top = wallpaperStyle == 2 ? 0xff12617d : wallpaperStyle == 1 ? 0xff090d10 : background;
      int bottom = wallpaperStyle == 2 ? 0xff08283c : wallpaperStyle == 1 ? 0xff15181a : background;
      p.setShader(new android.graphics.LinearGradient(0, 0, logicalWidth * .78f, logicalHeight,
          top, bottom, android.graphics.Shader.TileMode.CLAMP));
      c.drawRect(0, 0, logicalWidth, logicalHeight, p); p.setShader(null);
      if (customWallpaper != null && !customWallpaper.isRecycled()) {
        float factor = Math.max(logicalWidth / (float) customWallpaper.getWidth(),
            logicalHeight / (float) customWallpaper.getHeight());
        float w = customWallpaper.getWidth() * factor, h = customWallpaper.getHeight() * factor;
        box.set((logicalWidth - w) / 2, (logicalHeight - h) / 2,
            (logicalWidth + w) / 2, (logicalHeight + h) / 2);
        c.save(); c.clipRect(0, 0, logicalWidth, logicalHeight);
        p.setFilterBitmap(true); c.drawBitmap(customWallpaper, null, box, p); c.restore();
      }
    }
    float topInset = 24;
    p.setColor(inheritBackdrop ? 0x99090d10 : 0xff090d10);
    c.drawRect(0, 0, logicalWidth, 50, p);
    p.setColor(Color.WHITE); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.LEFT);
    p.setTextSize(18); p.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
    c.drawText("应用程序", 16, 34, p);
    p.setTextSize(10); p.setTextAlign(Paint.Align.RIGHT); p.setColor(0xffd8dfe2);
    String clock = new SimpleDateFormat("H:mm", Locale.getDefault()).format(new Date());
    c.drawText(clock, logicalWidth - 48, 22, p);
    int[] levels = host == null ? new int[] {-1} : host.signalLevels();
    if (levels == null || levels.length == 0) levels = new int[] {-1};
    int shown = Math.min(2, levels.length);
    float signalRight = logicalWidth - 12;
    for (int card = 0; card < shown; card++) {
      int bars = levels[card] < 0 ? 0 : Math.round(Math.min(4, levels[card]) * 4f / 4f);
      float sx = signalRight - card * 17 - 18;
      p.setColor(0xffd8dfe2);
      for (int bar = 0; bar < 4; bar++) {
        float bh = 3 + bar * 2.2f;
        p.setAlpha(bar < bars ? 255 : 72);
        c.drawRect(sx + bar * 3.5f, 39 - bh, sx + bar * 3.5f + 2.5f, 39, p);
      }
      p.setAlpha(255);
    }

    List<App> apps = visibleApps();
    columns = logicalWidth > logicalHeight ? 5 : 3;
    float gap = logicalWidth > logicalHeight ? 5 : 2;
    float cellW = (logicalWidth - 16 - gap * (columns - 1)) / columns;
    float cellH = logicalWidth > logicalHeight ? 72 : 104;
    float gridTop = topInset + 42;
    float footerY = logicalHeight - 42;
    float viewportH = Math.max(1, footerY - gridTop);
    int rows = (apps.size() + columns - 1) / columns;
    float maxScroll = Math.max(0, rows * cellH - viewportH);
    scrollY = Math.max(0, Math.min(maxScroll, scrollY));
    int gridSave = c.save(); c.clipRect(0, gridTop, logicalWidth, footerY);
    for (int i = 0; i < apps.size(); i++) {
      int row = i / columns, col = i % columns;
      float left = 8 + col * (cellW + gap);
      float cx = left + cellW / 2, cy = gridTop + row * cellH - scrollY;
      if (cy + cellH < gridTop || cy > footerY) continue;
      if (pressed == i) {
        box.set(left + 2, cy + 2, left + cellW - 2, cy + cellH - 3);
        p.setColor(0x88434b50); c.drawRoundRect(box, 3, 3, p);
      }
      float radius = Math.min(logicalWidth > logicalHeight ? 20 : 24, cellW * .27f);
      drawIcon(c, apps.get(i), cx, cy + radius + 5, radius);
      text(c, apps.get(i).label, cx, cy + cellH - 12,
          logicalWidth > logicalHeight ? 11 : 12, foreground, false, Paint.Align.CENTER);
    }
    c.restoreToCount(gridSave);
    p.setTextAlign(Paint.Align.LEFT); p.setTextSize(16); p.setColor(Color.WHITE);
    c.drawText("选项", 12, footerY + 27, p);
    p.setTextAlign(Paint.Align.RIGHT); c.drawText("返回", logicalWidth - 12, footerY + 27, p);
    c.restoreToCount(save);
  }
  private void drawIcon(Canvas c, App app, float x, float y, float r) {
    Bitmap original = host == null ? null : host.iconFor(app.title);
    if (original == null || original.isRecycled())
      original = ThemeIcons.load(getContext(), ThemeIcons.CLASSIC, app.title);
    if (original != null && !original.isRecycled()) {
      float fit = Math.min(2f * r / original.getWidth(), 2f * r / original.getHeight());
      float halfWidth = original.getWidth() * fit / 2f;
      float halfHeight = original.getHeight() * fit / 2f;
      box.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
      p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
      p.setAlpha(255); p.setFilterBitmap(true);
      c.drawBitmap(original, null, box, p);
      return;
    }
    p.setColor(0x99353e42);box.set(x-r+2,y-r+3,x+r+2,y+r+3);c.drawRoundRect(box,r*.35f,r*.35f,p);
    int color=accent;if(app.group.equals("通信"))color=0xff51b984;else if(app.group.equals("媒体"))color=0xffdc8050;else if(app.group.equals("工具"))color=0xff49a6d3;else if(app.group.equals("娱乐"))color=0xffa185db;
    p.setColor(color);box.set(x-r,y-r,x+r,y+r);c.drawRoundRect(box,r*.35f,r*.35f,p);
    p.setColor(Color.WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1.6f,r*.09f));p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
    float u=r/29f;int save=c.save();c.translate(x,y);c.scale(u,u);
    switch(app.title){
      case "拨号": case "信息": case "名片夹":
        if(app.title.equals("拨号")){Path h=new Path();h.moveTo(-12,-14);h.cubicTo(-15,-8,-6,7,7,13);h.lineTo(14,6);h.lineTo(7,0);h.lineTo(2,4);h.cubicTo(-3,2,-5,-2,-5,-6);h.lineTo(-1,-10);h.lineTo(-7,-16);h.close();c.drawPath(h,p);}
        else if(app.title.equals("信息")){box.set(-16,-12,16,11);c.drawRoundRect(box,4,4,p);Path m=new Path();m.moveTo(-8,11);m.lineTo(-13,17);m.lineTo(1,11);c.drawPath(m,p);}
        else{c.drawCircle(0,-8,6,p);box.set(-13,0,13,16);c.drawRoundRect(box,12,12,p);}break;
      case "浏览器": case "冒泡社区":
        c.drawCircle(0,0,15,p);c.drawOval(-7,-15,7,15,p);c.drawLine(-14,0,14,0,p);c.drawArc(-14,-7,14,7,0,180,false,p);c.drawArc(-14,-7,14,7,180,180,false,p);break;
      case "照相":
        box.set(-16,-10,16,13);c.drawRoundRect(box,4,4,p);c.drawRect(-9,-14,-2,-10,p);c.drawCircle(1,1,7,p);c.drawCircle(1,1,3,p);break;
      case "相册":
        box.set(-14,-15,14,14);c.drawRoundRect(box,3,3,p);Path m=new Path();m.moveTo(-10,9);m.lineTo(-3,1);m.lineTo(1,5);m.lineTo(6,-2);m.lineTo(11,7);c.drawPath(m,p);c.drawCircle(-5,-7,2,p);break;
      case "播放器": case "视频":
        box.set(-14,-16,14,16);c.drawRoundRect(box,7,7,p);Path tri=new Path();tri.moveTo(-4,-8);tri.lineTo(8,0);tri.lineTo(-4,8);tri.close();p.setStyle(Paint.Style.FILL);c.drawPath(tri,p);p.setStyle(Paint.Style.STROKE);break;
      case "日历":
        box.set(-15,-14,15,15);c.drawRoundRect(box,3,3,p);c.drawLine(-15,-5,15,-5,p);c.drawLine(-8,-17,-8,-10,p);c.drawLine(8,-17,8,-10,p);c.drawLine(-7,1,7,1,p);c.drawLine(-7,7,7,7,p);break;
      case "时钟": case "闹钟":
        c.drawCircle(0,0,15,p);c.drawLine(0,0,0,-9,p);c.drawLine(0,0,8,4,p);if(app.title.equals("闹钟")){c.drawLine(-9,-17,-15,-21,p);c.drawLine(9,-17,15,-21,p);}break;
      case "计算器":
        box.set(-13,-17,13,17);c.drawRoundRect(box,3,3,p);c.drawRect(-8,-12,8,-6,p);for(int yy=-1;yy<=9;yy+=5)for(int xx=-7;xx<=7;xx+=7)c.drawCircle(xx,yy,1.2f,p);break;
      case "备忘录": case "设置":
        if(app.title.equals("备忘录")){box.set(-11,-15,13,15);c.drawRoundRect(box,2,2,p);for(int yy=-7;yy<=8;yy+=5)c.drawLine(-6,yy,7,yy,p);}else{c.drawCircle(0,0,9,p);c.drawCircle(0,0,3,p);for(int a=0;a<8;a++){double ang=a*Math.PI/4;c.drawLine((float)Math.cos(ang)*11,(float)Math.sin(ang)*11,(float)Math.cos(ang)*16,(float)Math.sin(ang)*16,p);}}break;
             case "贪吃蛇":
        c.drawCircle(-10,8,3,p);c.drawCircle(-2,8,3,p);c.drawCircle(6,8,3,p);c.drawCircle(12,2,3,p);c.drawCircle(12,-6,3,p);c.drawCircle(6,-12,3,p);break;
      case "砖块模拟器":
        box.set(-15,-14,-2,-7);c.drawRect(box,p);box.set(2,-14,15,-7);c.drawRect(box,p);box.set(-15,-3,-2,4);c.drawRect(box,p);box.set(2,-3,15,4);c.drawRect(box,p);c.drawLine(-13,12,13,12,p);c.drawLine(0,6,8,12,p);break;
      case "文件管理": case "小型主机": case "游戏": case "韩版模拟器":
        box.set(-16,-11,16,13);c.drawRoundRect(box,3,3,p);box.set(-13,-15,-2,-9);c.drawRoundRect(box,2,2,p);c.drawLine(-10,-2,10,-2,p);c.drawLine(-10,4,7,4,p);break;
      default: c.drawCircle(0,0,14,p);c.drawLine(-8,0,8,0,p);c.drawLine(0,-8,0,8,p);break;
    }
    c.restoreToCount(save);p.setStyle(Paint.Style.FILL);
  }
  private void text(Canvas c,String s,float x,float y,float size,int color,boolean bold,Paint.Align align){
    p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(color);p.setTextSize(size);p.setTextAlign(align);p.setTypeface(bold?android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD):android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.NORMAL));c.drawText(s,x,y,p);
  }
  private float gridTop() { return 66; }
  private float footerTop() { return logicalHeight - 42; }
  private float cellHeight() { return logicalWidth > logicalHeight ? 72 : 104; }
  private float cellWidth() {
    int cols = logicalWidth > logicalHeight ? 5 : 3;
    return (logicalWidth - 16 - (logicalWidth > logicalHeight ? 5 : 2) * (cols - 1)) / cols;
  }
  private float cellGap() { return logicalWidth > logicalHeight ? 5 : 2; }
  private float maximumScroll() {
    int cols = logicalWidth > logicalHeight ? 5 : 3;
    int rows = (visibleApps().size() + cols - 1) / cols;
    return Math.max(0, rows * cellHeight() - Math.max(1, footerTop() - gridTop()));
  }
  private int hit(float x, float y) {
    if (getWidth() <= 0 || scale <= 0) return -1;
    float lx = (x - ox) / scale, ly = (y - oy) / scale;
    if (ly >= footerTop()) return lx < logicalWidth * .5f ? -2 : -3;
    if (ly < gridTop()) return -1;
    int cols = logicalWidth > logicalHeight ? 5 : 3;
    float cw = cellWidth(), step = cw + cellGap();
    int col = (int) (lx / step);
    if (col < 0 || col >= cols || lx - col * step > cw) return -1;
    float bounded = Math.max(0, Math.min(maximumScroll(), scrollY));
    int row = (int) ((ly - gridTop() + bounded) / cellHeight());
    int index = row * cols + col;
    return index >= 0 && index < visibleApps().size() ? index : -1;
  }
  @Override public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      downX = e.getX(); downY = lastTouchY = e.getY(); dragging = false;
      pressed = hit(downX, downY); invalidate(); return true;
    }
    if (action == MotionEvent.ACTION_MOVE) {
      float totalY = (e.getY() - downY) / Math.max(.01f, scale);
      if (!dragging && Math.abs(totalY) > slop) { dragging = true; pressed = -1; }
      if (dragging) {
        scrollY = Math.max(0, Math.min(maximumScroll(), scrollY - (e.getY() - lastTouchY) / Math.max(.01f, scale)));
        lastTouchY = e.getY(); invalidate();
      }
      return true;
    }
    if (action == MotionEvent.ACTION_UP) {
      int target = pressed; pressed = -1; invalidate();
      if (target >= 0 && !dragging && hit(e.getX(), e.getY()) == target) {
        List<App> apps = visibleApps();
        if (target < apps.size() && host != null) host.onOpen(apps.get(target).title);
      } else if (target == -2 && !dragging && host != null) host.onOptions();
      else if (target == -3 && !dragging && host != null) host.onBack();
      dragging = false; performClick(); return true;
    }
    if (action == MotionEvent.ACTION_CANCEL) { pressed = -1; dragging = false; invalidate(); return true; }
    return true;
  }
  @Override public boolean performClick(){super.performClick();return true;}
}
