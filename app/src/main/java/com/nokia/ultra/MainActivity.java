package com.nokia.ultra;

import android.Manifest;
import android.app.*;
import android.app.role.RoleManager;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.provider.*;
import android.telecom.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Every application-owned page, editor, menu and preview is clipped to the LCD. */
public class MainActivity extends javax.microedition.shell.MicroActivity
    implements DeviceServices.Listener {
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final HashMap<String, Bitmap> assets = new HashMap<>();
  private final ArrayDeque<Runnable> history = new ArrayDeque<>();
  private DeviceServices device;
  private CellularStatus cellular;
  private JSONObject iconFiles = new JSONObject();
  private EkaRuntime eka;
  private volatile boolean nativeRunning, javaRunning;
  private boolean nativeAttached;
  private Surface nativeSurface;
  private TextureView nativeTexture;
  private String runtimeHeld = "";
  private volatile CountDownLatch nativePermission;
  private volatile boolean nativePermissionGranted;
  private long questionId;

  @Override
  protected boolean isInlineHost() {
    return true;
  }

  private Shell shell;
  private FrameLayout lcd, body, overlay;
  private View overlayLastFocus, browserLastFocus, pendingMediaMenuParent;
  private Runnable mediaMenuRoot, overlayMenuBack;
  private LinearLayout page;
  private TextView title, left, right;
  private Runnable currentPage,
      leftAction,
      rightAction,
      acceptAction,
      optionAction,
      overlayCancel,
      overlaySubmit;
  private String pageName = "", dial = "", messageAddress = "", filter = "";
  private boolean powered, booting, resumed, muted;
  private int theme, index, columns = 1, pageEpoch;
  private long choiceGeneration;
  private int mediaMenuRootIndex;
  private String iconStyle = "auto";
  private NokiaSoundEffects soundEffects;
  private long lastHandsetKeySound = -1000;
  private List<DeviceServices.Row> folderRows, cachedGames;
  private Map<String, Bitmap> cachedGameIcons = Collections.emptyMap();
  private long installedAppsGeneration;
  private final HashMap<String, String> folderSelections = new HashMap<>();
  private final ArrayList<View> choices = new ArrayList<>();
  private final ArrayList<Runnable> actions = new ArrayList<>();
  private MediaPlayer bootPlayer;
  private boolean bootReady, uppercase;
  private MediaPlayerPanel mediaPanel;
  private MediaLibrary mediaLibrary;
  private List<MediaPlayerPanel.Track> activeMediaTracks = Collections.emptyList();
  private boolean pendingMediaVideo, ttpodScreen;
  private String mediaHeld = "";
  private ThemeBackdrop themeBackdrop;
  private String backdropKey = "", wallpaperError = "";
  private int wallpaperImportGeneration;
  private static final int WALLPAPER_IMAGE = 6030, WALLPAPER_VIDEO = 6031;
  private static final int MEDIA_FILES = 6032, MEDIA_PERMISSION = 6033, SOUND_FILE = 6034;
  private Surface videoSurface;
  private CameraPanel camera;
  private MediaRecorder recorder;
  private BrowserPanel browser;
  private String browserHeld = "";
  private EditText editing;
  private LinearLayout keyboard;
  private String inputMode = "123";
  private String pendingPermission = "";
  private long lastTap;
  private String lastDigit = "";
  private int tapIndex;
  private int ink = 0xff002968,
      fg = Color.WHITE,
      accent = 0xffa7e7d3,
      top = 0xff155aab,
      bottom = 0xff5cc49f;
  private final String[] mainItems = {
    "信息", "名片夹", "日历", "影音工具", "工具", "连接功能", "游戏", "备忘录", "浏览器", "文件管理", "帮助"
  };
  private final String[] tools = {
    "程序管理", "存储卡", "传送", "情景模式", "设置", "主题模式", "目录", "单键拨号", "向导", "定位", "导航仪", "标记", "计算器", "闹钟"
  };
  private final String[] connections = {
    "蓝牙", "红外", "数据线", "调制解调", "连接管理", "设备管理", "网络电话", "PTT", "聊天室", "同步处理"
  };
  private final String[] multimedia = {"多媒体", "RealPlyr.", "播放器", "录音器", "服务", "Flash播..."};
  private final String[] shortcuts = {"日历", "时钟", "浏览器", "信息", "蓝牙", "播放器"};

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    enterImmersiveMode();
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    theme = getPreferences(0).getInt("theme", 0);
    muted = getPreferences(0).getBoolean("muted", false);
    iconStyle = getPreferences(0).getString("icon-style", "auto");
    soundEffects = new NokiaSoundEffects(this);
    soundEffects.setMuted(muted);
    applyColors();
    loadAssets();
    device = new DeviceServices(this, this);
    mediaLibrary = new MediaLibrary(this);
    cellular = new CellularStatus(this, this::refreshCellularHeader);
    eka = new EkaRuntime(this);
    com.github.eka2l1.emu.EmulatorCamera.setActivity(this);
    com.github.eka2l1.emu.EmulatorLocation.setActivity(this);
    bindNativeHost();
    shell = new Shell();
    lcd = new FrameLayout(this);
    lcd.setBackgroundColor(Color.BLACK);
    lcd.setClipToOutline(true);
    lcd.setOutlineProvider(
        new ViewOutlineProvider() {
          public void getOutline(View v, Outline o) {
            o.setRoundRect(0, 0, 352, 416, 12);
          }
        });
    shell.addView(lcd);
    setContentView(shell);
    UltraCallService.changed = () -> runOnUiThread(this::callPage);
    handleIntent(getIntent());
  }

  /** Keep the handset edge-to-edge, including display cutouts and after system dialogs. */
  private void enterImmersiveMode() {
    Window window = getWindow();
    window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
    if (Build.VERSION.SDK_INT >= 28) {
      WindowManager.LayoutParams attributes = window.getAttributes();
      attributes.layoutInDisplayCutoutMode =
          Build.VERSION.SDK_INT >= 30
              ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
              : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
      window.setAttributes(attributes);
    }
    androidx.core.view.WindowInsetsControllerCompat controller =
        androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView());
    controller.setSystemBarsBehavior(
        androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus) enterImmersiveMode();
  }

  private void loadAssets() {
    try (InputStream in = getAssets().open("images/nokia-ultra-body.webp")) {
      assets.put("nokia-ultra-body.webp", BitmapFactory.decodeStream(in));
    } catch (IOException e) {
      throw new IllegalStateException("无法读取机身图片", e);
    }
    try (Reader in = new InputStreamReader(getAssets().open("icons/manifest.json"), "UTF-8")) {
      StringBuilder json = new StringBuilder();
      char[] buffer = new char[2048];
      int count;
      while ((count = in.read(buffer)) != -1) json.append(buffer, 0, count);
      iconFiles = new JSONObject(json.toString());
    } catch (IOException | JSONException e) {
      android.util.Log.w("NokiaIcons", "透明图标目录不可用", e);
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleIntent(intent);
  }

  private void handleIntent(Intent intent) {
    if (intent == null) return;
    if (intent.getBooleanExtra("call", false) || UltraCallService.active != null) {
      powered = true;
      booting = false;
      callPage();
    } else if (intent.getBooleanExtra("alarm", false)) {
      powered = true;
      clock();
    } else if (Intent.ACTION_DIAL.equals(intent.getAction())) {
      powered = true;
      dial = intent.getData() == null ? "" : intent.getData().getSchemeSpecificPart();
      dialer();
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    enterImmersiveMode();
    cellular.start();
    soundEffects.onResume();
    if (browser != null) browser.onResume();
    if (mediaPanel != null) mediaPanel.onResume();
    updateBackdropPlayback();
    if (camera != null) camera.resume();
    if (powered
        && !booting
        && !nativeRunning
        && !javaRunning
        && overlay == null
        && "游戏".equals(pageName)) runtimeManager();
    attachNativeSurface();
    if (booting && bootReady && bootPlayer != null)
      try {
        bootPlayer.start();
      } catch (IllegalStateException ignored) {
      }
  }

  @Override
  public void onPause() {
    resumed = false;
    if (themeBackdrop != null) themeBackdrop.pause();
    cellular.stop();
    soundEffects.onPause();
    shell.cancelHold();
    if (browser != null) browser.onPause();
    detachNativeSurface();
    if (camera != null) camera.close();
    if (recorder != null) stopRecording();
    pauseMedia();
    if (bootPlayer != null && bootReady)
      try {
        bootPlayer.pause();
      } catch (IllegalStateException ignored) {
      }
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    UltraCallService.changed = null;
    releaseContent();
    releaseBackdrop();
    releaseBoot();
    device.close();
    soundEffects.release();
    cellular.stop();
    com.github.eka2l1.emu.Emulator.host = null;
    com.github.eka2l1.emu.EmulatorCamera.setActivity(null);
    com.github.eka2l1.emu.EmulatorLocation.setActivity(null);
    if (nativePermission != null) nativePermission.countDown();
    handler.removeCallbacksAndMessages(null);
    worker.shutdown();
    super.onDestroy();
  }

  @Override
  public void onRequestPermissionsResult(int req, String[] p, int[] result) {
    super.onRequestPermissionsResult(req, p, result);
    if (req == MEDIA_PERMISSION) {
      scanMedia(pendingMediaVideo);
      enterImmersiveMode();
      return;
    }
    if (req == 5321) {
      cellular.stop();
      if (resumed) cellular.start();
      refreshCellularHeader();
      enterImmersiveMode();
      return;
    }
    if (req == 5320) {
      nativePermissionGranted = result.length == p.length;
      for (int r : result) nativePermissionGranted &= r == PackageManager.PERMISSION_GRANTED;
      if (nativePermission != null) nativePermission.countDown();
      return;
    }
    for (int r : result) if (r != PackageManager.PERMISSION_GRANTED) pendingPermission = "";
    device.onPermissionsResult(req, p, result);
  }

  @Override
  public void onActivityResult(int req, int result, Intent data) {
    super.onActivityResult(req, result, data);
    if (browser != null && browser.onActivityResult(req, result, data)) return;
    if (req == WALLPAPER_IMAGE || req == WALLPAPER_VIDEO) {
      if (result == RESULT_OK && data != null && data.getData() != null)
        importWallpaper(data.getData(), req == WALLPAPER_VIDEO);
      enterImmersiveMode();
      return;
    }
    if (req == MEDIA_FILES) {
      if (result == RESULT_OK && data != null) importMediaFiles(data);
      enterImmersiveMode();
      return;
    }
    if (req == SOUND_FILE) {
      if (result == RESULT_OK && data != null && data.getData() != null)
        importSoundFile(data.getData());
      enterImmersiveMode();
      return;
    }
    if (req == 44 || req == 45) {
      if (powered && !booting && currentPage != null) currentPage.run();
      enterImmersiveMode();
      return;
    }
    device.onActivityResult(req, result, data);
  }

  @Override
  public void onChanged() {
    if (!powered || booting) return;
    if (!pendingPermission.isEmpty()) {
      String target = pendingPermission;
      pendingPermission = "";
      dismissOverlay();
      launch(target);
    } else if (currentPage != null) currentPage.run();
  }

  @Override
  public void onNotice(String t, String m) {
    handler.post(() -> notice(t, m));
  }

  private void applyColors() {
    if (theme == 1) {
      top = 0xff031a3c;
      bottom = 0xff164869;
      accent = 0xff78cedc;
      ink = 0xff001d3b;
    } else if (theme == 2) {
      top = 0xff382050;
      bottom = 0xff8c5889;
      accent = 0xffefbadc;
      ink = 0xff3a1245;
    } else {
      top = 0xff0754a5;
      bottom = 0xff65c69b;
      accent = 0xffb6ebdb;
      ink = 0xff00346e;
    }
    fg = Color.WHITE;
  }

  private GradientDrawable gradient(int first, int last) {
    return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {first, last});
  }

  private TextView label(String text, int size, int color) {
    TextView v = new TextView(this);
    v.setText(text);
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    v.setTextColor(color);
    v.setGravity(Gravity.CENTER_VERTICAL);
    v.setFontFeatureSettings("kern");
    v.setIncludeFontPadding(false);
    v.setSoundEffectsEnabled(false);
    return v;
  }

  private LinearLayout vertical() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private void releaseBoot() {
    bootReady = false;
    if (bootPlayer != null) {
      bootPlayer.release();
      bootPlayer = null;
    }
  }

  private void pauseMedia() {
    if (mediaPanel != null) mediaPanel.onPause();
  }

  private void releaseContent() {
    pageEpoch++;
    stopRuntime();
    snakeView = null;
    if (camera != null) {
      camera.close();
      camera = null;
    }
    if (mediaPanel != null) {
      if (!mediaHeld.isEmpty()) mediaPanel.handleKey(mediaHeld, false);
      mediaHeld = "";
      mediaPanel.destroy();
      mediaPanel = null;
      activeMediaTracks = Collections.emptyList();
    }
    if (videoSurface != null) {
      videoSurface.release();
      videoSurface = null;
    }
    if (recorder != null) stopRecording();
    if (browser != null) {
      if (!browserHeld.isEmpty()) browserKey(browserHeld, false);
      browserHeld = "";
      browserLastFocus = null;
      setBrowserImeEnabled(false);
      browser.destroy();
      browser = null;
    }
    editing = null;
    keyboard = null;
  }

  private void base(String name, Runnable redraw) {
    releaseContent();
    dismissOverlay();
    for (int child = lcd.getChildCount() - 1; child >= 0; child--)
      if (lcd.getChildAt(child) != themeBackdrop) lcd.removeViewAt(child);
    choices.clear();
    actions.clear();
    folderRows = null;
    index = 0;
    columns = 1;
    acceptAction = null;
    optionAction = null;
    pageName = name;
    ttpodScreen = false;
    mediaMenuRoot = null;
    mediaMenuRootIndex = 0;
    pendingMediaMenuParent = null;
    currentPage = redraw;
    page = vertical();
    ensureThemeBackdrop();
    if (themeBackdrop == null) page.setBackground(gradient(top, bottom));
    else page.setBackgroundColor(Color.TRANSPARENT);
    lcd.addView(page, new FrameLayout.LayoutParams(352, 416));
    updateBackdropPlayback();
    title = new StatusTitle();
    title.setText(name);
    refreshCellularHeader();
    title.setBackgroundColor(0x55001545);
    page.addView(title, new LinearLayout.LayoutParams(-1, 40));
    body = new FrameLayout(this);
    page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout footer = new LinearLayout(this);
    footer.setBackground(gradient(accent, bottom));
    left = label("选择", 25, ink);
    right = label("返回", 25, ink);
    left.setPadding(5, 0, 0, 0);
    right.setPadding(0, 0, 5, 0);
    right.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
    footer.addView(left, new LinearLayout.LayoutParams(0, 40, 1));
    footer.addView(right, new LinearLayout.LayoutParams(0, 40, 1));
    page.addView(footer);
    leftAction = this::accept;
    rightAction = this::back;
    left.setOnClickListener(
        v -> {
          tapView(v);
          leftAction.run();
        });
    right.setOnClickListener(
        v -> {
          tapView(v);
          rightAction.run();
        });
    body.setAlpha(.2f);
    body.animate().alpha(1).setDuration(150).start();
    shell.invalidate();
  }

  private void foot(String l, Runnable la, String r, Runnable ra) {
    left.setText(l);
    leftAction = la;
    right.setText(r);
    rightAction = ra;
  }

  private void push(Runnable next) {
    if (currentPage != null) history.push(currentPage);
    next.run();
  }

  private void back() {
    playEffect(NokiaSoundEffects.Effect.BACK);
    if (overlay != null) {
      if (overlayMenuBack != null) overlayMenuBack.run();
      else dismissOverlay();
      return;
    }
    if (booting || !powered) return;
    if (browser != null && browser.onBackPressed()) return;
    if (!history.isEmpty()) history.pop().run();
    else home();
  }

  private void home() {
    history.clear();
    base("待机", this::home);
    refreshCellularHeader();
    title.setOnClickListener(v -> showCellularDetails());
    if (!getPreferences(0).getBoolean("dual-sim-permission-asked", false))
      handler.post(
          () -> {
            if (resumed && powered && !booting && "待机".equals(pageName)) requestCellularAccess();
          });
    LinearLayout content = vertical();
    body.addView(content, new FrameLayout.LayoutParams(-1, -1));
    TextView time = label(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()), 48, fg);
    time.setTypeface(Typeface.DEFAULT_BOLD);
    time.setPadding(18, 0, 0, 0);
    content.addView(time, new LinearLayout.LayoutParams(-1, 57));
    TextView date =
        label(new SimpleDateFormat("yyyy/MM/dd E", Locale.CHINA).format(new Date()), 19, fg);
    date.setPadding(18, 0, 0, 0);
    content.addView(date, new LinearLayout.LayoutParams(-1, 31));
    LinearLayout row = new LinearLayout(this);
    content.addView(row, new LinearLayout.LayoutParams(-1, 62));
    columns = 6;
    for (String s : shortcuts) {
      Icon icon = new Icon(s, false);
      row.addView(icon, new LinearLayout.LayoutParams(0, 61, 1));
      addChoice(icon, () -> push(() -> launch(s)));
    }
    TextView info = label("▦  " + events().length() + " 项本地日程\n\n长按中间电源键 · 电源菜单", 19, fg);
    info.setPadding(12, 20, 4, 4);
    info.setGravity(Gravity.TOP);
    content.addView(info, new LinearLayout.LayoutParams(-1, 0, 1));
    foot("信息", () -> push(() -> launch("信息")), "名片夹", () -> push(this::contacts));
    select(0);
  }

  private void menu(String name, String[] items) {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (String item : items) rows.add(new DeviceServices.Row(item, "", item));
    folder(name, rows, Collections.emptyMap(), row -> push(() -> launch(row.key)));
  }

  /** One folder model backs both views, so switching never changes the selected app or action. */
  private void folder(
      String name, List<DeviceServices.Row> rows, Map<String, Bitmap> rowIcons, RowAction open) {
    String remembered = folderSelections.get(name);
    base(name, () -> folder(name, rows, rowIcons, open));
    folderRows = rows;
    boolean grid = !"list".equals(getPreferences(0).getString("menu-view", "grid"));
    columns = grid ? 3 : 1;
    ScrollView scroll = new ScrollView(this);
    scroll.setClipToPadding(true);
    LinearLayout contents = vertical();
    scroll.addView(contents);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    if (grid) {
      for (int start = 0; start < rows.size(); start += 3) {
        LinearLayout line = new LinearLayout(this);
        contents.addView(line, new LinearLayout.LayoutParams(-1, 84));
        for (int col = 0; col < 3; col++) {
          int position = start + col;
          if (position >= rows.size()) {
            line.addView(new View(this), new LinearLayout.LayoutParams(0, 84, 1));
            continue;
          }
          DeviceServices.Row row = rows.get(position);
          Icon icon = new Icon(row.title, true, folderIcon(row, rowIcons));
          icon.setContentDescription(row.title + (row.detail.isEmpty() ? "" : "，" + row.detail));
          line.addView(icon, new LinearLayout.LayoutParams(0, 84, 1));
          addChoice(icon, () -> open.accept(row));
        }
      }
    } else {
      for (DeviceServices.Row row : rows) {
        TextView item = label(row.title + (row.detail.isEmpty() ? "" : "\n" + row.detail), 21, fg);
        item.setPadding(10, 5, 8, 5);
        item.setMaxLines(2);
        item.setEllipsize(TextUtils.TruncateAt.END);
        Bitmap bitmap = folderIcon(row, rowIcons);
        if (bitmap != null) {
          BitmapDrawable drawable = new BitmapDrawable(getResources(), bitmap);
          drawable.setBounds(0, 0, 44, 44);
          item.setCompoundDrawables(drawable, null, null, null);
          item.setCompoundDrawablePadding(9);
        }
        contents.addView(item, new LinearLayout.LayoutParams(-1, 61));
        addChoice(item, () -> open.accept(row));
      }
    }
    int restore = 0;
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(remembered)) restore = i;
    optionAction = () -> folderOptions("游戏".equals(name));
    foot("选项", optionAction, "返回", this::back);
    select(restore);
    body.post(
        () -> {
          if (folderRows == rows && !choices.isEmpty()) scrollToSelection();
        });
  }

  private Bitmap folderIcon(DeviceServices.Row row, Map<String, Bitmap> rowIcons) {
    Bitmap bitmap = rowIcons.get(row.key);
    if (bitmap != null) return bitmap;
    if ("files".equals(row.key)) return iconBitmap("程序管理");
    if (row.key.startsWith("sis:") || row.key.startsWith("java:")) return iconBitmap("SIS / Java");
    return iconBitmap(row.title);
  }

  private void folderOptions(boolean games) {
    Runnable redraw = currentPage;
    boolean grid = !"list".equals(getPreferences(0).getString("menu-view", "grid"));
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> callbacks = new ArrayList<>();
    labels.add("打开");
    callbacks.add(this::accept);
    labels.add(grid ? "切换为列表" : "切换为方格");
    callbacks.add(
        () -> {
          getPreferences(0).edit().putString("menu-view", grid ? "list" : "grid").apply();
          if (redraw != null) redraw.run();
        });
    if (games) {
      labels.add("安装 SIS / Java");
      callbacks.add(() -> push(() -> fileRoots("")));
      labels.add("刷新游戏");
      callbacks.add(this::runtimeManager);
    }
    labels.add("图标风格");
    callbacks.add(() -> push(this::iconStyles));
    labels.add("主菜单");
    callbacks.add(() -> push(() -> menu("主菜单", mainItems)));
    labels.add("待机屏幕");
    callbacks.add(this::home);
    sheet("选项", labels.toArray(new String[0]), callbacks.toArray(new Runnable[0]));
  }

  private void addChoice(View v, Runnable action) {
    final int epoch = pageEpoch;
    int n = choices.size();
    choices.add(v);
    actions.add(action);
    v.setFocusable(true);
    v.setFocusableInTouchMode(true);
    v.setOnFocusChangeListener(
        (view, focused) -> {
          if (focused && overlay == null && epoch == pageEpoch) select(n);
        });
    v.setOnClickListener(
        view -> {
          select(n);
          final long choiceToken = choiceGeneration;
          tapView(view);
          handler.postDelayed(
              () -> {
                if (powered
                    && !booting
                    && epoch == pageEpoch
                    && overlay == null
                    && index == n
                    && n < choices.size()
                    && choices.get(n) == view
                    && choiceGeneration == choiceToken
                    && view.isSelected()) {
                  action.run();
                }
              },
              100);
        });
  }

  private void select(int n) {
    if (choices.isEmpty()) return;
    choiceGeneration++;
    int previous = index;
    boolean hadSelection = previous < choices.size() && choices.get(previous).isSelected();
    index = ((n % choices.size()) + choices.size()) % choices.size();
    for (int i = 0; i < choices.size(); i++) {
      View v = choices.get(i);
      boolean chosen = i == index;
      v.setSelected(chosen);
      v.animate().cancel();
      v.setScaleX(1);
      v.setScaleY(1);
      v.setAlpha(1);
      if (v instanceof Icon) ((Icon) v).choose(chosen);
      else if (ttpodScreen) TtpodUi.applySelected(v, chosen);
      else {
        // Selection is immediate; only the current item has a highlight.
        v.setBackground(chosen ? gradient(0xccdcf7ff, accent) : null);
        if (v instanceof TextView) ((TextView) v).setTextColor(chosen ? ink : fg);
      }
    }
    if (folderRows != null && index < folderRows.size())
      folderSelections.put(pageName, folderRows.get(index).key);
    if (hadSelection && previous != index) playEffect(NokiaSoundEffects.Effect.MOVE);
    View selected = choices.get(index);
    if (overlay == null && !selected.hasFocus()) selected.requestFocusFromTouch();
    scrollToSelection();
  }

  private void scrollToSelection() {
    if (choices.isEmpty() || index >= choices.size()) return;
    View chosen = choices.get(index);
    chosen.requestRectangleOnScreen(new Rect(0, 0, chosen.getWidth(), chosen.getHeight()), true);
  }

  private void playEffect(NokiaSoundEffects.Effect effect) {
    if (soundEffects == null || !powered || booting || nativeRunning || javaRunning) return;
    // A handset press has already sounded; keep its resulting UI action from doubling the click.
    if ((effect == NokiaSoundEffects.Effect.MOVE
            || effect == NokiaSoundEffects.Effect.CONFIRM
            || effect == NokiaSoundEffects.Effect.BACK)
        && soundEffects.isKeyEnabled()
        && SystemClock.uptimeMillis() - lastHandsetKeySound < 180) return;
    soundEffects.play(effect);
  }

  private void playKeySound() {
    if (soundEffects != null && powered && !booting && soundEffects.playKey())
      lastHandsetKeySound = SystemClock.uptimeMillis();
  }

  private void tapView(View v) {
    playEffect(NokiaSoundEffects.Effect.CONFIRM);
    pressAnimation(v);
  }

  private void pressAnimation(View v) {
    v.animate().cancel();
    v.setScaleX(.91f);
    v.setScaleY(.91f);
    v.animate().scaleX(1).scaleY(1).setDuration(170).start();
  }

  private void accept() {
    if (overlay != null) {
      if (overlaySubmit != null) {
        overlaySubmit.run();
        return;
      }
      View target = overlay.findFocus();
      if (target == null) target = overlayLastFocus;
      if (target != null && target.isClickable()) target.performClick();
      return;
    }
    playEffect(NokiaSoundEffects.Effect.CONFIRM);
    if (acceptAction != null) acceptAction.run();
    else if (!actions.isEmpty()) actions.get(index).run();
  }

  interface RowAction {
    void accept(DeviceServices.Row row);
  }

  private void list(String name, List<DeviceServices.Row> rows, RowAction action, Runnable redraw) {
    list(name, rows, action, redraw, Collections.emptyMap());
  }

  private void list(
      String name,
      List<DeviceServices.Row> rows,
      RowAction action,
      Runnable redraw,
      Map<String, Bitmap> rowIcons) {
    base(name, redraw);
    ScrollView scroll = new ScrollView(this);
    LinearLayout list = vertical();
    scroll.addView(list);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    if (rows.isEmpty()) {
      TextView empty = label("暂无内容", 22, fg);
      empty.setGravity(Gravity.CENTER);
      list.addView(empty, new LinearLayout.LayoutParams(-1, 100));
    }
    for (DeviceServices.Row row : rows) {
      TextView item =
          label(row.title + (row.detail.isEmpty() ? "" : "\n" + shorten(row.detail, 60)), 21, fg);
      item.setPadding(10, 5, 8, 5);
      item.setMaxLines(2);
      Bitmap icon = rowIcons.get(row.key);
      if (icon != null) {
        BitmapDrawable drawable = new BitmapDrawable(getResources(), icon);
        drawable.setBounds(0, 0, 44, 44);
        item.setCompoundDrawables(drawable, null, null, null);
        item.setCompoundDrawablePadding(9);
      }
      list.addView(item, new LinearLayout.LayoutParams(-1, 61));
      addChoice(item, () -> action.accept(row));
    }
    select(0);
    foot("打开", this::accept, "返回", this::back);
  }

  private String shorten(String s, int n) {
    return s == null ? "" : s.length() > n ? s.substring(0, n) + "…" : s;
  }

  private void dismissOverlay() {
    Runnable cancel = overlayCancel;
    overlayCancel = null;
    overlaySubmit = null;
    overlayMenuBack = null;
    overlayLastFocus = null;
    if (overlay != null) {
      lcd.removeView(overlay);
      overlay = null;
    }
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    if (powered && !choices.isEmpty() && index < choices.size()) {
      View selected = choices.get(index);
      if (selected.isAttachedToWindow() && selected.isSelected()) selected.requestFocusFromTouch();
    }
    if (cancel != null) cancel.run();
  }

  private void notice(String name, String text) {
    if (name.contains("失败") || name.contains("错误")) playEffect(NokiaSoundEffects.Effect.ERROR);
    sheetContent(name, text, new String[] {"确定"}, new Runnable[] {() -> {}});
  }

  private void sheet(String name, String[] labels, Runnable[] run) {
    sheetContent(name, "", labels, run);
  }

  private void sheetContent(String name, String text, String[] labels, Runnable[] run) {
    if (!powered) return;
    final View parentMenu = pendingMediaMenuParent;
    pendingMediaMenuParent = null;
    final boolean floatingMediaMenu = ttpodScreen && text.isEmpty();
    boolean hasSubmenus = false;
    for (String item : labels) if (item.trim().endsWith("▶")) hasSubmenus = true;
    final boolean mediaRoot = floatingMediaMenu && parentMenu == null && hasSubmenus;
    if (mediaRoot) mediaMenuRoot = () -> sheetContent(name, text, labels, run);
    dismissOverlay();
    overlay = new FrameLayout(this);
    overlay.setClickable(true);
    overlay.setBackgroundColor(ttpodScreen ? 0x33000000 : 0x99000014);
    lcd.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    LinearLayout card = vertical();
    card.setPadding(10, 8, 10, 8);
    GradientDrawable bg =
        ttpodScreen ? gradient(TtpodUi.MENU_BLACK, TtpodUi.MENU_BLACK) : gradient(top, bottom);
    bg.setCornerRadius(ttpodScreen ? 4 : 10);
    bg.setStroke(ttpodScreen ? 1 : 2, ttpodScreen ? 0xff838a8d : accent);
    card.setBackground(bg);
    int textHeight = text.isEmpty() ? 0 : Math.min(190, 45 + (text.length() / 14) * 25);
    int cardHeight =
        Math.min(
            376,
            floatingMediaMenu ? 16 + labels.length * 34 : 52 + textHeight + labels.length * 41);
    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(328, cardHeight, Gravity.CENTER);
    if (ttpodScreen) {
      cp.width = floatingMediaMenu ? (mediaRoot ? 128 : parentMenu != null ? 212 : 256) : 340;
      cp.gravity = Gravity.BOTTOM | Gravity.LEFT;
      cp.leftMargin = parentMenu == null ? 6 : 134;
      cp.bottomMargin = 28;
    }
    if (parentMenu != null) {
      if (parentMenu.getParent() instanceof ViewGroup)
        ((ViewGroup) parentMenu.getParent()).removeView(parentMenu);
      FrameLayout.LayoutParams pp =
          new FrameLayout.LayoutParams(
              128, parentMenu.getLayoutParams().height, Gravity.LEFT | Gravity.BOTTOM);
      pp.leftMargin = 6;
      pp.bottomMargin = 28;
      if (parentMenu instanceof ViewGroup)
        ((ViewGroup) parentMenu).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
      overlay.addView(parentMenu, pp);
    }
    overlay.addView(card, cp);
    TextView heading = label(name, 25, fg);
    heading.setSingleLine(true);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    heading.setTypeface(Typeface.DEFAULT_BOLD);
    if (!floatingMediaMenu) card.addView(heading, new LinearLayout.LayoutParams(-1, 36));
    if (!text.isEmpty()) {
      ScrollView messageScroll = new ScrollView(this);
      TextView message = label(text, 20, fg);
      message.setGravity(Gravity.TOP);
      message.setPadding(0, 5, 0, 8);
      messageScroll.addView(message, new ScrollView.LayoutParams(-1, -2));
      card.addView(messageScroll, new LinearLayout.LayoutParams(-1, textHeight));
    }
    ScrollView scroll = new ScrollView(this);
    scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    LinearLayout content = vertical();
    scroll.addView(content);
    card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    TextView firstButton = null;
    final ArrayList<TextView> menuItems = new ArrayList<>();
    for (int i = 0; i < labels.length; i++) {
      final Runnable callback = run[i];
      final int menuIndex = i;
      TextView button =
          label(
              labels[i],
              floatingMediaMenu ? 18 : ttpodScreen ? 20 : 22,
              ttpodScreen ? TtpodUi.FG : fg);
      button.setGravity(Gravity.CENTER_VERTICAL);
      button.setPadding(8, 0, 8, 0);
      button.setSingleLine(true);
      button.setEllipsize(TextUtils.TruncateAt.END);
      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, floatingMediaMenu ? 30 : 36);
      bp.topMargin = floatingMediaMenu ? 4 : 5;
      content.addView(button, bp);
      button.setFocusable(true);
      button.setFocusableInTouchMode(true);
      button.setTag("shell-overlay-choice");
      menuItems.add(button);
      button.setOnFocusChangeListener(
          (v, focused) -> {
            if (!focused) return;
            if (mediaRoot) mediaMenuRootIndex = menuIndex;
            for (TextView item : menuItems) {
              item.animate().cancel();
              item.setScaleX(1);
              item.setScaleY(1);
              item.setAlpha(1);
              boolean chosen = item == v;
              item.setSelected(chosen);
              if (ttpodScreen) TtpodUi.applySelected(item, chosen);
              else {
                item.setBackground(chosen ? gradient(Color.WHITE, accent) : null);
                item.setTextColor(chosen ? ink : fg);
              }
            }
            overlayLastFocus = v;
            v.requestRectangleOnScreen(new Rect(0, 0, v.getWidth(), v.getHeight()), true);
          });
      button.setOnClickListener(
          v -> {
            playEffect(NokiaSoundEffects.Effect.CONFIRM);
            if (floatingMediaMenu)
              for (TextView item : menuItems) TtpodUi.applySelected(item, item == v);
            if (mediaRoot) mediaMenuRootIndex = menuIndex;
            boolean keepParent = mediaRoot && button.getText().toString().trim().endsWith("▶");
            overlayCancel = null;
            dismissOverlay();
            if (keepParent) pendingMediaMenuParent = card;
            callback.run();
            pendingMediaMenuParent = null;
          });
      if (firstButton == null || (mediaRoot && i == mediaMenuRootIndex)) firstButton = button;
    }
    if (floatingMediaMenu) {
      overlayMenuBack =
          parentMenu != null && mediaMenuRoot != null ? mediaMenuRoot : this::dismissOverlay;
      LinearLayout keys =
          TtpodUi.createSoftKeys(
              this,
              "选择",
              "取消",
              () -> {
                for (TextView item : menuItems) {
                  if (item.isSelected()) {
                    item.performClick();
                    break;
                  }
                }
              },
              () -> {
                if (overlayMenuBack != null) overlayMenuBack.run();
              });
      overlay.addView(keys, new FrameLayout.LayoutParams(-1, 28, Gravity.BOTTOM));
    }
    if (firstButton != null) {
      overlayLastFocus = firstButton;
      firstButton.requestFocusFromTouch();
    }
  }

  private boolean require(String action, String... permissions) {
    ArrayList<String> missing = new ArrayList<>();
    for (String permission : permissions)
      if (!device.hasPermission(permission)) missing.add(permission);
    if (missing.isEmpty()) return true;
    pendingPermission = action;
    sheetContent(
        "需要授权",
        "此功能只会在机身内显示。需要 Android 授予相应权限后才能访问真实设备数据。",
        new String[] {"授权", "取消"},
        new Runnable[] {
          () -> device.requestPermissions(missing.toArray(new String[0])),
          () -> pendingPermission = ""
        });
    overlayCancel = () -> pendingPermission = "";
    return false;
  }

  private void launch(String action) {
    switch (action) {
      case "主菜单":
        menu("主菜单", mainItems);
        break;
      case "工具":
        menu(action, tools);
        break;
      case "连接功能":
        menu(action, connections);
        break;
      case "影音工具":
        menu(action, multimedia);
        break;
      case "多媒体":
        menu(action, new String[] {"相册", "视频", "照相"});
        break;
      case "信息":
        messages();
        break;
      case "名片夹":
      case "目录":
        contacts();
        break;
      case "文件管理":
      case "存储卡":
        fileRoots("");
        break;
      case "传送":
        fileRoots("");
        notice("传送", "选择文件可在内屏查看。跨设备传输需对方提供网络服务；本版本不伪装发送。");
        break;
      case "拨号":
      case "单键拨号":
        dial = "";
        dialer();
        break;
      case "照相":
        cameraPage();
        break;
      case "相册":
        fileRoots("image/");
        break;
      case "播放器":
        mediaHome(false);
        break;
      case "视频":
      case "RealPlyr.":
        mediaHome(true);
        break;
      case "Flash播...":
        webPage(null, true);
        break;
      case "备忘录":
        notes();
        break;
      case "日历":
        calendarPage(0);
        break;
      case "计算器":
        calculator();
        break;
      case "时钟":
        clock();
        break;
      case "闹钟":
        alarms();
        break;
      case "录音器":
        recordPage();
        break;
      case "浏览器":
      case "服务":
        address();
        break;
      case "设置":
        menu(action, new String[] {"主题模式", "情景模式", "显示", "日期和时间", "蓝牙", "连接管理", "声音开关", "默认电话"});
        break;
      case "主题模式":
        themes();
        break;
      case "声音开关":
        soundSettings();
        break;
      case "游戏":
        runtimeManager();
        break;
      case "贪吃蛇":
        snakePage();
        break;
      case "情景模式":
        profiles();
        break;
      case "显示":
        displayPage();
        break;
      case "日期和时间":
        clock();
        break;
      case "蓝牙":
        bluetooth();
        break;
      case "连接管理":
      case "网络电话":
      case "调制解调":
        network();
        break;
      case "默认电话":
        defaultPhone();
        break;
      case "程序管理":
        apps();
        break;
      case "设备管理":
      case "数据线":
        deviceInfo();
        break;
      case "定位":
      case "导航仪":
      case "标记":
        locationPage();
        break;
      case "同步处理":
        notice(action, "备忘录、日程、闹钟、草稿保存在本机应用数据中。本版本没有账户或云同步服务。");
        break;
      case "PTT":
      case "聊天室":
        notice(action, "尚未配置对讲或聊天服务器。短信功能可在“信息”中使用。");
        break;
      case "红外":
        notice(action, "本设备的红外协议尚未接入，无法收发红外数据。");
        break;
      case "SIS / Java":
        runtimeManager();
        break;
      case "帮助":
      case "向导":
        help();
        break;
      default:
        notice(action, "此项尚未实现设备协议。");
    }
  }

  private void fileRoots(String type) {
    filter = type;
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(
        new DeviceServices.Row(
            "手机文件", "应用文件、照片、录音", device.defaultFilesDirectory().getAbsolutePath()));
    for (EkaRuntime.Drive drive : eka.driveRoots())
      rows.add(
          new DeviceServices.Row(
              drive.letter + ": " + drive.label, "5320 模拟盘", drive.root.getAbsolutePath()));
    if (eka.driveRoots().isEmpty())
      rows.add(new DeviceServices.Row("5320 模拟盘", "首次展开 C: / D: / E: / Z:", "prepare-drives"));
    rows.addAll(device.documentRoots());
    rows.add(new DeviceServices.Row("添加存储目录", "首次由 Android 授权；之后在内屏浏览", "grant"));
    list(
        type.isEmpty()
            ? "文件管理"
            : type.startsWith("image") ? "相册" : type.startsWith("audio") ? "播放器" : "视频",
        rows,
        row -> {
          if (row.key.equals("grant")) device.chooseDirectory();
          else if (row.key.equals("prepare-drives")) prepareDrives(type);
          else push(() -> files(row.title, row.key, type));
        },
        () -> fileRoots(type));
  }

  private void prepareDrives(String type) {
    base("5320 模拟盘", () -> prepareDrives(type));
    textPage("正在展开 Nokia 5320 盘符…");
    int epoch = pageEpoch;
    worker.execute(
        () -> {
          try {
            eka.prepare(
                (stage, done, total) ->
                    handler.post(
                        () -> {
                          if (epoch == pageEpoch) title.setText(stage);
                        }));
            handler.post(
                () -> {
                  if (epoch == pageEpoch) fileRoots(type);
                });
          } catch (Exception | LinkageError e) {
            handler.post(
                () -> {
                  if (epoch == pageEpoch) notice("准备失败", errorText(e));
                });
          }
        });
  }

  private void files(String name, String key, String type) {
    List<DeviceServices.Row> source =
        key.startsWith("content:") ? device.documents(key) : device.files(new File(key));
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (DeviceServices.Row row : source)
      if (row.detail.equals("文件夹") || type.isEmpty() || device.mime(row.key).startsWith(type))
        rows.add(row);
    list(
        name,
        rows,
        row -> {
          if (row.detail.equals("文件夹")) push(() -> files(row.title, row.key, type));
          else push(() -> viewFile(row));
        },
        () -> files(name, key, type));
    optionAction =
        () ->
            sheet(
                "文件",
                new String[] {"打开", "新建文件夹", "重命名", "删除", "刷新"},
                new Runnable[] {
                  this::accept,
                  () -> textEntry("新建文件夹", "", value -> device.createFolder(key, value)),
                  () -> {
                    if (rows.isEmpty()) return;
                    DeviceServices.Row selected = rows.get(index);
                    textEntry("重命名", selected.title, value -> device.rename(selected.key, value));
                  },
                  () -> {
                    if (rows.isEmpty()) return;
                    DeviceServices.Row selected = rows.get(index);
                    sheetContent(
                        "删除确认",
                        selected.title + "\n只删除所选项目；本地非空目录不会递归删除。",
                        new String[] {"删除", "取消"},
                        new Runnable[] {
                          () -> {
                            if (device.delete(selected.key)) files(name, key, type);
                          },
                          () -> {}
                        });
                  },
                  () -> files(name, key, type)
                });
    foot("选项", optionAction, "返回", this::back);
  }

  private void viewFile(DeviceServices.Row row) {
    if (row.title.toLowerCase(Locale.ROOT).matches(".*\\.(sis|sisx|jar|jad)$")) {
      installPackage(row);
      return;
    }
    String mime = device.mime(row.key);
    if (mime.startsWith("audio/") || mime.startsWith("video/")) {
      playFile(row, mime.startsWith("video/"));
      return;
    }
    base(row.title, () -> viewFile(row));
    final int epoch = pageEpoch;
    TextView loading = label("正在读取…", 22, fg);
    loading.setGravity(Gravity.CENTER);
    body.addView(loading, new FrameLayout.LayoutParams(-1, -1));
    worker.execute(
        () -> {
          try {
            if (mime.startsWith("image/")) {
              BitmapFactory.Options bounds = new BitmapFactory.Options();
              bounds.inJustDecodeBounds = true;
              try (InputStream in = device.open(row.key)) {
                BitmapFactory.decodeStream(in, null, bounds);
              }
              BitmapFactory.Options opts = new BitmapFactory.Options();
              opts.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / 1024);
              Bitmap bitmap;
              try (InputStream in = device.open(row.key)) {
                bitmap = BitmapFactory.decodeStream(in, null, opts);
              }
              handler.post(
                  () -> {
                    if (epoch != pageEpoch) {
                      if (bitmap != null) bitmap.recycle();
                      return;
                    }
                    body.removeAllViews();
                    ImageView image = new ImageView(this);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setImageBitmap(bitmap);
                    body.addView(image, new FrameLayout.LayoutParams(-1, -1));
                  });
            } else {
              ByteArrayOutputStream bytes = new ByteArrayOutputStream();
              try (InputStream in = device.open(row.key)) {
                byte[] buffer = new byte[2048];
                int count;
                while (bytes.size() < 65536
                    && (count = in.read(buffer, 0, Math.min(buffer.length, 65536 - bytes.size())))
                        != -1) bytes.write(buffer, 0, count);
              }
              String text =
                  mime.startsWith("text/") || row.title.matches(".*\\.(txt|json|log|csv|md|xml)$")
                      ? new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
                      : "此文件类型尚无内置解码器。\n\n" + row.title + "\n" + mime + "\n\n" + row.detail;
              handler.post(
                  () -> {
                    if (epoch != pageEpoch) return;
                    body.removeAllViews();
                    ScrollView scroll = new ScrollView(this);
                    TextView content = label(text, 19, fg);
                    content.setGravity(Gravity.TOP);
                    content.setPadding(10, 8, 10, 8);
                    scroll.addView(content);
                    body.addView(scroll);
                  });
            }
          } catch (Exception e) {
            handler.post(
                () -> {
                  if (epoch == pageEpoch) notice("读取失败", String.valueOf(e.getMessage()));
                });
          }
        });
    foot("详情", () -> notice(row.title, mime + "\n" + row.detail), "返回", this::back);
  }

  private void playFile(DeviceServices.Row row, boolean video) {
    String mime = device.mime(row.key);
    if (!mime.startsWith(video ? "video/" : "audio/")) {
      String inferred = MediaLibrary.mediaMime(row.title);
      mime = inferred == null ? (video ? "video/mp4" : "audio/mpeg") : inferred;
    }
    MediaLibrary.Entry entry = mediaLibrary.find(row.key);
    if (entry == null) {
      entry = new MediaLibrary.Entry(row.title, row.key, mime, "", "", true);
      mediaLibrary.add(entry);
    }
    List<MediaLibrary.Entry> queue = mediaLibrary.entries(video);
    int selected = 0;
    for (int i = 0; i < queue.size(); i++) if (queue.get(i).key.equals(row.key)) selected = i;
    playQueue(queue, selected);
  }

  private void playQueue(List<MediaLibrary.Entry> source, int selected) {
    if (source.isEmpty()) return;
    ArrayList<MediaLibrary.Entry> queue = new ArrayList<>(source);
    int start = Math.max(0, Math.min(queue.size() - 1, selected));
    base("天天动听 · 播放", () -> playQueue(queue, start));
    ttpodScreen = true;
    page.setBackground(TtpodUi.createBackground());
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    final int epoch = pageEpoch;
    ArrayList<MediaPlayerPanel.Track> tracks = new ArrayList<>();
    for (MediaLibrary.Entry entry : queue)
      tracks.add(
          new MediaPlayerPanel.Track(
              entry.title,
              entry.key,
              device.uri(entry.key),
              entry.mime,
              null,
              entry.artist,
              entry.album));
    activeMediaTracks = tracks;
    mediaPanel =
        new MediaPlayerPanel(
            this,
            new MediaPlayerPanel.Host() {
              private String recordedKey = "";

              @Override
              public void onOptions() {
                if (epoch == pageEpoch) mediaOptions(epoch);
              }

              @Override
              public void onBack() {
                if (epoch == pageEpoch) back();
              }

              @Override
              public void onOpenLibrary() {
                if (epoch == pageEpoch) push(() -> mediaHome(queue.get(start).isVideo()));
              }

              @Override
              public void onOpenList() {
                showCurrentMediaQueue(epoch);
              }

              @Override
              public void onUserOperation() {
                if (epoch == pageEpoch) playEffect(NokiaSoundEffects.Effect.CONFIRM);
              }

              @Override
              public void onPlaybackState(
                  MediaPlayerPanel.Track track,
                  MediaPlayerPanel.State state,
                  long positionMs,
                  long durationMs) {
                if (epoch != pageEpoch || track == null) return;
                title.setText(shorten(track.title, 22));
                if (state == MediaPlayerPanel.State.PLAYING && !recordedKey.equals(track.key)) {
                  recordedKey = track.key;
                  mediaLibrary.recordPlayed(track.key);
                }
              }

              @Override
              public void onError(MediaPlayerPanel.Track track, String message) {
                if (epoch == pageEpoch) notice("播放失败", message);
              }
            });
    body.addView(mediaPanel, new FrameLayout.LayoutParams(-1, -1));
    mediaPanel.setMuted(muted);
    mediaPanel.setQueue(tracks, start, true);
    if (resumed) mediaPanel.onResume();
    updateBackdropPlayback();
    acceptAction = this::toggleMedia;
    optionAction = () -> mediaOptions(epoch);
    foot("选项", optionAction, "返回", this::back);
  }

  private void toggleMedia() {
    if (mediaPanel != null) mediaPanel.toggle();
  }

  private void mediaOptions(int epoch) {
    if (epoch != pageEpoch || mediaPanel == null) return;
    sheet(
        "选项",
        new String[] {"1. 歌曲 ▶", "2. 模式 ▶", "3. 工具 ▶", "4. 退出"},
        new Runnable[] {
          () -> mediaSongOptions(epoch),
          () -> mediaModes(epoch),
          () -> mediaTools(epoch),
          this::back
        });
  }

  private void mediaSongOptions(int epoch) {
    if (epoch != pageEpoch || mediaPanel == null) return;
    MediaPlayerPanel.Track track = mediaPanel.getCurrentTrack();
    boolean custom = track != null && mediaLibrary.isCustom(track.key);
    sheet(
        "歌曲",
        new String[] {
          "1. 暂停 / 继续",
          "2. 上一曲",
          "3. 下一曲",
          "4. 当前播放列表",
          custom ? "5. 移出自定义列表" : "5. 加入自定义列表",
          "6. 音乐库"
        },
        new Runnable[] {
          this::toggleMedia,
          () -> {
            if (mediaPanel != null) mediaPanel.previous();
          },
          () -> {
            if (mediaPanel != null) mediaPanel.next();
          },
          () -> showCurrentMediaQueue(epoch),
          () -> {
            if (track != null) {
              mediaLibrary.toggleCustom(track.key);
              notice("自定义列表", custom ? "已移出；不会删除媒体文件。" : "已加入自定义列表。");
            }
          },
          () -> {
            if (track != null) push(() -> mediaHome(track.isVideo()));
          }
        });
  }

  private void showCurrentMediaQueue(int epoch) {
    if (epoch != pageEpoch || mediaPanel == null) return;
    List<MediaPlayerPanel.Track> queue = activeMediaTracks;
    String[] labels = new String[queue.size()];
    Runnable[] callbacks = new Runnable[queue.size()];
    for (int i = 0; i < queue.size(); i++) {
      final int choice = i;
      labels[i] = (i == mediaPanel.getQueueIndex() ? "▶ " : "") + queue.get(i).title;
      callbacks[i] =
          () -> {
            if (epoch == pageEpoch && mediaPanel != null) mediaPanel.play(choice);
          };
    }
    sheet("当前播放列表", labels, callbacks);
  }

  private void mediaTools(int epoch) {
    if (epoch != pageEpoch || mediaPanel == null) return;
    sheet(
        "工具",
        new String[] {"1. 快退 10 秒", "2. 快进 10 秒", "3. 音量 +", "4. 音量 −", "5. 按键说明"},
        new Runnable[] {
          () -> {
            if (mediaPanel != null) mediaPanel.seekBy(-10000);
          },
          () -> {
            if (mediaPanel != null) mediaPanel.seekBy(10000);
          },
          () -> {
            if (mediaPanel != null) mediaPanel.setVolume(mediaPanel.getVolume() + .1f);
          },
          () -> {
            if (mediaPanel != null) mediaPanel.setVolume(mediaPanel.getVolume() - .1f);
          },
          () ->
              notice(
                  "按键操作说明",
                  "方向键：选择屏内控件\n"
                      + "确认：操作选中控件；5：暂停或继续\n"
                      + "4、6：上一曲 / 下一曲；长按快退 / 快进\n"
                      + "2、8：调节音量\n"
                      + "进度条：拖动定位\n"
                      + "左软键：选项；右软键：返回\n"
                      + "手机音量键：系统媒体音量")
        });
  }

  private void mediaModes(int epoch) {
    if (epoch != pageEpoch) return;
    PlaybackPolicy.Mode current = PlaybackPolicy.Mode.LIST_LOOP;
    if (mediaPanel != null) current = mediaPanel.getMode();
    else
      try {
        current =
            PlaybackPolicy.Mode.valueOf(
                getSharedPreferences("ultra-media-library", MODE_PRIVATE)
                    .getString("playback-mode", PlaybackPolicy.Mode.LIST_LOOP.name()));
      } catch (IllegalArgumentException ignored) {
      }
    PlaybackPolicy.Mode[] modes = PlaybackPolicy.Mode.values();
    String[] labels = new String[modes.length];
    Runnable[] callbacks = new Runnable[modes.length];
    for (int i = 0; i < modes.length; i++) {
      PlaybackPolicy.Mode mode = modes[i];
      labels[i] = (i + 1) + ". " + mode.label() + (mode == current ? "  ✓" : "");
      callbacks[i] =
          () -> {
            if (epoch != pageEpoch) return;
            if (mediaPanel != null) mediaPanel.setMode(mode);
            else
              getSharedPreferences("ultra-media-library", MODE_PRIVATE)
                  .edit()
                  .putString("playback-mode", mode.name())
                  .apply();
          };
    }
    sheet("播放模式", labels, callbacks);
  }

  private void mediaChrome(String name) {
    ttpodScreen = true;
    page.setBackground(TtpodUi.createBackground());
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    LinearLayout content = vertical();
    content.setBackgroundColor(Color.TRANSPARENT);
    body.addView(content, new FrameLayout.LayoutParams(-1, -1));
    content.addView(TtpodUi.createStatusBar(this, name), new LinearLayout.LayoutParams(-1, 34));
    FrameLayout center = new FrameLayout(this);
    content.addView(center, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout keys =
        TtpodUi.createSoftKeys(this, "选项", "返回", () -> leftAction.run(), () -> rightAction.run());
    content.addView(keys, new LinearLayout.LayoutParams(-1, 28));
    left = (TextView) keys.getChildAt(0);
    right = (TextView) keys.getChildAt(1);
    body = center;
  }

  private void mediaList(
      String name, List<DeviceServices.Row> rows, RowAction action, Runnable redraw) {
    base(name, redraw);
    mediaChrome(name);
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout content = vertical();
    scroll.addView(content);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    if (rows.isEmpty()) {
      TextView empty = label("列表为空\n选项 → 添加文件 / 扫描媒体", 20, TtpodUi.MUTED);
      empty.setGravity(Gravity.CENTER);
      content.addView(empty, new LinearLayout.LayoutParams(-1, 150));
    }
    for (DeviceServices.Row row : rows) {
      TextView item = TtpodUi.row(this, row.title, 42);
      if ("default".equals(row.key)
          || "custom".equals(row.key)
          || "category".equals(row.key)
          || "recent".equals(row.key)
          || "媒体分类".equals(name)) {
        item.setCompoundDrawablesWithIntrinsicBounds(TtpodUi.folderIcon(), null, null, null);
        item.setCompoundDrawablePadding(6);
      }
      item.setContentDescription(row.title + (row.detail.isEmpty() ? "" : "，" + row.detail));
      content.addView(item, new LinearLayout.LayoutParams(-1, 42));
      addChoice(item, () -> action.accept(row));
    }
    select(0);
    optionAction =
        () ->
            sheet("选项", new String[] {"1. 打开", "2. 返回"}, new Runnable[] {this::accept, this::back});
    foot("选项", optionAction, "返回", this::back);
  }

  private void mediaHome(boolean video) {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(
        new DeviceServices.Row(
            "默认列表",
            mediaLibrary.entries(video).size() + " 个本地" + (video ? "视频" : "音频"),
            "default"));
    rows.add(new DeviceServices.Row("自定义列表", "自己收藏的播放项目", "custom"));
    rows.add(new DeviceServices.Row(video ? "视频分类" : "歌曲分类", "按歌手、专辑与格式浏览", "category"));
    rows.add(new DeviceServices.Row("最近播放", "最近 50 个本地项目", "recent"));
    rows.add(new DeviceServices.Row("添加文件", "通过系统文件选择器加入媒体", "add"));
    rows.add(new DeviceServices.Row("扫描媒体", "手机媒体、SD 授权目录与模拟盘", "scan"));
    rows.add(new DeviceServices.Row("浏览文件夹", "在内屏文件管理中打开媒体", "browse"));
    rows.add(new DeviceServices.Row(video ? "音乐库" : "视频库", "切换媒体类型", "switch"));
    mediaList(
        video ? "天天动听 · 视频" : "天天动听 · 音乐",
        rows,
        row -> {
          switch (row.key) {
            case "default":
            case "custom":
            case "recent":
              push(() -> mediaEntriesPage(video, row.key, "", ""));
              break;
            case "category":
              push(() -> mediaCategories(video));
              break;
            case "add":
              chooseMediaFiles(video);
              break;
            case "scan":
              requestMediaScan(video);
              break;
            case "browse":
              push(() -> fileRoots(video ? "video/" : "audio/"));
              break;
            case "switch":
              push(() -> mediaHome(!video));
              break;
          }
        },
        () -> mediaHome(video));
    optionAction = () -> mediaLibraryOptions(video);
    foot("选项", optionAction, "返回", this::back);
  }

  private void mediaLibraryOptions(boolean video) {
    final int epoch = pageEpoch;
    sheet(
        "选项",
        new String[] {"1. 歌曲 ▶", "2. 模式 ▶", "3. 工具 ▶", "4. 退出"},
        new Runnable[] {
          () ->
              sheet(
                  "歌曲",
                  new String[] {"1. 打开选中列表", "2. 扫描媒体", "3. 添加文件", "4. 浏览文件夹"},
                  new Runnable[] {
                    this::accept,
                    () -> requestMediaScan(video),
                    () -> chooseMediaFiles(video),
                    () -> push(() -> fileRoots(video ? "video/" : "audio/"))
                  }),
          () -> mediaModes(epoch),
          () ->
              sheet(
                  "工具",
                  new String[] {"1. 切换音乐 / 视频", "2. 按键说明"},
                  new Runnable[] {
                    () -> mediaHome(!video),
                    () ->
                        notice(
                            "按键说明", "上下：选择列表项目\n确认：打开项目\n左右：打开 / 返回层级菜单\n左软键：选项 / 选择\n右软键：返回 / 取消")
                  }),
          this::back
        });
  }

  private void mediaEntriesPage(boolean video, String group, String field, String value) {
    List<MediaLibrary.Entry> source =
        "custom".equals(group)
            ? mediaLibrary.custom(video)
            : "recent".equals(group) ? mediaLibrary.recent(video) : mediaLibrary.entries(video);
    ArrayList<MediaLibrary.Entry> selected = new ArrayList<>();
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (MediaLibrary.Entry entry : source) {
      if (!field.isEmpty() && !mediaCategoryValue(entry, field).equals(value)) continue;
      selected.add(entry);
      rows.add(
          new DeviceServices.Row(
              entry.title,
              entry.artist.isEmpty() ? entry.mime : entry.artist + " · " + entry.album,
              entry.key));
    }
    String heading =
        !field.isEmpty()
            ? value
            : "custom".equals(group) ? "自定义列表" : "recent".equals(group) ? "最近播放" : "默认列表";
    mediaList(
        heading,
        rows,
        row -> {
          int choice = 0;
          for (int i = 0; i < selected.size(); i++)
            if (selected.get(i).key.equals(row.key)) choice = i;
          final int start = choice;
          push(() -> playQueue(selected, start));
        },
        () -> mediaEntriesPage(video, group, field, value));
    optionAction =
        () -> {
          MediaLibrary.Entry entry = rows.isEmpty() ? null : mediaLibrary.find(rows.get(index).key);
          sheet(
              "列表选项",
              new String[] {
                "播放",
                entry != null && mediaLibrary.isCustom(entry.key) ? "移出自定义列表" : "加入自定义列表",
                "从媒体库移除",
                "添加文件",
                "扫描媒体"
              },
              new Runnable[] {
                this::accept,
                () -> {
                  if (entry != null) {
                    mediaLibrary.toggleCustom(entry.key);
                    mediaEntriesPage(video, group, field, value);
                  }
                },
                () -> {
                  if (entry != null) {
                    mediaLibrary.remove(entry.key);
                    mediaEntriesPage(video, group, field, value);
                  }
                },
                () -> chooseMediaFiles(video),
                () -> requestMediaScan(video)
              });
        };
    foot("选项", optionAction, "返回", this::back);
  }

  private String mediaCategoryValue(MediaLibrary.Entry entry, String field) {
    if (field.equals("artist")) return entry.artist.isEmpty() ? "未填写歌手" : entry.artist;
    if (field.equals("album")) return entry.album.isEmpty() ? "未填写专辑" : entry.album;
    return entry.mime;
  }

  private void mediaCategories(boolean video) {
    mediaList(
        "媒体分类",
        Arrays.asList(
            new DeviceServices.Row("歌手", "文件标签中的演唱者", "artist"),
            new DeviceServices.Row("专辑", "文件标签中的专辑", "album"),
            new DeviceServices.Row("格式", "音频或视频类型", "format")),
        row -> push(() -> mediaCategoryGroups(video, row.key)),
        () -> mediaCategories(video));
  }

  private void mediaCategoryGroups(boolean video, String field) {
    LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
    for (MediaLibrary.Entry entry : mediaLibrary.entries(video)) {
      String key = mediaCategoryValue(entry, field);
      counts.put(key, counts.containsKey(key) ? counts.get(key) + 1 : 1);
    }
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (Map.Entry<String, Integer> count : counts.entrySet())
      rows.add(new DeviceServices.Row(count.getKey(), count.getValue() + " 个项目", count.getKey()));
    mediaList(
        "媒体分类",
        rows,
        row -> push(() -> mediaEntriesPage(video, "default", field, row.key)),
        () -> mediaCategoryGroups(video, field));
  }

  private void chooseMediaFiles(boolean video) {
    pendingMediaVideo = video;
    Intent intent =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType(video ? "video/*" : "audio/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    try {
      startActivityForResult(intent, MEDIA_FILES);
    } catch (ActivityNotFoundException error) {
      notice("添加媒体", "系统文件选择器不可用，请在内屏文件管理中打开媒体。");
    }
  }

  private void requestMediaScan(boolean video) {
    pendingMediaVideo = video;
    String permission =
        Build.VERSION.SDK_INT >= 33
            ? (video ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_MEDIA_AUDIO)
            : Manifest.permission.READ_EXTERNAL_STORAGE;
    if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[] {permission}, MEDIA_PERMISSION);
    else scanMedia(video);
  }

  private void scanMedia(boolean video) {
    base("扫描媒体", () -> mediaHome(video));
    mediaChrome("扫描媒体");
    foot("扫描中", () -> {}, "返回", this::back);
    TextView progress = label("正在扫描已授权的本地媒体…", 21, fg);
    progress.setGravity(Gravity.CENTER);
    progress.setPadding(12, 8, 12, 8);
    body.addView(progress, new FrameLayout.LayoutParams(-1, -1));
    int epoch = pageEpoch;
    ArrayList<File> roots = new ArrayList<>();
    roots.add(device.defaultFilesDirectory());
    for (EkaRuntime.Drive drive : eka.driveRoots())
      if (Character.toUpperCase(drive.letter) != 'Z') roots.add(drive.root);
    ArrayList<Uri> trees = new ArrayList<>();
    for (UriPermission grant : getContentResolver().getPersistedUriPermissions()) {
      if (!grant.isReadPermission()) continue;
      try {
        DocumentsContract.getTreeDocumentId(grant.getUri());
        trees.add(grant.getUri());
      } catch (IllegalArgumentException ignored) {
        // A persisted single-file grant is not a directory tree (including on API 23).
      }
    }
    worker.execute(
        () -> {
          mediaLibrary.scan(
              video,
              roots,
              trees,
              (path, files, directories) ->
                  handler.post(
                      () -> {
                        if (epoch == pageEpoch)
                          progress.setText(
                              "请稍候，正在扫描文件\n\n"
                                  + shorten(path, 40)
                                  + "\n\n已检查文件："
                                  + files
                                  + "\n已检查目录："
                                  + directories);
                      }));
          handler.post(
              () -> {
                if (epoch == pageEpoch) {
                  mediaHome(video);
                  notice(
                      "扫描完成",
                      "媒体库现有 "
                          + mediaLibrary.entries(video).size()
                          + " 个项目。\n仅读取本机与已授权目录；可通过“添加文件”加入其它媒体。");
                }
              });
        });
    foot("等待", () -> {}, "返回", this::back);
  }

  private void cameraPage() {
    base("照相", this::cameraPage);
    if (!require("照相", Manifest.permission.CAMERA)) return;
    camera =
        new CameraPanel(
            this,
            device.defaultFilesDirectory(),
            new CameraPanel.Listener() {
              public void saved(File f) {
                shell.flash();
                notice("照片已保存", f.getName() + "\n可在内屏相册 / 手机文件中查看。");
              }

              public void error(String m) {
                notice("照相", m);
              }
            });
    body.addView(camera, new FrameLayout.LayoutParams(-1, -1));
    updateBackdropPlayback();
    TextView switcher = label("↻ 镜头", 18, fg);
    switcher.setBackgroundColor(0x88001940);
    switcher.setGravity(Gravity.CENTER);
    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(84, 34, Gravity.TOP | Gravity.RIGHT);
    body.addView(switcher, cp);
    switcher.setOnClickListener(
        v -> {
          tapView(v);
          if (camera != null) camera.switchLens();
        });
    acceptAction =
        () -> {
          if (camera != null) camera.capture();
        };
    foot("拍摄", acceptAction, "返回", this::back);
  }

  private void contacts() {
    List<DeviceServices.Row> rows = device.contacts("");
    list("名片夹", rows, row -> push(() -> contact(row)), this::contacts);
    foot(
        "选项",
        () ->
            sheet(
                "名片夹",
                new String[] {"打开", "新建联系人", "授权读取"},
                new Runnable[] {
                  this::accept,
                  () -> contactForm(),
                  () -> require("名片夹", Manifest.permission.READ_CONTACTS)
                }),
        "返回",
        this::back);
    if (!device.hasPermission(Manifest.permission.READ_CONTACTS))
      require("名片夹", Manifest.permission.READ_CONTACTS);
  }

  private void contact(DeviceServices.Row row) {
    base(row.title, () -> contact(row));
    textPage(row.title + "\n\n" + row.detail);
    foot(
        "选项",
        () ->
            sheet(
                "联系人",
                new String[] {"拨打电话", "写信息"},
                new Runnable[] {
                  () -> {
                    dial = row.key;
                    push(this::dialer);
                  },
                  () -> {
                    messageAddress = row.key;
                    push(this::compose);
                  }
                }),
        "返回",
        this::back);
  }

  private void contactForm() {
    push(this::contactEditor);
  }

  private void contactEditor() {
    base("新建联系人", this::contactEditor);
    if (!require("名片夹", Manifest.permission.WRITE_CONTACTS)) return;
    LinearLayout form = form();
    EditText name = field(form, "姓名", "", false, 56);
    EditText number = field(form, "电话号码", "", true, 56);
    innerKeyboard(form, name, false);
    foot(
        "保存",
        () -> {
          if (!require("名片夹", Manifest.permission.WRITE_CONTACTS)) return;
          device.addContact(name.getText().toString(), number.getText().toString());
        },
        "返回",
        this::back);
  }

  private void messages() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("写新信息", "编辑短信并保存草稿", "new"));
    rows.add(new DeviceServices.Row("草稿箱", "本地保存，不依赖短信读取权限", "drafts"));
    rows.addAll(device.smsThreads());
    list(
        "信息",
        rows,
        row -> {
          if (row.key.equals("new")) {
            messageAddress = "";
            push(this::compose);
          } else if (row.key.equals("drafts")) push(this::drafts);
          else push(() -> conversation(row.key));
        },
        this::messages);
    foot(
        "选项",
        () ->
            sheet(
                "信息",
                new String[] {"打开", "授权收件箱", "刷新"},
                new Runnable[] {
                  this::accept, () -> require("信息", Manifest.permission.READ_SMS), this::messages
                }),
        "返回",
        this::back);
  }

  private void conversation(String address) {
    List<DeviceServices.Row> rows = device.smsMessages(address);
    list(address, rows, row -> notice(row.title, row.detail), () -> conversation(address));
    foot(
        "回复",
        () -> {
          messageAddress = address;
          push(this::compose);
        },
        "返回",
        this::back);
  }

  private JSONArray stored(String key) {
    try {
      return new JSONArray(getPreferences(0).getString(key, "[]"));
    } catch (JSONException e) {
      return new JSONArray();
    }
  }

  private void store(String key, JSONArray data) {
    getPreferences(0).edit().putString(key, data.toString()).apply();
  }

  private void compose() {
    base("写新信息", this::compose);
    LinearLayout form = form();
    EditText number = field(form, "收件人", messageAddress, true, 45);
    EditText content = field(form, "正文", getPreferences(0).getString("composeText", ""), false, 88);
    number.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence s, int st, int b, int c) {
            messageAddress = s.toString();
          }

          public void afterTextChanged(Editable e) {}
        });
    content.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

          public void onTextChanged(CharSequence s, int st, int b, int c) {
            getPreferences(0).edit().putString("composeText", s.toString()).apply();
          }

          public void afterTextChanged(Editable e) {}
        });
    innerKeyboard(form, content, false);
    foot(
        "选项",
        () ->
            sheet(
                "信息",
                new String[] {"发送短信", "保存草稿", "清空正文"},
                new Runnable[] {
                  () ->
                      sheetContent(
                          "发送确认",
                          "收件人：" + number.getText() + "\n短信可能产生运营商费用。",
                          new String[] {"确认发送", "取消"},
                          new Runnable[] {
                            () ->
                                device.sendSms(
                                    number.getText().toString(), content.getText().toString()),
                            () -> {}
                          }),
                  () -> {
                    JSONArray drafts = stored("drafts");
                    JSONObject draft = new JSONObject();
                    try {
                      draft.put("to", number.getText().toString());
                      draft.put("body", content.getText().toString());
                      drafts.put(draft);
                      store("drafts", drafts);
                      notice("草稿", "已保存至草稿箱。");
                    } catch (JSONException ignored) {
                    }
                  },
                  () -> content.setText("")
                }),
        "返回",
        this::back);
  }

  private void drafts() {
    JSONArray data = stored("drafts");
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (int i = 0; i < data.length(); i++) {
      JSONObject d = data.optJSONObject(i);
      if (d != null)
        rows.add(new DeviceServices.Row(d.optString("to", "未填写号码"), d.optString("body"), "" + i));
    }
    list(
        "草稿箱",
        rows,
        row -> {
          JSONObject d = data.optJSONObject(Integer.parseInt(row.key));
          messageAddress = d.optString("to");
          getPreferences(0).edit().putString("composeText", d.optString("body")).apply();
          push(this::compose);
        },
        this::drafts);
  }

  private void notes() {
    JSONArray data = stored("notes");
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("＋ 新建备忘录", "", "new"));
    for (int i = 0; i < data.length(); i++)
      rows.add(
          new DeviceServices.Row(
              shorten(data.optString(i).replace('\n', ' '), 28), "", String.valueOf(i)));
    list(
        "备忘录",
        rows,
        row -> push(() -> note(row.key.equals("new") ? -1 : Integer.parseInt(row.key))),
        this::notes);
  }

  private void note(int n) {
    base("备忘录", () -> note(n));
    LinearLayout form = form();
    EditText edit = field(form, "内容", n < 0 ? "" : stored("notes").optString(n), false, 142);
    innerKeyboard(form, edit, false);
    foot(
        "选项",
        () ->
            sheet(
                "备忘录",
                new String[] {"保存", "删除"},
                new Runnable[] {
                  () -> {
                    JSONArray data = stored("notes");
                    try {
                      if (n < 0) data.put(edit.getText().toString());
                      else data.put(n, edit.getText().toString());
                      store("notes", data);
                      back();
                    } catch (JSONException ignored) {
                    }
                  },
                  () ->
                      sheetContent(
                          "删除备忘录",
                          "确认删除此备忘录？",
                          new String[] {"删除", "取消"},
                          new Runnable[] {
                            () -> {
                              JSONArray source = stored("notes"), data = new JSONArray();
                              for (int i = 0; i < source.length(); i++)
                                if (i != n) data.put(source.opt(i));
                              store("notes", data);
                              back();
                            },
                            () -> {}
                          })
                }),
        "返回",
        this::back);
  }

  private void calculator() {
    base("计算器", this::calculator);
    LinearLayout form = form();
    EditText e = field(form, "算式", "", false, 70);
    TextView result = label("", 24, fg);
    form.addView(result, new LinearLayout.LayoutParams(-1, 40));
    innerKeyboard(form, e, true);
    Runnable calculate =
        () -> {
          try {
            result.setText("= " + AndroidBridge.Expression.evaluate(e.getText().toString()));
          } catch (IllegalArgumentException ex) {
            notice("计算器", ex.getMessage());
          }
        };
    acceptAction = calculate;
    foot("计算", calculate, "返回", this::back);
  }

  private JSONArray events() {
    return stored("events");
  }

  private void calendarPage(int offset) {
    base("日历", () -> calendarPage(offset));
    Calendar cal = Calendar.getInstance();
    cal.add(Calendar.MONTH, offset);
    LinearLayout content = vertical();
    body.addView(content);
    TextView month =
        label(new SimpleDateFormat("yyyy 年 MM 月", Locale.CHINA).format(cal.getTime()), 25, fg);
    month.setGravity(Gravity.CENTER);
    content.addView(month, new LinearLayout.LayoutParams(-1, 36));
    String[] names = {"一", "二", "三", "四", "五", "六", "日"};
    LinearLayout days = new LinearLayout(this);
    for (String name : names) {
      TextView d = label(name, 19, fg);
      d.setGravity(Gravity.CENTER);
      days.addView(d, new LinearLayout.LayoutParams(0, 29, 1));
    }
    content.addView(days);
    int today = Calendar.getInstance().get(Calendar.DAY_OF_MONTH),
        monthNumber = cal.get(Calendar.MONTH);
    cal.set(Calendar.DAY_OF_MONTH, 1);
    int first = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7,
        max = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
    for (int r = 0; r < 6; r++) {
      LinearLayout row = new LinearLayout(this);
      content.addView(row, new LinearLayout.LayoutParams(-1, 31));
      for (int col = 0; col < 7; col++) {
        int day = r * 7 + col - first + 1;
        TextView v = label(day < 1 || day > max ? "" : "" + day, 21, fg);
        v.setGravity(Gravity.CENTER);
        if (offset == 0 && day == today) {
          v.setBackground(gradient(Color.WHITE, accent));
          v.setTextColor(ink);
        }
        row.addView(v, new LinearLayout.LayoutParams(0, 31, 1));
        if (day >= 1 && day <= max) {
          Calendar selected = (Calendar) cal.clone();
          selected.set(Calendar.DAY_OF_MONTH, day);
          v.setOnClickListener(
              w ->
                  eventEditor(
                      new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(selected.getTime())));
        }
      }
    }
    TextView count = label("本地日程：" + events().length() + " 项", 18, fg);
    count.setGravity(Gravity.CENTER);
    content.addView(count, new LinearLayout.LayoutParams(-1, 32));
    foot(
        "选项",
        () ->
            sheet(
                "日历",
                new String[] {"上一月", "下一月", "新建日程", "日程列表"},
                new Runnable[] {
                  () -> calendarPage(offset - 1),
                  () -> calendarPage(offset + 1),
                  () ->
                      eventEditor(
                          new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date())),
                  () -> push(this::eventList)
                }),
        "返回",
        this::back);
  }

  private void eventEditor(String day) {
    push(() -> buildEventEditor(day));
  }

  private void buildEventEditor(String day) {
    base("新建日程", () -> buildEventEditor(day));
    LinearLayout form = form();
    EditText date = field(form, "日期 yyyy-MM-dd", day, false, 46);
    EditText subject = field(form, "日程内容", "", false, 90);
    innerKeyboard(form, subject, false);
    foot(
        "保存",
        () -> {
          JSONArray data = events();
          data.put(date.getText() + "  " + subject.getText());
          store("events", data);
          back();
        },
        "返回",
        this::back);
  }

  private void eventList() {
    JSONArray data = events();
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (int i = 0; i < data.length(); i++)
      rows.add(new DeviceServices.Row(data.optString(i), "", "" + i));
    list("本地日程", rows, row -> notice("日程", row.title), this::eventList);
  }

  private void clock() {
    base("时钟", this::clock);
    TextView clock = label("", 43, fg);
    clock.setGravity(Gravity.CENTER);
    body.addView(clock, new FrameLayout.LayoutParams(-1, -1));
    int epoch = pageEpoch;
    Runnable tick =
        new Runnable() {
          public void run() {
            if (epoch != pageEpoch) return;
            clock.setText(
                new SimpleDateFormat("HH:mm:ss\nyyyy/MM/dd", Locale.CHINA).format(new Date()));
            handler.postDelayed(this, 1000);
          }
        };
    handler.post(tick);
    foot("闹钟", () -> push(this::alarms), "返回", this::back);
  }

  private void alarms() {
    JSONArray data = stored("alarms");
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("＋ 新建闹钟", "Android 节电策略可能推迟响铃", "new"));
    for (int i = 0; i < data.length(); i++)
      rows.add(new DeviceServices.Row(data.optString(i), "点选取消", "" + i));
    list(
        "闹钟",
        rows,
        row -> {
          if (row.key.equals("new")) push(this::alarmEditor);
          else {
            int id = Integer.parseInt(row.key);
            sheetContent(
                "取消闹钟",
                row.title,
                new String[] {"取消此闹钟", "返回"},
                new Runnable[] {
                  () -> {
                    AlarmManager manager = (AlarmManager) getSystemService(ALARM_SERVICE);
                    manager.cancel(
                        PendingIntent.getBroadcast(
                            this,
                            id,
                            new Intent(this, AlarmReceiver.class).setAction("alarm." + id),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                    JSONArray copy = new JSONArray();
                    for (int i = 0; i < data.length(); i++) copy.put(i == id ? "已取消" : data.opt(i));
                    store("alarms", copy);
                    alarms();
                  },
                  () -> {}
                });
          }
        },
        this::alarms);
  }

  private void alarmEditor() {
    base("新建闹钟", this::alarmEditor);
    LinearLayout form = form();
    EditText time = field(form, "时间 HH:mm", "07:00", false, 58);
    innerKeyboard(form, time, true);
    foot(
        "保存",
        () -> {
          try {
            String[] parts = time.getText().toString().split(":");
            int h = Integer.parseInt(parts[0]), m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException();
            Calendar at = Calendar.getInstance();
            at.set(Calendar.HOUR_OF_DAY, h);
            at.set(Calendar.MINUTE, m);
            at.set(Calendar.SECOND, 0);
            if (at.getTimeInMillis() <= System.currentTimeMillis()) at.add(Calendar.DAY_OF_YEAR, 1);
            JSONArray data = stored("alarms");
            int id = data.length();
            data.put(new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(at.getTime()));
            store("alarms", data);
            PendingIntent pi =
                PendingIntent.getBroadcast(
                    this,
                    id,
                    new Intent(this, AlarmReceiver.class).setAction("alarm." + id),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            ((AlarmManager) getSystemService(ALARM_SERVICE))
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
            notice("闹钟已设置", "会在指定时间附近由 Android 提醒；节电模式可能推迟。请允许通知以显示响铃入口。");
            if (Build.VERSION.SDK_INT >= 33)
              device.requestPermissions(Manifest.permission.POST_NOTIFICATIONS);
          } catch (Exception e) {
            notice("时间错误", "请输入 00:00 到 23:59。");
          }
        },
        "返回",
        this::back);
  }

  private void recordPage() {
    base("录音器", this::recordPage);
    TextView state = label("●\n\n确认键开始录音\n录音保存至手机文件", 26, fg);
    state.setGravity(Gravity.CENTER);
    body.addView(state, new FrameLayout.LayoutParams(-1, -1));
    acceptAction =
        () -> {
          if (recorder != null) {
            stopRecording();
            state.setText("录音已保存\n可在内屏播放器中打开");
            left.setText("开始");
            return;
          }
          if (!require("录音器", Manifest.permission.RECORD_AUDIO)) return;
          try {
            File file =
                new File(
                    device.defaultFilesDirectory(), "REC_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            updateBackdropPlayback();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(file.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            state.setText("● 正在录音\n\n确认键停止\n离开页面自动保存");
            left.setText("停止");
          } catch (Exception e) {
            if (recorder != null) {
              recorder.release();
              recorder = null;
            }
            notice("录音失败", String.valueOf(e.getMessage()));
          }
        };
    foot("开始", acceptAction, "返回", this::back);
  }

  private void stopRecording() {
    if (recorder == null) return;
    try {
      recorder.stop();
    } catch (RuntimeException ignored) {
    }
    recorder.release();
    recorder = null;
    updateBackdropPlayback();
  }

  private LinearLayout form() {
    LinearLayout form = vertical();
    form.setPadding(8, 3, 8, 2);
    body.addView(form, new FrameLayout.LayoutParams(-1, -1));
    return form;
  }

  private EditText field(
      LinearLayout parent, String hint, String initial, boolean numeric, int height) {
    EditText edit = new EditText(this);
    edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 21);
    edit.setTextColor(ink);
    edit.setHintTextColor(0xff466578);
    edit.setBackground(gradient(0xffefffff, accent));
    edit.setPadding(6, 3, 6, 3);
    edit.setHint(hint);
    edit.setText(initial);
    edit.setShowSoftInputOnFocus(false);
    edit.setInputType(
        numeric
            ? android.text.InputType.TYPE_CLASS_PHONE
            : android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    edit.setSingleLine(numeric || height < 65);
    edit.setSelectAllOnFocus(false);
    edit.setFilters(new InputFilter[] {new InputFilter.LengthFilter(65536)});
    edit.setLongClickable(false);
    edit.setCustomSelectionActionModeCallback(blockTextMenu);
    edit.setCustomInsertionActionModeCallback(blockTextMenu);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, height);
    lp.bottomMargin = 4;
    parent.addView(edit, lp);
    edit.setOnFocusChangeListener(
        (v, focus) -> {
          if (focus) {
            editing = edit;
            inputMode = numeric ? "123" : "abc";
            if (keyboard != null) renderKeyboard(false);
          }
        });
    edit.setOnClickListener(
        v -> {
          editing = edit;
          hideSystemKeyboard();
        });
    return edit;
  }

  private final ActionMode.Callback blockTextMenu =
      new ActionMode.Callback() {
        public boolean onCreateActionMode(ActionMode mode, android.view.Menu menu) {
          return false;
        }

        public boolean onPrepareActionMode(ActionMode mode, android.view.Menu menu) {
          return false;
        }

        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
          return false;
        }

        public void onDestroyActionMode(ActionMode mode) {}
      };

  private void hideSystemKeyboard() {
    ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
        .hideSoftInputFromWindow(lcd.getWindowToken(), 0);
  }

  private void innerKeyboard(LinearLayout parent, EditText focus, boolean calc) {
    keyboard = vertical();
    parent.addView(keyboard, new LinearLayout.LayoutParams(-1, 0, 1));
    editing = focus;
    focus.requestFocus();
    renderKeyboard(calc);
  }

  private void renderKeyboard(boolean calc) {
    if (keyboard == null) return;
    keyboard.removeAllViews();
    LinearLayout toolbar = new LinearLayout(this);
    keyboard.addView(toolbar, new LinearLayout.LayoutParams(-1, 27));
    String[] modes =
        calc
            ? new String[] {"123", "abc", "⇧", "粘贴", "←"}
            : new String[] {"123", "abc", "中文", "⇧", "粘贴", "←"};
    for (String mode : modes)
      addKeyboardButton(
          toolbar,
          mode,
          () -> {
            if (mode.equals("←")) erase();
            else if (mode.equals("⇧")) {
              uppercase = !uppercase;
              renderKeyboard(calc);
            } else if (mode.equals("粘贴")) {
              android.content.ClipboardManager cb =
                  (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
              if (cb.hasPrimaryClip() && cb.getPrimaryClip().getItemCount() > 0)
                insert(cb.getPrimaryClip().getItemAt(0).coerceToText(this).toString());
            } else {
              inputMode = mode;
              renderKeyboard(calc);
            }
          });
    String[] rows =
        calc
            ? new String[] {"789/+", "456*-", "123().", "0=:"}
            : inputMode.equals("123")
                ? new String[] {"1234567890", "+-*/()=.%:", "@#?!,;_&'\""}
                : inputMode.equals("中文")
                    ? new String[] {"你我他她好是的不在有", "诺基亚手机信息联系人", "今天明日年月时分电话", "上下午开关保存取消谢"}
                    : new String[] {"qwertyuiop", "asdfghjkl", "zxcvbnm,."};
    for (String chars : rows) {
      LinearLayout row = new LinearLayout(this);
      keyboard.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
      for (int i = 0; i < chars.length(); i++) {
        String raw = chars.substring(i, i + 1);
        String ch = uppercase ? raw.toUpperCase(Locale.ROOT) : raw;
        addKeyboardButton(row, ch, () -> insert(ch));
      }
    }
    LinearLayout last = new LinearLayout(this);
    keyboard.addView(last, new LinearLayout.LayoutParams(-1, 28));
    addKeyboardButton(last, "空格", () -> insert(" "));
    addKeyboardButton(last, "换行", () -> insert("\n"));
    addKeyboardButton(
        last,
        "完成",
        () -> {
          hideSystemKeyboard();
          if (editing != null) editing.clearFocus();
        });
  }

  private void addKeyboardButton(LinearLayout row, String text, Runnable run) {
    TextView b = label(text, 19, ink);
    b.setGravity(Gravity.CENTER);
    b.setBackground(gradient(0xfff0ffff, accent));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
    p.setMargins(1, 1, 1, 1);
    row.addView(b, p);
    b.setOnClickListener(
        v -> {
          playKeySound();
          pressAnimation(v);
          run.run();
        });
  }

  private void insert(String text) {
    if (editing == null) return;
    int start = Math.max(0, editing.getSelectionStart()),
        end = Math.max(start, editing.getSelectionEnd());
    editing.getText().replace(start, end, text);
    editing.requestFocus();
  }

  private void erase() {
    if (editing == null) return;
    int start = Math.max(0, editing.getSelectionStart()),
        end = Math.max(start, editing.getSelectionEnd());
    if (start != end) editing.getText().delete(start, end);
    else if (start > 0) editing.getText().delete(start - 1, start);
  }

  private void textPage(String text) {
    ScrollView scroll = new ScrollView(this);
    TextView v = label(text, 22, fg);
    v.setPadding(14, 12, 12, 12);
    v.setGravity(Gravity.TOP);
    scroll.addView(v);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
  }

  private void dialer() {
    base("拨号", this::dialer);
    LinearLayout form = form();
    TextView number = label(dial.isEmpty() ? "输入号码" : dial, 31, fg);
    number.setGravity(Gravity.CENTER);
    number.setMaxLines(2);
    form.addView(number, new LinearLayout.LayoutParams(-1, 67));
    String[][] keys = {
      {"1", "2 abc", "3 def"},
      {"4 ghi", "5 jkl", "6 mno"},
      {"7 pqrs", "8 tuv", "9 wxyz"},
      {"*", "0 +", "#"}
    };
    for (String[] row : keys) {
      LinearLayout line = new LinearLayout(this);
      form.addView(line, new LinearLayout.LayoutParams(-1, 0, 1));
      for (String label : row) {
        TextView button = label(label, 26, ink);
        button.setGravity(Gravity.CENTER);
        button.setBackground(gradient(0xffe7ffff, accent));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -1, 1);
        bp.setMargins(3, 3, 3, 3);
        line.addView(button, bp);
        button.setOnClickListener(
            v -> {
              playKeySound();
              pressAnimation(v);
              dial += label.substring(0, 1);
              number.setText(dial);
            });
      }
    }
    acceptAction = this::confirmCall;
    foot("拨打", this::confirmCall, "返回", this::back);
  }

  private void confirmCall() {
    if (dial.trim().isEmpty()) {
      notice("拨号", "请使用机身数字键或内屏键盘输入号码。");
      return;
    }
    final String number = dial;
    sheetContent(
        "选择拨号方式",
        number + "\n手机电话会先填入号码，由你确认拨打；机身内通话可能产生运营商费用。",
        new String[] {"使用手机电话 / 其他应用", "使用 Ultra 机身内通话", "更改 Android 默认电话", "取消"},
        new Runnable[] {
          () -> device.openExternalDialer(number),
          () -> confirmUltraCall(number),
          this::systemDefaultPhoneSettings,
          () -> {}
        });
  }

  private void confirmUltraCall(String number) {
    TelecomManager telecom = (TelecomManager) getSystemService(TELECOM_SERVICE);
    if (telecom == null || !getPackageName().equals(telecom.getDefaultDialerPackage())) {
      sheetContent(
          "机身内通话（可选）",
          "只有机身内接听和通话界面需要 Ultra 的默认电话角色。你也可直接使用手机电话，不需授予该角色。",
          new String[] {"使用手机电话", "申请 Ultra 默认电话角色", "取消"},
          new Runnable[] {
            () -> device.openExternalDialer(number), this::requestDefaultPhoneRole, () -> {}
          });
      return;
    }
    device.call(number);
  }

  private void defaultPhone() {
    base("默认电话", this::defaultPhone);
    TelecomManager telecom = (TelecomManager) getSystemService(TELECOM_SERVICE);
    boolean selected =
        telecom != null && getPackageName().equals(telecom.getDefaultDialerPackage());
    textPage(
        (selected ? "当前 Android 默认电话为 Ultra。\n\n" : "当前未将 Ultra 设为默认电话。\n\n")
            + "每次拨号均可选择手机电话或 Ultra 机身内通话。手机电话选项会打开其他拨号应用并填入号码，不强制申请 Ultra 角色。\n\n"
            + "实际来电和通话界面由 Android 默认电话设置决定；要切换请打开系统默认电话设置。紧急呼叫由系统电话处理。");
    optionAction =
        () -> {
          ArrayList<String> labels = new ArrayList<>();
          ArrayList<Runnable> callbacks = new ArrayList<>();
          labels.add("更改 Android 默认电话");
          callbacks.add(this::systemDefaultPhoneSettings);
          if (!selected) {
            labels.add("申请 Ultra 默认电话角色");
            callbacks.add(this::requestDefaultPhoneRole);
          }
          labels.add("返回拨号");
          callbacks.add(this::dialer);
          sheet("电话选项", labels.toArray(new String[0]), callbacks.toArray(new Runnable[0]));
        };
    foot("选项", optionAction, "返回", this::back);
  }

  private void systemDefaultPhoneSettings() {
    try {
      Intent settings =
          new Intent(
              Build.VERSION.SDK_INT >= 24
                  ? Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
                  : Settings.ACTION_SETTINGS);
      startActivityForResult(settings, 45);
    } catch (ActivityNotFoundException e) {
      notice("默认电话", "此设备没有可打开的默认应用设置，请在手机设置中更改默认电话。");
    }
  }

  private void requestDefaultPhoneRole() {
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        RoleManager roles = (RoleManager) getSystemService(ROLE_SERVICE);
        if (roles == null || !roles.isRoleAvailable(RoleManager.ROLE_DIALER)) {
          notice("默认电话", "此设备不提供电话角色，可使用手机电话选项。");
          return;
        }
        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER), 44);
      } else {
        startActivityForResult(
            new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(
                    TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, getPackageName()),
            44);
      }
    } catch (Exception e) {
      notice("默认电话", "无法申请电话角色，可使用手机电话选项。");
    }
  }

  private void callPage() {
    if (!powered) return;
    booting = false;
    releaseBoot();
    base("电话", this::callPage);
    LinearLayout panel = form();
    TextView state = label(UltraCallService.state() + "\n\n" + UltraCallService.number(), 31, fg);
    state.setGravity(Gravity.CENTER);
    panel.addView(state, new LinearLayout.LayoutParams(-1, 150));
    String[] labels = {"接听", "挂断", "扬声器", "静音"};
    for (String label : labels) {
      TextView b = label(label, 24, ink);
      b.setGravity(Gravity.CENTER);
      b.setBackground(gradient(Color.WHITE, accent));
      panel.addView(b, new LinearLayout.LayoutParams(-1, 39));
      b.setOnClickListener(
          v -> {
            android.telecom.Call call = UltraCallService.active;
            if (call == null) {
              home();
              return;
            }
            if (label.equals("接听")) call.answer(VideoProfile.STATE_AUDIO_ONLY);
            if (label.equals("挂断")) call.disconnect();
            if (UltraCallService.service != null) {
              if (label.equals("扬声器"))
                UltraCallService.service.setAudioRoute(CallAudioState.ROUTE_SPEAKER);
              if (label.equals("静音")) UltraCallService.service.setMuted(true);
            }
          });
    }
    foot(
        "接听",
        () -> {
          if (UltraCallService.active != null)
            UltraCallService.active.answer(VideoProfile.STATE_AUDIO_ONLY);
        },
        "挂断",
        () -> {
          if (UltraCallService.active != null) UltraCallService.active.disconnect();
          else home();
        });
  }

  private void ensureThemeBackdrop() {
    String path = getPreferences(0).getString("wallpaper-path", "");
    boolean video = getPreferences(0).getBoolean("wallpaper-video", false);
    boolean fit = getPreferences(0).getBoolean("wallpaper-fit", false);
    int dim = getPreferences(0).getInt("wallpaper-dim", 35);
    String key = path + "|" + video + "|" + fit + "|" + dim;
    if (themeBackdrop != null && !key.equals(backdropKey)) releaseBackdrop();
    if (path.isEmpty() || !new File(path).isFile()) {
      releaseBackdrop();
      return;
    }
    if (themeBackdrop == null) {
      backdropKey = key;
      themeBackdrop =
          new ThemeBackdrop(
              this,
              new File(path),
              video,
              fit,
              dim,
              worker,
              message -> wallpaperError = message == null ? "背景无法读取" : message);
      lcd.addView(themeBackdrop, 0, new FrameLayout.LayoutParams(352, 416));
    }
    themeBackdrop.setBackground(gradient(top, bottom));
  }

  private void updateBackdropPlayback() {
    if (themeBackdrop == null) return;
    if (resumed
        && powered
        && !booting
        && !nativeRunning
        && !javaRunning
        && browser == null
        && mediaPanel == null
        && camera == null
        && recorder == null) themeBackdrop.resume();
    else themeBackdrop.pause();
  }

  private void releaseBackdrop() {
    if (themeBackdrop == null) return;
    themeBackdrop.destroy();
    if (lcd != null) lcd.removeView(themeBackdrop);
    themeBackdrop = null;
    backdropKey = "";
  }

  private void backgroundSettings() {
    String path = getPreferences(0).getString("wallpaper-path", "");
    boolean video = getPreferences(0).getBoolean("wallpaper-video", false);
    boolean fit = getPreferences(0).getBoolean("wallpaper-fit", false);
    int dim = getPreferences(0).getInt("wallpaper-dim", 35);
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(
        new DeviceServices.Row(
            "当前背景",
            path.isEmpty()
                ? "跟随主题配色"
                : (video ? "自定义视频 · 静音循环" : "自定义图片") + (wallpaperError.isEmpty() ? "" : " · 无法读取"),
            "status"));
    rows.add(new DeviceServices.Row("选择图片背景", "复制到应用内，重启后继续使用", "image"));
    rows.add(new DeviceServices.Row("选择视频背景", "静音循环；游戏与媒体播放时暂停", "video"));
    rows.add(new DeviceServices.Row("显示方式", fit ? "完整显示 · 选择切换为填满" : "居中填满 · 选择切换为完整显示", "fit"));
    rows.add(new DeviceServices.Row("背景遮罩", dim + "% · 选择调整明暗", "dim"));
    rows.add(new DeviceServices.Row("恢复主题默认背景", "仅移除导入副本，不修改原文件", "reset"));
    list(
        "自定义背景",
        rows,
        row -> {
          switch (row.key) {
            case "image":
              chooseWallpaper(false);
              break;
            case "video":
              chooseWallpaper(true);
              break;
            case "fit":
              getPreferences(0).edit().putBoolean("wallpaper-fit", !fit).apply();
              backgroundSettings();
              break;
            case "dim":
              sheet(
                  "背景遮罩",
                  new String[] {"无遮罩", "20%", "35%（默认）", "50%", "65%"},
                  new Runnable[] {
                    () -> setWallpaperDim(0),
                    () -> setWallpaperDim(20),
                    () -> setWallpaperDim(35),
                    () -> setWallpaperDim(50),
                    () -> setWallpaperDim(65)
                  });
              break;
            case "reset":
              wallpaperImportGeneration++;
              getPreferences(0).edit().remove("wallpaper-path").remove("wallpaper-video").apply();
              wallpaperError = "";
              backgroundSettings();
              deleteOwnedWallpaper(path);
              break;
            default:
              notice(
                  "当前背景",
                  path.isEmpty()
                      ? "正在使用所选主题的默认背景。"
                      : (video ? "视频背景静音循环，在游戏、相机、录音、浏览器与媒体播放时暂停。" : "图片背景已保存在应用私有目录。")
                          + (wallpaperError.isEmpty() ? "" : "\n\n" + wallpaperError));
          }
        },
        this::backgroundSettings);
  }

  private void setWallpaperDim(int dim) {
    getPreferences(0).edit().putInt("wallpaper-dim", dim).apply();
    backgroundSettings();
  }

  private void chooseWallpaper(boolean video) {
    Intent intent =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(video ? "video/*" : "image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try {
      startActivityForResult(intent, video ? WALLPAPER_VIDEO : WALLPAPER_IMAGE);
    } catch (ActivityNotFoundException error) {
      notice("选择背景", "系统文件选择器不可用。");
    }
  }

  private void importWallpaper(Uri uri, boolean video) {
    base("导入背景", this::backgroundSettings);
    textPage("正在导入" + (video ? "视频" : "图片") + "背景…\n\n只复制所选文件，不修改原文件。视频不超过 512 MB。");
    int epoch = pageEpoch;
    int generation = ++wallpaperImportGeneration;
    worker.execute(
        () -> {
          File imported = null;
          try {
            File directory = new File(getFilesDir(), "wallpapers");
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建背景目录");
            imported = File.createTempFile("background-", video ? ".video" : ".image", directory);
            try (InputStream input = getContentResolver().openInputStream(uri);
                FileOutputStream out = new FileOutputStream(imported)) {
              if (input == null) throw new IOException("无法读取所选文件");
              byte[] buffer = new byte[65536];
              int count;
              long size = 0;
              while ((count = input.read(buffer)) != -1) {
                size += count;
                if (size > 512L * 1024 * 1024) throw new IOException("背景文件超过 512 MB");
                out.write(buffer, 0, count);
              }
            }
            if (video) {
              MediaMetadataRetriever metadata = new MediaMetadataRetriever();
              try {
                metadata.setDataSource(imported.getAbsolutePath());
                if (!"yes"
                    .equalsIgnoreCase(
                        metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))
                  throw new IOException("所选文件没有可读取的视频画面");
              } finally {
                metadata.release();
              }
            } else {
              BitmapFactory.Options options = new BitmapFactory.Options();
              options.inJustDecodeBounds = true;
              BitmapFactory.decodeFile(imported.getAbsolutePath(), options);
              if (options.outWidth <= 0 || options.outHeight <= 0)
                throw new IOException("此图片格式无法解码");
            }
            File ready = imported;
            handler.post(
                () -> {
                  if (generation != wallpaperImportGeneration || isDestroyed()) {
                    deleteOwnedWallpaper(ready.getAbsolutePath());
                    return;
                  }
                  String old = getPreferences(0).getString("wallpaper-path", "");
                  getPreferences(0)
                      .edit()
                      .putString("wallpaper-path", ready.getAbsolutePath())
                      .putBoolean("wallpaper-video", video)
                      .apply();
                  wallpaperError = "";
                  if (epoch == pageEpoch) backgroundSettings();
                  deleteOwnedWallpaper(old);
                });
          } catch (Exception error) {
            if (imported != null) deleteOwnedWallpaper(imported.getAbsolutePath());
            handler.post(
                () -> {
                  if (epoch == pageEpoch) {
                    backgroundSettings();
                    notice("导入失败", errorText(error));
                  }
                });
          }
        });
    foot("等待", () -> {}, "返回", this::back);
  }

  private void deleteOwnedWallpaper(String path) {
    if (path == null || path.isEmpty()) return;
    File file = new File(path);
    try {
      File owner = new File(getFilesDir(), "wallpapers").getCanonicalFile();
      if (owner.equals(file.getCanonicalFile().getParentFile())
          && file.getName().startsWith("background-")) file.delete();
    } catch (IOException ignored) {
    }
  }

  private void importMediaFiles(Intent data) {
    LinkedHashSet<Uri> selected = new LinkedHashSet<>();
    if (data.getData() != null) selected.add(data.getData());
    if (data.getClipData() != null)
      for (int i = 0; i < data.getClipData().getItemCount() && selected.size() < 200; i++)
        selected.add(data.getClipData().getItemAt(i).getUri());
    boolean video = pendingMediaVideo;
    base("添加媒体", () -> mediaHome(video));
    textPage("正在将所选文件加入本地媒体库…");
    int epoch = pageEpoch;
    worker.execute(
        () -> {
          int added = 0;
          for (Uri uri : selected) {
            if (uri == null) continue;
            try {
              try {
                getContentResolver()
                    .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
              } catch (SecurityException ignored) {
              }
              MediaLibrary.Entry entry = mediaLibrary.describe(uri, true);
              if (entry != null
                  && entry.isVideo() == video
                  && entry.mime.startsWith(video ? "video/" : "audio/")) {
                mediaLibrary.add(entry);
                added++;
              }
            } catch (RuntimeException ignored) {
            }
          }
          int count = added;
          handler.post(
              () -> {
                if (epoch == pageEpoch) {
                  mediaHome(video);
                  notice("媒体库", "已加入 " + count + " 个文件。\n解码能力取决于手机支持的格式。");
                }
              });
        });
  }

  private void themes() {
    base("主题模式", this::themes);
    ScrollView scroll = new ScrollView(this);
    LinearLayout rows = vertical();
    scroll.addView(rows);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    String[] names = {"经典蓝绿", "深海蓝", "紫罗兰"};
    for (int n = 0; n < names.length; n++) {
      final int choice = n;
      TextView item = label((n == theme ? "✓  " : "    ") + names[n], 25, fg);
      item.setPadding(10, 0, 8, 0);
      Bitmap preview = ThemeIcons.load(this, ThemeIcons.defaultStyleForTheme(n), "信息");
      if (preview != null) {
        BitmapDrawable drawable = new BitmapDrawable(getResources(), preview);
        drawable.setBounds(0, 0, 42, 42);
        item.setCompoundDrawables(drawable, null, null, null);
        item.setCompoundDrawablePadding(12);
      }
      rows.addView(item, new LinearLayout.LayoutParams(-1, 74));
      addChoice(
          item,
          () -> {
            theme = choice;
            getPreferences(0).edit().putInt("theme", theme).apply();
            iconCache.clear();
            applyColors();
            themes();
          });
    }
    TextView style = label("图标风格  ›", 24, fg);
    style.setPadding(12, 0, 0, 0);
    rows.addView(style, new LinearLayout.LayoutParams(-1, 60));
    addChoice(style, () -> push(this::iconStyles));
    TextView background = label("自定义背景  ›", 24, fg);
    background.setPadding(12, 0, 0, 0);
    rows.addView(background, new LinearLayout.LayoutParams(-1, 60));
    addChoice(background, () -> push(this::backgroundSettings));
    select(theme);
    foot("应用", this::accept, "返回", this::back);
  }

  private void iconStyles() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("跟随主题", "主题同时切换配色和图标", "auto"));
    String[] keys = ThemeIcons.styleKeys();
    String[] names = ThemeIcons.displayNames();
    for (int i = 0; i < keys.length; i++)
      rows.add(
          new DeviceServices.Row(
              names[i], keys[i].equals(iconStyle) ? "当前图标风格" : "独立图标风格", keys[i]));
    HashMap<String, Bitmap> previews = new HashMap<>();
    for (DeviceServices.Row row : rows) {
      String key = "auto".equals(row.key) ? ThemeIcons.defaultStyleForTheme(theme) : row.key;
      Bitmap icon = ThemeIcons.load(this, key, "信息");
      if (icon != null) previews.put(row.key, icon);
    }
    list(
        "图标风格",
        rows,
        row -> {
          iconStyle = row.key;
          getPreferences(0).edit().putString("icon-style", iconStyle).apply();
          iconCache.clear();
          ThemeIcons.clearCache();
          iconStyles();
        },
        this::iconStyles,
        previews);
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(iconStyle)) select(i);
    foot("应用", this::accept, "返回", this::back);
  }

  private void soundSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(
        new DeviceServices.Row(
            "经典音效总开关", soundEffects.isEnabled() ? "已开启 · 选择关闭" : "已关闭 · 选择开启", "toggle"));
    rows.add(
        new DeviceServices.Row(
            "按键音", soundEffects.isKeyEnabled() ? "已开启 · 机身与拨号按键" : "已关闭 · 选择开启", "keys"));
    rows.add(
        new DeviceServices.Row(
            "操作音",
            soundEffects.isOperationEnabled() ? "已开启 · 菜单、确认与返回" : "已关闭 · 选择开启",
            "operations"));
    rows.add(
        new DeviceServices.Row(
            "选择按键音", soundEffects.getScheme(soundEffects.getKeySchemeId()).title, "key-scheme"));
    rows.add(
        new DeviceServices.Row(
            "选择操作音",
            soundEffects.getScheme(soundEffects.getOperationSchemeId()).title,
            "operation-scheme"));
    rows.add(new DeviceServices.Row("导入本地短音", "最多 2 秒的 PCM WAV；来源由导入者提供", "import"));
    rows.add(new DeviceServices.Row("音源与覆盖说明", "区分 5320 原音、复用场景音与自行合成", "sources"));
    rows.add(new DeviceServices.Row("试听按键音", "独立测试机身按键声音", "key-preview"));
    rows.add(new DeviceServices.Row("试听确认音", "独立测试菜单操作声音", "confirm"));
    rows.add(new DeviceServices.Row("试听经典旋律", "自行合成的 Nokia Tune 旋律", "tune"));
    rows.add(new DeviceServices.Row("应用声音", muted ? "已静音 · 选择开启" : "已开启 · 选择静音", "mute"));
    rows.add(new DeviceServices.Row("声音诊断", "查看媒体音量、静音和开关状态", "diagnostics"));
    list(
        "声音设置",
        rows,
        row -> {
          switch (row.key) {
            case "key-scheme":
              push(() -> soundSchemes(true));
              return;
            case "operation-scheme":
              push(() -> soundSchemes(false));
              return;
            case "import":
              chooseSoundFile();
              return;
            case "sources":
              notice("音源与覆盖说明", NokiaSoundCatalog.COVERAGE_NOTICE);
              return;
            case "toggle":
              soundEffects.setEnabled(!soundEffects.isEnabled());
              playEffect(NokiaSoundEffects.Effect.CONFIRM);
              soundSettings();
              return;
            case "keys":
              soundEffects.setKeyEnabled(!soundEffects.isKeyEnabled());
              if (soundEffects.isKeyEnabled()) playKeySound();
              soundSettings();
              return;
            case "operations":
              soundEffects.setOperationEnabled(!soundEffects.isOperationEnabled());
              playEffect(NokiaSoundEffects.Effect.CONFIRM);
              soundSettings();
              return;
            case "mute":
              setMuted(!muted);
              soundSettings();
              return;
            case "diagnostics":
              notice(
                  "声音诊断",
                  "按键音："
                      + audioBlockMessage(soundEffects.getKeyBlockReason())
                      + "\n\n操作音："
                      + audioBlockMessage(soundEffects.getOperationBlockReason())
                      + "\n\n按键与操作音跟随媒体音量，可用手机音量键调整；旋律试听跟随铃声音量。系统输入法按键声由输入法自己管理。");
              return;
            default:
              NokiaSoundEffects.Effect effect =
                  "key-preview".equals(row.key)
                      ? NokiaSoundEffects.Effect.KEY
                      : "tune".equals(row.key)
                          ? NokiaSoundEffects.Effect.RINGTONE
                          : NokiaSoundEffects.Effect.CONFIRM;
              NokiaSoundEffects.PlaybackBlockReason reason = soundEffects.getBlockReason(effect);
              if (reason != NokiaSoundEffects.PlaybackBlockReason.NONE)
                notice("声音未播放", audioBlockMessage(reason));
              else if (!soundEffects.play(effect))
                notice("声音未播放", "音频设备暂不可用，请稍后重试。可在声音诊断中检查音量和开关。");
          }
        },
        this::soundSettings);
  }

  private void soundSchemes(boolean keys) {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    String selected = keys ? soundEffects.getKeySchemeId() : soundEffects.getOperationSchemeId();
    for (NokiaSoundCatalog.Scheme scheme : soundEffects.getCatalog())
      rows.add(
          new DeviceServices.Row(
              (scheme.id.equals(selected) ? "✓ " : "") + scheme.title,
              scheme.description,
              scheme.id));
    list(
        keys ? "按键音方案" : "操作音方案",
        rows,
        row -> {
          NokiaSoundCatalog.Scheme scheme = soundEffects.getScheme(row.key);
          String details =
              scheme.description
                  + "\n\n"
                  + scheme.mappingSummary()
                  + "\n\n来源："
                  + scheme.source
                  + "\n\n权利说明："
                  + scheme.rights;
          ArrayList<String> labels = new ArrayList<>(Arrays.asList("使用此方案", "试听", "返回"));
          ArrayList<Runnable> callbacks = new ArrayList<>();
          callbacks.add(
              () -> {
                boolean applied =
                    keys
                        ? soundEffects.setKeyScheme(scheme.id)
                        : soundEffects.setOperationScheme(scheme.id);
                if (applied) {
                  soundSchemes(keys);
                  previewSoundScheme(scheme.id, keys);
                }
              });
          callbacks.add(() -> previewSoundScheme(scheme.id, keys));
          callbacks.add(() -> {});
          if (scheme.imported) {
            labels.add("移除导入副本");
            callbacks.add(
                () -> {
                  if (soundEffects.removeImportedScheme(scheme.id)) soundSchemes(keys);
                });
          }
          sheetContent(
              scheme.title,
              details,
              labels.toArray(new String[0]),
              callbacks.toArray(new Runnable[0]));
        },
        () -> soundSchemes(keys));
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(selected)) select(i);
  }

  private void previewSoundScheme(String id, boolean keys) {
    NokiaSoundEffects.Effect effect =
        keys ? NokiaSoundEffects.Effect.KEY : NokiaSoundEffects.Effect.CONFIRM;
    NokiaSoundEffects.PlaybackBlockReason reason = soundEffects.getBlockReason(effect);
    if (reason != NokiaSoundEffects.PlaybackBlockReason.NONE)
      notice("试听未播放", audioBlockMessage(reason));
    else if (!soundEffects.previewScheme(id, effect)) notice("试听未播放", "此声音暂时无法加载，请选择其它方案。");
  }

  private void chooseSoundFile() {
    Intent intent =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .setType("audio/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try {
      startActivityForResult(intent, SOUND_FILE);
    } catch (ActivityNotFoundException error) {
      notice("导入短音", "系统文件选择器不可用。");
    }
  }

  private void importSoundFile(Uri uri) {
    base("导入短音", this::soundSettings);
    textPage("正在导入 WAV 短音…\n\n支持 2 秒以内的 PCM16 WAV，导入后可分别设为按键音或操作音。不会鉴定或修改原始来源。");
    int epoch = pageEpoch;
    worker.execute(
        () -> {
          try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("无法读取所选文件");
            String label = uri.getLastPathSegment();
            String id =
                soundEffects.importLocalWave(
                    input,
                    label == null ? "本地短音" : new File(label).getName(),
                    "用户自行选择的本地音频；来源与使用权由导入者确认，未经原版真实性鉴定。");
            handler.post(
                () -> {
                  if (epoch == pageEpoch) {
                    soundSettings();
                    notice("导入完成", "短音已保存。请在“选择按键音”或“选择操作音”中选择并试听。\n未自动切换当前方案。");
                  }
                });
          } catch (Exception error) {
            handler.post(
                () -> {
                  if (epoch == pageEpoch) {
                    soundSettings();
                    notice("导入失败", errorText(error));
                  }
                });
          }
        });
  }

  private String audioBlockMessage(NokiaSoundEffects.PlaybackBlockReason reason) {
    switch (reason) {
      case NONE:
        return "可播放，跟随手机媒体音量。";
      case MASTER_DISABLED:
        return "经典音效总开关已关闭。";
      case CATEGORY_DISABLED:
        return "该类别的音效开关已关闭。";
      case APP_MUTED:
        return "应用处于无声情景，请开启应用声音。";
      case MEDIA_VOLUME_ZERO:
        return "手机媒体音量为 0，请使用音量键调高媒体音量。";
      case RING_VOLUME_ZERO:
        return "手机铃声音量为 0，请在系统声音设置中调高铃声音量后试听旋律。";
      case DEVICE_SILENT:
        return "手机处于静音或振动模式，请切换系统响铃模式。";
      case DO_NOT_DISTURB:
        return "手机勿扰模式正在阻止提示音。";
      case ACTIVITY_PAUSED:
        return "应用当前不在前台。";
      case RELEASED:
      case AUDIO_UNAVAILABLE:
      default:
        return "音频设备暂不可用。";
    }
  }

  private void setMuted(boolean value) {
    muted = value;
    getPreferences(0).edit().putBoolean("muted", muted).apply();
    soundEffects.setMuted(muted);
    if (mediaPanel != null) mediaPanel.setMuted(muted);
    if (bootPlayer != null) bootPlayer.setVolume(muted ? 0 : 1, muted ? 0 : 1);
  }

  private void profiles() {
    base("情景模式", this::profiles);
    List<DeviceServices.Row> rows =
        Arrays.asList(
            new DeviceServices.Row("标准", "恢复应用内声音", "normal"),
            new DeviceServices.Row("无声", "关闭开机与媒体声音", "silent"));
    list(
        "情景模式",
        rows,
        row -> {
          setMuted(row.key.equals("silent"));
          notice("情景模式", muted ? "应用内声音已关闭。系统电话与通知音量由 Android 管理。" : "应用内声音已开启。");
        },
        this::profiles);
  }

  private void displayPage() {
    base("显示", this::displayPage);
    LinearLayout form = form();
    TextView text = label("屏幕亮度", 26, fg);
    form.addView(text, new LinearLayout.LayoutParams(-1, 55));
    SeekBar brightness = new SeekBar(this);
    brightness.setMax(100);
    brightness.setProgress(getPreferences(0).getInt("brightness", 70));
    form.addView(brightness, new LinearLayout.LayoutParams(-1, 60));
    brightness.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onProgressChanged(SeekBar b, int value, boolean user) {
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.screenBrightness = Math.max(.05f, value / 100f);
            getWindow().setAttributes(attrs);
            getPreferences(0).edit().putInt("brightness", value).apply();
          }

          public void onStartTrackingTouch(SeekBar b) {}

          public void onStopTrackingTouch(SeekBar b) {}
        });
    foot("主题", () -> push(this::themes), "返回", this::back);
  }

  private void address() {
    webPage(null);
  }

  private void webPage(String url) {
    webPage(url, false);
  }

  private void webPage(String url, boolean flashHome) {
    base(flashHome ? "Flash 播放器" : "浏览器", () -> webPage(url, flashHome));
    setBrowserImeEnabled(false);
    int epoch = pageEpoch;
    browser =
        new BrowserPanel(
            this,
            new BrowserPanel.Host() {
              @Override
              public void onUserOperation() {
                if (epoch == pageEpoch) playEffect(NokiaSoundEffects.Effect.CONFIRM);
              }

              @Override
              public void showMessage(String heading, String message) {
                if (epoch == pageEpoch) notice(heading, message);
              }

              @Override
              public void onTitleChanged(String value) {
                if (epoch == pageEpoch)
                  title.setText(value == null || value.isEmpty() ? "浏览器" : value);
              }

              @Override
              public void onManualImeChanged(boolean enabled) {
                if (epoch == pageEpoch) setBrowserImeEnabled(enabled);
              }

              @Override
              public void onFullscreenChanged(boolean fullscreen) {
                if (epoch != pageEpoch) return;
                title.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
                ((View) left.getParent()).setVisibility(fullscreen ? View.GONE : View.VISIBLE);
              }
            });
    body.addView(browser, new FrameLayout.LayoutParams(-1, -1));
    updateBackdropPlayback();
    if (flashHome) browser.openFlashHome();
    else if (url != null && !url.isEmpty()) browser.open(url);
    optionAction =
        () -> {
          if (browser != null) browser.showMenu();
        };
    foot("选项", optionAction, "返回", this::back);
  }

  private void setBrowserImeEnabled(boolean enabled) {
    Window window = getWindow();
    if (enabled) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    } else {
      InputMethodManager input = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
      if (input != null && shell != null) input.hideSoftInputFromWindow(shell.getWindowToken(), 0);
      window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    }
    window.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  }

  private boolean isBrowserInput(KeyEvent event) {
    int code = event.getKeyCode();
    return (browser != null
            && browser.shouldMapSoftKeys()
            && (code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_SOFT_RIGHT))
        || (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER)
        || code == KeyEvent.KEYCODE_ENTER
        || code == KeyEvent.KEYCODE_DEL
        || code == KeyEvent.KEYCODE_ESCAPE
        || code == KeyEvent.KEYCODE_SPACE
        || event.getUnicodeChar() != 0;
  }

  private boolean dispatchBrowserInput(KeyEvent event) {
    if (browser == null) return false;
    View focused = browser.getInputFocus();
    if (focused != null) browserLastFocus = focused;
    if (browser.dispatchGameKey(event) || browser.dispatchKeyEvent(event)) {
      focused = browser.getInputFocus();
      if (focused != null) browserLastFocus = focused;
      return true;
    }
    View scope = browser.findViewWithTag("browser-panel-overlay");
    if (scope == null) scope = browser;
    ArrayList<View> focusable = scope.getFocusables(View.FOCUS_FORWARD);
    focusable.remove(scope);
    focused = browser.getInputFocus();
    if (!focusable.contains(focused))
      focused = focusable.contains(browserLastFocus) ? browserLastFocus : null;
    int direction;
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_DPAD_UP:
        direction = View.FOCUS_UP;
        break;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        direction = View.FOCUS_DOWN;
        break;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        direction = View.FOCUS_LEFT;
        break;
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        direction = View.FOCUS_RIGHT;
        break;
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_DPAD_CENTER:
        if (focused != null && focused.isClickable()) {
          if (event.getAction() == KeyEvent.ACTION_UP) focused.performClick();
          return true;
        }
        return false;
      default:
        return false;
    }
    if (event.getAction() == KeyEvent.ACTION_DOWN && !focusable.isEmpty()) {
      View next = focused == null ? null : focused.focusSearch(direction);
      if (!focusable.contains(next)) {
        boolean reverse = direction == View.FOCUS_UP || direction == View.FOCUS_LEFT;
        next = focusable.get(reverse ? focusable.size() - 1 : 0);
      }
      browserLastFocus = next;
      next.requestFocusFromTouch();
    }
    return true;
  }

  private boolean browserKey(String key, boolean down) {
    if (browser == null) return false;
    if (browser.dispatchHandsetKey(key, down)) return true;
    int code;
    switch (key) {
      case "UP":
        code = KeyEvent.KEYCODE_DPAD_UP;
        break;
      case "DOWN":
        code = KeyEvent.KEYCODE_DPAD_DOWN;
        break;
      case "LEFT":
        code = KeyEvent.KEYCODE_DPAD_LEFT;
        break;
      case "RIGHT":
        code = KeyEvent.KEYCODE_DPAD_RIGHT;
        break;
      case "OK":
        code = KeyEvent.KEYCODE_DPAD_CENTER;
        break;
      case "CLEAR":
        code = KeyEvent.KEYCODE_DEL;
        break;
      case "*":
        code = KeyEvent.KEYCODE_STAR;
        break;
      case "#":
        code = KeyEvent.KEYCODE_POUND;
        break;
      default:
        if (key.length() != 1 || key.charAt(0) < '0' || key.charAt(0) > '9') return false;
        code = KeyEvent.KEYCODE_0 + key.charAt(0) - '0';
    }
    KeyEvent event = new KeyEvent(down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, code);
    return dispatchBrowserInput(event);
  }

  interface TextResult {
    boolean apply(String value);
  }

  private void textEntry(String name, String initial, TextResult save) {
    push(() -> textEntryPage(name, initial, save));
  }

  private void textEntryPage(String name, String initial, TextResult save) {
    base(name, () -> textEntryPage(name, initial, save));
    LinearLayout form = form();
    EditText e = field(form, name, initial, false, 80);
    innerKeyboard(form, e, false);
    foot(
        "保存",
        () -> {
          if (save.apply(e.getText().toString())) back();
        },
        "取消",
        this::back);
  }

  private void inputOverlay(String heading, String initial, TextResult save, Runnable cancel) {
    dismissOverlay();
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    overlay = new FrameLayout(this);
    overlay.setClickable(true);
    overlay.setBackgroundColor(0xdd001132);
    lcd.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout card = vertical();
    card.setPadding(10, 8, 10, 8);
    card.setBackground(gradient(top, bottom));
    overlay.addView(card, new FrameLayout.LayoutParams(336, 390, Gravity.CENTER));
    TextView header = label(heading, 24, fg);
    card.addView(header, new LinearLayout.LayoutParams(-1, 32));
    EditText value = field(card, heading, initial, false, 75);
    innerKeyboard(card, value, false);
    LinearLayout controls = new LinearLayout(this);
    card.addView(controls, new LinearLayout.LayoutParams(-1, 36));
    addKeyboardButton(
        controls,
        "确定",
        () -> {
          if (save.apply(value.getText().toString())) {
            overlayCancel = null;
            dismissOverlay();
            editing = null;
            keyboard = null;
          }
        });
    overlaySubmit =
        () -> {
          if (save.apply(value.getText().toString())) {
            overlayCancel = null;
            dismissOverlay();
            editing = null;
            keyboard = null;
          }
        };
    addKeyboardButton(controls, "取消", this::dismissOverlay);
    overlayCancel =
        () -> {
          editing = null;
          keyboard = null;
          cancel.run();
        };
  }

  private void network() {
    base("连接管理", this::network);
    ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
    Network network = cm.getActiveNetwork();
    NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
    String type =
        caps == null
            ? "未连接"
            : caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                ? "Wi-Fi"
                : caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "移动网络" : "其他网络";
    textPage(
        "当前网络："
            + type
            + "\n\n互联网："
            + (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                ? "可用"
                : "尚未验证")
            + "\n\n"
            + "Android 10 及以上禁止普通应用直接开关 Wi-Fi。这里显示真实连接状态；网页访问留在机身内。\n\n"
            + "网络电话需额外的 VoIP 服务，本版本未接入。");
    foot("刷新", this::network, "返回", this::back);
  }

  private void bluetooth() {
    base("蓝牙", this::bluetooth);
    if (Build.VERSION.SDK_INT >= 31 && !require("蓝牙", Manifest.permission.BLUETOOTH_CONNECT))
      return;
    BluetoothManager manager = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
    BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
    if (adapter == null) {
      textPage("设备没有蓝牙适配器。");
      return;
    }
    try {
      ArrayList<DeviceServices.Row> rows = new ArrayList<>();
      rows.add(new DeviceServices.Row("蓝牙状态", adapter.isEnabled() ? "已开启" : "已关闭", "state"));
      for (BluetoothDevice d : adapter.getBondedDevices())
        rows.add(
            new DeviceServices.Row(
                d.getName() == null ? "蓝牙设备" : d.getName(), d.getAddress(), d.getAddress()));
      list(
          "蓝牙",
          rows,
          row ->
              notice(
                  row.title,
                  row.key.equals("state")
                      ? "Android 13 及以上不允许普通应用直接开关蓝牙；当前内屏可查看配对设备。本版本未实现蓝牙文件传输。"
                      : "已配对设备：" + row.detail + "\n连接具体服务需要对应蓝牙协议。"),
          this::bluetooth);
      foot("刷新", this::bluetooth, "返回", this::back);
    } catch (SecurityException e) {
      notice("蓝牙", "缺少附近设备权限。");
    }
  }

  private void apps() {
    runtimeManager();
  }

  private void bindNativeHost() {
    com.github.eka2l1.emu.Emulator.host =
        new com.github.eka2l1.emu.Emulator.Host() {
          public void input(String value, int max) {
            handler.post(
                () -> {
                  if (!nativeRunning) {
                    com.github.eka2l1.emu.Emulator.submitInput("");
                    return;
                  }
                  inputOverlay(
                      "输入文字",
                      value,
                      text -> {
                        com.github.eka2l1.emu.Emulator.submitInput(
                            text.substring(0, Math.min(text.length(), Math.max(0, max))));
                        return true;
                      },
                      () -> com.github.eka2l1.emu.Emulator.submitInput(""));
                  if (editing != null && max > 0)
                    editing.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
                });
          }

          public void question(long id, String text, String yes, String no) {
            handler.post(
                () -> {
                  if (!nativeRunning) {
                    com.github.eka2l1.emu.Emulator.submitQuestionDialogResponse(id, -1);
                    return;
                  }
                  questionId = id;
                  sheetContent(
                      "5320",
                      text,
                      new String[] {yes, no},
                      new Runnable[] {
                        () -> com.github.eka2l1.emu.Emulator.submitQuestionDialogResponse(id, 0),
                        () -> com.github.eka2l1.emu.Emulator.submitQuestionDialogResponse(id, 1)
                      });
                  overlayCancel =
                      () -> com.github.eka2l1.emu.Emulator.submitQuestionDialogResponse(id, -1);
                });
          }

          public void prepareAudioRecord() {
            try {
              MainActivity.this.requestPermissionsAndWait(
                  new String[] {Manifest.permission.RECORD_AUDIO});
            } catch (InterruptedException interrupted) {
              Thread.currentThread().interrupt();
            }
          }

          public void dismissInput() {
            handler.post(
                () -> {
                  if (nativeRunning) dismissOverlay();
                });
          }

          public void dismissQuestion(long id) {
            handler.post(
                () -> {
                  if (nativeRunning && questionId == id) dismissOverlay();
                });
          }

          public void exited() {
            handler.post(
                () -> {
                  if (nativeRunning) runtimeManager();
                });
          }

          public boolean openWeb(String url) {
            handler.post(() -> push(() -> webPage(url)));
            return true;
          }
        };
  }

  /** Native sensor callbacks may wait off the main thread for Android's permission result. */
  public boolean requestPermissionsAndWait(String[] requested) throws InterruptedException {
    boolean granted = true;
    for (String p : requested)
      granted &= checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    if (granted) return true;
    if (Looper.myLooper() == Looper.getMainLooper()) {
      requestPermissions(requested, 5320);
      return false;
    }
    synchronized (this) {
      CountDownLatch latch = new CountDownLatch(1);
      nativePermission = latch;
      nativePermissionGranted = false;
      runOnUiThread(() -> requestPermissions(requested, 5320));
      try {
        return latch.await(60, TimeUnit.SECONDS) && nativePermissionGranted;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      } finally {
        nativePermission = null;
      }
    }
  }

  private void invalidateInstalledApps() {
    installedAppsGeneration++;
    cachedGames = null;
    cachedGameIcons = Collections.emptyMap();
  }

  private void runtimeManager() {
    ArrayList<DeviceServices.Row> initialRows = new ArrayList<>();
    initialRows.add(new DeviceServices.Row("贪吃蛇", "内置游戏", "snake"));
    initialRows.add(new DeviceServices.Row("安装 SIS / Java", "从文件管理安装游戏与程序", "files"));
    folder("游戏", cachedGames == null ? initialRows : cachedGames, cachedGameIcons, this::openGame);
    currentPage = this::runtimeManager;
    title.setText("游戏 · 正在读取");
    int epoch = pageEpoch;
    long generation = installedAppsGeneration;
    worker.execute(
        () -> {
          try {
            eka.prepare(
                (stage, done, total) ->
                    handler.post(
                        () -> {
                          if (epoch == pageEpoch && title != null) title.setText("5320 · " + stage);
                        }));
            ArrayList<DeviceServices.Row> rows = new ArrayList<>();
            rows.add(new DeviceServices.Row("贪吃蛇", "内置游戏", "snake"));
            HashMap<String, Bitmap> appIcons = new HashMap<>();
            eka.refreshInstalledAppsWhenIdle(!nativeRunning && !javaRunning);
            for (EkaRuntime.App app : eka.apps()) {
              String key = "sis:" + app.uid;
              rows.add(new DeviceServices.Row(app.title, "塞班 · SIS", key));
              Bitmap icon = launcherIcon(eka.appIcon(app));
              if (icon != null) appIcons.put(key, icon);
            }
            for (JavaEntry app : javaEntries()) {
              String key = "java:" + app.path;
              rows.add(new DeviceServices.Row(app.title, "Java · MIDlet", key));
              Bitmap icon = javaLauncherIcon(EkaRuntime.javaMidletIconFile(new File(app.path)));
              if (icon != null) appIcons.put(key, icon);
            }
            rows.add(
                new DeviceServices.Row(
                    "安装 SIS / Java", "SIS / SISX / JAR / JAD · SD 卡与模拟盘", "files"));
            handler.post(
                () -> {
                  if (generation != installedAppsGeneration) {
                    if (epoch == pageEpoch && "游戏".equals(pageName)) runtimeManager();
                    return;
                  }
                  cachedGames = rows;
                  cachedGameIcons = appIcons;
                  if (epoch != pageEpoch) return;
                  folder("游戏", rows, appIcons, this::openGame);
                  currentPage = this::runtimeManager;
                });
          } catch (Exception | LinkageError e) {
            handler.post(
                () -> {
                  if (epoch == pageEpoch) notice("5320 初始化失败", errorText(e));
                });
          }
        });
  }

  private void openGame(DeviceServices.Row row) {
    if ("snake".equals(row.key)) push(this::snakePage);
    else if ("files".equals(row.key)) push(() -> fileRoots(""));
    else if (row.key.startsWith("sis:"))
      startSymbian(Integer.parseInt(row.key.substring(4)), row.title);
    else if (row.key.startsWith("java:")) startJava(row.key.substring(5), row.title);
  }

  /** Decode on worker, retaining alpha and a square transparent canvas for list alignment. */
  private static Bitmap javaLauncherIcon(File file) {
    if (file == null || !file.isFile()) return null;
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    if (options.outWidth <= 0 || options.outHeight <= 0) return null;
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 128)
      options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    return launcherIcon(BitmapFactory.decodeFile(file.getAbsolutePath(), options));
  }

  private static Bitmap launcherIcon(Bitmap original) {
    if (original == null || original.isRecycled()) return null;
    Bitmap result = Bitmap.createBitmap(44, 44, Bitmap.Config.ARGB_8888);
    float scale = Math.min(44f / original.getWidth(), 44f / original.getHeight());
    float width = original.getWidth() * scale, height = original.getHeight() * scale;
    new Canvas(result)
        .drawBitmap(
            original,
            null,
            new RectF((44 - width) / 2, (44 - height) / 2, (44 + width) / 2, (44 + height) / 2),
            new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
    return result;
  }

  private static final class JavaEntry {
    final String title, path;

    JavaEntry(String title, String path) {
      this.title = title;
      this.path = path;
    }
  }

  private List<JavaEntry> javaEntries() throws JSONException {
    ArrayList<JavaEntry> entries = new ArrayList<>();
    JSONArray saved = new JSONArray(getPreferences(0).getString("java-apps", "[]"));
    for (int i = 0; i < saved.length(); i++) {
      JSONObject app = saved.getJSONObject(i);
      if (new File(app.getString("path")).isDirectory())
        entries.add(new JavaEntry(app.getString("title"), app.getString("path")));
    }
    return entries;
  }

  private void saveJavaEntry(String title, String path) throws JSONException {
    JSONArray data = new JSONArray();
    for (JavaEntry entry : javaEntries())
      if (!entry.path.equals(path))
        data.put(new JSONObject().put("title", entry.title).put("path", entry.path));
    data.put(new JSONObject().put("title", title).put("path", path));
    getPreferences(0).edit().putString("java-apps", data.toString()).apply();
  }

  private String errorText(Throwable error) {
    return error.getMessage() == null ? error.toString() : error.getMessage();
  }

  private void installPackage(DeviceServices.Row row) {
    base("安装程序", () -> installPackage(row));
    textPage(row.title + "\n\n安装到 5320 / Java 私有环境。安装完成后可在“游戏”文件夹运行。");
    foot(
        "安装",
        () -> {
          sheetContent(
              "安装确认",
              "安装 " + row.title + "？同版本程序可能覆盖已有程序文件。",
              new String[] {"安装", "取消"},
              new Runnable[] {() -> performInstall(row), () -> {}});
        },
        "返回",
        this::back);
  }

  private File stagePackage(DeviceServices.Row row) throws IOException {
    File stage = new File(getCacheDir(), "packages");
    if (!stage.isDirectory() && !stage.mkdirs()) throw new IOException("无法创建安装缓存");
    File directory = new File(stage, UUID.randomUUID().toString());
    if (!directory.mkdirs()) throw new IOException("无法创建安装缓存");
    String safeName = new File(row.title).getName();
    File target = new File(directory, safeName);
    try {
      copyPackage(row.key, target);
      if (safeName.toLowerCase(Locale.ROOT).endsWith(".jad")) {
        java.util.Properties jad = new java.util.Properties();
        try (InputStream in = new FileInputStream(target)) {
          jad.load(in);
        }
        String jar = jad.getProperty("MIDlet-Jar-URL");
        if (jar == null || jar.trim().isEmpty()) throw new IOException("JAD 缺少 MIDlet-Jar-URL");
        jar = jar.trim();
        if (jar.contains(":") || jar.contains("/") || jar.contains("\\") || jar.equals(".."))
          throw new IOException("请将 JAD 和它引用的 JAR 放在同一目录，或直接打开 JAR 安装");
        String source = null;
        if (!row.key.startsWith("content:")) {
          File sibling = new File(new File(row.key).getParentFile(), jar);
          if (sibling.isFile()) source = sibling.getAbsolutePath();
        } else {
          Uri selected = Uri.parse(row.key);
          String id = DocumentsContract.getDocumentId(selected);
          int slash = id.lastIndexOf('/');
          if (slash >= 0) {
            Uri parent =
                DocumentsContract.buildDocumentUriUsingTree(selected, id.substring(0, slash));
            for (DeviceServices.Row sibling : device.documents(parent.toString()))
              if (sibling.title.equals(jar)) source = sibling.key;
          }
        }
        if (source == null) throw new IOException("找不到 JAD 引用的 " + jar + "，请直接选择 JAR 安装");
        copyPackage(source, new File(directory, jar));
      }
      return target;
    } catch (IOException | RuntimeException error) {
      clearStaged(directory);
      throw error;
    }
  }

  private void copyPackage(String key, File target) throws IOException {
    try (InputStream in = device.open(key);
        FileOutputStream out = new FileOutputStream(target)) {
      byte[] buffer = new byte[65536];
      int count;
      long size = 0;
      while ((count = in.read(buffer)) != -1) {
        size += count;
        if (size > 512L * 1024 * 1024) throw new IOException("安装包超过 512 MB");
        out.write(buffer, 0, count);
      }
    }
  }

  private void performInstall(DeviceServices.Row row) {
    dismissOverlay();
    base("正在安装", () -> installPackage(row));
    textPage(row.title + "\n\n正在准备文件并安装，请稍候…");
    int epoch = pageEpoch;
    foot("等待", () -> {}, "返回", this::back);
    worker.execute(
        () -> {
          File staged = null;
          try {
            staged = stagePackage(row);
            String result;
            if (row.title.toLowerCase(Locale.ROOT).matches(".*\\.(sis|sisx)$")) {
              eka.prepare((stage, done, total) -> {});
              result = eka.install(staged);
            } else {
              result = installJava(staged);
            }
            String message = result;
            handler.post(
                () -> {
                  invalidateInstalledApps();
                  if (epoch != pageEpoch && "游戏".equals(pageName) && !nativeRunning && !javaRunning)
                    runtimeManager();
                  if (epoch == pageEpoch)
                    sheetContent(
                        "安装完成",
                        message,
                        new String[] {"打开游戏文件夹", "关闭"},
                        new Runnable[] {this::runtimeManager, () -> installPackage(row)});
                });
          } catch (Exception | LinkageError e) {
            handler.post(
                () -> {
                  invalidateInstalledApps();
                  if (epoch != pageEpoch && "游戏".equals(pageName) && !nativeRunning && !javaRunning)
                    runtimeManager();
                  if (epoch == pageEpoch) notice("安装失败", errorText(e));
                });
          } finally {
            if (staged != null) clearStaged(staged.getParentFile());
          }
        });
  }

  private String installJava(File source) throws Exception {
    ru.woesss.j2me.installer.InlineInstaller.Result installed =
        ru.woesss.j2me.installer.InlineInstaller.install(
            this, Uri.fromFile(source), new File(getFilesDir(), "j2me"), true);
    if (!installed.installed) throw new IOException("Java 转换未完成（" + installed.status + "）");
    saveJavaEntry(installed.title, installed.installedPath);
    return installed.title + "\n" + installed.vendor + " · " + installed.version + "\nJava 安装完成";
  }

  private void clearStaged(File file) {
    // Only receives a freshly-created UUID directory below this application's package cache.
    File[] children = file.listFiles();
    if (children != null)
      for (File child : children) {
        if (child.isDirectory()) clearStaged(child);
        else child.delete();
      }
    file.delete();
  }

  /** Guest programs own the entire LCD; handset keys provide their soft-key controls. */
  private void runtimeBase(String name, Runnable redraw) {
    base(name, redraw);
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    body.setBackgroundColor(Color.BLACK);
    enterImmersiveMode();
  }

  private void startSymbian(int uid, String name) {
    runtimeBase(name, () -> startSymbian(uid, name));
    nativeRunning = true;
    updateBackdropPlayback();
    nativeTexture = new TextureView(this);
    nativeTexture.setSurfaceTextureListener(
        new TextureView.SurfaceTextureListener() {
          public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
            nativeSurface = new Surface(texture);
            attachNativeSurface();
            worker.execute(
                () -> {
                  try {
                    com.github.eka2l1.emu.Emulator.launchApp(uid);
                  } catch (RuntimeException e) {
                    handler.post(() -> notice("运行失败", errorText(e)));
                  }
                });
          }

          public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
            attachNativeSurface();
          }

          public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
            detachNativeSurface();
            if (nativeSurface != null) {
              nativeSurface.release();
              nativeSurface = null;
            }
            return true;
          }

          public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        });
    body.addView(nativeTexture, new FrameLayout.LayoutParams(-1, -1));
    foot("左软键", () -> tapRuntime("SOFT_LEFT"), "右软键", () -> tapRuntime("SOFT_RIGHT"));
    title.setOnClickListener(v -> runtimeExitMenu());
  }

  private void attachNativeSurface() {
    if (!nativeRunning || !resumed || nativeSurface == null || nativeTexture == null) return;
    detachNativeSurface();
    com.github.eka2l1.emu.Emulator.setScreenParams(Color.BLACK, 100, 1, 2, "", 0, true);
    int width = Math.max(1, Math.round(nativeTexture.getWidth() * (612f / 352f)));
    int height = Math.max(1, Math.round(nativeTexture.getHeight() * (808f / 416f)));
    nativeTexture.getSurfaceTexture().setDefaultBufferSize(width, height);
    com.github.eka2l1.emu.Emulator.surfaceChanged(nativeSurface, width, height);
    nativeAttached = true;
  }

  private void detachNativeSurface() {
    if (nativeAttached) {
      com.github.eka2l1.emu.Emulator.surfaceDestroyed();
      nativeAttached = false;
    }
  }

  private void stopRuntime() {
    if (!runtimeHeld.isEmpty()) {
      runtimeKey(runtimeHeld, false);
      runtimeHeld = "";
    }
    if (nativeRunning) {
      detachNativeSurface();
      nativeRunning = false;
      worker.execute(() -> com.github.eka2l1.emu.Emulator.closeSessionNative());
    }
    nativeTexture = null;
    if (javaRunning) {
      javaRunning = false;
      closeInlineMidlet();
    }
  }

  private void startJava(String path, String name) {
    runtimeBase(name, () -> startJava(path, name));
    javaRunning = true;
    updateBackdropPlayback();
    FrameLayout viewport =
        new FrameLayout(this) {
          @Override
          protected void onMeasure(int widthSpec, int heightSpec) {
            int availableWidth = MeasureSpec.getSize(widthSpec),
                availableHeight = MeasureSpec.getSize(heightSpec);
            float ratio = (240f / 320f) * (808f / 416f) / (612f / 352f);
            int width = Math.min(availableWidth, Math.round(availableHeight * ratio));
            int height = Math.min(availableHeight, Math.round(availableWidth / ratio));
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(Math.max(1, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(1, height), MeasureSpec.EXACTLY));
          }
        };
    body.addView(viewport, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    setInlineGuestChromeVisible(false);
    launchInlineMidlet(path, name, viewport);
    foot("左软键", () -> tapRuntime("SOFT_LEFT"), "右软键", () -> tapRuntime("SOFT_RIGHT"));
    title.setOnClickListener(v -> runtimeExitMenu());
  }

  private void runtimeExitMenu() {
    sheet("运行程序", new String[] {"继续", "退出程序"}, new Runnable[] {() -> {}, this::runtimeManager});
  }

  private void tapRuntime(String key) {
    if (runtimeKey(key, true)) handler.postDelayed(() -> runtimeKey(key, false), 90);
  }

  private boolean runtimeKey(String key, boolean down) {
    if ((!nativeRunning && !javaRunning) || (down && overlay != null) || key.equals("POWER"))
      return false;
    if (key.equals("MENU")) {
      if (down) runtimeExitMenu();
      return true;
    }
    int code = nativeKey(key);
    if (code < 0) return true;
    if (nativeRunning) com.github.eka2l1.emu.Emulator.pressKey(code, down ? 0 : 1);
    else {
      int androidCode = androidRuntimeKey(key);
      if (androidCode != KeyEvent.KEYCODE_UNKNOWN) {
        if (down) inlineKeyDown(androidCode);
        else inlineKeyUp(androidCode);
      }
    }
    return true;
  }

  private int nativeKey(String key) {
    if (key.length() == 1) return key.equals("#") ? 0x7f : key.charAt(0);
    switch (key) {
      case "UP":
        return 0x10;
      case "DOWN":
        return 0x11;
      case "LEFT":
        return 0x0e;
      case "RIGHT":
        return 0x0f;
      case "OK":
        return 0xa7;
      case "SOFT_LEFT":
        return 0xa4;
      case "SOFT_RIGHT":
        return 0xa5;
      case "CLEAR":
        return 1;
      case "CALL":
        return 0xb4;
      case "END":
        return 0xb5;
      default:
        return -1;
    }
  }

  private int androidRuntimeKey(String key) {
    if (key.length() == 1) {
      if (key.equals("*")) return KeyEvent.KEYCODE_STAR;
      if (key.equals("#")) return KeyEvent.KEYCODE_POUND;
      return KeyEvent.KEYCODE_0 + key.charAt(0) - '0';
    }
    switch (key) {
      case "UP":
        return KeyEvent.KEYCODE_DPAD_UP;
      case "DOWN":
        return KeyEvent.KEYCODE_DPAD_DOWN;
      case "LEFT":
        return KeyEvent.KEYCODE_DPAD_LEFT;
      case "RIGHT":
        return KeyEvent.KEYCODE_DPAD_RIGHT;
      case "OK":
        return KeyEvent.KEYCODE_DPAD_CENTER;
      case "SOFT_LEFT":
        return KeyEvent.KEYCODE_SOFT_LEFT;
      case "SOFT_RIGHT":
        return KeyEvent.KEYCODE_SOFT_RIGHT;
      case "CLEAR":
        return KeyEvent.KEYCODE_DEL;
      case "CALL":
        return KeyEvent.KEYCODE_CALL;
      case "END":
        return KeyEvent.KEYCODE_ENDCALL;
      default:
        return KeyEvent.KEYCODE_UNKNOWN;
    }
  }

  @Override
  protected void onInlineRuntimeError(String message, Throwable error) {
    handler.post(() -> notice("Java 运行失败", message));
  }

  @Override
  protected void onInlineMidletFinished() {
    if (javaRunning) {
      javaRunning = false;
      runtimeManager();
    }
  }

  @Override
  protected void onInlineExitRequested() {
    runtimeManager();
  }

  @Override
  protected boolean onInlinePlatformRequest(String url) {
    handler.post(() -> push(() -> webPage(url)));
    return true;
  }

  @Override
  protected boolean onInlineAlert(javax.microedition.lcdui.Alert alert, Runnable dismiss) {
    javax.microedition.lcdui.Command[] commands = alert.getHostCommands();
    if (commands.length == 0) {
      sheetContent(
          alert.getTitle(), alert.getString(), new String[] {"确定"}, new Runnable[] {dismiss});
      overlayCancel = dismiss;
      if (alert.getTimeout() > 0) {
        View pending = overlay;
        handler.postDelayed(
            () -> {
              if (overlay == pending) {
                dismissOverlay();
                dismiss.run();
              }
            },
            alert.getTimeout());
      }
    } else {
      String[] labels = new String[commands.length];
      Runnable[] actions = new Runnable[commands.length];
      for (int i = 0; i < commands.length; i++) {
        javax.microedition.lcdui.Command command = commands[i];
        labels[i] = command.getLabel();
        actions[i] =
            () -> {
              alert.fireCommandAction(command);
              dismiss.run();
            };
      }
      sheetContent(alert.getTitle(), alert.getString(), labels, actions);
      overlayCancel = dismiss;
    }
    return true;
  }

  @Override
  protected void onInlineMenuRequested() {
    runtimeExitMenu();
  }

  @Override
  protected void onInlineTextInputRequested(EditText editor) {
    if (!javaRunning || editor == null) return;
    inputOverlay(
        "Java 输入",
        editor.getText().toString(),
        value -> {
          editor.setText(value);
          editor.setSelection(editor.length());
          return true;
        },
        () -> {});
  }

  private void deviceInfo() {
    base("设备管理", this::deviceInfo);
    Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    int level = battery == null ? 0 : battery.getIntExtra("level", 0),
        max = battery == null ? 100 : battery.getIntExtra("scale", 100);
    textPage(
        "型号："
            + Build.MANUFACTURER
            + " "
            + Build.MODEL
            + "\nAndroid："
            + Build.VERSION.RELEASE
            + "\nAPI："
            + Build.VERSION.SDK_INT
            + "\n电量："
            + (max > 0 ? level * 100 / max : 0)
            + "%\n\n应用存储：\n"
            + device.defaultFilesDirectory()
            + "\n\n数据线传输模式和设备管理员操作由 Android 管理，应用无权直接更改。");
  }

  private void locationPage() {
    base("定位", this::locationPage);
    if (!require("定位", Manifest.permission.ACCESS_COARSE_LOCATION)) return;
    android.location.LocationManager lm =
        (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
    TextView result = label("正在获取位置…\n\n需要设备已开启定位", 22, fg);
    result.setPadding(12, 12, 12, 12);
    result.setGravity(Gravity.TOP);
    body.addView(result, new FrameLayout.LayoutParams(-1, -1));
    int epoch = pageEpoch;
    android.location.LocationListener listener =
        new android.location.LocationListener() {
          public void onLocationChanged(android.location.Location l) {
            if (epoch != pageEpoch) return;
            result.setText(
                String.format(
                    Locale.ROOT,
                    "纬度：%.6f\n经度：%.6f\n精度：%.0f 米\n\n地图在内屏浏览器中显示。",
                    l.getLatitude(),
                    l.getLongitude(),
                    l.getAccuracy()));
            foot(
                "地图",
                () ->
                    push(
                        () ->
                            webPage(
                                "https://www.openstreetmap.org/#map=16/"
                                    + l.getLatitude()
                                    + "/"
                                    + l.getLongitude())),
                "返回",
                MainActivity.this::back);
          }

          public void onProviderEnabled(String p) {}

          public void onProviderDisabled(String p) {}

          public void onStatusChanged(String p, int s, Bundle b) {}
        };
    try {
      android.location.Location last =
          lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER);
      if (last != null) listener.onLocationChanged(last);
      lm.requestSingleUpdate(
          android.location.LocationManager.NETWORK_PROVIDER, listener, Looper.getMainLooper());
      handler.postDelayed(() -> lm.removeUpdates(listener), 15000);
    } catch (SecurityException e) {
      result.setText("Android 已撤销定位权限。");
    } catch (Exception e) {
      result.setText("定位暂不可用。\n\n请确认设备定位已开启。\n" + e.getMessage());
    }
  }

  private void help() {
    base("使用说明", this::help);
    textPage(
        "长按方向键右侧方形大键约 1 秒开机；短按不会开机。\n\n"
            + "所有机身按键带按压反馈。方向键选择，中心确认；菜单键打开菜单，右软键返回，橙色侧键回桌面。\n\n"
            + "文件、短信、联系人、拍照、媒体、录音、备忘录、主题和浏览器均显示在机身内。\n\n"
            + "文本可用内屏键盘、数字键多击输入英文或明确粘贴中文。中文键盘提供常用字。\n\n"
            + "拨号时可选择手机电话或 Ultra；只有机身内通话需申请默认电话角色。浏览器可双指缩放并调用手机输入法。短信需要 SIM 卡和系统权限；文件目录首次授权需"
            + " Android 授权页。\n\n"
            + "SIS/SISX/JAR/JAD 可从文件管理直接安装。默认设备为 S60v3 Nokia"
            + " 5320，程序管理隐藏固件系统软件。已安装程序显示在“游戏”文件夹；选项可切换方格或列表。运行时按菜单键退出。");
  }

  private void startBoot() {
    if (powered) return;
    powered = true;
    booting = true;
    soundEffects.playStartup(true);
    history.clear();
    releaseContent();
    releaseBackdrop();
    releaseBoot();
    lcd.removeAllViews();
    lcd.setBackgroundColor(Color.WHITE);
    TextureView texture = new TextureView(this);
    lcd.addView(texture, new FrameLayout.LayoutParams(352, 416));
    final int epoch = pageEpoch;
    texture.setSurfaceTextureListener(
        new TextureView.SurfaceTextureListener() {
          public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) {
            if (!booting || epoch != pageEpoch) return;
            try {
              bootPlayer = new MediaPlayer();
              try (android.content.res.AssetFileDescriptor fd =
                  getAssets().openFd("video/nokia-startup.mp4")) {
                bootPlayer.setDataSource(
                    fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
              }
              videoSurface = new Surface(surface);
              bootPlayer.setSurface(videoSurface);
              bootPlayer.setVolume(muted ? 0 : 1, muted ? 0 : 1);
              bootPlayer.setOnPreparedListener(
                  mp -> {
                    bootReady = true;
                    if (booting && resumed) mp.start();
                  });
              bootPlayer.setOnCompletionListener(
                  mp -> {
                    booting = false;
                    releaseBoot();
                    if (videoSurface != null) {
                      videoSurface.release();
                      videoSurface = null;
                    }
                    home();
                  });
              bootPlayer.setOnErrorListener(
                  (mp, what, extra) -> {
                    booting = false;
                    releaseBoot();
                    home();
                    notice("开机动画", "此设备无法解码内置视频。");
                    return true;
                  });
              bootPlayer.prepareAsync();
            } catch (IOException e) {
              booting = false;
              releaseBoot();
              home();
              notice("开机动画", String.valueOf(e.getMessage()));
            }
          }

          public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}

          public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
            return true;
          }

          public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
    shell.invalidate();
  }

  private void powerMenu() {
    sheet(
        "电源",
        new String[] {"关机", "重新启动", "情景模式"},
        new Runnable[] {
          this::powerOff,
          () -> {
            powerOff();
            startBoot();
          },
          () -> push(this::profiles)
        });
  }

  private void powerOff() {
    releaseContent();
    releaseBackdrop();
    releaseBoot();
    powered = false;
    booting = false;
    soundEffects.stopAll();
    history.clear();
    overlay = null;
    currentPage = null;
    lcd.removeAllViews();
    lcd.setBackgroundColor(Color.BLACK);
    shell.invalidate();
  }

  private void key(String key) {
    if (key.isEmpty() || !powered || booting) return;
    if (overlay != null) {
      if (overlaySubmit != null && editing != null) {
        if (key.equals("CLEAR")) {
          erase();
          return;
        }
        if (key.length() == 1) {
          typeDigit(key);
          return;
        }
      }
      if (key.equals("SOFT_RIGHT") || key.equals("CLEAR") || key.equals("END")) {
        if (!key.equals("END") && overlayMenuBack != null) overlayMenuBack.run();
        else dismissOverlay();
        return;
      }
      if (ttpodScreen && overlayMenuBack != null && key.equals("LEFT")) {
        overlayMenuBack.run();
        return;
      }
      if (ttpodScreen && key.equals("RIGHT")) {
        View focus = overlay.findFocus();
        if (focus == null) focus = overlayLastFocus;
        if (focus instanceof TextView
            && ((TextView) focus).getText().toString().trim().endsWith("▶")) accept();
        return;
      }
      if (key.equals("OK") || key.equals("POWER") || key.equals("SOFT_LEFT")) {
        accept();
        return;
      }
      if (key.equals("UP") || key.equals("DOWN")) {
        View focus = overlay.findFocus();
        if (focus == null) focus = overlayLastFocus;
        View next =
            focus == null
                ? null
                : focus.focusSearch(key.equals("UP") ? View.FOCUS_UP : View.FOCUS_DOWN);
        ArrayList<View> menuItems = new ArrayList<>();
        for (View candidate : overlay.getFocusables(View.FOCUS_FORWARD))
          if ("shell-overlay-choice".equals(candidate.getTag())
              && candidate.isShown()
              && candidate.isEnabled()) menuItems.add(candidate);
        if (!menuItems.isEmpty()) {
          int current = menuItems.indexOf(focus);
          int direction = key.equals("UP") ? -1 : 1;
          next = menuItems.get((current + direction + menuItems.size()) % menuItems.size());
        }
        if (next != null) {
          overlayLastFocus = next;
          next.requestFocusFromTouch();
        }
      }
      return;
    }
    if (browserKey(key, true)) {
      handler.postDelayed(() -> browserKey(key, false), 90);
      return;
    }
    if (runtimeKey(key, true)) {
      handler.postDelayed(() -> runtimeKey(key, false), 90);
      return;
    }
    if (mediaPanel != null && mediaPanel.handleKey(key, true)) {
      final MediaPlayerPanel target = mediaPanel;
      handler.postDelayed(
          () -> {
            if (mediaPanel == target) target.handleKey(key, false);
          },
          90);
      return;
    }
    if (pageName.equals("电话")
        && UltraCallService.active != null
        && key.length() == 1
        && "0123456789*#".contains(key)) {
      android.telecom.Call call = UltraCallService.active;
      call.playDtmfTone(key.charAt(0));
      handler.postDelayed(call::stopDtmfTone, 180);
      return;
    }
    if (key.equals("CLEAR")) {
      if (editing != null) {
        erase();
        return;
      }
      if (pageName.equals("拨号")) {
        if (!dial.isEmpty()) dial = dial.substring(0, dial.length() - 1);
        dialer();
        return;
      }
      back();
      return;
    }
    if (key.equals("MENU")) {
      if (ttpodScreen && optionAction != null) {
        optionAction.run();
        return;
      }
      if (browser != null) {
        browser.showMenu();
        return;
      }
      push(() -> menu("主菜单", mainItems));
      return;
    }
    if (key.equals("END")) {
      if (UltraCallService.active != null) UltraCallService.active.disconnect();
      else home();
      return;
    }
    if (key.equals("SOFT_RIGHT")) {
      rightAction.run();
      return;
    }
    if (key.equals("SOFT_LEFT")) {
      leftAction.run();
      return;
    }
    if (key.equals("CAMERA")) {
      if (camera != null) camera.capture();
      else push(this::cameraPage);
      return;
    }
    if (key.equals("PROFILE")) {
      push(this::profiles);
      return;
    }
    if (key.equals("MEDIA")) {
      if (mediaPanel != null) toggleMedia();
      else push(() -> mediaHome(false));
      return;
    }
    if (snakeView != null && pageName.equals("贪吃蛇")) {
      snakeView.key(key);
      return;
    }
    if (key.equals("OK") || key.equals("POWER")) {
      accept();
      return;
    }
    if (key.equals("LEFT") || key.equals("RIGHT") || key.equals("UP") || key.equals("DOWN")) {
      if (editing != null && editing.hasFocus()) {
        int position = Math.max(0, editing.getSelectionStart());
        editing.setSelection(
            Math.max(
                0,
                Math.min(
                    editing.length(),
                    position + (key.equals("LEFT") || key.equals("UP") ? -1 : 1))));
      } else
        select(
            index
                + (key.equals("LEFT")
                    ? -1
                    : key.equals("RIGHT") ? 1 : key.equals("UP") ? -columns : columns));
      return;
    }
    if (key.length() == 1) {
      if (pageName.equals("拨号")) {
        dial += key;
        dialer();
      } else if (editing != null) {
        typeDigit(key);
      } else if (pageName.equals("待机")) {
        dial = key;
        push(this::dialer);
      } else if (Character.isDigit(key.charAt(0)) && !key.equals("0") && !actions.isEmpty()) {
        int n = key.charAt(0) - '1';
        if (n < actions.size()) {
          select(n);
          final int epoch = pageEpoch;
          final View target = choices.get(n);
          final long choiceToken = choiceGeneration;
          handler.postDelayed(
              () -> {
                if (powered
                    && !booting
                    && overlay == null
                    && epoch == pageEpoch
                    && index == n
                    && n < choices.size()
                    && choices.get(n) == target
                    && choiceGeneration == choiceToken
                    && target.isSelected()) accept();
              },
              100);
        }
      }
    }
  }

  private void typeDigit(String digit) {
    if (inputMode.equals("123") || digit.equals("*") || digit.equals("#")) {
      insert(digit);
      return;
    }
    String[] groups = {
      " 0", "1.,?!", "abc2", "def3", "ghi4", "jkl5", "mno6", "pqrs7", "tuv8", "wxyz9"
    };
    int n = digit.charAt(0) - '0';
    if (n < 0 || n > 9) return;
    long now = SystemClock.uptimeMillis();
    boolean cycle =
        digit.equals(lastDigit) && now - lastTap < 700 && editing.getSelectionStart() > 0;
    if (cycle) {
      erase();
      tapIndex = (tapIndex + 1) % groups[n].length();
    } else tapIndex = 0;
    insert(groups[n].substring(tapIndex, tapIndex + 1));
    lastDigit = digit;
    lastTap = now;
  }

  @Override
  public void onBackPressed() {
    if (!powered) {
      super.onBackPressed();
      return;
    }
    back();
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    if (powered
        && !booting
        && overlay == null
        && browser != null
        && isBrowserInput(event)
        && dispatchBrowserInput(event)) {
      if (event.getAction() == KeyEvent.ACTION_DOWN
          && event.getRepeatCount() == 0
          && (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) playKeySound();
      return true;
    }
    String value = "";
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_DPAD_CENTER:
        value = powered ? "OK" : "POWER";
        break;
      case KeyEvent.KEYCODE_DPAD_UP:
        value = "UP";
        break;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        value = "DOWN";
        break;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        value = "LEFT";
        break;
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        value = "RIGHT";
        break;
      case KeyEvent.KEYCODE_SOFT_LEFT:
        value = "SOFT_LEFT";
        break;
      case KeyEvent.KEYCODE_SOFT_RIGHT:
        value = "SOFT_RIGHT";
        break;
      case KeyEvent.KEYCODE_MENU:
        value = "MENU";
        break;
      case KeyEvent.KEYCODE_DEL:
        value = "CLEAR";
        break;
      default:
        if (event.getKeyCode() >= KeyEvent.KEYCODE_0 && event.getKeyCode() <= KeyEvent.KEYCODE_9)
          value = "" + (event.getKeyCode() - KeyEvent.KEYCODE_0);
    }
    if (value.isEmpty()) return super.dispatchKeyEvent(event);
    if (powered
        && !booting
        && overlay == null
        && mediaPanel != null
        && event.getAction() == KeyEvent.ACTION_DOWN
        && event.getRepeatCount() > 0
        && !value.equals("UP")
        && !value.equals("DOWN")
        && !value.equals("LEFT")
        && !value.equals("RIGHT")
        && !value.equals("2")
        && !value.equals("8")
        && !value.equals("4")
        && !value.equals("6")) return true;
    if (powered
        && !booting
        && overlay == null
        && mediaPanel != null
        && mediaPanel.handleKey(value, event.getAction() == KeyEvent.ACTION_DOWN)) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
        playKeySound();
        shell.pulse(value);
      }
      return true;
    }
    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
      if (value.equals("POWER")) shell.beginHold(value, 425, 1190);
      else {
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) playKeySound();
        shell.pulse(value);
        key(value);
      }
    } else if (event.getAction() == KeyEvent.ACTION_UP
        && (value.equals("POWER") || shell.pressed.equals("POWER"))) shell.endHold(false);
    return true;
  }

  private SnakeView snakeView;

  private void snakePage() {
    base("贪吃蛇", this::snakePage);
    snakeView = new SnakeView();
    body.addView(snakeView, new FrameLayout.LayoutParams(-1, -1));
    acceptAction = () -> snakeView.key("OK");
    foot("新游戏", () -> snakeView.reset(), "返回", this::back);
  }

  private final class SnakeView extends View {
    final ArrayList<Point> snake = new ArrayList<>();
    final Random random = new Random();
    final Paint paint = new Paint(3);
    int direction = 1, next = 1, score;
    Point food = new Point(12, 9);
    boolean playing, ended;
    long previous;

    SnakeView() {
      super(MainActivity.this);
      setContentDescription("贪吃蛇，方向键或 2 4 6 8 移动，确认开始暂停");
      reset();
      playing = false;
      setOnClickListener(v -> key("OK"));
    }

    void reset() {
      snake.clear();
      snake.add(new Point(5, 7));
      snake.add(new Point(4, 7));
      snake.add(new Point(3, 7));
      direction = next = 1;
      score = 0;
      ended = false;
      playing = true;
      food = new Point(12, 9);
      previous = SystemClock.uptimeMillis();
      invalidate();
    }

    void key(String k) {
      int nd =
          k.equals("UP") || k.equals("2")
              ? 0
              : k.equals("RIGHT") || k.equals("6")
                  ? 1
                  : k.equals("DOWN") || k.equals("8")
                      ? 2
                      : k.equals("LEFT") || k.equals("4") ? 3 : -1;
      if (nd >= 0 && (nd + 2) % 4 != direction) next = nd;
      if (k.equals("OK") || k.equals("5") || k.equals("POWER")) {
        if (ended) reset();
        else playing = !playing;
      }
      invalidate();
    }

    void step() {
      direction = next;
      Point h = snake.get(0);
      Point q =
          new Point(
              h.x + (direction == 1 ? 1 : direction == 3 ? -1 : 0),
              h.y + (direction == 2 ? 1 : direction == 0 ? -1 : 0));
      boolean eat = q.equals(food);
      if (q.x < 0 || q.x >= 20 || q.y < 0 || q.y >= 17) {
        ended = true;
        return;
      }
      for (int i = 0; i < snake.size() - (eat ? 0 : 1); i++)
        if (snake.get(i).equals(q)) {
          ended = true;
          return;
        }
      snake.add(0, q);
      if (eat) {
        score += 10;
        ArrayList<Point> free = new ArrayList<>();
        for (int y = 0; y < 17; y++)
          for (int x = 0; x < 20; x++) {
            Point point = new Point(x, y);
            if (!snake.contains(point)) free.add(point);
          }
        if (free.isEmpty()) ended = true;
        else food = free.get(random.nextInt(free.size()));
      } else snake.remove(snake.size() - 1);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      long now = SystemClock.uptimeMillis();
      if (playing && !ended && resumed && now - previous > 170) {
        step();
        previous = now;
      }
      canvas.drawColor(bottom);
      paint.setColor(fg);
      paint.setTextSize(22);
      canvas.drawText("贪吃蛇   " + score, 12, 26, paint);
      paint.setColor(ink);
      canvas.drawRect(12, 40, 340, 320, paint);
      paint.setColor(accent);
      canvas.drawRect(16, 44, 336, 316, paint);
      paint.setColor(ink);
      for (Point q : snake)
        canvas.drawRoundRect(
            17 + q.x * 16, 45 + q.y * 16, 31 + q.x * 16, 59 + q.y * 16, 3, 3, paint);
      paint.setColor(0xffa34234);
      canvas.drawOval(
          17 + food.x * 16, 45 + food.y * 16, 30 + food.x * 16, 58 + food.y * 16, paint);
      if (!playing || ended) {
        paint.setColor(top);
        canvas.drawRoundRect(24, 131, 328, 221, 8, 8, paint);
        paint.setColor(fg);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(ended ? "游戏结束 · " + score : "确认键开始 / 暂停", 176, 172, paint);
        paint.setTextAlign(Paint.Align.LEFT);
      }
      if (resumed && pageName.equals("贪吃蛇")) postInvalidateDelayed(35);
    }
  }

  private void requestCellularAccess() {
    getPreferences(0).edit().putBoolean("dual-sim-permission-asked", true).apply();
    if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
        != PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[] {Manifest.permission.READ_PHONE_STATE}, 5321);
  }

  private String cellularDetails() {
    return cellular.cards().isEmpty() ? cellular.summary() : cellular.cardsSummary();
  }

  private void showCellularDetails() {
    if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
        == PackageManager.PERMISSION_GRANTED) {
      notice("移动网络", cellularDetails());
      return;
    }
    sheetContent(
        "移动网络",
        cellular.summary() + "\n\n读取两张 SIM 卡的运营商及独立信号需要电话权限。未授权时仅显示系统允许读取的默认卡信息。",
        new String[] {"授权读取双卡", "系统授权设置", "关闭"},
        new Runnable[] {
          this::requestCellularAccess,
          () ->
              startActivity(
                  new Intent(
                      Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                      Uri.parse("package:" + getPackageName()))),
          () -> {}
        });
  }

  private void refreshCellularHeader() {
    if (title == null || cellular == null) return;
    List<CellularStatus.SimStatus> cards = cellular.cards();
    int shown = Math.min(2, cards.size());
    title.setPadding(shown > 1 ? 51 : 27, 0, 24, 0);
    title.setTextSize(TypedValue.COMPLEX_UNIT_PX, shown > 1 ? 19 : 24);
    if ("待机".equals(pageName)) {
      String operator = cellular.operator();
      if (shown > 1 && !"飞行模式".equals(operator)) {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < shown; i++) {
          CellularStatus.SimStatus card = cards.get(i);
          if (i > 0) names.append("  ");
          names.append(card.slotLabel.replace("SIM", "")).append(' ').append(card.operator);
        }
        operator = names.toString();
      }
      title.setText(operator);
    }
    title.setContentDescription(title.getText() + "，" + cellularDetails());
    title.invalidate();
  }

  /** S60-style indicators drawn from device state rather than font placeholder glyphs. */
  private final class StatusTitle extends androidx.appcompat.widget.AppCompatTextView {
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    StatusTitle() {
      super(MainActivity.this);
      setTextSize(TypedValue.COMPLEX_UNIT_PX, 24);
      setTextColor(fg);
      setGravity(Gravity.CENTER_VERTICAL);
      setIncludeFontPadding(false);
      setSingleLine(true);
      setEllipsize(TextUtils.TruncateAt.END);
      setPadding(27, 0, 24, 0);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      List<CellularStatus.SimStatus> cards =
          cellular == null ? Collections.emptyList() : cellular.cards();
      if (cards.isEmpty()) {
        drawSignal(canvas, 4, cellular == null ? -1 : cellular.level(), "", false);
      } else {
        for (int i = 0; i < Math.min(2, cards.size()); i++) {
          CellularStatus.SimStatus card = cards.get(i);
          String slot = card.slotIndex < 0 ? "S" : Integer.toString(card.slotIndex + 1);
          drawSignal(canvas, 4 + i * 23, card.level, slot, card.defaultData);
        }
      }
      statusPaint.setColor(fg);
      statusPaint.setStrokeWidth(1.4f);
      BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
      int percent =
          battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
      float x = getWidth() - 15;
      statusPaint.setStyle(Paint.Style.STROKE);
      canvas.drawRect(x, 15, x + 10, 34, statusPaint);
      statusPaint.setStyle(Paint.Style.FILL);
      canvas.drawRect(x + 3, 12, x + 7, 15, statusPaint);
      if (percent >= 0 && percent <= 100) {
        float height = 15 * percent / 100f;
        canvas.drawRect(x + 2, 32 - height, x + 8, 32, statusPaint);
      }
    }

    private void drawSignal(Canvas canvas, float x, int level, String slot, boolean defaultData) {
      int bars = level < 0 ? 0 : Math.round(level * 7f / 4f);
      statusPaint.setStyle(Paint.Style.FILL);
      for (int i = 0; i < 7; i++) {
        statusPaint.setColor(i < bars ? fg : 0x44ffffff);
        float width = 3 + i * 1.6f;
        canvas.drawRoundRect(x, 23 - i * 3, x + width, 25 - i * 3, 1, 1, statusPaint);
      }
      statusPaint.setColor(fg);
      statusPaint.setTextSize(10);
      statusPaint.setTextAlign(Paint.Align.LEFT);
      if (slot.isEmpty()) {
        statusPaint.setStyle(Paint.Style.STROKE);
        statusPaint.setStrokeWidth(1.4f);
        Path aerial = new Path();
        aerial.moveTo(x + 4, 37);
        aerial.lineTo(x + 4, 29);
        aerial.moveTo(x, 27);
        aerial.lineTo(x + 4, 32);
        aerial.lineTo(x + 8, 27);
        canvas.drawPath(aerial, statusPaint);
      } else {
        canvas.drawText(slot, x + 2, 36, statusPaint);
        if (defaultData) {
          statusPaint.setStrokeWidth(1);
          canvas.drawLine(x + 1, 38, x + 9, 38, statusPaint);
        }
      }
      if (level < 0) {
        statusPaint.setStyle(Paint.Style.FILL);
        canvas.drawText("?", x + 12, 35, statusPaint);
      }
    }
  }

  private final class Icon extends View {
    final String name;
    final boolean caption;
    final Paint paint = new Paint(3);
    final Bitmap suppliedIcon;
    float focus;
    private final SelectionState selectionState = new SelectionState();
    private android.animation.ValueAnimator focusAnimator;

    Icon(String text, boolean label) {
      this(text, label, null);
    }

    Icon(String text, boolean label, Bitmap bitmap) {
      super(MainActivity.this);
      name = text;
      caption = label;
      suppliedIcon = bitmap;
      setContentDescription(text);
      setSoundEffectsEnabled(false);
    }

    void choose(boolean chosen) {
      if (selectionState.isSelected() == chosen) return;
      long generation = selectionState.select(chosen);
      if (focusAnimator != null) {
        focusAnimator.cancel();
        focusAnimator = null;
      }
      // Clear the previous selection synchronously. Only the current icon may animate in.
      if (!chosen) {
        focus = 0;
        invalidate();
        return;
      }
      focusAnimator = android.animation.ValueAnimator.ofFloat(focus, 1);
      focusAnimator.setDuration(120);
      focusAnimator.addUpdateListener(
          animation -> {
            if (selectionState.acceptsAnimation(generation) && isSelected()) {
              focus = (float) animation.getAnimatedValue();
              invalidate();
            }
          });
      focusAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
      selectionState.detach();
      if (focusAnimator != null) {
        focusAnimator.cancel();
        focusAnimator = null;
      }
      animate().cancel();
      super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      float w = getWidth(), h = getHeight();
      float size = caption ? 47 : 36, cy = caption ? 30 : h / 2;
      float highlight = selectionState.highlightProgress(focus);
      float zoom = 1 + focus * .11f;
      canvas.save();
      canvas.scale(zoom, zoom, w / 2, cy);
      Bitmap crop = suppliedIcon != null ? suppliedIcon : iconBitmap(name);
      if (crop != null) {
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(
            crop,
            null,
            new RectF(w / 2 - size / 2, cy - size / 2, w / 2 + size / 2, cy + size / 2),
            paint);
      } else {
        paint.setColor(fg);
        paint.setTextSize(size * .65f);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(glyph(name), w / 2, cy + size * .24f, paint);
      }
      canvas.restore();
      if (caption) {
        paint.setShader(null);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setColor(fg);
        paint.setTextSize(20);
        canvas.drawText(shorten(name, 5), w / 2, 74, paint);
      }
      if (isSelected() && highlight > 0f) {
        paint.setColor(Color.argb((int) (220 * highlight), 235, 255, 255));
        paint.setStrokeWidth(2);
        float underline = (caption ? 32 : 14) * highlight;
        canvas.drawLine(w / 2 - underline, h - 5, w / 2 + underline, h - 5, paint);
      }
    }
  }

  private final HashMap<String, Bitmap> iconCache = new HashMap<>();

  private Bitmap iconBitmap(String name) {
    String style = "auto".equals(iconStyle) ? ThemeIcons.defaultStyleForTheme(theme) : iconStyle;
    String cacheKey = style + ":" + name;
    if (iconCache.containsKey(cacheKey)) return iconCache.get(cacheKey);
    Bitmap bitmap = ThemeIcons.load(this, style, iconFiles.optString(name, name));
    iconCache.put(cacheKey, bitmap);
    return bitmap;
  }

  private String glyph(String name) {
    switch (name) {
      case "信息":
        return "✉";
      case "名片夹":
        return "▣";
      case "日历":
        return "30";
      case "影音工具":
        return "♫";
      case "工具":
        return "⚒";
      case "连接功能":
        return "↔";
      case "游戏":
      case "贪吃蛇":
        return "★";
      case "备忘录":
        return "▤";
      case "浏览器":
        return "◎";
      case "文件管理":
        return "▰";
      case "时钟":
        return "◷";
      case "计算器":
        return "±";
      case "闹钟":
        return "◴";
      case "SIS / Java":
        return "J";
      case "帮助":
        return "?";
      case "相册":
        return "▧";
      case "视频":
        return "▶";
      case "照相":
        return "●";
      default:
        return name.substring(0, 1);
    }
  }

  private final class Shell extends ViewGroup {
    final Paint paint = new Paint(3);
    final PowerButton power = new PowerButton();
    float scale, ox, oy, downX, downY;
    String pressed = "", released = "";
    boolean holding, fired;
    long releaseAt;
    final Runnable hold =
        () -> {
          if (holding && pressed.equals("POWER") && power.fire(SystemClock.uptimeMillis())) {
            fired = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (!powered) startBoot();
            else if (!booting) powerMenu();
            invalidate();
          }
        };

    Shell() {
      super(MainActivity.this);
      setWillNotDraw(false);
      setClipChildren(false);
      setFocusable(true);
      setSoundEffectsEnabled(false);
      setContentDescription("Nokia N-Gage Ultra 机身，长按方向键右侧方形大键开机");
    }

    @Override
    protected void onMeasure(int w, int h) {
      setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
      if (lcd != null)
        lcd.measure(
            MeasureSpec.makeMeasureSpec(352, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(416, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
      scale = Math.min(getWidth() / 851f, getHeight() / 1847f);
      ox = (getWidth() - 851 * scale) / 2;
      oy = (getHeight() - 1847 * scale) / 2;
      if (lcd != null) {
        lcd.layout(0, 0, 352, 416);
        lcd.setPivotX(0);
        lcd.setPivotY(0);
        lcd.setScaleX(612 * scale / 352);
        lcd.setScaleY(808 * scale / 416);
        lcd.setTranslationX(ox + 119 * scale);
        lcd.setTranslationY(oy + 220 * scale);
      }
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      canvas.drawColor(Color.BLACK);
      canvas.save();
      canvas.translate(ox, oy);
      canvas.scale(scale, scale);
      Bitmap image = assets.get("nokia-ultra-body.webp");
      paint.setColor(Color.WHITE);
      canvas.drawBitmap(image, null, new Rect(0, 0, 851, 1847), paint);
      float amount = holding ? 1 : Math.max(0, 1 - (SystemClock.uptimeMillis() - releaseAt) / 180f);
      String key = holding ? pressed : released;
      if (!key.isEmpty() && amount > 0) {
        RectF rect = keyBounds(key, downX, downY);
        canvas.save();
        Path clip = new Path();
        clip.addRoundRect(rect, Math.min(18, rect.width() / 3), 18, Path.Direction.CW);
        canvas.clipPath(clip);
        paint.setColor(Color.WHITE);
        paint.setAlpha(255);
        Rect src = new Rect((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
        RectF dst = new RectF(rect);
        dst.inset(3 * amount, 3 * amount);
        dst.offset(0, 3 * amount);
        canvas.drawBitmap(image, src, dst, paint);
        paint.setColor(Color.argb((int) (90 * amount), 0, 5, 18));
        canvas.drawRoundRect(rect, 18, 18, paint);
        canvas.restore();
        postInvalidateOnAnimation();
      }
      canvas.restore();
    }

    void beginHold(String key, float x, float y) {
      cancelHold();
      pressed = key;
      downX = x;
      downY = y;
      holding = true;
      fired = false;
      playKeySound();
      if (key.equals("POWER")) {
        power.press(SystemClock.uptimeMillis());
        handler.postDelayed(hold, PowerButton.HOLD_MILLIS);
      }
      if (powered
          && !booting
          && overlay == null
          && (nativeRunning || javaRunning)
          && !key.equals("POWER")) {
        runtimeHeld = key;
        runtimeKey(key, true);
        fired = true;
      } else if (powered
          && !booting
          && overlay == null
          && !key.equals("POWER")
          && browserKey(key, true)) {
        browserHeld = key;
        fired = true;
      } else if (powered
          && !booting
          && overlay == null
          && mediaPanel != null
          && !key.equals("POWER")
          && mediaPanel.handleKey(key, true)) {
        mediaHeld = key;
        fired = true;
      }
      performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
      invalidate();
    }

    void cancelHold() {
      if (!mediaHeld.isEmpty()) {
        if (mediaPanel != null) mediaPanel.handleKey(mediaHeld, false);
        mediaHeld = "";
      }
      if (!browserHeld.isEmpty()) {
        browserKey(browserHeld, false);
        browserHeld = "";
      }
      if (!runtimeHeld.isEmpty()) {
        runtimeKey(runtimeHeld, false);
        runtimeHeld = "";
      }
      handler.removeCallbacks(hold);
      power.cancel();
      if (holding) {
        released = pressed;
        releaseAt = SystemClock.uptimeMillis();
      }
      holding = false;
      pressed = "";
      invalidate();
    }

    void endHold(boolean activate) {
      String key = pressed;
      boolean consumed = fired;
      cancelHold();
      if (activate && !consumed) MainActivity.this.key(key);
    }

    void pulse(String key) {
      downX = key.equals("MENU") ? 55 : 425;
      downY = 1190;
      released = key;
      releaseAt = SystemClock.uptimeMillis();
      invalidate();
    }

    void flash() {
      View flash = new View(MainActivity.this);
      flash.setBackgroundColor(Color.WHITE);
      lcd.addView(flash, new FrameLayout.LayoutParams(-1, -1));
      flash.animate().alpha(0).setDuration(240).withEndAction(() -> lcd.removeView(flash)).start();
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
      float x = (e.getX() - ox) / scale, y = (e.getY() - oy) / scale;
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          String key = KeyMap.at(x, y);
          if (key.isEmpty()) return false;
          beginHold(key, x, y);
          return true;
        case MotionEvent.ACTION_MOVE:
          if (holding && !pressed.equals(KeyMap.at(x, y))) cancelHold();
          return true;
        case MotionEvent.ACTION_UP:
          boolean valid = holding && pressed.equals(KeyMap.at(x, y));
          endHold(valid);
          performClick();
          return true;
        case MotionEvent.ACTION_CANCEL:
          cancelHold();
          return true;
        default:
          return holding;
      }
    }

    @Override
    public boolean performClick() {
      super.performClick();
      return true;
    }
  }

  private RectF keyBounds(String key, float x, float y) {
    switch (key) {
      case "POWER":
        return new RectF(355, 1132, 498, 1246);
      case "OK":
        return new RectF(130, 1144, 218, 1232);
      case "UP":
        return new RectF(112, 1066, 236, 1141);
      case "DOWN":
        return new RectF(112, 1235, 236, 1314);
      case "LEFT":
        return new RectF(40, 1140, 128, 1237);
      case "RIGHT":
        return new RectF(220, 1140, 298, 1237);
      case "SOFT_LEFT":
        return new RectF(28, 418, 94, 660);
      case "SOFT_RIGHT":
        return new RectF(760, 419, 821, 538);
      case "END":
        return new RectF(760, 541, 824, 742);
      case "CLEAR":
        return new RectF(760, 747, 826, 880);
      case "MENU":
        return x < 300 ? new RectF(24, 667, 94, 878) : new RectF(565, 1142, 640, 1230);
      case "CAMERA":
        return new RectF(628, 1070, 722, 1154);
      case "PROFILE":
        return new RectF(711, 1142, 794, 1230);
      case "MEDIA":
        return new RectF(632, 1225, 723, 1302);
      default:
        if (key.length() == 1) {
          String keys = "123456789*0#";
          int i = keys.indexOf(key);
          if (i >= 0) {
            int row = i / 3, col = i % 3;
            float[] xs = {95, 309, 538, 752}, ys = {1342, 1444, 1545, 1644, 1746};
            return new RectF(xs[col] + 2, ys[row] + 2, xs[col + 1] - 2, ys[row + 1] - 2);
          }
        }
        return new RectF();
    }
  }
}
