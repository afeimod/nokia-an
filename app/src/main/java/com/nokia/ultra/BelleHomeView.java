package com.nokia.ultra;

import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A live, touch-first Belle home page. All coordinates below are logical LCD pixels. */
public final class BelleHomeView extends View {
  public interface Host {
    void onClock();
    void onMusic();
    void onContacts();
    void onWeb();
    void onStore();
    void onMaps();
    void onPage(int page);
    default void onMusicPrevious(){onMusic();}
    default void onMusicToggle(){onMusic();}
    default void onMusicNext(){onMusic();}
    default void onMenu() { }
    default void onCall() { }
    default void onOptions() { }
  }

  private static final float WIDTH = 360f, HEIGHT = 540f;
  private float logicalWidth=WIDTH, logicalHeight=HEIGHT;
  private boolean landscape, customTheme;
  private int themeBackground=0xff10191d,themeAccent=0xff35a9cb,themeForeground=Color.WHITE;
  private static final int CLOCK = 0, MUSIC = 1, CONTACTS = 2, WEB = 3, STORE = 4, MAPS = 5;
  private final Host host;
  private final Bitmap[] icons = new Bitmap[4];
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Path path = new Path();
  private final RectF tile = new RectF();
  private final RectF[] targets = {
      new RectF(20, 14, 340, 170), new RectF(20, 184, 340, 388),
      new RectF(16, 400, 98, 492), new RectF(98, 400, 180, 492),
      new RectF(180, 400, 262, 492), new RectF(262, 400, 344, 492)
  };
  private final SimpleDateFormat hours = new SimpleDateFormat("hh", Locale.CHINA);
  private final SimpleDateFormat minutes = new SimpleDateFormat("mm", Locale.CHINA);
  private final SimpleDateFormat dates = new SimpleDateFormat("dd/MM/yyyy", Locale.UK);
  private final float touchSlop;
  private String hour = "", minute = "", date = "";
  private float contentScale = 1, contentLeft, contentTop;
  private float downX, downY;
  private int pressedTarget = -1, pointer = -1, pageIndex;
  private boolean tracking, moved, attached, hostWallpaper, musicBound;
  private MusicPlaybackService musicService;
  private String musicTitle = "", musicArtist = "";
  private MediaPlayerPanel.State musicState = MediaPlayerPanel.State.IDLE;
  private final MusicPlaybackService.Listener musicListener = service -> updateMusic(service);
  private final ServiceConnection musicConnection = new ServiceConnection() {
    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
      if (!attached || !(binder instanceof MusicPlaybackService.LocalBinder)) return;
      musicService = ((MusicPlaybackService.LocalBinder) binder).service();
      musicService.addListener(musicListener);
      updateMusic(musicService);
    }
    @Override public void onServiceDisconnected(ComponentName name) {
      if (musicService != null) musicService.removeListener(musicListener);
      musicService = null;
      musicTitle = musicArtist = "";
      musicState = MediaPlayerPanel.State.IDLE;
      invalidate();
    }
  };
  private final Runnable clockTick = new Runnable() {
    @Override public void run() {
      if (!attached) return;
      updateClock();
      // Align each tick with the next wall-clock second, including after a clock adjustment.
      long remainder = System.currentTimeMillis() % 1000;
      postDelayed(this, 1000 - (remainder + 1000) % 1000);
    }
  };

  /** Icons are borrowed, in contacts / web / store / maps order; null entries use drawn icons. */
  public BelleHomeView(Context context, Bitmap[] dockIcons, Host host) {
    super(context);
    this.host = host;
    if (dockIcons != null)
      System.arraycopy(dockIcons, 0, icons, 0, Math.min(icons.length, dockIcons.length));
    touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    setFocusable(true);
    setClickable(true);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    updateClock();
  }

  public void setThemeColors(int background,int accent,int foreground){themeBackground=background;themeAccent=accent;themeForeground=foreground;customTheme=true;invalidate();}
  public void setHostWallpaper(boolean enabled) {
    if (hostWallpaper == enabled) return;
    hostWallpaper = enabled;
    invalidate();
  }

  public void setPage(int page) {
    int next = Math.max(0, Math.min(5, page));
    if (next == pageIndex) return;
    pageIndex = next;
    invalidate();
  }

  private void updateClock() {
    // Re-read the zone so changing the device time zone does not leave a stale home clock.
    java.util.TimeZone zone = java.util.TimeZone.getDefault();
    hours.setTimeZone(zone); minutes.setTimeZone(zone); dates.setTimeZone(zone);
    Date now = new Date();
    String newHour = hours.format(now), newMinute = minutes.format(now), newDate = dates.format(now);
    if (!newHour.equals(hour) || !newMinute.equals(minute) || !newDate.equals(date)) {
      hour = newHour; minute = newMinute; date = newDate;
      setContentDescription("桌面，" + hour + ":" + minute + "，" + date
          + "。时钟、音乐、名片夹、浏览器、商店、地图。");
      invalidate();
    }
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    attached = true;
    removeCallbacks(clockTick);
    clockTick.run();
    Context app = getContext().getApplicationContext();
    musicBound = app.bindService(new Intent(app, MusicPlaybackService.class),
        musicConnection, Context.BIND_AUTO_CREATE);
  }

  @Override protected void onDetachedFromWindow() {
    attached = false;
    removeCallbacks(clockTick);
    tracking = false;
    pressedTarget = pointer = -1;
    if (musicService != null) musicService.removeListener(musicListener);
    musicService = null;
    if (musicBound) {
      try { getContext().getApplicationContext().unbindService(musicConnection); }
      catch (IllegalArgumentException ignored) { }
    }
    musicBound = false;
    super.onDetachedFromWindow();
  }

  private void updateMusic(MusicPlaybackService service) {
    if (!attached || service == null) return;
    MediaPlayerPanel.Track track = service.currentTrack();
    String title = track == null ? "" : track.title;
    String artist = track == null ? "" : track.artist;
    MediaPlayerPanel.State state = service.state();
    if (!title.equals(musicTitle) || !artist.equals(musicArtist) || state != musicState) {
      musicTitle = title; musicArtist = artist; musicState = state;
      setContentDescription("桌面音乐，" + (title.isEmpty() ? "未播放音乐"
          : title + (artist.isEmpty() ? "" : "，" + artist)) + "，"
          + (state == MediaPlayerPanel.State.PLAYING ? "正在播放" : "已暂停"));
      invalidate();
    }
  }

  private void musicPrevious() {
    if (musicService != null && musicService.currentTrack() != null) musicService.previous();
    else host.onMusicPrevious();
  }
  private void musicToggle() {
    if (musicService != null && musicService.currentTrack() != null) musicService.toggle();
    else host.onMusicToggle();
  }
  private void musicNext() {
    if (musicService != null && musicService.currentTrack() != null) musicService.next();
    else host.onMusicNext();
  }

  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    contentScale = Math.min(w / logicalWidth, h / logicalHeight);
    contentLeft = (w - logicalWidth * contentScale) / 2f;
    contentTop = (h - logicalHeight * contentScale) / 2f;
    landscape = w > h;
    logicalWidth=landscape?640:360;
    logicalHeight=logicalWidth*(h/(float)Math.max(1,w));
    if (landscape) {
      float panelBottom=Math.max(148,logicalHeight*.56f), dockTop=logicalHeight*.68f;
      targets[0].set(12,8,312,panelBottom); targets[1].set(326,8,628,panelBottom);
      targets[2].set(16,dockTop,166,logicalHeight-4); targets[3].set(166,dockTop,316,logicalHeight-4);
      targets[4].set(316,dockTop,466,logicalHeight-4); targets[5].set(466,dockTop,624,logicalHeight-4);
    } else {
      logicalWidth=360; logicalHeight=logicalWidth*(h/(float)Math.max(1,w));
      targets[0].set(20,14,340,170); targets[1].set(20,184,340,388);
      targets[2].set(16,400,98,492); targets[3].set(98,400,180,492);
      targets[4].set(180,400,262,492); targets[5].set(262,400,344,492);
    }
    contentScale = Math.min(w / logicalWidth, h / logicalHeight);
    contentLeft = (w - logicalWidth * contentScale) / 2f;
    contentTop = (h - logicalHeight * contentScale) / 2f;
    tracking = false;
    pressedTarget = pointer = -1;
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (getWidth() <= 0 || getHeight() <= 0 || contentScale <= 0) return;
    drawWallpaper(canvas);
    int save = canvas.save();
    canvas.translate(contentLeft, contentTop);
    canvas.scale(contentScale, contentScale);
    if (landscape) {
      drawLandscape(canvas);
    } else {
      drawClock(canvas);
      drawMusic(canvas);
      drawDock(canvas);
    }
    drawBottomNavigation(canvas);
    canvas.restoreToCount(save);
  }

  /** Procedural feather strands keep the wallpaper independent of UI screenshots. */
  private void drawWallpaper(Canvas canvas) {
    if (hostWallpaper) return;
    int save = canvas.save();
    canvas.scale(getWidth() / logicalWidth, getHeight() / logicalHeight);
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(customTheme
        ? new LinearGradient(0,0,logicalWidth,logicalHeight,new int[]{themeAccent,themeBackground,themeBackground},null,Shader.TileMode.CLAMP)
        : new LinearGradient(300, 0, 90, logicalHeight,
            new int[] {0xffffd21e, 0xffec7b17, 0xffbb431c, 0xff6f8190, 0xff263f51},
            new float[] {0, .24f, .48f, .76f, 1}, Shader.TileMode.CLAMP));
    canvas.drawRect(0, 0, logicalWidth, logicalHeight, paint);
    paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE);
    int strands=landscape?120:160;
    for (int n = 0; n < strands; n++) {
      float t = n / (float)(strands-1);
      float spineX = logicalWidth - logicalWidth*.89f*t, spineY = -25 + (logicalHeight+20)*t;
      float reach = 90 + 125 * (float) Math.sin(t * Math.PI);
      paint.setStrokeWidth(n % 5 == 0 ? 1.2f : .65f);
      paint.setColor(t < .48f ? Color.argb(55 + n % 26, 255, 222, 100)
          : Color.argb(45 + n % 35, 185, 210, 221));
      path.reset();
      path.moveTo(spineX, spineY);
      path.cubicTo(spineX - reach * .35f, spineY - 45,
          spineX - reach * .8f, spineY - 65, spineX - reach, spineY - 145);
      canvas.drawPath(path, paint);
      paint.setColor(t < .48f ? 0x40a52d0c : 0x40243243);
      path.reset();
      path.moveTo(spineX + 2, spineY + 2);
      path.cubicTo(spineX + reach * .30f, spineY + 8,
          spineX + reach * .8f, spineY - 12, spineX + reach, spineY - 82);
      canvas.drawPath(path, paint);
    }
    paint.setStrokeWidth(1.5f);
    paint.setColor(0x55f2dfa3);
    path.reset(); path.moveTo(logicalWidth, -25); path.cubicTo(logicalWidth*.72f, logicalHeight*.23f, logicalWidth*.42f, logicalHeight*.68f, logicalWidth*.11f, logicalHeight*.94f);
    canvas.drawPath(path, paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(new LinearGradient(0, 0, 0, logicalHeight,
        new int[] {0x08000000, 0x05000000, 0x800b1c28}, null, Shader.TileMode.CLAMP));
    canvas.drawRect(0, 0, logicalWidth, logicalHeight, paint);
    paint.setShader(null);
    canvas.restoreToCount(save);
  }

  private void drawBottomNavigation(Canvas canvas) {
    float barTop = logicalHeight - 54;
    paint.setShader(new LinearGradient(0, barTop, 0, logicalHeight,
        new int[] {0x00000000, 0x5510161b}, null, Shader.TileMode.CLAMP));
    canvas.drawRect(0, barTop, logicalWidth, logicalHeight, paint);
    paint.setShader(null); paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(2.2f); paint.setColor(themeForeground); paint.setStrokeCap(Paint.Cap.ROUND);
    float leftX = 34, midX = logicalWidth / 2f, rightX = logicalWidth - 34, iconY = barTop + 19;
    for (int row = 0; row < 2; row++) for (int col = 0; col < 2; col++) {
      tile.set(leftX - 10 + col * 11, iconY - 8 + row * 11,
          leftX - 2 + col * 11, iconY - 0 + row * 11);
      canvas.drawRoundRect(tile, 1.5f, 1.5f, paint);
    }
    path.reset(); path.moveTo(midX - 12, iconY - 12);
    path.cubicTo(midX - 16, iconY - 7, midX - 4, iconY + 9, midX + 8, iconY + 12);
    path.lineTo(midX + 13, iconY + 6); path.lineTo(midX + 6, iconY + 1);
    path.lineTo(midX + 1, iconY + 4); path.cubicTo(midX - 4, iconY + 1, midX - 6, iconY - 3, midX - 5, iconY - 7);
    path.lineTo(midX - 1, iconY - 10); path.close(); canvas.drawPath(path, paint);
    for (int row = 0; row < 3; row++)
      canvas.drawLine(rightX - 10, iconY - 8 + row * 8, rightX + 10, iconY - 8 + row * 8, paint);
    paint.setStyle(Paint.Style.FILL); paint.setStrokeCap(Paint.Cap.BUTT);
    text(canvas, "菜单", leftX + 22, logicalHeight - 5, 10, themeForeground, false);
    text(canvas, "拨号", midX, logicalHeight - 5, 10, themeForeground, false);
  }

  private void drawLandscape(Canvas canvas) {
    float panelBottom=Math.max(148,logicalHeight*.56f),dockY=logicalHeight*.82f,labelY=logicalHeight*.95f;
    RectF leftPanel=new RectF(12,8,312,panelBottom),rightPanel=new RectF(326,8,628,panelBottom);
    panel(canvas,leftPanel,customTheme?(themeBackground&0xddffffff)|0x22000000:0xb81c1917,10);
    panel(canvas,rightPanel,customTheme?(themeBackground&0xddffffff)|0x22000000:0xa412171b,10);
    text(canvas,hour+":"+minute,160,panelBottom*.46f,Math.min(76,panelBottom*.42f),themeForeground,true);
    text(canvas,date,160,panelBottom*.80f,15,themeForeground,false);
    text(canvas,"♫",478,panelBottom*.24f,29,themeForeground,false);
    drawCurrentTrack(canvas,478,panelBottom*.46f,panelBottom*.64f,16,11);
    float controlsY=panelBottom*.77f;
    drawTransportButton(canvas,0,420,controlsY);drawTransportButton(canvas,1,478,controlsY);drawTransportButton(canvas,2,536,controlsY);
    String[] captions={"名片夹","浏览器","商店","地图"};int[] colors={0xffb75128,0xff287aa1,0xff498c32,0xff566a81};
    for(int n=0;n<4;n++){float x=91+n*152;tile.set(x-23,dockY-23,x+23,dockY+23);panel(canvas,tile,colors[n],10);
      if(icons[n]!=null&&!icons[n].isRecycled()){float f=Math.min(42f/icons[n].getWidth(),42f/icons[n].getHeight());float iw=icons[n].getWidth()*f,ih=icons[n].getHeight()*f;tile.set(x-iw/2,dockY-ih/2,x+iw/2,dockY+ih/2);paint.setShader(null);paint.setStyle(Paint.Style.FILL);canvas.drawBitmap(icons[n],null,tile,paint);}else drawLandscapeFallback(canvas,n,x,dockY,colors[n]);
      text(canvas,captions[n],x,labelY,13,themeForeground,false);
    }
  }
  private void drawTransportButton(Canvas canvas,int kind,float x,float y){
    tile.set(x-23,y-17,x+23,y+17);panel(canvas,tile,0xa92a3034,6);paint.setColor(themeForeground);paint.setStyle(Paint.Style.FILL);
    if(kind==1&&musicState==MediaPlayerPanel.State.PLAYING){canvas.drawRoundRect(x-7,y-9,x-3,y+9,1.5f,1.5f,paint);canvas.drawRoundRect(x+3,y-9,x+7,y+9,1.5f,1.5f,paint);}else if(kind==1)triangle(canvas,x-6,y-9,x+9,y,x-6,y+9);else{float d=kind==0?-1:1;canvas.drawRect(x+d*9-1.5f,y-9,x+d*9+1.5f,y+9,paint);triangle(canvas,x+d*6,y,x-d*6,y-9,x-d*6,y+9);}
  }

  private void drawLandscapeFallback(Canvas canvas,int kind,float x,float y,int color){
    tile.set(x-23,y-23,x+23,y+23);panel(canvas,tile,color,10);paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);
    if(kind==0){canvas.drawCircle(x,y-6,6,paint);tile.set(x-12,y+1,x+12,y+17);canvas.drawRoundRect(tile,10,10,paint);}else if(kind==1){canvas.drawCircle(x,y,14,paint);tile.set(x-6,y-14,x+6,y+14);canvas.drawOval(tile,paint);canvas.drawLine(x-13,y,x+13,y,paint);}else if(kind==2){tile.set(x-12,y-8,x+12,y+14);canvas.drawRoundRect(tile,3,3,paint);tile.set(x-7,y-16,x+7,y-4);canvas.drawArc(tile,180,180,false,paint);}else{path.reset();path.moveTo(x-15,y-12);path.lineTo(x,y-17);path.lineTo(x+15,y-12);path.lineTo(x+15,y+13);path.lineTo(x,y+18);path.lineTo(x-15,y+13);path.close();canvas.drawPath(path,paint);canvas.drawLine(x,y-14,x,y+15,paint);}paint.setStyle(Paint.Style.FILL);
  }

  private void drawClock(Canvas canvas) {
    panel(canvas, targets[CLOCK], 0xb81c1917, 9);
    clockTile(canvas, 40, hour);
    clockTile(canvas, 186, minute);
    text(canvas, date, 180, 155, 15, themeForeground, false);
  }

  private void clockTile(Canvas canvas, float left, String value) {
    tile.set(left, 22, left + 134, 139);
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(new LinearGradient(0, 22, 0, 139,
        new int[] {0xff414141, 0xff1b1b1b, 0xff080808}, null, Shader.TileMode.CLAMP));
    canvas.drawRoundRect(tile, 7, 7, paint);
    paint.setShader(null);
    text(canvas, value, left + 67, 82, 82, themeForeground, true);
    paint.setColor(0x9a000000); paint.setStrokeWidth(1.2f);
    canvas.drawLine(left + 1, 80, left + 133, 80, paint);
    paint.setColor(0x65bcbcbc); paint.setStrokeWidth(.7f);
    canvas.drawLine(left + 2, 81, left + 132, 81, paint);
    paint.setColor(0xff747474);
    canvas.drawRect(left - 1, 75, left + 2, 86, paint);
    canvas.drawRect(left + 132, 75, left + 135, 86, paint);
  }

  private void drawCurrentTrack(Canvas canvas, float x, float titleY, float detailY, float titleSize, float detailSize) {
    String title = musicTitle.isEmpty() ? "未播放音乐" : musicTitle;
    String status = musicState == MediaPlayerPanel.State.PLAYING ? "正在播放"
        : musicState == MediaPlayerPanel.State.LOADING || musicState == MediaPlayerPanel.State.BUFFERING ? "正在加载"
        : musicState == MediaPlayerPanel.State.ERROR ? "播放失败" : "已暂停";
    String detail = musicTitle.isEmpty() ? "点按打开音乐播放器"
        : musicArtist.isEmpty() ? status : musicArtist + " · " + status;
    paint.setTextSize(titleSize);
    title = android.text.TextUtils.ellipsize(title, new android.text.TextPaint(paint),
        276, android.text.TextUtils.TruncateAt.END).toString();
    paint.setTextSize(detailSize);
    detail = android.text.TextUtils.ellipsize(detail, new android.text.TextPaint(paint),
        276, android.text.TextUtils.TruncateAt.END).toString();
    text(canvas, title, x, titleY, titleSize, themeForeground, false);
    text(canvas, detail, x, detailY, detailSize, themeForeground, false);
  }

  private void drawMusic(Canvas canvas) {
    panel(canvas, targets[MUSIC], 0xa412171b, 8);
    text(canvas, "♫", 180, 229, 39, 0xffdce3e6, false);
    drawCurrentTrack(canvas,180,273,299,19,12);
    
    for (int n = 0; n < 3; n++) {
      float x = 112 + n * 68;
      tile.set(x - 25, 327, x + 25, 369);
      panel(canvas, tile, 0xa92a3034, 5);
      paint.setColor(0xffe0e6e9); paint.setStyle(Paint.Style.FILL);
      if(n==1 && musicState==MediaPlayerPanel.State.PLAYING){canvas.drawRect(x-8,338,x-3,358,paint);canvas.drawRect(x+3,338,x+8,358,paint);}
      else if (n == 1) triangle(canvas, x - 6, 337, x + 9, 348, x - 6, 359);
      else {
        float direction = n == 0 ? -1 : 1;
        canvas.drawRect(x + direction * 10 - 1.5f, 338,
            x + direction * 10 + 1.5f, 358, paint);
        triangle(canvas, x + direction * 7, 348,
            x - direction * 6, 338, x - direction * 6, 358);
      }
    }
  }

  private void drawDock(Canvas canvas) {
    String[] captions = {"名片夹", "浏览器", "商店", "地图"};
    for (int n = 0; n < 4; n++) {
      float x = 57 + n * 82;
      tile.set(x - 27, 407, x + 27, 461);
      Bitmap icon = icons[n];
      if (icon != null && !icon.isRecycled()) {
        paint.setShader(null); paint.setColor(Color.WHITE); paint.setStyle(Paint.Style.FILL);
        float factor = Math.min(54f / icon.getWidth(), 54f / icon.getHeight());
        float w = icon.getWidth() * factor, h = icon.getHeight() * factor;
        tile.set(x - w / 2, 434 - h / 2, x + w / 2, 434 + h / 2);
        canvas.drawBitmap(icon, null, tile, paint);
      } else drawFallbackIcon(canvas, n, x);
      text(canvas, captions[n], x, 478, 14, themeForeground, false);
    }
  }

  private void drawFallbackIcon(Canvas canvas, int kind, float x) {
    int[] colors = {0xffb75128, 0xff287aa1, 0xff498c32, 0xff566a81};
    tile.set(x - 25, 409, x + 25, 459);
    panel(canvas, tile, colors[kind], 11);
    paint.setShader(null); paint.setColor(Color.WHITE); paint.setStyle(Paint.Style.FILL);
    if (kind == 0) {
      canvas.drawCircle(x, 425, 7, paint);
      tile.set(x - 13, 435, x + 13, 451); canvas.drawRoundRect(tile, 8, 8, paint);
    } else if (kind == 1) {
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
      canvas.drawCircle(x, 434, 17, paint);
      tile.set(x - 8, 417, x + 8, 451); canvas.drawOval(tile, paint);
      canvas.drawLine(x - 16, 429, x + 16, 429, paint);
      canvas.drawLine(x - 16, 440, x + 16, 440, paint);
    } else if (kind == 2) {
      tile.set(x - 13, 429, x + 13, 450); canvas.drawRoundRect(tile, 2, 2, paint);
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f);
      tile.set(x - 7, 420, x + 7, 436); canvas.drawArc(tile, 180, 180, false, paint);
    } else {
      paint.setColor(0xfff0e4b6);
      path.reset(); path.moveTo(x - 17, 422); path.lineTo(x - 5, 417);
      path.lineTo(x + 6, 423); path.lineTo(x + 17, 418); path.lineTo(x + 17, 446);
      path.lineTo(x + 5, 451); path.lineTo(x - 6, 445); path.lineTo(x - 17, 450);
      path.close(); canvas.drawPath(path, paint);
      paint.setColor(0xffce4829); canvas.drawCircle(x + 3, 429, 6, paint);
      triangle(canvas, x - 1, 432, x + 7, 432, x + 3, 441);
    }
    paint.setStyle(Paint.Style.FILL);
  }

  private void panel(Canvas canvas, RectF bounds, int color, float radius) {
    paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(color);
    canvas.drawRoundRect(bounds, radius, radius, paint);
  }

  private void triangle(Canvas canvas, float x1, float y1, float x2, float y2,
      float x3, float y3) {
    path.reset(); path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3);
    path.close(); canvas.drawPath(path, paint);
  }

  private void text(Canvas canvas, String value, float x, float y, float size, int color,
      boolean bold) {
    paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(color);
    paint.setTextSize(size); paint.setTextAlign(Paint.Align.CENTER);
    paint.setTypeface(bold ? Typeface.create("sans-serif-condensed", Typeface.BOLD) : Typeface.DEFAULT);
    canvas.drawText(value, x, y - (paint.ascent() + paint.descent()) / 2, paint);
  }

  private int targetAt(float viewX, float viewY) {
    if (contentScale <= 0) return -1;
    float x = (viewX - contentLeft) / contentScale;
    float y = (viewY - contentTop) / contentScale;
    float navTop = logicalHeight - 54;
    if (y >= navTop) {
      if (x < logicalWidth * .31f) return 9;
      if (x < logicalWidth * .69f) return 10;
      return 11;
    }
    if(host!=null){
      float[] xs=landscape?new float[]{420,478,536}:new float[]{112,180,248};
      float cy=landscape?Math.max(148,logicalHeight*.56f)*.77f:348;
      for(int i=0;i<3;i++)if(x>=xs[i]-27&&x<=xs[i]+27&&y>=cy-20&&y<=cy+20)return 6+i;
    }
    for (int n = 0; n < targets.length; n++) if (targets[n].contains(x, y)) return n;
    return -1;
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    if (!isEnabled()) return false;
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      tracking = true; moved = false;
      pointer = event.getPointerId(0);
      downX = event.getX(); downY = event.getY();
      pressedTarget = targetAt(downX, downY);
      return true;
    }
    if (!tracking) return false;
    if (action == MotionEvent.ACTION_POINTER_DOWN) moved = true;
    if (action == MotionEvent.ACTION_MOVE) {
      int index = event.findPointerIndex(pointer);
      if (index < 0) moved = true;
      else if (Math.hypot(event.getX(index) - downX, event.getY(index) - downY) > touchSlop)
        moved = true;
      return true;
    }
    if (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == pointer) {
      tracking = false; pressedTarget = pointer = -1;
      return true;
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      int index = event.findPointerIndex(pointer);
      if (action == MotionEvent.ACTION_UP && index >= 0) {
        float x = event.getX(index), y = event.getY(index);
        if (!moved && pressedTarget >= 0 && pressedTarget == targetAt(x, y)) {
          performClick();
          activate(pressedTarget);
        }
      }
      tracking = false; pressedTarget = pointer = -1;
      return true;
    }
    return true;
  }

  private void activate(int target) {
    if(target==6){musicPrevious();return;}
    if(target==7){musicToggle();return;}
    if(target==8){musicNext();return;}
    if(target==9){if(host!=null)host.onMenu();return;}
    if(target==10){if(host!=null)host.onCall();return;}
    if(target==11){if(host!=null)host.onOptions();return;}
    if (target >= 6) { choosePage(target - 6); return; }
    if (host == null) return;
    switch (target) {
      case CLOCK: host.onClock(); break;
      case MUSIC: host.onMusic(); break;
      case CONTACTS: host.onContacts(); break;
      case WEB: host.onWeb(); break;
      case STORE: host.onStore(); break;
      case MAPS: host.onMaps(); break;
      default: break;
    }
  }

  private void choosePage(int page) {
    setPage(page);
    if (host != null) host.onPage(pageIndex);
  }

  @Override public boolean performClick() {
    super.performClick();
    return true;
  }
}
