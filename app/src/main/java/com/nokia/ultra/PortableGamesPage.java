package com.nokia.ultra;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.widget.AppCompatTextView;
import com.nokia.ultra.consolecore.ConsoleCore;
import com.nokia.ultra.wie.WieCore;
import com.nokia.ultra.wie.WieSpeedPolicy;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** All portable-emulator pages live in the handset's logical LCD coordinate space. */
final class PortableGamesPage extends FrameLayout {
  interface Host {
    void exit();
    void lcdOrientation(String orientation);
    void requestPhoneStorage();
    void requestDirectory();
    default void gameLayout(String gameId, int width, int height, boolean active) {}
    default void editGameLayout() {}
    default void gameRotationSettings() {}
    default boolean isV5Edition() { return false; }
  }
  private static final String[] SYSTEMS = {"全部", "FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"};
  private final Activity activity;
  private final DeviceServices device;
  private final Host host;
  private final String category;
  private final PortableGameStore store;
  private final SharedPreferences settings;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final FrameLayout viewport, pages;
  private final ArrayList<TextView> choices = new ArrayList<>();
  private final ArrayList<Runnable> actions = new ArrayList<>();
  private final PortableKeyMapping.HeldButtons held = new PortableKeyMapping.HeldButtons();
  private final java.util.Set<String> commandOwners = new java.util.HashSet<>();
  private LinearLayout content;
  private TextView heading, footer;
  private ScrollView scroll;
  private PortableGameView game;
  private PortableGameStore.Entry current;
  private PortableKeyMapping mapping;
  private Runnable backAction, redraw;
  private String system = "全部", pageKind = "library";
  private FramelessLayout.Item gameScreenBounds;
  private boolean active, destroyed, busy, playing, overlayPaused;
  private int index, columns = 1, gridStart, slot, revision, statePage = -1;
  private long session;
  private String navigationOwner = "", navigationDirection = "";
  private final Runnable navigationRepeat = new Runnable() {
    @Override public void run() {
      if (destroyed || !active || overlayPaused || playing || navigationDirection.isEmpty()
          || !commandOwners.contains(navigationOwner)) return;
      moveMenu(navigationDirection);
      postDelayed(this, 80);
    }
  };

  PortableGamesPage(Activity activity, DeviceServices device, String category, Host host) {
    super(activity);
    this.activity = activity; this.device = device; this.host = host;
    this.category = "korean".equals(category) ? "korean" : "console";
    store = new PortableGameStore(activity.getFilesDir(), this.category);
    settings = activity.getSharedPreferences("portable_" + this.category, Activity.MODE_PRIVATE);
    slot = Math.max(0, Math.min(9, settings.getInt("slot", 0)));
    setBackgroundColor(Color.BLACK); setClipChildren(true); setClipToPadding(true);
    viewport = new FrameLayout(activity); addView(viewport, new LayoutParams(-1, -1));
    pages = new FrameLayout(activity); addView(pages, new LayoutParams(-1, -1));
    setContentDescription(title() + "，所有页面位于机身 LCD，机身键盘控制");
    library();
  }
  String resourceKind() { return "portable:" + category; }
  void setGameScreenBounds(FramelessLayout.Item item) {
    gameScreenBounds = item;
    applyGameScreenBounds();
  }
  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    applyGameScreenBounds();
  }
  private void applyGameScreenBounds() {
    if (viewport == null) return;
    int pageWidth = getWidth(), pageHeight = getHeight();
    if (pageWidth <= 0 || pageHeight <= 0) return;
    FramelessLayout.Item bounds = playing ? gameScreenBounds : null;
    int left = bounds == null ? 0 : Math.round(bounds.left * pageWidth);
    int top = bounds == null ? 0 : Math.round(bounds.top * pageHeight);
    int width = bounds == null ? pageWidth : Math.max(1, Math.round(bounds.width * pageWidth));
    int height = bounds == null ? pageHeight : Math.max(1, Math.round(bounds.height * pageHeight));
    FrameLayout.LayoutParams viewportParams = new FrameLayout.LayoutParams(width, height);
    viewportParams.leftMargin = left;
    viewportParams.topMargin = top;
    viewport.setLayoutParams(viewportParams);
    if (game != null) {
      FrameLayout.LayoutParams gameParams = new FrameLayout.LayoutParams(-1, -1);
      game.setLayoutParams(gameParams);
    }
  }
  boolean needsVirtualControls() { return active && playing && current != null; }
  String virtualControlProfile() {
    return !needsVirtualControls() ? "" : korean() ? "KOREAN" : current.system;
  }
  boolean supportsVirtualKey(String key) { return canHoldKey(key); }
  String virtualKeyLabel(String key) {
    if (mapping == null) return key;
    String id = mapping.targetId(key);
    if (id == null || "NONE".equals(id) || "MENU".equals(id)) return key;
    for (PortableKeyMapping.Target target : PortableKeyMapping.targets(korean() ? "KOREAN" : current.system))
      if (id.equals(target.id)) return target.label;
    return key;
  }
  private boolean korean() { return "korean".equals(category); }
  private String title() { return korean() ? "韩版模拟器" : "小型主机"; }
  private TextView text(String value, int size) {
    TextView v = new TextView(activity); v.setText(value); v.setTextColor(Color.WHITE);
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size); v.setIncludeFontPadding(false);
    v.setPadding(5, 5, 5, 5); v.setGravity(Gravity.CENTER_VERTICAL); return v;
  }
  private final class SquareTile extends AppCompatTextView {
    SquareTile() { super(activity); }
    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
      int side = MeasureSpec.getSize(widthMeasureSpec);
      if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) side = getSuggestedMinimumWidth();
      side = Math.max(1, side);
      super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY));
    }
  }
  /** Fixed cells avoid GridLayout's zero-width/weight measurement changing row heights. */
  private final class ConsoleGrid extends GridLayout {
    ConsoleGrid() { super(activity); setColumnCount(3); }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
      int width = MeasureSpec.getSize(widthSpec);
      int side = Math.max(1, (width - 12) / 3);
      for (int i = 0; i < getChildCount(); i++) {
        GridLayout.LayoutParams p = (GridLayout.LayoutParams) getChildAt(i).getLayoutParams();
        p.width = side; p.height = side;
        p.rowSpec = GridLayout.spec(i / 3);
        p.columnSpec = GridLayout.spec(i % 3);
      }
      super.onMeasure(widthSpec, heightSpec);
    }
  }
  private android.graphics.drawable.Drawable tileFace(boolean selected) {
    android.graphics.drawable.GradientDrawable shadow = new android.graphics.drawable.GradientDrawable();
    shadow.setColor(0xff031522); shadow.setCornerRadius(7);
    android.graphics.drawable.GradientDrawable face = new android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        selected ? new int[] {0xffe8faff, 0xffa6daf4, 0xff69acd4}
                 : new int[] {0xff447995, 0xff28516d, 0xff17364f});
    face.setCornerRadius(6); face.setStroke(1, selected ? 0xffeffcff : 0xff6695ad);
    android.graphics.drawable.GradientDrawable highlight = new android.graphics.drawable.GradientDrawable();
    highlight.setColor(Color.TRANSPARENT); highlight.setCornerRadius(5);
    highlight.setStroke(1, selected ? 0xffbfe9fa : 0xff365d76);
    android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
        new android.graphics.drawable.Drawable[] {shadow, face, highlight});
    layers.setLayerInset(0, 0, 3, 0, 0);
    layers.setLayerInset(1, 0, 0, 0, 4);
    layers.setLayerInset(2, 2, 2, 2, 6);
    return layers;
  }
  private void styleTile(TextView tile) {
    android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
    states.addState(new int[] {android.R.attr.state_selected}, tileFace(true));
    states.addState(new int[] {android.R.attr.state_pressed}, tileFace(true));
    states.addState(new int[] {}, tileFace(false));
    tile.setBackground(states);
    tile.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15);
    tile.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    tile.setEllipsize(android.text.TextUtils.TruncateAt.END);
    tile.setPadding(5, 5, 5, 9);
  }
  private Bitmap gameIcon(PortableGameStore.Entry entry) {
    if (!korean() || entry.packageFile == null) return null;
    try (ZipFile archive = new ZipFile(entry.packageFile)) {
      String[] preferred = {"small.png", "middle.png", "big.png"};
      for (String wanted : preferred) {
        java.util.Enumeration<? extends ZipEntry> all = archive.entries();
        while (all.hasMoreElements()) {
          ZipEntry candidate = all.nextElement();
          String name = candidate.getName(); int slash = name.lastIndexOf('/');
          if (!candidate.isDirectory() && name.substring(slash + 1).equalsIgnoreCase(wanted)) {
            try (InputStream input = archive.getInputStream(candidate)) {
              Bitmap decoded = BitmapFactory.decodeStream(input);
              if (decoded != null) return decoded;
            }
          }
        }
      }
    } catch (Exception ignored) { }
    return null;
  }
  private void pauseInput() { releaseKeys(); if (game != null) game.setPaused(true); }
  private void page(String title, String kind, Runnable back, Runnable refresh) {
    removeCallbacks(navigationRepeat); navigationDirection = ""; navigationOwner = "";
    pauseInput(); playing = false; revision++; pageKind = kind; redraw = refresh;
    applyGameScreenBounds();
    pages.removeAllViews(); pages.setVisibility(VISIBLE); pages.setBackgroundColor(0xff092744);
    choices.clear(); actions.clear(); index = 0; columns = 1; gridStart = Integer.MAX_VALUE; backAction = back;
    LinearLayout root = new LinearLayout(activity); root.setOrientation(LinearLayout.VERTICAL);
    pages.addView(root, new LayoutParams(-1, -1));
    heading = text(title, 20); heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    heading.setSingleLine(true); heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
    heading.setBackgroundColor(0xff164b71); root.addView(heading, new LinearLayout.LayoutParams(-1, 32));
    scroll = new ScrollView(activity); scroll.setFillViewport(false); scroll.setBackgroundColor(0xff092744);
    content = new LinearLayout(activity); content.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout keys = new LinearLayout(activity); keys.setBackgroundColor(0xff164b71);
    TextView select = text("选择", 18); select.setGravity(Gravity.CENTER);
    select.setOnClickListener(v -> accept()); keys.addView(select, new LinearLayout.LayoutParams(0, 30, 1));
    footer = text("菜单", 18); footer.setGravity(Gravity.CENTER); footer.setOnClickListener(v -> options());
    keys.addView(footer, new LinearLayout.LayoutParams(0, 30, 1));
    TextView cancel = text("返回", 18); cancel.setGravity(Gravity.CENTER); cancel.setOnClickListener(v -> back());
    keys.addView(cancel, new LinearLayout.LayoutParams(0, 30, 1)); root.addView(keys);
  }
  private TextView choice(String label, Runnable action) { return choice(label, action, false); }
  private TextView choice(String label, Runnable action, boolean square) {
    TextView row = square ? new SquareTile() : new TextView(activity);
    row.setText(label); row.setTextColor(Color.WHITE); row.setTextSize(TypedValue.COMPLEX_UNIT_PX, 20);
    row.setIncludeFontPadding(false); row.setPadding(5, 5, 5, 5); row.setGravity(Gravity.CENTER_VERTICAL);
    row.setFocusable(true); row.setFocusableInTouchMode(true); final int position = choices.size();
    choices.add(row); actions.add(action);
    row.setOnClickListener(v -> { select(position); action.run(); });
    row.setOnFocusChangeListener((v, focus) -> { if (focus) select(position); });
    return row;
  }
  private void row(String label, Runnable action) { content.addView(choice(label, action), new LinearLayout.LayoutParams(-1, -2)); }
  private void explanation(String body) { content.addView(text(body, 18), new LinearLayout.LayoutParams(-1, -2)); }
  private void select(int position) {
    if (choices.isEmpty()) return;
    index = Math.max(0, Math.min(position, choices.size() - 1));
    for (int i = 0; i < choices.size(); i++) {
      TextView v = choices.get(i); boolean selected = index == i;
      v.setSelected(selected); v.setTextColor(selected ? 0xff092744 : Color.WHITE);
      if (!(v instanceof SquareTile)) v.setBackgroundColor(selected ? 0xffb8e8ff : 0xff17405d);
      else v.setShadowLayer(1, 0, 1, selected ? 0x55ffffff : 0xff10283b);
    }
    TextView v = choices.get(index);
    v.post(() -> { if (!destroyed && index < choices.size() && choices.get(index) == v)
      v.requestRectangleOnScreen(new Rect(0, 0, v.getWidth(), v.getHeight()), false); });
  }
  private void accept() { if (!actions.isEmpty()) actions.get(index).run(); }
  private void move(String direction) { select(PortableMenuNavigation.move(index, choices.size(), gridStart, columns, direction)); }
  private void moveMenu(String direction) {
    if ("message".equals(pageKind) && ("UP".equals(direction) || "DOWN".equals(direction)))
      scroll.smoothScrollBy(0, "UP".equals(direction) ? -90 : 90);
    else move(direction);
  }
  void back() { if (playing) options(); else if (backAction != null) backAction.run(); }

  private void library() {
    if (destroyed) return;
    page(title() + (korean() ? "" : " · " + system), "library", host::exit, this::library);
    row(busy ? "正在处理游戏文件…" : "＋ 导入" + (korean() ? "原始 ZIP" : " ROM / ZIP"), () -> { if (!busy) fileRoots(false); });
    if (!korean()) row("主机筛选：" + system, () -> choose("选择主机", SYSTEMS, Arrays.asList(SYSTEMS).indexOf(system),
        i -> { system = SYSTEMS[i]; library(); }, this::library));
    columns = korean() ? 1 : 3;
    gridStart = choices.size();
    final int owner = revision;
    io.execute(() -> {
      try {
        List<PortableGameStore.Entry> entries = store.list();
        post(() -> {
          if (destroyed || owner != revision) return;
            GridLayout grid = korean() ? new GridLayout(activity) : new ConsoleGrid(); grid.setColumnCount(korean() ? 1 : 3); columns = korean() ? 1 : 3; gridStart = choices.size();
            content.addView(grid, new LinearLayout.LayoutParams(-1, -2));
            int count = 0;
            // Korean ZIP entries display the game's bundled S/M/L icon in a one-column list.
            // Console systems use square, three-column tiles, matching the reference launcher.
            for (PortableGameStore.Entry entry : entries) {
              if (!"全部".equals(system) && !system.equals(entry.system)) continue;
              TextView tile = choice(korean() ? "" : entry.system + "\n" + entry.title,
                  () -> { if (!busy) run(entry); }, !korean());
              tile.setMinHeight(korean() ? 76 : 0); tile.setMaxLines(2); tile.setGravity(Gravity.CENTER);
              if (korean()) {
                Bitmap icon = gameIcon(entry);
                tile.setMinHeight(76);
                tile.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                tile.setPadding(8, 6, 8, 6);
                if (icon != null) {
                  android.graphics.drawable.Drawable drawable = new BitmapDrawable(activity.getResources(), icon);
                  drawable.setBounds(0, 0, 60, 60); tile.setCompoundDrawables(drawable, null, null, null);
                  tile.setText(entry.title); tile.setCompoundDrawablePadding(10);
                } else tile.setText("🎮  " + entry.title);
                tile.setContentDescription(entry.title);
              }
              tile.setOnLongClickListener(v -> { if (!busy) remove(entry); return true; });
              GridLayout.LayoutParams p = new GridLayout.LayoutParams();
              p.width = korean() ? -1 : 0; p.height = korean() ? -2 : -2;
              if (!korean()) { p.rowSpec = GridLayout.spec(count / 3); p.columnSpec = GridLayout.spec(count % 3); styleTile(tile); }
              p.setMargins(2, 2, 2, 2);
              grid.addView(tile, p); count++;
            }
            if (count == 0) explanation("暂无本地游戏。导入后在内屏方格中选择运行。长按游戏可卸载。");
            select(0);
        });
      } catch (Exception error) { post(() -> { if (!destroyed && owner == revision) message("读取失败", error.getMessage(), this::library); }); }
    });
    select(0);
  }
  private void fileRoots(boolean bios) {
    page(bios ? "选择 BIOS 所在目录" : "选择游戏所在目录", "files", this::returnFromFiles, () -> fileRoots(bios));
    row("手机文件", () -> files("手机文件", device.defaultFilesDirectory().getAbsolutePath(), bios, () -> fileRoots(bios)));
    row("F: 手机共享存储" + (PhoneStorage.isGranted(activity) ? "" : "（授权）"), () -> {
      if (!PhoneStorage.isGranted(activity)) { host.requestPhoneStorage(); return; }
      try { files("F: 手机存储", PhoneStorage.primaryRoot().getAbsolutePath(), bios, () -> fileRoots(bios)); }
      catch (Exception failure) { message("无法打开", failure.getMessage(), () -> fileRoots(bios)); }
    });
    for (DeviceServices.Row root : device.documentRoots()) row(root.title, () -> files(root.title, root.key, bios, () -> fileRoots(bios)));
    row("添加存储目录（系统授权）", host::requestDirectory);
    explanation("文件浏览、导入确认都在 LCD 内；新增目录授权由 Android 系统提供。"); select(0);
  }
  private boolean supported(String name, boolean bios) {
    String lower = name.toLowerCase(Locale.ROOT);
    if (bios) return lower.endsWith(".bin") || lower.equals("disksys.rom");
    if (lower.endsWith(".zip")) return true;
    return !korean() && lower.matches(".*\\.(nes|fds|sfc|smc|gb|gbc|gba|md|gen|bin|pce)$");
  }
  private void files(String title, String key, boolean bios, Runnable parent) {
    page(title, "files", parent, () -> files(title, key, bios, parent));
    explanation("选择" + (bios ? "自备 BIOS" : korean() ? "原始 ZIP" : " ROM 或单游戏 ZIP"));
    final int owner = revision;
    io.execute(() -> {
      try {
        List<DeviceServices.Row> rows = key.startsWith("content:") ? device.documents(key) : device.files(new File(key));
        post(() -> {
          if (destroyed || owner != revision) return;
          for (DeviceServices.Row item : rows) {
            if ("文件夹".equals(item.detail)) row("▸ " + item.title, () -> files(item.title, item.key, bios, () -> files(title, key, bios, parent)));
            else if (supported(item.title, bios)) row(item.title, () -> {
              if (busy) return;
              confirm(bios ? "安装 BIOS" : "导入游戏", item.title, () -> importFile(item, bios), () -> files(title, key, bios, parent));
            });
          }
          if (choices.isEmpty()) explanation("目录为空或没有支持的文件。"); select(0);
        });
      } catch (Exception e) { post(() -> { if (!destroyed && owner == revision) message("读取失败", e.getMessage(), parent); }); }
    });
  }
  private String gameOrientationMode() {
    if (current == null) return settings.getString("orientation", "auto");
    String key = "orientation." + current.id;
    if (settings.contains(key)) return settings.getString(key, "native");
    // A previously saved category-wide value retains its historic meaning for existing games.
    return settings.contains("orientation") ? settings.getString("orientation", "auto") : "native";
  }
  boolean followsHostRotation() {
    if (game == null || !playing) return true;
    String mode = gameOrientationMode();
    return "auto".equals(mode) || "sensor".equals(mode);
  }
  boolean usesSensorRotation() { return game != null && playing && "sensor".equals(gameOrientationMode()); }
  private void updateRunningGamePresentation(int width, int height) {
    if (game == null || current == null || !playing || width <= 0 || height <= 0) return;
    game.setTopAligned(host.isV5Edition() && (korean() || width < 360 || height < 640));
    host.gameLayout(gameLayoutId(), width, height, true);
    applyGameScreenBounds();
    String mode = gameOrientationMode();
    if ("native".equals(mode)) host.lcdOrientation(width > height ? "landscape" : "portrait");
    else host.lcdOrientation(mode);
  }
  void refreshExternalStorage() { if (!destroyed && "files".equals(pageKind) && redraw != null) redraw.run(); }
  void storageAccessResult(boolean granted) {
    if (destroyed) return;
    if (granted) refreshExternalStorage();
    else message("存储访问未授权", "可添加单独的存储目录，或使用手机文件目录。", () -> fileRoots(false));
  }
  private void returnFromFiles() { if (game != null) options(); else library(); }
  private void importFile(DeviceServices.Row item, boolean bios) {
    if (busy) return;
    busy = true; page("正在导入…", "import", this::returnFromFiles, null);
    explanation(item.title + "\n正在校验并保存，请稍候。");
    final int owner = revision;
    io.execute(() -> {
      try (InputStream in = device.open(item.key)) {
        if (in == null) throw new java.io.IOException("无法读取文件");
        String result;
        if (bios) { installBios(in, item.title); result = item.title + " 已安装，下次启动生效。"; }
        else result = store.importPackage(in, item.title).title + " 已保存到本地游戏库。";
        post(() -> { busy = false; if (!destroyed && owner == revision) message("导入完成", result, this::returnFromFiles); });
      } catch (Exception e) { post(() -> { busy = false; if (!destroyed && owner == revision) message("导入失败", e.getMessage(), this::returnFromFiles); }); }
    });
  }
  private void installBios(InputStream in, String filename) throws java.io.IOException {
    String name = filename.toLowerCase(Locale.ROOT); int size;
    switch (name) {
      case "disksys.rom": size = 8192; break;
      case "gba_bios.bin": size = 16384; break;
      case "gb_bios.bin": case "sgb_bios.bin": size = 256; break;
      case "gbc_bios.bin": size = 2304; break;
      default: throw new java.io.IOException("文件名应为 disksys.rom、gba_bios.bin、gb_bios.bin、gbc_bios.bin 或 sgb_bios.bin");
    }
    File directory = new File(activity.getFilesDir(), "console-system");
    if (!directory.isDirectory() && !directory.mkdirs()) throw new java.io.IOException("无法创建 BIOS 目录");
    File temp = File.createTempFile("bios-", ".tmp", directory);
    try {
      int total = 0; byte[] buffer = new byte[4096]; int n;
      try (java.io.FileOutputStream out = new java.io.FileOutputStream(temp)) {
        while ((n = in.read(buffer)) != -1) { if (n > size - total) throw new java.io.IOException("BIOS 大小不符"); out.write(buffer, 0, n); total += n; }
        out.getFD().sync();
      }
      if (total != size) throw new java.io.IOException("BIOS 大小不符");
      if (!temp.renameTo(new File(directory, name))) throw new java.io.IOException("无法提交 BIOS");
    } finally { if (temp.exists()) temp.delete(); }
  }
  private void remove(PortableGameStore.Entry entry) {
    if (busy) return;
    confirm("卸载游戏", "删除“" + entry.title + "”及其存档？", () -> {
      busy = true; library();
      final int owner = revision;
      io.execute(() -> {
        try { store.remove(entry.id); post(() -> { busy = false; if (!destroyed && owner == revision) library(); }); }
        catch (Exception e) { post(() -> { busy = false; if (!destroyed && owner == revision) message("卸载失败", e.getMessage(), this::library); }); }
      });
    }, this::library);
  }
  private void run(PortableGameStore.Entry entry) {
    if (game != null || busy || destroyed) return;
    final File saves;
    try { saves = store.saveDirectory(entry.id); }
    catch (Exception e) { message("启动失败", e.getMessage(), this::library); return; }
    current = entry; mapping = loadMapping(korean() ? "KOREAN" : entry.system);
    final long owner = ++session;
    game = new PortableGameView(activity, makeEngine(entry, saves), new PortableGameView.Listener() {
            public void onFrameSizeChanged(int width, int height) {
        if (destroyed || owner != session || game == null || current != entry || !playing
            || width <= 0 || height <= 0) return;
        game.setTopAligned(host.isV5Edition() && (korean() || width < 360 || height < 640));
        updateRunningGamePresentation(width, height);
      }
      public void error(String error) { if (!destroyed && owner == session) {
        stopGame();
        if (korean()) {
          page("运行失败", "message", PortableGamesPage.this::library, PortableGamesPage.this::library);
          explanation(KoreanRuntimeDiagnostics.failure(error, entry.title, entry.id));
          row("游戏包信息", () -> packageInfo(entry));
          row("返回游戏库", PortableGamesPage.this::library); select(0);
        } else message("运行失败", error, PortableGamesPage.this::library);
      } }
      public void finished() {
        if (destroyed || owner != session) return;
        stopGame();
        page("游戏已结束", "guest-finished", PortableGamesPage.this::library, PortableGamesPage.this::library);
        explanation("游戏主动结束，已保留它写入的数据。部分韩版游戏首次建立数据后会要求重新启动，属于游戏正常流程。");
        row("重新进入游戏", () -> run(entry));
        row("返回游戏库", PortableGamesPage.this::library);
        select(0);
      }
      public void stateResult(boolean ok) { if (!destroyed && owner == session && revision == statePage) message(ok ? "存档操作完成" : "存档操作失败", ok ? "存档请求已处理" : "核心不支持或存档不存在 / 不兼容", PortableGamesPage.this::options); }
    });
    viewport.addView(game, new LayoutParams(-1, -1));
    if (!active) game.onPause();
    play();
  }
  private PortableGameView.Engine makeEngine(PortableGameStore.Entry entry, File saves) {
    if (korean()) return new PortableGameView.Engine() {
      final WieCore core = new WieCore();
      final String handset = settings.getString("handset", "240x320");
      final int width = "176x220".equals(handset) ? 176 : "128x160".equals(handset) ? 128 : 240;
      final int height = "176x220".equals(handset) ? 220 : "128x160".equals(handset) ? 160 : 320;
      final String runtimeDir = new File(activity.getFilesDir(), "runtime").getAbsolutePath();
      final int gameSpeedTenths = savedGameSpeedTenths(entry);
      final int gameBudgetMs = savedGameBudgetMs(entry);
      final float gameSpeed = WieSpeedPolicy.toSpeed(gameSpeedTenths);
      public boolean load() {
        core.setWorkBudgetMs(gameBudgetMs);
        if (!core.load(entry.packageFile.getAbsolutePath(), runtimeDir, width, height))
          throw new IllegalStateException(core.getLastError());
        core.setSimulationSpeed(gameSpeed);
        return true;
      }
      public void step() { core.tick(); if (!core.getLastError().isEmpty()) throw new IllegalStateException(core.getLastError()); }
      public boolean exitedByTitle() { return core.exitedByTitle(); }
      public android.graphics.Bitmap frame() { return core.frame(); }
      public void input(int bits) { core.input(bits); }
      public int audio(short[] b) { return core.readAudio(b); }
      public int sampleRate() { return core.audioSampleRate(); }
      public double refreshRate() { return 50; }
      public boolean referenceScheduler() { return true; }
      public int sleepHintMs() { return core.sleepHintMs(); }
      public void setSimulationSpeed(float value) { core.setSimulationSpeed(value); }
      public void setWorkBudgetMs(int value) { core.setWorkBudgetMs(value); }
      public boolean dedicatedNativeAudioPump() { return true; }
      public void pumpMidi() { core.pumpMidi(); }
      public boolean blockingAudioWrites() { return true; }
      public boolean state(boolean save, int slot, String path) { return false; }
      public void reset() { if (!core.reset(width, height)) throw new IllegalStateException(core.getLastError()); }
      public void close() { core.close(); }
    };
    return new PortableGameView.Engine() {
      final ConsoleCore core = new ConsoleCore();
      public boolean load() {
        final File directory;
        try { directory = PortableBios.prepare(activity.getFilesDir(), name -> activity.getAssets().open(name)); }
        catch (java.io.IOException error) { throw new IllegalStateException("BIOS 初始化失败：" + error.getMessage(), error); }
        java.util.Map<String, String> options = new java.util.LinkedHashMap<>();
        for (PortableCoreOptions.Option option : PortableCoreOptions.forSystem(entry.system)) {
          String value = settings.getString("core." + entry.system + "." + option.key, option.values[0]);
          if (!Arrays.asList(option.values).contains(value)) value = option.values[0]; options.put(option.key, value);
        }
        boolean ok = core.load(ConsoleCore.System.valueOf(entry.system), entry.rom.getAbsolutePath(), directory.getAbsolutePath(), saves.getAbsolutePath(), entry.id, options);
        if (!ok) throw new IllegalStateException(entry.system + " 加载失败：" + core.lastError());
        if (settings.getBoolean("autoResume", false)) { File auto = new File(saves, "auto.state"); if (auto.isFile()) core.loadState(0, auto.getAbsolutePath()); }
        return ok;
      }
      public void step() { core.stepFrame(); }
      public android.graphics.Bitmap frame() { return core.frame(); }
      public void input(int bits) { core.input(0, bits); }
      public int audio(short[] b) { return core.readAudio(b); }
      public int sampleRate() { return core.audioSampleRate(); }
      public double refreshRate() { return core.videoRefreshRate(); }
      public int diskCount() { return core.diskCount(); }
      public int diskSide() { return core.diskSide(); }
      public boolean diskInserted() { return core.diskInserted(); }
      public boolean diskInserted(boolean inserted) { return core.setDiskInserted(inserted); }
      public boolean diskSide(int side) { return core.setDiskSide(side); }
      public boolean state(boolean save, int slot, String path) { return save ? core.saveState(slot, path) : core.loadState(slot, path); }
      public void reset() { core.reset(true); }
      public void close() { try { if (settings.getBoolean("autoSave", true)) core.saveState(0, new File(saves, "auto.state").getAbsolutePath()); } finally { core.close(); } }
    };
  }
  private int savedGameSpeedTenths(PortableGameStore.Entry entry) {
    String key = "korean.speed." + entry.id;
    int saved = settings.getInt(key, WieSpeedPolicy.DEFAULT_TENTHS);
    return WieSpeedPolicy.normalizeTenths(saved);
  }
  private int savedGameBudgetMs(PortableGameStore.Entry entry) {
    return WieSpeedPolicy.normalizeWorkBudgetMs(
        settings.getInt("korean.budget." + entry.id, WieSpeedPolicy.DEFAULT_WORK_BUDGET_MS));
  }
  private void gameSpeedPage() {
    if (current == null) return;
    page("游戏运行速度", "game-speed", this::options, this::gameSpeedPage);
    int[] presets = WieSpeedPolicy.PRESET_TENTHS;
    int selected = 1;
    for (int i = 0; i < presets.length; i++) {
      final int tenths = presets[i];
      if (savedGameSpeedTenths(current) == tenths) selected = i;
      String label = (savedGameSpeedTenths(current) == tenths ? "● " : "○ ")
          + (tenths == 10 ? "正常 1×" : String.format(Locale.ROOT, "%.1f×", tenths / 10f));
      row(label, () -> {
        settings.edit().putInt("korean.speed." + current.id,
            WieSpeedPolicy.normalizeTenths(tenths)).apply();
        applySettings(); gameSpeedPage();
      });
    }
    row("核心单次执行预算：" + savedGameBudgetMs(current) + " ms", this::gameBudgetPage);
    explanation("模拟速度使用参考核心的计时缩放。执行预算限制每次原生 tick 的最长工作时间，不是显示 FPS；降低后游戏可能变慢，忙游戏性能也会下降。");
    select(selected);
  }
  private void gameBudgetPage() {
    if (current == null) return;
    page("韩版执行预算", "game-budget", this::gameSpeedPage, this::gameBudgetPage);
    int[] budgets = {1, 2, 5, 10, 20};
    int selected = 4;
    for (int i = 0; i < budgets.length; i++) {
      final int milliseconds = budgets[i];
      if (savedGameBudgetMs(current) == milliseconds) selected = i;
      row((savedGameBudgetMs(current) == milliseconds ? "● " : "○ ")
          + (milliseconds == 20 ? "参考默认 20 ms" : milliseconds + " ms / tick"), () -> {
            settings.edit().putInt("korean.budget." + current.id,
                WieSpeedPolicy.normalizeWorkBudgetMs(milliseconds)).apply();
            applySettings(); gameBudgetPage();
          });
    }
    explanation("降低预算用于限制忙循环游戏的原生执行量。它不能保证屏幕每秒绘制多少帧，过低可能导致游戏响应变慢或丢帧。");
    select(selected);
  }
  private void gameOrientationPage() {
    if (current == null) {
      setting("LCD 画面方向", "orientation", new String[] {"自动识别游戏方向", "跟随机身屏幕设置", "跟随设备方向", "竖屏", "横屏（顺时针）", "横屏（逆时针）"},
          new String[] {"native", "auto", "sensor", "portrait", "landscape", "landscape-reverse"}, this::options);
      return;
    }
    String key = "orientation." + current.id;
    String saved = gameOrientationMode();
    String[] values = {"native", "auto", "sensor", "portrait", "landscape", "landscape-reverse"};
    String[] labels = {"自动识别游戏方向", "跟随机身屏幕设置", "跟随设备方向", "竖屏", "横屏（顺时针）", "横屏（逆时针）"};
    page("游戏屏幕方向", "game-orientation", this::options, this::gameOrientationPage);
    for (int i = 0; i < values.length; i++) {
      final String value = values[i];
      row((saved.equals(value) ? "● " : "○ ") + labels[i], () -> {
        settings.edit().putString(key, value).apply();
        int[] size = game == null ? new int[] {0, 0} : game.guestFrameSize();
        if (size[0] > 0 && size[1] > 0) updateRunningGamePresentation(size[0], size[1]);
        gameOrientationPage();
      });
    }
    select(Math.max(0, Arrays.asList(values).indexOf(saved)));
  }
  private int configuredKoreanWidth() {
    String handset = settings.getString("handset", "240x320");
    return "176x220".equals(handset) ? 176 : "128x160".equals(handset) ? 128 : 240;
  }
  private int configuredKoreanHeight() {
    String handset = settings.getString("handset", "240x320");
    return "176x220".equals(handset) ? 220 : "128x160".equals(handset) ? 160 : 320;
  }

  private void applySettings() {
    if (game == null) return;
    int speedTenths = korean() && current != null
        ? savedGameSpeedTenths(current) : WieSpeedPolicy.DEFAULT_TENTHS;
    if (korean() && current != null) {
      game.setSimulationSpeed(WieSpeedPolicy.toSpeed(speedTenths));
      game.setWorkBudgetMs(savedGameBudgetMs(current));
    }
    game.configure(settings.getString("filter", "nearest"), settings.getInt("upscale", 2),
        settings.getString("aspect", "native"), settings.getBoolean("sound", true),
        korean() ? 1 : settings.getInt("speed", 1), WieSpeedPolicy.toSpeed(speedTenths));
  }
  private String gameLayoutId() {
    if (current == null) return category + ":";
    return (korean() ? "korean:" : current.system.toLowerCase(Locale.ROOT) + ":") + current.id;
  }
  private void play() {
    if (game == null) { library(); return; }
    releaseKeys(); playing = true; pageKind = "game"; revision++;
    pages.removeAllViews(); pages.setBackgroundColor(Color.TRANSPARENT); choices.clear(); actions.clear();
    backAction = this::options; redraw = this::play; applySettings(); game.setPaused(!active || overlayPaused);
    int width = korean() ? configuredKoreanWidth() : 0;
    int height = korean() ? configuredKoreanHeight() : 0;
    int[] frameSize = game.guestFrameSize();
    if (frameSize[0] > 0 && frameSize[1] > 0) { width = frameSize[0]; height = frameSize[1]; }
    if (width <= 0 || height <= 0) {
      int[] fallback = configuredFrameSize(); width = fallback[0]; height = fallback[1];
    }
    updateRunningGamePresentation(width, height);
  }
  private int[] configuredFrameSize() {
    if (korean()) return new int[] {configuredKoreanWidth(), configuredKoreanHeight()};
    String platform = current == null ? "FC" : current.system.toUpperCase(Locale.ROOT);
    switch (platform) {
      case "GB": case "GBC": return new int[] {160, 144};
      case "GBA": return new int[] {240, 160};
      case "SFC": return new int[] {256, 224};
      case "MD": return new int[] {320, 224};
      case "PCE": return new int[] {256, 240};
      case "FC": case "NES": case "FDS": default: return new int[] {256, 240};
    }
  }
  void showOptions() { options(); }

  void options() {
    if (destroyed) return;
    if (game != null) host.gameLayout(gameLayoutId(), 0, 0, false);
    page(title() + " · 设置", "options", game != null ? this::play : this::library, this::options);
    if (game != null) {
      row("继续游戏", this::play);
      if (!korean()) { row("即时存档 · 槽 " + (slot + 1), () -> state(true)); row("即时读档 · 槽 " + (slot + 1), () -> state(false));
        row("存档槽位", () -> choose("存档槽位", new String[] {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10"}, slot, i -> { slot = i; settings.edit().putInt("slot", i).apply(); options(); }, this::options)); }
    }
    row("机身键盘 · 自定义全部按键", this::mappingPlatforms);
    row("滤镜与高清呈现", this::graphics);
    row("画面比例", () -> setting("画面比例（LCD 内）", "aspect", new String[] {"原生比例", "4:3", "16:9", "1:1", "铺满 LCD"}, new String[] {"native", "4:3", "16:9", "1:1", "stretch"}, this::options));
    row("LCD 画面方向", this::gameOrientationPage);
    if (game != null) row("编辑游戏画面与按键布局", () -> { play(); host.editGameLayout(); });
    row("游戏声音：" + (settings.getBoolean("sound", true) ? "开" : "关"), () -> toggle("sound", true));
    if (korean()) {
      if (current != null) row("韩版游戏模拟速度：" + String.format(Locale.ROOT, "%.1f×", savedGameSpeedTenths(current) / 10f), this::gameSpeedPage);
      row("韩版机型尺寸", () -> setting("尺寸（下次启动生效）", "handset", new String[] {"240×320", "176×220", "128×160"}, new String[] {"240x320", "176x220", "128x160"}, this::options));
      row("游戏包信息（AID / 文件指纹）", this::packageInfoList);
    } else {
      row("运行速度", () -> choose("运行速度", new String[] {"正常 1×", "快进 2×（静音）", "快进 4×（静音）"}, settings.getInt("speed", 1) == 4 ? 2 : settings.getInt("speed", 1) == 2 ? 1 : 0,
          i -> { settings.edit().putInt("speed", new int[] {1, 2, 4}[i]).apply(); options(); }, this::options));
    }
    if (!korean()) {
      row("核心兼容 / 超频设置", this::corePlatforms); row("BIOS 状态与导入", this::biosPage);
      if (game != null && current != null && current.rom.getName().endsWith(".fds")) row("FC 磁碟机 · 换面 / 弹出", this::diskPage);
      row("退出自动存档：" + (settings.getBoolean("autoSave", true) ? "开" : "关"), () -> toggle("autoSave", true));
      row("启动自动读档：" + (settings.getBoolean("autoResume", false) ? "开" : "关"), () -> toggle("autoResume", false));
    }
    if (game != null) {
      row("重新启动", () -> confirm("重新启动", "结束当前进度并重新加载？", () -> { game.resetGame(); play(); }, this::options));
      row("退出游戏", () -> { stopGame(); library(); });
    } else row("卸载游戏", this::removeList);
    row("使用说明与按键", this::help); select(0);
  }
  private void packageInfoList() {
    if (current != null) { packageInfo(current); return; }
    page("选择游戏包", "package-info", this::options, this::packageInfoList);
    final int owner = revision;
    io.execute(() -> {
      try {
        List<PortableGameStore.Entry> entries = store.list();
        post(() -> {
          if (destroyed || owner != revision) return;
          for (PortableGameStore.Entry entry : entries) row(entry.title, () -> packageInfo(entry));
          if (entries.isEmpty()) explanation("没有已导入的游戏包。"); select(0);
        });
      } catch (Exception failure) { post(() -> {
        if (!destroyed && owner == revision) message("读取失败", failure.getMessage(), this::options);
      }); }
    });
  }
  private void packageInfo(PortableGameStore.Entry entry) {
    page("游戏包信息", "package-info", this::options, () -> packageInfo(entry));
    explanation("正在读取 " + entry.title + "…");
    final int owner = revision;
    io.execute(() -> {
      try {
        if (entry.packageFile.length() <= 0 || entry.packageFile.length() > PortableGameStore.MAX_BYTES)
          throw new java.io.IOException("游戏包大小无效");
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream((int) entry.packageFile.length());
        try (InputStream in = new java.io.FileInputStream(entry.packageFile)) {
          byte[] buffer = new byte[32768]; int count;
          while ((count = in.read(buffer)) != -1) {
            if ((long) bytes.size() + count > PortableGameStore.MAX_BYTES) throw new java.io.IOException("游戏包超过大小限制");
            bytes.write(buffer, 0, count);
          }
        }
        String report = com.jjongjjongs.minimobile.NativeBridge.nativeInspect(bytes.toByteArray());
        String detail = KoreanRuntimeDiagnostics.packageInfo(entry.title, entry.id, entry.size, report);
        post(() -> { if (!destroyed && owner == revision) message("游戏包信息", detail, this::options); });
      } catch (Exception | LinkageError failure) { post(() -> {
        if (!destroyed && owner == revision) message("无法读取游戏包", failure.getMessage(), this::options);
      }); }
    });
  }
  private void removeList() {
    page("选择卸载的游戏", "remove", this::options, this::removeList); final int owner = revision;
    io.execute(() -> {
      try { List<PortableGameStore.Entry> entries = store.list(); post(() -> {
        if (destroyed || owner != revision) return;
        for (PortableGameStore.Entry entry : entries) row(entry.system + " " + entry.title, () -> remove(entry));
        if (entries.isEmpty()) explanation("没有已安装游戏。"); select(0);
      }); } catch (Exception e) { post(() -> { if (!destroyed && owner == revision) message("读取失败", e.getMessage(), this::options); }); }
    });
  }
  private void biosPage() {
    page("BIOS 状态与导入", "bios", this::options, this::biosPage);
    explanation("FC 磁碟机 BIOS 来自你提供的 NesStation 项目。GB / GBC / GBA 有内置启动替代实现，卡带可直接运行；也可使用自行导入的原机 BIOS。SFC 和 PCE 卡带无需 BIOS。");
    File directory = new File(activity.getFilesDir(), "console-system");
    File disk = new File(directory, "disksys.rom");
    explanation("FC / FDS：" + (disk.isFile() ? "已准备 disksys.rom" : "首次启动自动准备内置 disksys.rom"));
    for (String name : new String[] {"gb_bios.bin", "gbc_bios.bin", "sgb_bios.bin", "gba_bios.bin"}) {
      File file = new File(directory, name);
      explanation(name + "：" + (file.isFile() ? "已导入 · " + file.length() + " 字节" : "未导入 · 使用核心内置替代实现"));
    }
    row("导入 / 替换 BIOS", () -> fileRoots(true)); select(0);
  }
  private void diskPage() {
    if (game == null) return;
    page("FC 磁碟机", "disk", this::options, this::diskPage);
    final long owner = session; final int pageOwner = revision;
    game.disk(PortableGameView.DISK_QUERY, 0, (ok, count, side, inserted) -> {
      if (destroyed || owner != session || pageOwner != revision) return;
      explanation("共 " + count + " 面 · 当前第 " + (side + 1) + " 面 · " + (inserted ? "已插入" : "已弹出"));
      row(inserted ? "弹出磁碟" : "插入磁碟", () -> game.disk(PortableGameView.DISK_INSERT, inserted ? 0 : 1,
          (success, a, b, c) -> { if (!destroyed && owner == session && revision == pageOwner) { if (success) diskPage(); else message("磁碟操作失败", "核心拒绝操作", this::diskPage); } }));
      for (int i = 0; i < count; i++) {
        final int target = i;
        row("切换到第 " + (i + 1) + " 面" + (i == side ? "（当前）" : ""), () -> game.disk(PortableGameView.DISK_SIDE, target,
            (success, a, b, c) -> { if (!destroyed && owner == session && revision == pageOwner) { if (success) diskPage(); else message("换面失败", "先弹出磁碟，再选择其他面。", this::diskPage); } }));
      }
      if (count == 0) explanation("当前游戏不是磁碟机格式。"); select(0);
    });
  }

  private void graphics() {
    page("滤镜与高清呈现", "graphics", this::options, this::graphics);
    List<String> filters = new ArrayList<>(GameGraphicsPolicy.filters());
    String selected = GameGraphicsPolicy.normalizeFilter(settings.getString("filter", "nearest"));
    String[] scales = new String[8];
    for (int i = 0; i < scales.length; i++) scales[i] = (i + 1) + "×" + (i == 0 ? " 原尺寸" : "");
    row("呈现倍率：" + settings.getInt("upscale", 2) + "×", () -> choose("呈现缓冲倍率", scales, settings.getInt("upscale", 2) - 1,
        i -> { settings.edit().putInt("upscale", i + 1).apply(); applySettings(); graphics(); }, this::graphics));
    row("自定义复合滤镜 · " + GameGraphicsPolicy.filterLabel(selected),
        () -> editPortableComposite(new ArrayList<>(Arrays.asList(selected.split("\\+")))));
    for (String preset : GameGraphicsPolicy.compositePresets()) row(
        (preset.equals(selected) ? "● " : "○ ") + GameGraphicsPolicy.filterLabel(preset), () -> {
          settings.edit().putString("filter", preset).apply(); applySettings(); graphics();
        });
    for (String filter : filters) row((filter.equals(selected) ? "● " : "○ ") + GameGraphicsPolicy.filterLabel(filter), () -> {
      settings.edit().putString("filter", filter).apply(); applySettings(); graphics();
    });
    select(0);
  }
  private void editPortableComposite(List<String> draft) {
    page("自定义复合滤镜", "graphics-composite", this::graphics,
        () -> editPortableComposite(draft));
    String chain = draft.isEmpty() ? "nearest" : android.text.TextUtils.join("+", draft);
    row("应用组合：" + GameGraphicsPolicy.filterLabel(chain), () -> {
      settings.edit().putString("filter", chain).apply(); applySettings(); graphics();
    });
    for (int i = 0; i < draft.size(); i++) {
      final int layer = i;
      row("第 " + (i + 1) + " 层：" + GameGraphicsPolicy.filterLabel(draft.get(i)),
          () -> editPortableCompositeLayer(draft, layer));
    }
    if (draft.size() < 3) row("添加滤镜层", () -> editPortableCompositeLayer(draft, draft.size()));
    if (draft.isEmpty()) explanation("从添加滤镜层开始；最多三层，按顺序叠加。");
    select(0);
  }
  private void editPortableCompositeLayer(List<String> draft, int layer) {
    page("选择复合滤镜第 " + (layer + 1) + " 层", "graphics-composite-layer",
        () -> editPortableComposite(draft), () -> editPortableCompositeLayer(draft, layer));
    if (layer < draft.size() && draft.size() > 1) row("移除此层", () -> {
      draft.remove(layer); editPortableComposite(draft);
    });
    for (String filter : GameGraphicsPolicy.filters()) row(GameGraphicsPolicy.filterLabel(filter), () -> {
      if (layer < draft.size()) draft.set(layer, filter); else draft.add(filter);
      editPortableComposite(draft);
    });
    select(0);
  }
  private void corePlatforms() {
    if (current != null) coreSettings(current.system);
    else choose("选择主机", Arrays.copyOfRange(SYSTEMS, 1, SYSTEMS.length), -1, i -> coreSettings(SYSTEMS[i + 1]), this::options);
  }
  private void coreSettings(String platform) {
    page(platform + " 核心设置", "core", this::options, () -> coreSettings(platform));
    List<PortableCoreOptions.Option> options = PortableCoreOptions.forSystem(platform);
    explanation("以下选项下次启动游戏时生效。");
    for (PortableCoreOptions.Option option : options) row(option.title, () -> setting(option.title, "core." + platform + "." + option.key, option.labels, option.values, () -> coreSettings(platform)));
    if (options.isEmpty()) explanation("核心自动识别机型；画面、声音及按键在通用设置中调整。"); select(0);
  }
  private void setting(String title, String key, String[] labels, String[] values, Runnable parent) {
    int old = Arrays.asList(values).indexOf(settings.getString(key, values[0]));
    choose(title, labels, old, i -> { settings.edit().putString(key, values[i]).apply(); applySettings(); parent.run(); }, parent);
  }
  private void toggle(String key, boolean fallback) { settings.edit().putBoolean(key, !settings.getBoolean(key, fallback)).apply(); applySettings(); options(); }
  private interface Choice { void select(int index); }
  private void choose(String title, String[] labels, int selected, Choice action, Runnable parent) {
    page(title, "choice", parent, parent);
    for (int i = 0; i < labels.length; i++) { final int position = i; row((i == selected ? "● " : "") + labels[i], () -> action.select(position)); } select(Math.max(0, selected));
  }
  private void state(boolean save) {
    if (game == null || current == null) return;
    try { statePage = revision; game.state(save, slot, new File(store.saveDirectory(current.id), "slot-" + slot + ".state").getAbsolutePath()); }
    catch (Exception e) { message("存档失败", e.getMessage(), this::options); }
  }
  private void mappingPlatforms() {
    if (korean() || current != null) mappingPage(korean() ? "KOREAN" : current.system);
    else choose("选择按键方案", Arrays.copyOfRange(SYSTEMS, 1, SYSTEMS.length), -1, i -> mappingPage(SYSTEMS[i + 1]), this::options);
  }
  private PortableKeyMapping loadMapping(String platform) {
    PortableKeyMapping value = new PortableKeyMapping(platform);
    Map<String, String> saved = new java.util.LinkedHashMap<>();
    for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) {
      String target = settings.getString("keys." + platform + "." + control.id, null);
      if (target != null) saved.put(control.id, target);
    }
    value.restore(saved);
    if ("KOREAN".equals(platform)
        && settings.getInt("keys.KOREAN.schema", 0) < PortableKeyMapping.KOREAN_SCHEMA) {
      // Keep semantic custom bindings, including user-selected numeric/direction keys.
      // Unsupported legacy volume targets fall back to the new per-control defaults.
      persistMapping(platform, value);
    }
    return value;
  }
  private void persistMapping(String platform, PortableKeyMapping value) {
    SharedPreferences.Editor edit = settings.edit();
    for (Map.Entry<String, String> item : value.bindings().entrySet())
      edit.putString("keys." + platform + "." + item.getKey(), item.getValue());
    if ("KOREAN".equals(platform)) edit.putInt("keys.KOREAN.schema", PortableKeyMapping.KOREAN_SCHEMA);
    edit.apply();
  }
  private void saveMapping(String platform, PortableKeyMapping value) {
    releaseKeys(); persistMapping(platform, value);
    if (game != null && platform.equals(korean() ? "KOREAN" : current.system)) mapping = value;
  }
  private String targetLabel(String platform, String id) {
    for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) if (target.id.equals(id)) return target.label;
    return "未绑定";
  }
  private void mappingPage(String platform) {
    page(("KOREAN".equals(platform) ? "韩版" : platform) + " · 机身按键映射", "mapping", this::options, () -> mappingPage(platform));
    PortableKeyMapping value = loadMapping(platform);
    explanation("选择机身键，再选择游戏动作。每个平台单独保存；所有按键都可调整。"
        + ("KOREAN".equals(platform) ? "默认菜单键打开设置；C 键和挂机键发送对应游戏动作，也可改绑设置。" : "机身菜单键和 C 键可调用设置。"));
    row("按游戏动作查找 / 绑定", () -> targetMappings(platform));
    for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) row(control.label + " → " + targetLabel(platform, value.targetId(control.id)), () -> bindControl(platform, control.id));
    row("恢复本平台默认映射", () -> confirm("恢复默认映射", "将覆盖 " + platform + " 的自定义按键？", () -> { PortableKeyMapping defaults = new PortableKeyMapping(platform); saveMapping(platform, defaults); mappingPage(platform); }, () -> mappingPage(platform)));
    select(0);
  }
  private void bindControl(String platform, String control) {
    PortableKeyMapping value = loadMapping(platform);
    page(PortableKeyMapping.label(control) + " · 选择动作", "binding", () -> mappingPage(platform), () -> bindControl(platform, control));
    int selected = 0;
    for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) {
      if (target.id.equals(value.targetId(control))) selected = choices.size();
      row((target.id.equals(value.targetId(control)) ? "● " : "") + target.label, () -> { value.set(control, target.id); saveMapping(platform, value); mappingPage(platform); });
    }
    select(selected);
  }
  private void targetMappings(String platform) {
    page("全部游戏动作", "targets", () -> mappingPage(platform), () -> targetMappings(platform));
    PortableKeyMapping value = loadMapping(platform);
    for (PortableKeyMapping.Target target : PortableKeyMapping.targets(platform)) {
      if (target.bits == 0) continue;
      StringBuilder assigned = new StringBuilder();
      for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) if (target.id.equals(value.targetId(control.id))) {
        if (assigned.length() > 0) assigned.append("、"); assigned.append(control.label);
      }
      row(target.label + "：" + (assigned.length() == 0 ? "未绑定" : assigned), () -> {
        page("绑定 " + target.label + " 到机身键", "target-binding", () -> targetMappings(platform), () -> targetMappings(platform));
        for (PortableKeyMapping.Control control : PortableKeyMapping.controls()) row(control.label, () -> {
          value.set(control.id, target.id); saveMapping(platform, value); targetMappings(platform);
        }); select(0);
      });
    }
    select(0);
  }
  private void help() {
    message("使用说明", "游戏库、导入、设置与游戏画面都位于机身 LCD 内。方向键移动光标，确认 / 5 选择，右软键返回；菜单键打开设置。\n\n"
        + "游戏按键由机身键盘发送，可同时按住方向与动作。设置 → 机身键盘可逐键修改，也可按游戏动作查找；映射按平台保存。"
        + (korean() ? "默认菜单键打开设置；C 键和挂机键发送对应游戏动作，也可改绑设置。\n\n" : "机身菜单键和 C 键可调用设置。\n\n")
        + (korean() ? "导入韩版原始 ZIP。RMS / 游戏文件独立保存，支持核心可解码的 PCM、MIDI 与 MMF 音频，暂不支持即时存档。无声时也请检查游戏内部音量：部分安装包自带静音设置，模拟器的声音开关不会改写游戏配置。不是任意 JAR / ZIP 都能运行。\n\n" : "支持 FC / SFC / GB / GBC / GBA / MD / PCE。ZIP 每包一个 ROM。提供 10 个即时存档槽，需核心支持。FC 磁碟机支持 FDS 和换面，使用项目提供的 disksys.rom。GB / GBC / GBA 自带启动替代实现，也可导入原机 BIOS。PCE 此版支持卡带。\n\n")
        + "铺满 LCD 可能拉伸画面；高清倍率改变呈现缓冲，不改变游戏内部解析度。新增目录权限需要 Android 系统授权。", this::options);
  }
  private void confirm(String title, String body, Runnable yes, Runnable no) {
    page(title, "confirm", no, no); explanation(body); row("确定", yes); row("取消", no); select(1);
  }
  private void message(String title, String body, Runnable close) {
    if (destroyed) return;
    page(title, "message", close, close); explanation(body == null ? "未知错误" : body); row("确定", close); select(0);
    final ScrollView messageScroll = scroll; messageScroll.post(() -> messageScroll.scrollTo(0, 0));
  }
  boolean canHoldKey(String key) {
    if (destroyed || !active || overlayPaused) return false;
    if (!playing) return "UP".equals(key) || "DOWN".equals(key) || "LEFT".equals(key)
        || "RIGHT".equals(key) || "2".equals(key) || "8".equals(key);
    return game != null && mapping != null && mapping.bits(key) != 0;
  }
  boolean handleKey(String key, boolean down, String owner) {
    if (destroyed) return false;
    if (!down) {
      commandOwners.remove(owner);
      if (owner.equals(navigationOwner)) { removeCallbacks(navigationRepeat); navigationOwner = ""; navigationDirection = ""; }
      int bits = held.release(owner); if (game != null) game.setButtons(bits); return true;
    }
    if (commandOwners.contains(owner)) return true;
    if (playing && game != null) {
      if (mapping != null && mapping.bits(key) != 0) { game.setButtons(held.press(owner, mapping.bits(key))); return true; }
      commandOwners.add(owner);
      if (mapping != null && "MENU".equals(mapping.targetId(key))) options();
      return true;
    }
    commandOwners.add(owner);
    switch (key) {
      case "UP": case "DOWN": case "LEFT": case "RIGHT": case "2": case "8":
        String direction = "2".equals(key) ? "UP" : "8".equals(key) ? "DOWN" : key;
        moveMenu(direction); navigationOwner = owner; navigationDirection = direction;
        removeCallbacks(navigationRepeat); postDelayed(navigationRepeat, 350); break;
      case "OK": case "5": case "SOFT_LEFT": case "CALL": case "POWER": accept(); break;
      case "SOFT_RIGHT": case "CLEAR": case "END": back(); break;
      case "MENU": options(); break;
      default: break;
    }
    return true;
  }
  boolean hardware(KeyEvent event) {
    if (destroyed) return false;
    int code = event.getKeyCode();
    if (code == KeyEvent.KEYCODE_BACK) { if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) back(); return true; }
    String control = BrowserKeyMapping.controlForEvent(code);
    if (control == null) {
      switch (code) {
        case KeyEvent.KEYCODE_CLEAR: control = "CLEAR"; break;
        case KeyEvent.KEYCODE_VOLUME_UP: control = "VOLUME_UP"; break;
        case KeyEvent.KEYCODE_VOLUME_DOWN: control = "VOLUME_DOWN"; break;
        case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE: control = "MEDIA"; break;
        default: break;
      }
    }
    String owner = "hardware:" + event.getDeviceId() + ":" + event.getSource() + ":" + code;
    if (control == null && !playing) {
      if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_START) control = "OK";
      else if (code == KeyEvent.KEYCODE_BUTTON_B) control = "SOFT_RIGHT";
    }
    if (control == null && playing && !korean()) {
      int bit = 0;
      switch (code) {
        case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_Z: bit = 256; break;
        case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_X: bit = 1; break;
        case KeyEvent.KEYCODE_BUTTON_X: case KeyEvent.KEYCODE_S: bit = 512; break;
        case KeyEvent.KEYCODE_BUTTON_Y: case KeyEvent.KEYCODE_A: bit = 2; break;
        case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_Q: bit = 1024; break;
        case KeyEvent.KEYCODE_BUTTON_R1: case KeyEvent.KEYCODE_W: bit = 2048; break;
        case KeyEvent.KEYCODE_BUTTON_START: bit = 8; break;
        case KeyEvent.KEYCODE_BUTTON_SELECT: case KeyEvent.KEYCODE_SPACE: bit = 4; break;
        default: break;
      }
      if (bit != 0) { if (game != null) game.setButtons(event.getAction() == KeyEvent.ACTION_DOWN ? held.press(owner, bit) : held.release(owner)); return true; }
    }
    if (control == null) return false;
    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0 && (!playing || !canHoldKey(control))) return true;
    return handleKey(control, event.getAction() == KeyEvent.ACTION_DOWN, owner);
  }
  void releaseKeys() {
    removeCallbacks(navigationRepeat); navigationDirection = ""; navigationOwner = "";
    commandOwners.clear(); held.clear(); if (game != null) game.releaseButtons();
  }
  void onHostResume() { if (destroyed) return; active = true; if (game != null) { game.onResume(); game.setPaused(overlayPaused || !playing); } }
  void onHostPause() { active = false; commandOwners.clear(); releaseKeys(); if (game != null) { game.setPaused(true); game.onPause(); } }
  void setOverlayPaused(boolean paused) { overlayPaused = paused; releaseKeys(); if (game != null) game.setPaused(paused || !active || !playing); }
  private void stopGame() {
    ++session; releaseKeys(); playing = false;
    applyGameScreenBounds();
    if (game != null) { game.stop(); viewport.removeView(game); game = null; }
    host.gameLayout(gameLayoutId(), 0, 0, false);
    current = null; mapping = null; host.lcdOrientation("auto");
  }
  void destroy() { if (destroyed) return; destroyed = true; stopGame(); io.shutdown(); }
}
