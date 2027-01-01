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
  private MenuNavigationRepeat menuNavigation;
  private boolean menuWindowFocused = true;
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final ExecutorService imageWorker = Executors.newSingleThreadExecutor();
  private final HashMap<String, Bitmap> assets = new HashMap<>();
  private final ArrayDeque<Runnable> history = new ArrayDeque<>();
  private DeviceServices device;
  private CellularStatus cellular;
  private JSONObject iconFiles = new JSONObject();
  private EkaRuntime eka;
  private volatile boolean nativeRunning, javaRunning, nativeClosePending;
  private volatile boolean nativeLaunchReady;
  private volatile long nativeSessionGeneration;
  private volatile long javaSessionGeneration;
  private volatile String javaTaskId = "";
  private FrameLayout guestServiceInputWindow;
  private FrameLayout javaInlineInputWindow;
  private EditText javaInlineInputEditor;
  private final Map<Integer, EditText> javaEditorHandsetKeys = new HashMap<>();
  private final Map<Integer, EditText> javaEditorHardwareKeys = new HashMap<>();
  private FrameLayout nativeInputOverlay;
  private volatile long nativeInputRequestId;
  private Runnable keyboardComplete;
  private volatile boolean javaClosePending;
  private volatile String nativeTaskId = "";
  private boolean nativeAttached;
  private Surface nativeSurface;
  private SisPresentationView nativeTexture;
  // The session owns this view even while its foreground reference is parked in the task list.
  private SisPresentationView nativePresentation;
  private int nativeBufferWidth;
  private int nativeBufferHeight;
  private int nativeBufferRenderScale = 1;
  private final SisTouchInput sisTouchInput = new SisTouchInput();
  private final Runnable nativeRenderBufferRefresh = new Runnable() {
    @Override public void run() {
      if (!nativeAttached || !nativeRunning || !resumed || nativeTexture == null) return;
      updateNativeRenderBuffer();
      handler.postDelayed(this, 250);
    }
  };
  private String runtimeHeld = "";
  private final LinkedHashSet<String> runtimePressedKeys = new LinkedHashSet<>();
  private volatile CountDownLatch nativePermission;
  private volatile boolean nativePermissionGranted;
  private long questionId;

  @Override
  protected boolean isInlineHost() {
    return true;
  }

  @Override
  protected int getInlineScreenBackgroundColor() {
    return top;
  }

  @Override
  protected int getInlineScreenTextColor() {
    return fg;
  }

  @Override
  protected int getInlineScreenAccentColor() {
    return accent;
  }

  private Shell shell;
  private LcdViewportLayout lcd;
  private LcdScreenFilter lcdScreenFilter = LcdScreenFilter.defaults();
  private FrameLayout body, overlay;
  private InputOverlayFormState inputOverlayFormState;
  private final WeakHashMap<View, int[]> overlayPreferredSizes = new WeakHashMap<>();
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
  private int editingDraftIndex = -1;
  private boolean powered, booting, resumed, muted;
  private boolean keyVibration = true;
  private HandsetModel handset = HandsetModel.ULTRA;
  private HandsetGuideView handsetGuide;
  private QdShellView qdShell;
  private final Runnable qdClockTick = new Runnable() {
    @Override public void run() {
      if (qdShell == null || !handset.isQd() || !resumed) return;
      updateQdStatus();
      checkQdInstalledAppsOnDisk();
      handler.postDelayed(this, 1000);
    }
  };
  private int homeShortcutIndex;
  private int theme, index, columns = 1;
  private volatile int pageEpoch;
  // Restoring a retained page must never let a later new page reuse an old callback token.
  private int pageEpochSequence;
  private long shellTaskSequence;
  private final HashMap<String, ShellTaskSnapshot> retainedShellTasks = new HashMap<>();
  private String themeFont = "system";
  private String lcdRotationMode = LcdDisplayPolicy.DEFAULT_MODE;
  private int lcdCornerRadius = LcdAppearancePolicy.DEFAULT_RADIUS;
  private int lcdRotation, lcdSensorRotation;
  private OrientationEventListener lcdOrientationListener;
  private final LcdAutoRotationPolicy lcdAutoRotation = new LcdAutoRotationPolicy();
  private final Runnable lcdRotationCommit = this::commitLcdAutoRotation;
  private Calendar calendarMonth;
  private TextView calendarLunarLabel;
  private long choiceGeneration;
  private int mediaMenuRootIndex;
  private String iconStyle = "auto";
  private NokiaSoundEffects soundEffects;
  private long lastHandsetKeySound = -1000;
  private List<DeviceServices.Row> folderRows, cachedGames;
  private Map<String, Bitmap> cachedGameIcons = Collections.emptyMap();
  private final InstalledCatalogLoadPolicy installedCatalog = new InstalledCatalogLoadPolicy();
  private volatile boolean installedCatalogDestroyed;
  private volatile boolean runtimePackageBusy;
  private String installedCatalogError;
  private Runnable installedCatalogPageRefresh;
  private int installedCatalogPageEpoch;
  private boolean qdDiskCheckPending;
  private long qdLastDiskCheck;
  private String pendingPhoneStorageType;
  private PortableGamesPage pendingPortableStorageOwner;
  private final HashMap<String, String> folderSelections = new HashMap<>();
  private final ArrayList<View> choices = new ArrayList<>();
  private final ArrayList<Runnable> actions = new ArrayList<>();
  private MediaPlayer bootPlayer;
  private TextureView bootTexture;
  private Surface bootSurface;
  private int bootVideoWidth, bootVideoHeight;
  private boolean bootReady, uppercase;
  private MediaPlayerPanel mediaPanel;
  private MediaLibrary mediaLibrary;
  private List<MediaPlayerPanel.Track> activeMediaTracks = Collections.emptyList();
  private boolean pendingMediaVideo, ttpodScreen;
  // Temporary display override belongs to the current media page, never the handset preference.
  private boolean mediaWindowFullscreen;
  private int mediaPreviousLcdRotation = -1;
  private int mediaPreviousOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
  private String mediaHeld = "";
  private FlashPanel flashPlayer;
  private TtpodOnlinePage onlineMusicPage;
  private ThemeBackdrop themeBackdrop;
  private String backdropKey = "", wallpaperError = "";
  private int wallpaperImportGeneration;
  private static final int WALLPAPER_IMAGE = 6030, WALLPAPER_VIDEO = 6031;
  private static final int MEDIA_FILES = 6032, MEDIA_PERMISSION = 6033, SOUND_FILE = 6034;
  private static final int CALL_BACKGROUND_IMAGE = 6035, THEME_FONT_FILE = 6036;
  private static final int
      MRP_RESOURCE_DIRECTORY = 6037,
      PHONE_STORAGE_ACCESS = 6038,
      INSTALL_PACKAGE_DOCUMENT = 6039;
  private Bitmap callBackgroundBitmap;
  private CameraPanel camera;
  private MediaRecorder recorder;
  private BrowserPanel browser;
  private String browserHeld = "";
  private final LinkedHashMap<String, TaskSession> taskSessions = new LinkedHashMap<>();
  private final HashMap<String, View> retainedTaskViews = new HashMap<>();
  private final HashMap<String, Bitmap> retainedTaskIcons = new HashMap<>();
  private final HashMap<String, Boolean> retainedBrowserFullscreen = new HashMap<>();
  private final HashMap<String, Integer> retainedBrowserRotation = new HashMap<>();
  private int browserPreviousLcdRotation = -1;
  private String activeTaskId = "";
  private boolean taskSwitcherOpen;
  private int taskSwitcherIndex;
  private final ArrayList<TaskSession> taskSwitcherSnapshot = new ArrayList<>();
  private FrameLayout javaViewport;
  private PortableGamesPage portableGames;
  private int portableLcdRotation = -1;
  private long portableTapSerial;
  private String gameLayoutId = "", loadedGameLayoutKey = "";
  private boolean gameControls, gameLayoutVisible;
  private int gameSourceWidth = 360, gameSourceHeight = 640;
  private int homePage700;
  private String javaOrientationHint = "";
  private BrickGameView brickGame;
  private String brickHeld = "";
  private long brickTapSerial;
  private final Map<String, Integer> brickPressedKeys = new LinkedHashMap<>();
  private EditText editing;
  private LinearLayout keyboard;
  private final ArrayList<EditText> formFields = new ArrayList<>();
  private View formSelection;
  private boolean calculatorKeyboard;
  private DirectionAction pageDirection;
  private String inputMode = "123";
  private volatile OfflinePinyinEngine.Dictionary pinyinDictionary;
  private OfflinePinyinEngine pinyin;
  private boolean pinyinLoading;
  private String pinyinError = "";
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
    "信息", "名片夹", "日历", "影音工具", "工具", "连接功能", "游戏", "小型主机", "冒泡社区", "韩版模拟器", "砖块模拟器", "备忘录", "浏览器", "文件管理", "帮助"
  };
  private final String[] tools = {
    "程序管理", "存储卡", "传送", "情景模式", "设置", "主题模式", "目录", "单键拨号", "向导", "定位", "导航仪", "标记", "计算器", "闹钟"
  };
  private final String[] connections = {
    "蓝牙", "红外", "数据线", "调制解调", "连接管理", "设备管理", "网络电话", "PTT", "聊天室", "同步处理"
  };
  private final String[] multimedia = {"多媒体", "RealPlyr.", "播放器", "录音器", "服务", "Flash播..."};
  private final String[] e71Shortcuts = {"信息", "浏览器", "定位", "备忘录", "网络电话", "同步处理"};
  private final String[] e71Multimedia = {
    "录音器", "播放器", "音乐商店", "播客",
    "照相摄像", "多媒体", "RealPlayer", "三维铃声",
    "Flash播放", "收音机", "互联网收音机", "在线共享"
  };
  private final String[] shortcuts = {"日历", "时钟", "浏览器", "信息", "蓝牙", "播放器"};

  private boolean isV5Handset() {
    return isV5Handset(handset);
  }

  private boolean isV5Handset(HandsetModel model) {
    return BuildConfig.DEVICE_EDITION.equals("v5")
        && (model == HandsetModel.NOKIA_700 || model == HandsetModel.N97);
  }

  private float handsetTextScale() {
    return handset != null && handset.isE71() ? E71Layout.textScale(lcdContentWidth()) : 1f;
  }

  private int handsetTextPx(float base) {
    return Math.round(base * handsetTextScale());
  }

  private int handsetHeightPx(int compact, int standard) {
    return handset.isE71() ? E71Layout.heightPx(lcdContentHeight(), compact) : standard;
  }

  private void fitE71Band(TextView text, float fraction) {
    if (text instanceof E71Label) ((E71Label) text).fitBand(fraction, null);
  }

  private EkaRuntime.Profile runtimeProfile(HandsetModel model) {
    if (isV5Handset(model)) return EkaRuntime.Profile.NOKIA_700;
    if (model.isE71()) return EkaRuntime.Profile.NOKIA_E72I;
    return model.isQd() ? EkaRuntime.Profile.NGAGE_QD : EkaRuntime.Profile.NOKIA_5320;
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    preloadPinyinDictionary();
    enterImmersiveMode();
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    theme = getPreferences(0).getInt("theme", 0);
    lcdRotationMode =
        LcdDisplayPolicy.normalizeMode(getPreferences(0).getString("lcd-rotation", LcdDisplayPolicy.DEFAULT_MODE));
    lcdRotation = LcdDisplayPolicy.rotation(lcdRotationMode, 0);
    lcdCornerRadius = LcdAppearancePolicy.normalizeRadius(
        getPreferences(0).getInt("lcd-corner-radius", LcdAppearancePolicy.DEFAULT_RADIUS));
    themeFont = ThemeTypography.normalizeKey(getPreferences(0).getString("theme_font", "system"));
    muted = getPreferences(0).getBoolean("muted", false);
    keyVibration = getPreferences(0).getBoolean("key-vibration", true);
    boolean v5Edition = BuildConfig.DEVICE_EDITION.equals("v5");
    String savedHandset = getPreferences(0).getString("handset-model", v5Edition ? "n97" : "ultra");
    handset = HandsetModel.restore(savedHandset, v5Edition);
    homePage700 = Math.max(0, getPreferences(0).getInt("belle-home-page", 0));
    iconStyle = getPreferences(0).getString("icon-style", "auto");
    soundEffects = new NokiaSoundEffects(this);
    soundEffects.setMuted(muted);
    applyColors();
    loadAssets();
    device = new DeviceServices(this, this);
    mediaLibrary = new MediaLibrary(this);
    cellular = new CellularStatus(this, this::refreshCellularHeader);
    eka = new EkaRuntime(this, runtimeProfile(handset));
    applyHandsetOrientation();
    com.github.eka2l1.emu.EmulatorCamera.setActivity(this);
    com.github.eka2l1.emu.EmulatorLocation.setActivity(this);
    bindNativeHost();
    shell = new Shell();
    lcd = new LcdViewportLayout(this);
    lcdScreenFilter = loadLcdScreenFilter();
    lcd.setScreenFilter(lcdScreenFilter);
    LcdRuntimeColorBridge.apply(lcdScreenFilter);
    lcd.setBackgroundColor(Color.BLACK);
    lcd.setClipToOutline(true);
    lcd.setOutlineProvider(
        new ViewOutlineProvider() {
          public void getOutline(View v, Outline o) {
            o.setRoundRect(0, 0, v.getWidth(), v.getHeight(),
                LcdAppearancePolicy.radiusForBounds(lcdCornerRadius, v.getWidth(), v.getHeight()));
          }
        });
    shell.addView(lcd);
    setContentView(shell);
    lcdOrientationListener =
        new OrientationEventListener(this) {
          @Override
          public void onOrientationChanged(int orientation) {
            if (!resumed || !usesLcdSensor()) return;
            lcdSensorRotation = lcdAutoRotation.update(orientation, SystemClock.elapsedRealtime());
            setLcdRotation(LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation));
            scheduleLcdAutoRotation();
          }
        };
    UltraCallService.changed = () -> runOnUiThread(this::refreshCallPageIfVisible);
    UltraCallService.audioChanged = () -> runOnUiThread(this::refreshCallPageIfVisible);
    handleIntent(getIntent());
    if (!powered && !getPreferences(0).getBoolean("handset-guide-seen", false)) showHandsetGuide();
    requestInstalledAppsRefresh();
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
    menuWindowFocused = hasFocus;
    if (!hasFocus) {
      cancelMenuNavigation();
      if (shell != null) shell.cancelHold();
    }
    if (hasFocus) {
      enterImmersiveMode();
      restoreLcdGeometry();
    }
  }

  private void loadAssets() {
    HandsetModel[] available = HandsetModel.forEdition(BuildConfig.DEVICE_EDITION.equals("v5"));
    for (HandsetModel model : available) {
      String name = model.assetName;
      try (InputStream in = getAssets().open("images/" + name)) {
        Bitmap image = BitmapFactory.decodeStream(in);
        if (image == null) throw new IOException("无法解码 " + name);
        assets.put(name, image);
      } catch (IOException e) {
        throw new IllegalStateException("无法读取机身图片", e);
      }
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
    resetLcdAutoRotation();
    if (lcdOrientationListener != null
        && lcdOrientationListener.canDetectOrientation()
        && usesLcdSensor()) lcdOrientationListener.enable();
    restoreLcdGeometry();
    cellular.start();
    if (qdShell != null) {
      handler.removeCallbacks(qdClockTick);
      handler.post(qdClockTick);
    }
    soundEffects.onResume();
    if (mrpGame != null && overlay == null) mrpGame.onHostResume();
    if (portableGames != null) { portableGames.onHostResume(); portableGames.setOverlayPaused(overlay != null); }
    if (brickGame != null && overlay == null) brickGame.onHostResume();
    if (browser != null) browser.onResume();
    if (flashPlayer != null) flashPlayer.onResume();
    if (mediaPanel != null) mediaPanel.onResume();
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values())
      if (snapshot.media != null && !snapshot.media.isVideoMode()) snapshot.media.onResume();
    updateBackdropPlayback();
    if (camera != null) camera.resume();
    if (powered
        && !booting
        && !nativeRunning
        && !javaRunning
        && overlay == null
        && "游戏".equals(pageName)) runtimeManager();
    attachNativeSurface();
    if (pendingPhoneStorageType != null && PhoneStorage.isGranted(this)) finishPhoneStorageAccess();
    if (booting && bootReady && bootPlayer != null)
      try {
        bootPlayer.start();
      } catch (IllegalStateException ignored) {
      }
  }

  @Override
  public void onPause() {
    saveLcdScreenFilter();
    resumed = false;
    if (lcdOrientationListener != null) lcdOrientationListener.disable();
    resetLcdAutoRotation();
    if (themeBackdrop != null) themeBackdrop.pause();
    cellular.stop();
    soundEffects.onPause();
    if (portableGames != null) portableGames.onHostPause();
    shell.cancelHold();
    releaseMrpInput();
    if (mrpGame != null) mrpGame.onHostPause();
    releaseBrickInput();
    if (brickGame != null) brickGame.onHostPause();
    if (browser != null) browser.onPause();
    if (flashPlayer != null) flashPlayer.onPause();
    detachNativeSurface();
    if (camera != null) camera.close();
    if (recorder != null) stopRecording();
    pauseMedia();
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values()) snapshot.pauseForActivity();
    if (bootPlayer != null && bootReady)
      try {
        bootPlayer.pause();
      } catch (IllegalStateException ignored) {
      }
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    installedCatalogDestroyed = true;
    installedCatalog.destroy();
    installedCatalogPageRefresh = null;
    UltraCallService.changed = null;
    UltraCallService.audioChanged = null;
    if (lcdOrientationListener != null) lcdOrientationListener.disable();
    resetLcdAutoRotation();
    // An Activity can be recreated while its foreground audio service keeps playing.
    if (mediaPanel != null) mediaPanel.detachForHostDestroy();
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values())
      if (snapshot.media != null) snapshot.media.detachForHostDestroy();
    discardTaskSessions();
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
    imageWorker.shutdown();
    super.onDestroy();
  }

  @Override
  public void onRequestPermissionsResult(int req, String[] p, int[] result) {
    super.onRequestPermissionsResult(req, p, result);
    if (req == PHONE_STORAGE_ACCESS) {
      finishPhoneStorageAccess();
      return;
    }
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
    if (req == PHONE_STORAGE_ACCESS) {
      finishPhoneStorageAccess();
      return;
    }
    if (browser != null && browser.onActivityResult(req, result, data)) return;
    if (req == INSTALL_PACKAGE_DOCUMENT) {
      Uri uri = result == RESULT_OK ? InstallDocumentPicker.selectedUri(data) : null;
      if (uri != null) {
        String name = queryDisplayName(uri);
        if (isInstallPackageName(name))
          installPackage(new DeviceServices.Row(name, "手机文件管理器所选安装文件", uri.toString()));
        else notice("文件类型不支持", "请选择 SIS / SISX / JAR / JAD / N-Gage / ZIP 安装包。");
      } else if (result == RESULT_OK) {
        notice("选择安装包失败", "文件管理器没有返回可读取的文件，请重新选择。");
      }
      // The returned, temporary read grant is enough for immediate streaming.
      // Do not retain a broad or unreturned grant across future app sessions.
      enterImmersiveMode();
      return;
    }
    if (req == MRP_RESOURCE_DIRECTORY) {
      String appId = pendingMrpResourceId;
      pendingMrpResourceId = "";
      if (result == RESULT_OK && data != null && data.getData() != null && !appId.isEmpty())
        importMrpResourceDirectory(appId, data.getData());
      enterImmersiveMode();
      return;
    }
    if (req == CALL_BACKGROUND_IMAGE || req == THEME_FONT_FILE) {
      if (result == RESULT_OK && data != null && data.getData() != null)
        importAppearanceFile(data.getData(), req == THEME_FONT_FILE);
      enterImmersiveMode();
      return;
    }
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
      if (portableGames != null) portableGames.refreshExternalStorage();
      else if (powered && !booting && currentPage != null) currentPage.run();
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
    } else if (portableGames != null) portableGames.refreshExternalStorage();
    else if (currentPage != null) currentPage.run();
  }

  @Override
  public void onNotice(String t, String m) {
    handler.post(() -> notice(t, m));
  }

  private int belleColor(String role, int fallback) {
    return getPreferences(0).getInt("belle-color:" + role, fallback);
  }

  private void applyColors() {
    if (isV5Handset()) {
      top = bottom = belleColor("background", 0xff10191d);
      accent = belleColor("accent", 0xff35a9cb);
      ink = fg = belleColor("text", Color.WHITE);
      refreshInlineScreenStyle();
      return;
    }
    if (handset.isQd()) {
      top = 0xffdcd8ef; bottom = 0xffc8c2df; accent = 0xffe8e4f6;
      ink = fg = 0xff30263e;
      refreshInlineScreenStyle();
      return;
    }
    theme = ShellThemes.normalizeIndex(theme);
    top = ShellThemes.top(theme);
    bottom = ShellThemes.bottom(theme);
    accent = ShellThemes.accent(theme);
    ink = ShellThemes.ink(theme);
    fg = ShellThemes.foreground(theme);
    refreshInlineScreenStyle();
  }

  private Drawable themeBackground() {
    if (handset.isQd()) return gradient(0xffe8e4f6, 0xffc8c2df);
    String path = ShellThemes.backgroundAsset(theme);
    if (!path.isEmpty()) {
      Bitmap image = assets.get(path);
      if (image == null) {
        try (InputStream in = getAssets().open(path)) {
          image = BitmapFactory.decodeStream(in);
          if (image != null) assets.put(path, image);
        } catch (IOException ignored) {
        }
      }
      if (image != null) {
        BitmapDrawable drawable = new BitmapDrawable(getResources(), image);
        drawable.setGravity(Gravity.FILL);
        return drawable;
      }
    }
    return gradient(top, bottom);
  }

  private GradientDrawable gradient(int first, int last) {
    return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {first, last});
  }

  private TextView label(String text, int size, int color) {
    TextView v = handset.isE71() ? new E71Label(this) : new TextView(this);
    v.setText(text);
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetTextPx(size));
    v.setTextColor(color);
    v.setGravity(Gravity.CENTER_VERTICAL);
    v.setFontFeatureSettings("kern");
    v.setIncludeFontPadding(!handset.isE71());
    v.setSoundEffectsEnabled(false);
    v.setTypeface(ThemeTypography.load(this, themeFont));
    return v;
  }

  private LinearLayout vertical() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private void releaseBootPlayer() {
    bootReady = false;
    MediaPlayer player = bootPlayer;
    bootPlayer = null;
    if (player != null) player.release();
    if (bootSurface != null) {
      bootSurface.release();
      bootSurface = null;
    }
  }

  private void releaseBoot() {
    bootTexture = null;
    bootVideoWidth = bootVideoHeight = 0;
    releaseBootPlayer();
  }

  private void fitBootVideo() {
    TextureView texture = bootTexture;
    if (texture == null || bootVideoWidth < 1 || bootVideoHeight < 1) return;
    int width = texture.getWidth(), height = texture.getHeight();
    if (width < 1 || height < 1) return;
    int[] fit = SisPresentationMath.fitViewport(width, height, bootVideoWidth, bootVideoHeight,
        lcd.getScaleX(), lcd.getScaleY());
    android.graphics.Matrix transform = new android.graphics.Matrix();
    transform.setScale((float) fit[2] / width, (float) fit[3] / height, width * .5f, height * .5f);
    texture.setTransform(transform);
  }

  private void pauseMedia() {
    if (mediaPanel != null) mediaPanel.onPause();
  }

  /** A page owns its exact widgets, callbacks, navigation trail and native resources. */
  private final class ShellTaskSnapshot {
    final LinearLayout savedPage = page;
    final FrameLayout savedBody = body;
    final TextView savedTitle = title, savedLeft = left, savedRight = right;
    final String name = pageName;
    final int epoch = pageEpoch, savedIndex = index, savedColumns = columns;
    final long savedChoiceGeneration = choiceGeneration;
    final Runnable redraw = currentPage, savedLeftAction = leftAction, savedRightAction = rightAction,
        savedAccept = acceptAction, savedOption = optionAction, savedKeyboardComplete = keyboardComplete;
    final DirectionAction direction = pageDirection;
    final ArrayList<View> savedChoices = new ArrayList<>(choices);
    final ArrayList<Runnable> savedActions = new ArrayList<>(actions);
    final ArrayDeque<Runnable> trail = new ArrayDeque<>(history);
    final ArrayList<EditText> fields = new ArrayList<>(formFields);
    final EditText editor = editing;
    final LinearLayout savedKeyboard = keyboard;
    final View selection = formSelection;
    final OfflinePinyinEngine savedPinyin = pinyin;
    final String savedInputMode = inputMode, savedDial = dial, savedAddress = messageAddress,
        savedFilter = filter, savedMrpId = mrpAppId;
    final boolean savedCalculator = calculatorKeyboard, savedUppercase = uppercase,
        savedTtpod = ttpodScreen, savedPendingVideo = pendingMediaVideo;
    final int savedDraftIndex = editingDraftIndex, savedMediaMenuIndex = mediaMenuRootIndex;
    final Calendar savedMonth = calendarMonth;
    final TextView savedLunar = calendarLunarLabel;
    final List<DeviceServices.Row> rows = folderRows;
    final MediaPlayerPanel media = mediaPanel;
    final FlashPanel flash = flashPlayer;
    final TtpodOnlinePage online = onlineMusicPage;
    final List<MediaPlayerPanel.Track> tracks = activeMediaTracks;
    final CameraPanel savedCamera = camera;
    MediaRecorder savedRecorder = recorder;
    final BrickGameView brick = brickGame;
    final MrpGameView mrp = mrpGame;
    final PortableGamesPage portable = portableGames;
    final int savedPortableHostRotation = portableLcdRotation, savedPortableRotation = lcdRotation;
    final String savedGameLayoutId = gameLayoutId;
    final int savedGameWidth = gameSourceWidth, savedGameHeight = gameSourceHeight;
    final boolean savedGameControls = gameControls, savedGameVisible = gameLayoutVisible;
    final SnakeView snake = snakeView;
    final MaopaoCommunityView community = maopaoCommunity;
    final Runnable savedMediaMenu = mediaMenuRoot, catalogRefresh = installedCatalogPageRefresh;
    final int catalogEpoch = installedCatalogPageEpoch;
    final ArrayList<Runnable> pendingMrpUi = new ArrayList<>();
    final ArrayList<Runnable> pendingPageResults = new ArrayList<>();
    boolean destroyed, catalogRefreshPending;

    void park() {
      if (shell != null) shell.cancelHold();
      releaseMrpInput();
      releaseBrickInput();
      if (mrp != null) mrp.onHostPause();
      if (portable != null) portable.onHostPause();
      if (brick != null) brick.onHostPause();
      if (media != null && !mediaHeld.isEmpty()) media.handleKey(mediaHeld, false);
      mediaHeld = "";
      // Music is owned by its media service; visual runtimes pause when parked.
      if (media != null) media.onPause();
      if (flash != null) flash.pauseForTaskSwitch();
      resetMediaDisplay();
      flashPlayer = null;
      onlineMusicPage = null;
      if (savedCamera != null) savedCamera.close();
      if (savedPage != null && savedPage.getParent() instanceof ViewGroup)
        ((ViewGroup) savedPage.getParent()).removeView(savedPage);
      mediaPanel = null;
      activeMediaTracks = Collections.emptyList();
      camera = null;
      recorder = null;
      brickGame = null;
      mrpGame = null;
      mrpAppId = "";
      portableGames = null;
      if (portableLcdRotation >= 0) { lcdRotation = portableLcdRotation; portableLcdRotation = -1; restoreLcdGeometry(); }
      snakeView = null;
      maopaoCommunity = null;
    }

    void restore() {
      page = savedPage; body = savedBody; title = savedTitle; left = savedLeft; right = savedRight;
      pageName = name; pageEpoch = epoch; index = savedIndex; columns = savedColumns;
      choiceGeneration = savedChoiceGeneration;
      currentPage = redraw; leftAction = savedLeftAction; rightAction = savedRightAction;
      acceptAction = savedAccept; optionAction = savedOption; pageDirection = direction;
      choices.clear(); choices.addAll(savedChoices); actions.clear(); actions.addAll(savedActions);
      history.clear(); history.addAll(trail);
      formFields.clear(); formFields.addAll(fields); editing = editor; keyboard = savedKeyboard;
      keyboardComplete = savedKeyboardComplete; formSelection = selection; pinyin = savedPinyin;
      inputMode = savedInputMode; calculatorKeyboard = savedCalculator; uppercase = savedUppercase;
      dial = savedDial; messageAddress = savedAddress; filter = savedFilter; editingDraftIndex = savedDraftIndex;
      ttpodScreen = savedTtpod; pendingMediaVideo = savedPendingVideo;
      calendarMonth = savedMonth; calendarLunarLabel = savedLunar; folderRows = rows;
      mediaPanel = media; flashPlayer = flash; onlineMusicPage = online;
      activeMediaTracks = tracks; camera = savedCamera; recorder = savedRecorder;
      brickGame = brick; mrpGame = mrp; mrpAppId = savedMrpId;
      portableGames = portable; portableLcdRotation = savedPortableHostRotation;
      if (portable != null) { lcdRotation = savedPortableRotation; restoreLcdGeometry(); }
      gameLayoutId = savedGameLayoutId;
      gameSourceWidth = savedGameWidth;
      gameSourceHeight = savedGameHeight;
      gameControls = savedGameControls;
      gameLayoutVisible = savedGameVisible;
      loadedGameLayoutKey = "";
      updateLcdSensorListener();
      if (savedGameVisible) {
        applyGameOrientation();
        loadGameLayout(false);
      }
      snakeView = snake; maopaoCommunity = community;
      mediaMenuRoot = savedMediaMenu; mediaMenuRootIndex = savedMediaMenuIndex;
      installedCatalogPageRefresh = catalogRefresh; installedCatalogPageEpoch = catalogEpoch;
      lastDigit = ""; lastTap = 0;
      lcd.addView(page, new FrameLayout.LayoutParams(-1, -1));
      if (resumed) {
        if (media != null) media.onResume();
        if (flash != null) flash.resumeFromTaskSwitch();
        if (savedCamera != null) savedCamera.resume();
        if (mrp != null) mrp.onHostResume();
        if (portable != null) portable.onHostResume();
        if (brick != null) brick.onHostResume();
      }
      if (editor != null) editor.requestFocus();
      else if (selection != null) selection.requestFocusFromTouch();
      else if (index >= 0 && index < choices.size()) choices.get(index).requestFocusFromTouch();
      page.invalidate();
      ArrayList<Runnable> pending = new ArrayList<>(pendingMrpUi);
      pendingMrpUi.clear();
      for (Runnable action : pending) handler.post(action);
      ArrayList<Runnable> results = new ArrayList<>(pendingPageResults);
      pendingPageResults.clear();
      for (Runnable action : results) deliverPageResult(epoch, action);
      if (catalogRefreshPending && catalogRefresh != null && catalogEpoch == epoch)
        deliverPageResult(epoch, catalogRefresh);
    }

    void pauseForActivity() {
      if (portable != null) portable.onHostPause();
      if (media != null) media.onPause();
      if (flash != null) flash.onPause();
      if (savedCamera != null) savedCamera.close();
      if (savedRecorder != null) {
        try { savedRecorder.stop(); } catch (RuntimeException ignored) {}
        savedRecorder.release(); savedRecorder = null;
        if (savedLeft != null) savedLeft.setText("开始");
      }
    }

    void destroy() {
      if (destroyed) return;
      destroyed = true;
      pendingMrpUi.clear();
      pendingPageResults.clear();
      if (media != null) media.destroy();
      if (flash != null) flash.destroy();
      if (online != null) online.destroy();
      if (savedCamera != null) savedCamera.close();
      if (mrp != null) mrp.release();
      if (portable != null) portable.destroy();
      if (brick != null) brick.release();
      if (savedRecorder != null) {
        try { savedRecorder.stop(); } catch (RuntimeException ignored) {}
        savedRecorder.release(); savedRecorder = null;
      }
      if (savedPage != null && savedPage.getParent() instanceof ViewGroup)
        ((ViewGroup) savedPage.getParent()).removeView(savedPage);
    }
  }

  private void retainShellPageForEnd() {
    if (page == null || "待机".equals(pageName) || qdShell != null) return;
    TaskSession active = taskSessions.get(activeTaskId);
    if (active != null && active.kind != TaskSession.Kind.SHELL) return;
    if (active == null) registerTask("shell:" + (++shellTaskSequence), TaskSession.Kind.SHELL,
        pageName, taskIcon(pageName, pageName));
    parkActiveTask();
  }

  private boolean deliverPageResult(int epoch, Runnable action) {
    if (!powered || isFinishing() || isDestroyed()) return false;
    if (pageEpoch == epoch) {
      action.run();
      return true;
    }
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values()) {
      if (snapshot.epoch == epoch && !snapshot.destroyed) {
        snapshot.pendingPageResults.add(action);
        return true;
      }
    }
    return false;
  }

  private boolean resumeRetainedShellResource(String kind) {
    for (Map.Entry<String, ShellTaskSnapshot> entry : retainedShellTasks.entrySet()) {
      ShellTaskSnapshot snapshot = entry.getValue();
      boolean matches = ("music".equals(kind) && snapshot.media != null && !snapshot.media.isVideoMode())
          || ("video".equals(kind) && snapshot.media != null && snapshot.media.isVideoMode())
          || ("flash".equals(kind) && snapshot.flash != null)
          || ("camera".equals(kind) && snapshot.savedCamera != null)
          || ("recorder".equals(kind) && "录音器".equals(snapshot.name))
          || ("brick".equals(kind) && snapshot.brick != null)
          || ("snake".equals(kind) && snapshot.snake != null)
          || ("mrp".equals(kind) && snapshot.mrp != null)
          || (snapshot.portable != null && snapshot.portable.resourceKind().equals(kind));
      if (matches) {
        switchToTask(entry.getKey());
        return true;
      }
    }
    return false;
  }

  private ShellTaskSnapshot retainedMrpOwner(MrpGameView owner) {
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values())
      if (snapshot.mrp == owner && !snapshot.destroyed) return snapshot;
    return null;
  }

  private void finishRetainedMrp(MrpGameView owner) {
    String id = null;
    for (Map.Entry<String, ShellTaskSnapshot> entry : retainedShellTasks.entrySet())
      if (entry.getValue().mrp == owner) { id = entry.getKey(); break; }
    if (id != null) finishTask(id);
  }

  private void deferRetainedMrpUi(MrpGameView owner, Runnable action) {
    ShellTaskSnapshot snapshot = retainedMrpOwner(owner);
    if (snapshot != null) snapshot.pendingMrpUi.add(action);
  }

  /** END always belongs to the handset, before overlays or guest key maps. */
  private void endToStandby() {
    if (handsetGuide != null) handsetGuide.closeGuide();
    if (UltraCallService.active != null) {
      UltraCallService.active.disconnect();
      return;
    }
    // Closing an editor first restores the page's own input state before taking its snapshot.
    dismissOverlay();
    retainShellPageForEnd();
    home();
  }

  private boolean hasLiveRuntimeTask() {
    for (TaskSession session : taskSessions.values())
      if (session.isLive() && session.isRuntime()) return true;
    return false;
  }

  private TaskSession taskSession(String id) {
    return id == null ? null : taskSessions.get(id);
  }

  private void registerTask(String id, TaskSession.Kind kind, String name, Bitmap icon) {
    TaskSession session = taskSessions.get(id);
    if (session == null || !session.isLive()) {
      session = new TaskSession(id, kind, name);
      taskSessions.put(id, session);
    } else {
      session.foreground();
      session.updateTitle(name);
    }
    if (icon != null && !icon.isRecycled()) retainedTaskIcons.put(id, icon);
    activeTaskId = id;
    applyEffectiveLcdScreenFilter();
  }

  private void finishTask(String id) {
    TaskSession session = taskSessions.remove(id);
    if (session != null) session.finish();
    retainedTaskViews.remove(id);
    retainedTaskIcons.remove(id);
    retainedBrowserFullscreen.remove(id);
    retainedBrowserRotation.remove(id);
    ShellTaskSnapshot snapshot = retainedShellTasks.remove(id);
    if (snapshot != null) snapshot.destroy();
    if (id != null && id.equals(activeTaskId)) activeTaskId = "";
    applyEffectiveLcdScreenFilter();
  }

  /** Keep the real host/view object alive while the ordinary LCD page is replaced. */
  private void parkActiveTask() {
    if (activeTaskId.isEmpty()) return;
    if (javaRunning && activeTaskId.equals(javaTaskId)) setGuestEditorImeEnabled(false);
    TaskSession session = taskSessions.get(activeTaskId);
    if (session == null || !session.isLive()) {
      activeTaskId = "";
      return;
    }
    String id = activeTaskId;
    if (shell != null) shell.cancelHold();
    if (session.kind == TaskSession.Kind.SHELL) {
      ShellTaskSnapshot snapshot = new ShellTaskSnapshot();
      retainedShellTasks.put(id, snapshot);
      snapshot.park();
    } else if (session.kind == TaskSession.Kind.BROWSER && browser != null) {
      browser.releaseInputForOverlay();
      browserHeld = "";
      if (browserPreviousLcdRotation >= 0) retainedBrowserRotation.put(id, lcdRotation);
      else retainedBrowserRotation.remove(id);
      browser.pauseForTaskSwitch();
      setBrowserImeEnabled(false);
      if (browser.getParent() instanceof ViewGroup)
        ((ViewGroup) browser.getParent()).removeView(browser);
      retainedTaskViews.put(id, browser);
      browser = null;
      browserLastFocus = null;
    } else if (session.kind == TaskSession.Kind.SYMBIAN && nativeTexture != null) {
      releaseRuntimeInput();
      if (nativeTexture.getParent() instanceof ViewGroup)
        ((ViewGroup) nativeTexture.getParent()).removeView(nativeTexture);
      retainedTaskViews.put(id, nativeTexture);
      nativeTexture = null;
    } else if (session.kind == TaskSession.Kind.JAVA && javaViewport != null) {
      releaseRuntimeInput();
      if (javaViewport.getParent() instanceof ViewGroup)
        ((ViewGroup) javaViewport.getParent()).removeView(javaViewport);
      retainedTaskViews.put(id, javaViewport);
      javaViewport = null;
    }
    session.background();
    activeTaskId = "";
    applyEffectiveLcdScreenFilter();
    updateBackdropPlayback();
  }

  private void discardTaskSessions() {
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values()) snapshot.destroy();
    retainedShellTasks.clear();
    for (TaskSession session : taskSessions.values()) session.finish();
    taskSessions.clear();
    retainedTaskIcons.clear();
    retainedBrowserFullscreen.clear();
    retainedBrowserRotation.clear();
    activeTaskId = "";
    if (browser != null) {
      browser.destroy();
      browser = null;
    }
    for (View view : retainedTaskViews.values())
      if (view instanceof BrowserPanel) ((BrowserPanel) view).destroy();
    retainedTaskViews.clear();
    stopRuntime();
    javaViewport = null;
  }

  private void releaseContent() {
    cancelMenuNavigation();
    // A restored shell snapshot also owns this panel; detach before finishing that snapshot.
    if (mediaPanel != null && !mediaPanel.isVideoMode()) mediaPanel.detachForHostDestroy();
    TaskSession leaving = taskSessions.get(activeTaskId);
    // Ordinary navigation is an exit for a restored built-in page; only END/switch parks it.
    if (leaving != null && leaving.kind == TaskSession.Kind.SHELL) finishTask(activeTaskId);
    parkActiveTask();
    resetMediaDisplay();
    if (onlineMusicPage != null) { onlineMusicPage.destroy(); onlineMusicPage = null; }
    if (flashPlayer != null) { flashPlayer.destroy(); flashPlayer = null; }
    pageEpoch = ++pageEpochSequence;
    handler.removeCallbacks(qdClockTick);
    qdShell = null;
    if (!hasLiveRuntimeTask()) stopRuntime();
    if (portableGames != null) { portableGames.destroy(); portableGames = null; }
    if (portableLcdRotation >= 0) { lcdRotation = portableLcdRotation; portableLcdRotation = -1; restoreLcdGeometry(); }
    snakeView = null;
    if (isV5Handset() && gameLayoutVisible) {
      gameLayoutVisible = false;
      loadedGameLayoutKey = "";
      updateLcdSensorListener();
      lcdRotation = LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation);
      restoreLcdGeometry();
    }
    releaseMrpInput();
    if (mrpGame != null) { mrpGame.release(); mrpGame = null; }
    mrpAppId = "";
    maopaoCommunity = null;
    releaseBrickInput();
    if (brickGame != null) {
      brickGame.release();
      brickGame = null;
    }
    if (camera != null) {
      camera.close();
      camera = null;
    }
    if (mediaPanel != null) {
      if (!mediaHeld.isEmpty()) mediaPanel.handleKey(mediaHeld, false);
      mediaHeld = "";
      if (!mediaPanel.isVideoMode()) mediaPanel.detachForHostDestroy();
      else mediaPanel.destroy();
      mediaPanel = null;
      activeMediaTracks = Collections.emptyList();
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
    keyboardComplete = null;
    pinyin = null;
    formFields.clear();
    formSelection = null;
    pageDirection = null;
  }

  private void ensureNokia700ControlsAttached() {
    if (shell == null || lcd == null || !isV5Handset()) return;
    FramelessView controls = shell.framelessView;
    if (controls.getParent() != lcd) {
      if (controls.getParent() instanceof ViewGroup)
        ((ViewGroup) controls.getParent()).removeView(controls);
      lcd.addView(controls, new FrameLayout.LayoutParams(-1, -1));
    }
    controls.setVisibility(View.VISIBLE);
    controls.bringToFront();
    if (overlay != null) overlay.bringToFront();
  }

  private void base(String name, Runnable redraw) {
    releaseContent();
    dismissOverlay();
    for (int child = lcd.getChildCount() - 1; child >= 0; child--)
      if (lcd.getChildAt(child) != themeBackdrop
          && (shell == null || lcd.getChildAt(child) != shell.framelessView)) lcd.removeViewAt(child);
    choices.clear();
    actions.clear();
    folderRows = null;
    index = 0;
    columns = 1;
    acceptAction = null;
    optionAction = null;
    pageName = name;
    calendarMonth = null;
    calendarLunarLabel = null;
    ttpodScreen = false;
    mediaMenuRoot = null;
    mediaMenuRootIndex = 0;
    pendingMediaMenuParent = null;
    currentPage = redraw;
    page = handset.isE71() ? new E71PageLayout(this) : vertical();
    ensureThemeBackdrop();
    if (themeBackdrop != null) page.setBackgroundColor(Color.TRANSPARENT);
    else if (isV5Handset()) page.setBackgroundColor(top);
    else page.setBackground(themeBackground());
    lcd.addView(page, new FrameLayout.LayoutParams(-1, -1));
    ensureNokia700ControlsAttached();
    updateBackdropPlayback();
    title = new StatusTitle();
    title.setText(name);
    title.setTypeface(ThemeTypography.load(this, themeFont), Typeface.BOLD);
    refreshCellularHeader();
    title.setBackgroundColor(handset.isE71() ? Color.TRANSPARENT : isV5Handset()
        ? Color.argb(180, Color.red(top), Color.green(top), Color.blue(top))
        : handset.isQd() ? 0xffd8d2ed : 0x55001545);
    page.addView(title, new LinearLayout.LayoutParams(-1, isV5Handset() ? 38 : 40));
    body = new FrameLayout(this);
    body.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyGameViewport());
    page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout footer = new LinearLayout(this);
    left = label("选择", 25, ink);
    right = label("返回", 25, ink);
    if (isV5Handset()) {
      left.setTextColor(belleColor("text", Color.WHITE));
      right.setTextColor(belleColor("text", Color.WHITE));
      footer.setBackground(gradient(belleColor("accent", 0xff35a9cb),
          belleColor("background", 0xff10191d)));
    } else if (handset.isE71()) {
      ((E71Label) left).fitBand(.88f, null);
      ((E71Label) right).fitBand(.88f, null);
      left.setTextColor(fg);
      right.setTextColor(fg);
    } else footer.setBackground(gradient(accent, theme < 3 ? bottom : accent));
    left.setPadding(5, 0, 0, 0);
    right.setPadding(0, 0, 5, 0);
    right.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
    footer.addView(left, new LinearLayout.LayoutParams(0, handset.isE71() ? -1 : 40, 1));
    footer.addView(right, new LinearLayout.LayoutParams(0, handset.isE71() ? -1 : 40, 1));
    page.addView(footer, new LinearLayout.LayoutParams(-1, handset.isE71() ? 1 : -2));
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
    // QD draws the whole LCD. Parent alpha fades every glyph and icon into its pale page.
    body.animate().cancel();
    if (handset.isQd()) body.setAlpha(1f);
    else {
      body.setAlpha(.2f);
      body.animate().alpha(1).setDuration(150).start();
    }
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
    if (portableGames != null) { portableGames.back(); return; }
    // Device Back belongs to the foreground application, not the shell's folder trail.
    if (isRuntimeForeground()) { tapRuntime("SOFT_RIGHT"); return; }
    if (mrpGame != null) { mrpCommand("SOFT_RIGHT"); return; }
    if (maopaoCommunity != null && maopaoCommunity.back()) return;
    if (camera != null && camera.handleKey("BACK")) return;
    if (mediaPanel != null && mediaPanel.isVideoMode() && mediaPanel.isFullscreen()) {
      setMediaFullscreen(false);
      return;
    }
    if (mediaWindowFullscreen) {
      if (browser != null && browser.exitFullscreenForBack()) return;
      setMediaFullscreen(false);
      return;
    }
    if (mediaPanel != null && mediaPanel.dismissSettings()) return;
    if (onlineMusicPage != null && onlineMusicPage.dismissSettings()) return;
    if (flashPlayer != null && flashPlayer.onBackPressed()) return;
    if (browser != null && browserPreviousLcdRotation >= 0
        && !Boolean.TRUE.equals(retainedBrowserFullscreen.get("browser"))) {
      resetMediaDisplay();
      return;
    }
    if (browser != null && browser.onBackPressed()) return;
    if (!history.isEmpty()) history.pop().run();
    else home();
  }

  private void openMainMenu() {
    if (handset.isQd()) { history.clear(); qdMainMenu(); return; }
    history.clear();
    if (isV5Handset()) { belleAppMenu(); return; }
    if (handset.isE71()) { e71Menu(); return; }
    // App switching starts a folder trail; returning must not reopen another app.
    menu("主菜单", mainItems);
  }

  private void e71Home() {
    history.clear();
    base("待机", this::e71Home);
    title.setOnClickListener(v -> showCellularDetails());
    E71StandbyLayout content = new E71StandbyLayout(this);
    body.addView(content, new FrameLayout.LayoutParams(-1, -1));
    String clockStyle = getPreferences(0).getString("home-clock-style", "digital");
    HomeClockView clock = new HomeClockView(this, clockStyle, fg, accent);
    clock.setE71Presentation(true);
    clock.setClockTypeface("system".equals(themeFont)
        ? Typeface.create("sans-serif-condensed", Typeface.BOLD)
        : ThemeTypography.load(this, themeFont));
    clock.setContentDescription("主页时钟，点按设置样式");
    clock.setOnClickListener(v -> push(this::homeClockSettings));
    content.place(clock, 5, 12, 57, 42);
    Calendar now = Calendar.getInstance();
    if (getPreferences(0).getBoolean("home-lunar", true)) {
      E71Label lunar = e71Band(lunarShort(now), .73f, null);
      lunar.setGravity(Gravity.CENTER);
      content.place(lunar, 5, 43, 57, 57);
    }
    for (int slot = 0; slot < E71Layout.SHORTCUTS; slot++) {
      final int position = slot;
      String target = homeShortcutKey(slot), caption = homeShortcutTitle(slot);
      Icon icon = new Icon(caption, false, homeShortcutIcon(target, caption));
      icon.setContentDescription("快捷方式 " + (slot + 1) + "：" + caption);
      int x = 71 + slot * 26;
      content.place(icon, x, 12, x + 26, 40);
      addChoice(icon, () -> openHomeShortcut(position));
      icon.setOnLongClickListener(v -> {
        push(() -> shortcutCategories(position));
        return true;
      });
    }
    String today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now.getTime());
    JSONArray entries = events();
    int count = 0;
    for (int i = 0; i < entries.length(); i++)
      if (E71Layout.isAgendaEntry(entries.optString(i), today)) count++;
    ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
    Network active = cm == null ? null : cm.getActiveNetwork();
    NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
    boolean wifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    String[] labels = {"设置电子邮件", "网络电话设置", count == 0 ? "今天无日程" : "今天有 " + count + " 项日程",
        wifi ? "WLAN 已连接" : "WLAN 未连接", "搜索互联网与文件"};
    String[] icons = {"电子邮件设置", "网络电话", "日历", "WLAN 状态", "搜索"};
    Runnable[] open = {this::e71Email, this::network, () -> calendarPage(0), this::network,
        () -> menu("搜索", new String[] {"浏览器", "文件管理"})};
    for (int row = 0; row < labels.length; row++) {
      E71Label item = e71Band(labels[row], .80f, iconBitmap(icons[row]));
      item.setTypeface(item.getTypeface(), Typeface.BOLD);
      int y = 42 + 17 * row;
      content.place(item, 59, y, 233, y + 17);
      Runnable destination = open[row];
      addChoice(item, () -> push(destination));
    }
    pageDirection = direction -> select(E71Layout.moveStandby(index, homeShortcutIndex, direction));
    left.setOnLongClickListener(v -> {
      push(this::homeSettings);
      return true;
    });
    foot("菜单", this::openMainMenu, "照相摄像", () -> push(this::cameraPage));
    select(homeShortcutIndex);
  }

  private E71Label e71Band(String text, float fraction, Bitmap icon) {
    E71Label item = (E71Label) label(text, 18, fg);
    item.fitBand(fraction, icon == null ? null : new BitmapDrawable(getResources(), icon));
    return item;
  }

  private void e71Email() {
    base("电子邮件设置", this::e71Email);
    textPage("E71 外壳未接入邮箱账户。可通过内置浏览器访问网页邮箱，或在手机的邮件应用中添加账户。");
    foot("浏览器", () -> push(this::address), "返回", this::back);
  }

  private void e71Menu() {
    requestInstalledAppsRefresh();
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (String item : mainItems) rows.add(new DeviceServices.Row(item, "", item));
    folder("功能表", rows, Collections.emptyMap(), row -> push(() -> launch(row.key)));
  }

  private void home() {
    if (handset.isE71()) { e71Home(); return; }
    if (handset.isQd()) { history.clear(); qdStandby(); return; }
    if (isV5Handset()) { home700(); return; }
    history.clear();
    base("待机", this::home);
    refreshCellularHeader();
    title.setOnClickListener(v -> showCellularDetails());
    if (!getPreferences(0).getBoolean("dual-sim-permission-asked", false))
      handler.post(
          () -> {
            if (resumed && powered && !booting && "待机".equals(pageName)) requestCellularAccess();
          });
    ScrollView homeScroll = new ScrollView(this);
    homeScroll.setFillViewport(true);
    LinearLayout content = vertical();
    homeScroll.addView(content);
    body.addView(homeScroll, new FrameLayout.LayoutParams(-1, -1));
    String clockStyle = getPreferences(0).getString("home-clock-style", "digital");
    HomeClockView time = new HomeClockView(this, clockStyle, fg, accent);
    time.setDigitalTextSize(handset.isE71() ? 84 : 42);
    time.setPresentationScale(1f);
    time.setClockTypeface(ThemeTypography.load(this, themeFont));
    time.setContentDescription("主页时钟，点按设置样式");
    time.setOnClickListener(v -> push(this::homeClockSettings));
    content.addView(
        time, new LinearLayout.LayoutParams(-1,
            "digital".equals(clockStyle) ? (handset.isE71() ? 114 : 57) : (handset.isE71() ? 176 : 88)));
    Calendar now = Calendar.getInstance();
    String dateText = new SimpleDateFormat("yyyy/MM/dd E", Locale.CHINA).format(now.getTime());
    if (getPreferences(0).getBoolean("home-lunar", true)) dateText += "  " + lunarShort(now);
    TextView date = label(dateText, 16, fg);
    date.setPadding(12, 0, 0, 0);
    date.setSingleLine(true);
    date.setEllipsize(TextUtils.TruncateAt.END);
    content.addView(date, new LinearLayout.LayoutParams(-1, handsetTextPx(31)));
    LinearLayout row = new LinearLayout(this);
    content.addView(row, new LinearLayout.LayoutParams(-1, 62));
    columns = 6;
    for (int slot = 0; slot < shortcuts.length; slot++) {
      final int position = slot;
      String target = homeShortcutKey(slot), caption = homeShortcutTitle(slot);
      Icon icon = new Icon(caption, false, homeShortcutIcon(target, caption));
      icon.setContentDescription("快捷方式 " + (slot + 1) + "：" + caption);
      row.addView(icon, new LinearLayout.LayoutParams(0, 61, 1));
      addChoice(icon, () -> openHomeShortcut(position));
      icon.setOnLongClickListener(
          v -> {
            push(() -> shortcutCategories(position));
            return true;
          });
    }
    TextView agenda = label("▦  " + events().length() + " 项本地日程  ›", 20, fg);
    agenda.setPadding(12, 4, 8, 4);
    content.addView(agenda, new LinearLayout.LayoutParams(-1, handsetTextPx(54)));
    addChoice(agenda, () -> push(() -> calendarPage(0)));
    String standbyHint = handset.usesEndAsPower() ? "长按红色挂机键 · 电源菜单" : "长按中间方形电源键 · 电源菜单";
    TextView info = label(standbyHint + "\n使用说明与按键帮助  ›", 18, fg);
    info.setPadding(12, 5, 8, 5);
    content.addView(info, new LinearLayout.LayoutParams(-1, handsetTextPx(76)));
    addChoice(info, () -> push(this::help));
    foot("信息", () -> push(() -> launch("信息")), "名片夹", () -> push(this::contacts));
    select(homeShortcutIndex);
  }

  private void home700() {
    history.clear();
    base("待机", this::home700);
    title.setTextColor(Color.WHITE);
    title.setBackgroundColor(0x8810191d);
    ((View) left.getParent()).setVisibility(View.GONE);
    body.setBackgroundColor(Color.TRANSPARENT);
    Bitmap[] dockIcons = {
        iconBitmap("名片夹"), iconBitmap("浏览器"), iconBitmap("游戏"), iconBitmap("定位")};
    BelleHomeView home = new BelleHomeView(this, dockIcons, new BelleHomeView.Host() {
      @Override public void onClock() { push(MainActivity.this::clock); }
      @Override public void onMusic() { push(() -> mediaHome(false)); }
      @Override public void onContacts() { push(MainActivity.this::contacts); }
      @Override public void onWeb() { push(() -> address()); }
      @Override public void onStore() { push(MainActivity.this::runtimeManager); }
      @Override public void onMaps() { push(MainActivity.this::locationPage); }
      @Override public void onPage(int page) {
        homePage700 = Math.max(0, page);
        getPreferences(0).edit().putInt("belle-home-page", homePage700).apply();
      }
      @Override public void onMusicPrevious() {
        if (mediaPanel != null) mediaPanel.previous(); else push(() -> mediaHome(false));
      }
      @Override public void onMusicToggle() {
        if (mediaPanel != null) mediaPanel.toggle(); else push(() -> mediaHome(false));
      }
      @Override public void onMusicNext() {
        if (mediaPanel != null) mediaPanel.next(); else push(() -> mediaHome(false));
      }
      @Override public void onMenu() { openMainMenu(); }
      @Override public void onCall() { dial = ""; dialer(); }
      @Override public void onOptions() { homeSettings(); }
    });
    home.setPage(homePage700);
    home.setThemeColors(belleColor("background", 0xff10191d),
        belleColor("accent", 0xff35a9cb), belleColor("text", Color.WHITE));
    home.setHostWallpaper(new File(getPreferences(0).getString("wallpaper-path", "")).isFile());
    body.addView(home, new FrameLayout.LayoutParams(-1, -1));
    select(-1);
  }

  private void belleAppMenu() {
    base("应用程序", this::belleAppMenu);
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    BelleAppsView apps = new BelleAppsView(this, new BelleAppsView.Host() {
      @Override public void onOpen(String name) { push(() -> launch(name)); }
      @Override public Bitmap iconFor(String name) {
        return "拨号".equals(name) ? iconBitmap("拨号")
            : "主题与背景".equals(name) ? iconBitmap("主题模式") : iconBitmap(name);
      }
      @Override public void onOptions() {
        sheet("功能表", new String[] {"游戏与安装", "设置", "返回待机"},
            new Runnable[] {() -> push(MainActivity.this::runtimeManager),
                () -> push(() -> launch("设置")), MainActivity.this::home});
      }
      @Override public void onBack() { home(); }
      @Override public int[] signalLevels() {
        return cellular == null ? new int[] {-1} : new int[] {cellular.level()};
      }
    });
    apps.setThemeColors(belleColor("background", 0xff10191d),
        belleColor("accent", 0xff35a9cb), belleColor("text", Color.WHITE));
    apps.setInheritBackdrop(themeBackdrop != null);
    body.addView(apps, new FrameLayout.LayoutParams(-1, -1));
    foot("选项", () -> sheet("应用程序", new String[] {"主题与背景", "游戏与安装", "设置", "返回待机"},
        new Runnable[] {() -> push(this::themes), () -> push(this::runtimeManager),
            () -> push(() -> launch("设置")), this::home}), "返回", this::back);
  }

  private void applyHandsetOrientation() {
    setRequestedOrientation(handset.isLandscapeBody()
        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    lcdRotation = handset.isQd() ? 0
        : LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation);
    if (lcd != null) restoreLcdGeometry();
  }

  private void rememberMediaDisplay() {
    if (mediaPreviousLcdRotation >= 0) return;
    mediaPreviousOrientation = getRequestedOrientation();
    mediaPreviousLcdRotation = lcdRotation;
  }

  private void setMediaFullscreen(boolean fullscreen) {
    if (mediaPanel != null && mediaPanel.isVideoMode()) {
      mediaPanel.setFullscreen(fullscreen);
      if (shell != null) { shell.cancelHold(); shell.requestLayout(); shell.invalidate(); }
      return;
    }
    if (fullscreen) rememberMediaDisplay();
    mediaWindowFullscreen = fullscreen;
    if (fullscreen) lcdRotation = 0;
    else if (mediaPreviousLcdRotation >= 0) {
      lcdRotation = mediaPreviousLcdRotation;
      mediaPreviousLcdRotation = -1;
      setRequestedOrientation(mediaPreviousOrientation);
    }
    if (shell != null) { shell.cancelHold(); restoreLcdGeometry(); }
  }

  private void setBrowserLcdFullscreen(boolean fullscreen) {
    // Hide LCD chrome only. Never enlarge or rotate the physical handset.
    if (title != null) title.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
    if (left != null && left.getParent() instanceof View)
      ((View) left.getParent()).setVisibility(fullscreen ? View.GONE : View.VISIBLE);
    if (!fullscreen) resetMediaDisplay();
    restoreLcdGeometry();
  }

  private void setBrowserLcdOrientation(boolean landscape) {
    if (browserPreviousLcdRotation < 0) browserPreviousLcdRotation = lcdRotation;
    lcdRotation = landscape ? 90 : 0;
    if (shell != null) shell.cancelHold();
    restoreLcdGeometry();
  }

  private void setMediaOrientation(boolean landscape) {
    if (mediaPanel != null && mediaPanel.isVideoMode()) {
      mediaPanel.setVideoLandscape(landscape);
      setMediaFullscreen(true);
      return;
    }
    if (browser != null) {
      setBrowserLcdOrientation(landscape);
      return;
    }
    rememberMediaDisplay();
    setMediaFullscreen(true);
    setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
  }

  private void resetMediaDisplay() {
    if (browserPreviousLcdRotation >= 0) {
      lcdRotation = browserPreviousLcdRotation;
      browserPreviousLcdRotation = -1;
      restoreLcdGeometry();
    }
    if (!mediaWindowFullscreen && mediaPreviousLcdRotation < 0) return;
    mediaWindowFullscreen = false;
    if (mediaPreviousLcdRotation >= 0) {
      lcdRotation = mediaPreviousLcdRotation;
      mediaPreviousLcdRotation = -1;
      setRequestedOrientation(mediaPreviousOrientation);
    }
    restoreLcdGeometry();
  }

  private void updateQdStatus() {
    if (qdShell == null) return;
    Date now = new Date();
    BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
    int percent = battery == null ? -1
        : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    qdShell.setStatus(new SimpleDateFormat("HH:mm", Locale.CHINA).format(now),
        new SimpleDateFormat("yyyy-MM-dd E", Locale.CHINA).format(now),
        cellular == null ? "无 SIM 卡" : cellular.operator(),
        cellular == null || cellular.level() < 0 ? -1 : Math.round(cellular.level() * 7f / 4f),
        percent < 0 || percent > 100 ? -1 : Math.round(percent * 7f / 100f));
  }

  private QdShellView createQdView(QdShellView.Listener listener) {
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    QdShellView view = new QdShellView(this, listener);
    // The QD chrome owns the whole LCD; there is no S60v3 page underneath it.
    body.addView(view, new FrameLayout.LayoutParams(-1, -1));
    qdShell = view;
    updateQdStatus();
    handler.removeCallbacks(qdClockTick);
    if (resumed) handler.postDelayed(qdClockTick, 1000);
    return view;
  }

  private void qdStandby() {
    base("QD 待机", this::qdStandby);
    createQdView(new QdShellView.Listener() {
      public void onOpen(String key) {
        if ("contacts".equals(key)) push(MainActivity.this::contacts);
        else if ("messages".equals(key)) push(() -> launch("信息"));
        else openMainMenu();
      }
      public void onOptions(String key) { openMainMenu(); }
      public void onExit() { openMainMenu(); }
    }).showStandby();
    foot("名片夹", () -> push(this::contacts), "信息", () -> push(() -> launch("信息")));
  }

  private void qdMainMenu() {
    requestInstalledAppsRefresh();
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("N-Gage Arena", "本地游戏与联机服务说明", "arena"));
    rows.add(new DeviceServices.Row("名片夹", "", "contacts"));
    rows.add(new DeviceServices.Row("日历", "", "calendar"));
    rows.add(new DeviceServices.Row("电话", "", "phone"));
    rows.add(new DeviceServices.Row("信息", "", "messages"));
    rows.add(new DeviceServices.Row("网络", "", "web"));
    rows.add(new DeviceServices.Row("附加功能", "", "extras"));
    rows.add(new DeviceServices.Row("工具", "", "tools"));
    if (cachedGames != null) for (DeviceServices.Row row : cachedGames)
      if (row.key.startsWith("sis:") || row.key.startsWith("java:")) rows.add(row);
    qdFolder("功能表", rows, cachedGameIcons, row -> qdOpen(row.key, row.title));
    currentPage = this::qdMainMenu;
    watchInstalledCatalogPage(this::qdMainMenu);
  }

  private void qdOpen(String key, String caption) {
    switch (key) {
      case "arena": push(() -> {
        base("N-Gage Arena", () -> qdOpen("arena", "N-Gage Arena"));
        textPage("N-Gage QD 游戏\n\n安装和运行默认 C:／D:／E: 盘里的 S60v1／N-Gage 一代软件；与 5320 共用用户盘，切换机身时选择对应固件。\n\n本应用未接入原 N-Gage Arena 在线服务；本地游戏可从功能表与游戏文件夹运行。");
        foot("游戏", () -> push(this::runtimeManager), "返回", this::back);
      }); return;
      case "contacts": push(this::contacts); return;
      case "calendar": push(() -> calendarPage(0)); return;
      case "phone": push(this::dialer); return;
      case "messages": push(() -> launch("信息")); return;
      case "web": push(() -> webPage("")); return;
      case "extras": push(() -> menu("附加功能", new String[] {
          "游戏", "小型主机", "影音工具", "冒泡社区", "韩版模拟器", "砖块模拟器", "备忘录", "计算器", "闹钟"})); return;
      case "tools": push(() -> menu("工具", new String[] {
          "程序管理", "文件管理", "蓝牙", "情景模式", "设置", "帮助"})); return;
      default: openGame(new DeviceServices.Row(caption, "", key));
    }
  }

  private void qdFolder(String name, List<DeviceServices.Row> rows,
      Map<String, Bitmap> rowIcons, RowAction open) {
    if (name.equals(pageName) && qdShell != null && qdShell.isMenuVisible())
      folderSelections.put(name, qdShell.getSelectedKey());
    base(name, () -> qdFolder(name, rows, rowIcons, open));
    folderRows = rows;
    ArrayList<QdShellView.Entry> entries = new ArrayList<>();
    for (DeviceServices.Row row : rows)
      entries.add(new QdShellView.Entry(row.title, row.key, folderIcon(row, rowIcons)));
    createQdView(new QdShellView.Listener() {
      public void onOpen(String key) {
        folderSelections.put(name, key);
        for (DeviceServices.Row row : rows) if (row.key.equals(key)) { open.accept(row); return; }
      }
      public void onOptions(String key) {
        qdFolderOptions(name, rows, open, key);
      }
      public void onExit() {
        if ("功能表".equals(name)) home(); else back();
      }
    });
    qdShell.setEntries(entries);
    qdShell.showFolder(name);
    String remembered = folderSelections.get(name);
    if (remembered != null) qdShell.selectKey(remembered);
    acceptAction = () -> {
      if (qdShell == null) return;
      String key = qdShell.getSelectedKey();
      for (DeviceServices.Row row : rows) if (row.key.equals(key)) { open.accept(row); return; }
    };
    optionAction = () -> qdFolderOptions(name, rows, open,
        qdShell == null ? "" : qdShell.getSelectedKey());
    foot("选项", optionAction, "返回", "功能表".equals(name) ? this::home : this::back);
  }

  private void qdFolderOptions(String name, List<DeviceServices.Row> rows,
      RowAction open, String selectedKey) {
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> callbacks = new ArrayList<>();
    for (DeviceServices.Row row : rows) if (row.key.equals(selectedKey)) {
      labels.add("打开 " + row.title); callbacks.add(() -> open.accept(row));
      if (InstalledGameFiles.isInstalledGame(row.key)) {
        labels.add("卸载 " + row.title); callbacks.add(() -> confirmUninstallGame(row));
      }
      break;
    }
    labels.add("安装游戏／软件"); callbacks.add(() -> push(this::installationCenter));
    labels.add("全部游戏"); callbacks.add(() -> push(this::runtimeManager));
    labels.add("刷新游戏列表"); callbacks.add(() -> { invalidateInstalledApps(); qdMainMenu(); });
    labels.add("机身外观"); callbacks.add(() -> push(this::handsetSettings));
    labels.add("功能表"); callbacks.add(this::openMainMenu);
    labels.add("待机"); callbacks.add(this::home);
    sheet("选项", labels.toArray(new String[0]), callbacks.toArray(new Runnable[0]));
  }

  private void menu(String name, String[] items) {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (String item : items) rows.add(new DeviceServices.Row(item, "", item));
    folder(name, rows, Collections.emptyMap(), row -> push(() -> launch(row.key)));
  }

  /** One folder model backs both views, so switching never changes the selected app or action. */
  private void folder(
      String name, List<DeviceServices.Row> rows, Map<String, Bitmap> rowIcons, RowAction open) {
    if (handset.isQd()) { qdFolder(name, rows, rowIcons, open); return; }
    String remembered = folderSelections.get(name);
    base(name, () -> folder(name, rows, rowIcons, open));
    folderRows = rows;
    boolean grid = !"list".equals(getPreferences(0).getString("menu-view", "grid"));
    boolean e71Grid = grid && handset.isE71();
    int gridColumns = handset.isE71() ? E71Layout.COLUMNS : 3;
    columns = grid ? gridColumns : 1;
    ScrollView scroll = e71Grid ? new E71GridScroll(this) : new ScrollView(this);
    scroll.setClipToPadding(true);
    LinearLayout contents = vertical();
    scroll.addView(contents);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    if (grid) {
      for (int start = 0; start < rows.size(); start += gridColumns) {
        LinearLayout line = new LinearLayout(this);
        contents.addView(line, new LinearLayout.LayoutParams(-1, -2));
        for (int col = 0; col < gridColumns; col++) {
          int position = start + col;
          if (position >= rows.size()) {
            line.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1));
            continue;
          }
          DeviceServices.Row row = rows.get(position);
          Icon icon = new Icon(row.title, true, folderIcon(row, rowIcons));
          icon.setContentDescription(row.title + (row.detail.isEmpty() ? "" : "，" + row.detail));
          line.addView(icon, new LinearLayout.LayoutParams(0, e71Grid ? -1 : -2, 1));
          addChoice(icon, () -> open.accept(row));
        }
      }
    } else {
      for (DeviceServices.Row row : rows) {
        TextView item = label(row.title + (row.detail.isEmpty() ? "" : "\n" + row.detail), 21, fg);
        item.setPadding(10, 5, 8, 5);
        item.setMinHeight(handsetTextPx(61));
        Bitmap bitmap = folderIcon(row, rowIcons);
        if (bitmap != null) {
          BitmapDrawable drawable = new BitmapDrawable(getResources(), bitmap);
          drawable.setBounds(0, 0, handsetTextPx(44), handsetTextPx(44));
          item.setCompoundDrawables(drawable, null, null, null);
          item.setCompoundDrawablePadding(9);
        }
        contents.addView(item, new LinearLayout.LayoutParams(-1, -2));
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
      DeviceServices.Row selectedGame = selectedInstalledGame();
      if (selectedGame != null) {
        labels.add("卸载 " + selectedGame.title);
        callbacks.add(() -> confirmUninstallGame(selectedGame));
      }
      labels.add("游戏设置");
      callbacks.add(() -> push(selectedGame == null
          ? this::gameSettings : () -> gameTypeSettings(selectedGame.key.startsWith("java:"))));
      labels.add(handset.isE71() ? "安装 SIS / Java" : "安装 SIS / Java / N-Gage");
      callbacks.add(() -> push(this::installationCenter));
      labels.add("刷新游戏");
      callbacks.add(
          () -> {
            invalidateInstalledApps();
            runtimeManager();
          });
    }
    labels.add("图标风格");
    callbacks.add(() -> push(this::iconStyles));
    labels.add("主菜单");
    callbacks.add(this::openMainMenu);
    labels.add("待机屏幕");
    callbacks.add(this::home);
    if (handset.isE71()) {
      labels.add("主页设置");
      callbacks.add(() -> push(this::homeSettings));
    }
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
    if ("待机".equals(pageName)) {
      if (index < shortcuts.length) homeShortcutIndex = index;
      if (!handset.isE71() && left != null) {
        left.setText(index < shortcuts.length ? "信息" : "打开");
        leftAction = index < shortcuts.length ? () -> push(() -> launch("信息")) : this::accept;
      }
    }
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
    if (calendarLunarLabel != null && calendarMonth != null && "日历".equals(pageName)) {
      Calendar date = (Calendar) calendarMonth.clone();
      date.set(Calendar.DAY_OF_MONTH, index + 1);
      calendarLunarLabel.setText(lunarFull(date));
    }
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

  private boolean isRuntimeForeground() {
    return TaskPolicy.isRuntimeForeground(
        taskSessions.get(activeTaskId), nativeRunning, javaRunning);
  }

  private boolean softwareKeyContext() {
    return isRuntimeForeground();
  }

  private void keyHaptic(boolean longPress) {
    if (shell != null && HandsetFeedbackPolicy.allowHaptics(keyVibration))
      shell.performHapticFeedback(
          longPress ? HapticFeedbackConstants.LONG_PRESS : HapticFeedbackConstants.VIRTUAL_KEY);
  }

  private void playEffect(NokiaSoundEffects.Effect effect) {
    if (soundEffects == null
        || !HandsetFeedbackPolicy.allowKeySound(powered, booting, softwareKeyContext())) return;
    // A handset press has already sounded; keep its resulting UI action from doubling the click.
    if ((effect == NokiaSoundEffects.Effect.MOVE
            || effect == NokiaSoundEffects.Effect.CONFIRM
            || effect == NokiaSoundEffects.Effect.BACK)
        && soundEffects.isKeyEnabled()
        && SystemClock.uptimeMillis() - lastHandsetKeySound < 180) return;
    soundEffects.play(effect);
  }

  private void playKeySound() {
    if (soundEffects != null
        && HandsetFeedbackPolicy.allowKeySound(powered, booting, softwareKeyContext())
        && soundEffects.playKey()) lastHandsetKeySound = SystemClock.uptimeMillis();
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
    if (formSelection != null && !(formSelection instanceof EditText)) {
      formSelection.performClick();
    } else if (acceptAction != null) acceptAction.run();
    else if (!actions.isEmpty()) actions.get(index).run();
  }

  interface RowAction {
    void accept(DeviceServices.Row row);
  }

  private interface DirectionAction {
    void accept(String direction);
  }

  private interface TouchContactAction {
    void accept(int value);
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
      String text = row.title + (row.detail.isEmpty() ? "" : "\n" + row.detail);
      SpannableString styled = new SpannableString(text);
      if (!row.detail.isEmpty())
        styled.setSpan(
            new android.text.style.RelativeSizeSpan(.80f),
            row.title.length() + 1,
            text.length(),
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      TextView item = label("", 21, fg);
      item.setText(styled);
      item.setPadding(10, 5, 8, 5);
      item.setMinHeight(handsetTextPx(61));
      Bitmap icon = rowIcons.get(row.key);
      if (icon != null) {
        BitmapDrawable drawable = new BitmapDrawable(getResources(), icon);
        drawable.setBounds(0, 0, handsetTextPx(44), handsetTextPx(44));
        item.setCompoundDrawables(drawable, null, null, null);
        item.setCompoundDrawablePadding(9);
      }
      list.addView(item, new LinearLayout.LayoutParams(-1, -2));
      addChoice(item, () -> action.accept(row));
    }
    select(0);
    foot("打开", this::accept, "返回", this::back);
  }

  private String shorten(String s, int n) {
    return s == null ? "" : s.length() > n ? s.substring(0, n) + "…" : s;
  }

  private void dismissOverlay() {
    cancelMenuNavigation();
    FrameLayout closing = overlay;
    Runnable cancel = overlayCancel;
    InputOverlayFormState savedForm = inputOverlayFormState;
    inputOverlayFormState = null;
    overlayCancel = null;
    overlaySubmit = null;
    overlayMenuBack = null;
    overlayLastFocus = null;
    taskSwitcherOpen = false;
    if (closing != null && closing == guestServiceInputWindow) {
      guestServiceInputWindow = null;
      setGuestEditorImeEnabled(false);
    }
    if (closing != null && closing == javaInlineInputWindow) {
      javaInlineInputWindow = null;
      javaInlineInputEditor = null;
      // Runtime ownership is cleared before a later click can reopen the same editor.
      dismissInlineHostTextInput();
    }
    if (closing == nativeInputOverlay) {
      nativeInputOverlay = null;
      nativeInputRequestId = 0;
    }
    // Clear identity before removing a focused editor: Android may dispatch focus callbacks here.
    overlay = null;
    if (closing != null) lcd.removeView(closing);
    if (savedForm != null) savedForm.restore();
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    if (cancel != null) cancel.run();
    // A cancellation callback can replace this dialog. Never resume underneath its replacement.
    if (overlay != null) return;
    if (powered && !choices.isEmpty() && index < choices.size()) {
      View selected = choices.get(index);
      if (selected.isAttachedToWindow() && selected.isSelected()) selected.requestFocusFromTouch();
    } else if (formSelection != null && formSelection.isAttachedToWindow()) {
      View selected = formSelection;
      if (editing != null && editing.isAttachedToWindow()) editing.requestFocus();
      selectFormControl(selected);
    }
    if (mrpGame != null && resumed) mrpGame.onHostResume();
    if (portableGames != null) portableGames.setOverlayPaused(false);
    if (brickGame != null && resumed) brickGame.onHostResume();
    if (closing != null) restoreRuntimePresentationAfterOverlay();
  }

  private void restoreRuntimePresentationAfterOverlay() {
    if (!resumed || !powered || overlay != null) return;
    if (javaRunning && javaTaskId.equals(activeTaskId)) {
      setGuestEditorImeEnabled(isJavaNativeScreen() && !isInlineHostKeyboardEnabled());
      resumeInlinePresentationAfterInput();
    }
    if (nativeRunning && nativeTaskId.equals(activeTaskId) && nativeTexture != null) {
      attachNativeSurface();
      nativeTexture.requestPresentationRedraw();
    }
    if (page != null) page.invalidate();
    if (lcd != null) lcd.invalidate();
  }

  /** An overlay owns its keyboard; closing it must not leave detached fields in the host form. */
  private final class InputOverlayFormState {
    final int epoch = pageEpoch;
    final ArrayList<EditText> fields = new ArrayList<>(formFields);
    final EditText previousEditor = editing;
    final LinearLayout previousKeyboard = keyboard;
    final Runnable previousKeyboardComplete = keyboardComplete;
    final View previousSelection = formSelection;
    final String previousMode = inputMode;
    final boolean previousCalculator = calculatorKeyboard;
    final boolean previousUppercase = uppercase;
    final OfflinePinyinEngine previousPinyin = pinyin;

    InputOverlayFormState() {
      formFields.clear();
      pinyin = null;
      editing = null;
      keyboard = null;
      keyboardComplete = null;
      formSelection = null;
      lastDigit = "";
      lastTap = 0;
    }

    void restore() {
      // Navigation already cleared the old page. Do not restore its detached controls.
      if (epoch != pageEpoch) return;
      formFields.clear();
      formFields.addAll(fields);
      editing = previousEditor;
      keyboard = previousKeyboard;
      keyboardComplete = previousKeyboardComplete;
      formSelection = previousSelection;
      inputMode = previousMode;
      calculatorKeyboard = previousCalculator;
      uppercase = previousUppercase;
      pinyin = previousPinyin;
      lastDigit = "";
      lastTap = 0;
    }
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
    releaseMrpInput();
    if (mrpGame != null) mrpGame.onHostPause();
    if (portableGames != null) portableGames.setOverlayPaused(true);
    releaseBrickInput();
    if (brickGame != null) brickGame.onHostPause();
    overlay = new FrameLayout(this);
    overlay.setClickable(true);
    overlay.setBackgroundColor(ttpodScreen ? 0x33000000 : 0x99000014);
    lcd.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    LinearLayout card = vertical();
    card.setPadding(10, 8, 10, 8);
    GradientDrawable bg = ttpodScreen
        ? gradient(TtpodUi.MENU_BLACK, TtpodUi.MENU_BLACK) : gradient(top, bottom);
    bg.setCornerRadius(ttpodScreen ? 4 : 10);
    bg.setStroke(ttpodScreen ? 1 : 2, ttpodScreen ? 0xff838a8d : accent);
    card.setBackground(bg);
    boolean compact = handset.isE71() && !ttpodScreen;
    int headingHeight = compact ? handsetHeightPx(22, 36) : 36;
    int buttonHeight = compact ? handsetHeightPx(22, 36) : floatingMediaMenu ? 30 : 36;
    int buttonGap = compact ? handsetHeightPx(2, 5) : floatingMediaMenu ? 4 : 5;
    int padding = compact ? handsetHeightPx(5, 8) : 8;
    if (compact) card.setPadding(padding * 2, padding, padding * 2, padding);
    int available = lcdContentHeight() - (compact ? handsetHeightPx(12, 24) : 24);
    int textHeight = text.isEmpty() ? 0 : compact
        ? E71Layout.messageHeight(available, headingHeight + padding * 2,
            labels.length == 0 ? 0 : buttonHeight + buttonGap, handsetHeightPx(16, 25), text.length())
        : Math.min(190, 45 + (text.length() / 14) * 25);
    int cardHeight = Math.min(available, floatingMediaMenu ? 16 + labels.length * 34
        : headingHeight + padding * 2 + textHeight + labels.length * (buttonHeight + buttonGap));
    int cardWidth = compact ? Math.max(1, lcdContentWidth() - handsetHeightPx(22, 24)) : 328;
    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(cardWidth, cardHeight, Gravity.CENTER);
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
    TextView heading = label(name, ttpodScreen ? 14 : 25, ttpodScreen ? TtpodUi.FG : fg);
    heading.setSingleLine(true);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    heading.setTypeface(ThemeTypography.load(MainActivity.this, themeFont), Typeface.BOLD);
    if (compact) fitE71Band(heading, .86f);
    if (!floatingMediaMenu) card.addView(heading, new LinearLayout.LayoutParams(-1, headingHeight));
    if (!text.isEmpty()) {
      ScrollView messageScroll = new ScrollView(this);
      TextView message = label(text, ttpodScreen ? 13 : 20,
          ttpodScreen ? TtpodUi.FG : fg);
      message.setGravity(Gravity.TOP);
      message.setPadding(0, compact ? padding / 2 : 5, 0, padding);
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
      TextView button = label(labels[i], ttpodScreen ? 14 : 22, ttpodScreen ? TtpodUi.FG : fg);
      button.setGravity(Gravity.CENTER_VERTICAL);
      button.setPadding(8, 3, 8, 3);
      button.setMinHeight(buttonHeight);
      if (ttpodScreen) {
        button.setSingleLine(false);
        button.setHorizontallyScrolling(false);
        button.setIncludeFontPadding(false);
      }
      LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
      bp.topMargin = buttonGap;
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
        openMainMenu();
        break;
      case "工具":
        menu(action, tools);
        break;
      case "连接功能":
        menu(action, connections);
        break;
      case "影音工具":
        menu(action, handset.isE71() ? e71Multimedia : multimedia);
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
      case "照相摄像":
        cameraPage();
        break;
      case "相册":
        fileRoots("image/");
        break;
      case "播放器":
        mediaHome(false);
        break;
      case "视频":
      case "RealPlayer":
      case "RealPlyr.":
        mediaHome(true);
        break;
      case "Flash播...":
      case "Flash播放":
        flashPage();
        break;
      case "音乐商店":
        e71MediaService(action, "原机的音乐商店未接入。可以打开现有的在线音乐库。", this::onlineMusic);
        break;
      case "播客":
        e71MediaService(action, "本机没有播客订阅服务。已下载的音频可以在播放器中打开。", () -> mediaHome(false));
        break;
      case "三维铃声":
        e71MediaService(action, "本机未实现原机的三维铃声效果。可在情景模式中调整现有声音选项。", this::profiles);
        break;
      case "收音机":
        e71MediaService(action, "本机无法控制 Android 设备的 FM 调谐器。可在浏览器中打开网络电台。", this::address);
        break;
      case "互联网收音机":
        e71MediaService(action, "原机的电台目录未接入。可在浏览器中打开电台网站。", this::address);
        break;
      case "在线共享":
        e71MediaService(action, "原机的在线共享服务未接入。可以查看本机照片。", () -> fileRoots("image/"));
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
        menu(
            action,
            new String[] {
              "机身外观", "屏幕旋转", "LCD全局滤镜", "按键震动", "主题模式", "主题字体", "主页设置", "通话背景", "情景模式", "显示", "日期和时间", "蓝牙",
              "连接管理", "声音开关", "游戏设置", "默认电话", "使用向导", "开源协议"
            });
        break;
      case "LCD全局滤镜":
        lcdScreenFilterSettings();
        break;
      case "开源协议":
        openSourceLicenses();
        break;
      case "游戏设置":
        gameSettings();
        break;
      case "机身外观":
        handsetSettings();
        break;
      case "屏幕旋转":
        rotationSettings();
        break;
      case "按键震动":
        vibrationSettings();
        break;
      case "主页设置":
        homeSettings();
        break;
      case "主题字体":
        fontSettings();
        break;
      case "通话背景":
        callBackgroundSettings();
        break;
      case "使用向导":
        showHandsetGuide();
        break;
      case "主题与背景":
      case "主题模式":
        themes();
        break;
      case "帮助":
      case "使用指南":
        help();
        break;
      case "声音开关":
        soundSettings();
        break;
      case "游戏":
        runtimeManager();
        break;
      case "小型主机":
        portableGamesPage("console");
        break;
      case "韩版模拟器":
        portableGamesPage("korean");
        break;
      case "冒泡社区":
        maopaoCommunityPage();
        break;
      case "砖块模拟器":
        brickGamePage();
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
    rows.add(new DeviceServices.Row("F: 手机存储",
        PhoneStorage.isGranted(this) ? "手机共享存储" : "点击授予手机存储访问权限", "phone-storage"));
    for (EkaRuntime.Drive drive : eka.driveRoots())
      rows.add(
          new DeviceServices.Row(
              drive.letter + ": " + drive.label, eka.getProfile().title + " 模拟盘", drive.root.getAbsolutePath()));
    if (eka.driveRoots().isEmpty())
      rows.add(new DeviceServices.Row(eka.getProfile().title + " 模拟盘", "首次展开 C: / D: / E: / Z:", "prepare-drives"));
    rows.addAll(device.documentRoots());
    rows.add(new DeviceServices.Row("添加存储目录", "首次由 Android 授权；之后在内屏浏览", "grant"));
    if ("packages".equals(type)) rows.add(new DeviceServices.Row("从手机文件管理器选择",
        "仅授权所选文件，支持 Android 16", "phone-picker"));
    list(
        type.isEmpty()
            ? "文件管理"
            : "packages".equals(type) ? "选择安装包"
            : "mrp".equals(type) ? "选择 MRP 软件包"
            : type.startsWith("image") ? "相册" : type.startsWith("audio") ? "播放器" : "视频",
        rows,
        row -> {
          if (row.key.equals("grant")) device.chooseDirectory();
          else if (row.key.equals("phone-picker")) chooseInstallPackageFromPhone();
          else if (row.key.equals("phone-storage")) openPhoneStorage(type);
          else if (row.key.equals("prepare-drives")) prepareDrives(type);
          else push(() -> files(row.title, row.key, type));
        },
        () -> fileRoots(type),
        fileRowIcons(rows, true));
    optionAction =
        () ->
            sheet(
                "存储目录",
                new String[] {"打开", "从手机文件管理器选择", "F: 手机存储授权", "添加存储目录", "管理 / 取消存储授权", "刷新"},
                new Runnable[] {
                  this::accept,
                  this::chooseInstallPackageFromPhone,
                  () -> openPhoneStorage(type),
                  device::chooseDirectory,
                  () -> push(this::storageGrants),
                  () -> fileRoots(type)
                });
    foot("选项", optionAction, "返回", this::back);
  }

  private void openPhoneStorage(String type) {
    pendingPortableStorageOwner = null;
    if (PhoneStorage.isGranted(this)) {
      pendingPhoneStorageType = null;
      try {
        String root = PhoneStorage.primaryRoot().getAbsolutePath();
        push(() -> files("F: 手机存储", root, type));
      } catch (IOException | SecurityException error) {
        notice("手机存储不可用", errorText(error));
      }
      return;
    }
    pendingPhoneStorageType = type;
    if (Build.VERSION.SDK_INT < 30) {
      requestPermissions(PhoneStorage.legacyPermissions(), PHONE_STORAGE_ACCESS);
      return;
    }
    try {
      startActivityForResult(PhoneStorage.accessSettingsIntent(this), PHONE_STORAGE_ACCESS);
    } catch (ActivityNotFoundException | SecurityException error) {
      try {
        startActivityForResult(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            PHONE_STORAGE_ACCESS);
      } catch (ActivityNotFoundException | SecurityException unavailable) {
        pendingPhoneStorageType = null;
        notice("手机存储授权", "系统未提供所有文件访问授权页面，可使用“添加存储目录”选择文件夹。");
      }
    }
  }

  private void finishPhoneStorageAccess() {
    if (pendingPhoneStorageType == null) return;
    String type = pendingPhoneStorageType;
    pendingPhoneStorageType = null;
    PortableGamesPage storageOwner = pendingPortableStorageOwner;
    pendingPortableStorageOwner = null;
    enterImmersiveMode();
    if ("portable".equals(type)) {
      if (storageOwner != null && portableGames == storageOwner)
        storageOwner.storageAccessResult(PhoneStorage.isGranted(this));
      return;
    }
    if (PhoneStorage.isGranted(this)) openPhoneStorage(type);
    else {
      fileRoots(type);
      notice("手机存储授权", "尚未获得存储访问权限。打开 F: 手机存储后，请在系统页面允许访问；也可添加单独的存储目录。");
    }
  }

  private void prepareDrives(String type) {
    base(eka.getProfile().title + " 模拟盘", () -> prepareDrives(type));
    textPage("正在展开 " + eka.getProfile().title + " 盘符…");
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
                () -> deliverPageResult(epoch, () -> fileRoots(type)));
          } catch (Exception | LinkageError e) {
            handler.post(
                () -> deliverPageResult(epoch, () -> notice("准备失败", errorText(e))));
          }
        });
  }

  private void files(String name, String key, String type) {
    List<DeviceServices.Row> source =
        key.startsWith("content:") ? device.documents(key) : device.files(new File(key));
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (DeviceServices.Row row : source)
      if (row.detail.equals("文件夹") || type.isEmpty()
          || ("packages".equals(type) && isInstallPackageName(row.title))
          || ("mrp".equals(type) && row.title.toLowerCase(Locale.ROOT).endsWith(".mrp"))
          || (!"packages".equals(type) && !"mrp".equals(type)
              && device.mime(row.key).startsWith(type)))
        rows.add(row);
    list(
        name,
        rows,
        row -> {
          if (row.detail.equals("文件夹")) push(() -> files(row.title, row.key, type));
          else if (row.title.toLowerCase(Locale.ROOT).endsWith(".mrp")) confirmMrpImport(row);
          else push(() -> viewFile(row));
        },
        () -> files(name, key, type),
        fileRowIcons(rows, false));
    optionAction =
        () ->
            sheet(
                "文件",
                new String[] {"打开", "从手机文件管理器选择", "新建文件夹", "复制到", "移动到", "重命名", "删除", "刷新"},
                new Runnable[] {
                  this::accept,
                  this::chooseInstallPackageFromPhone,
                  () -> textEntry("新建文件夹", "", value -> device.createFolder(key, value)),
                  () -> {
                    if (!rows.isEmpty()) chooseFileDestination(rows.get(index), false, name, key, type);
                  },
                  () -> {
                    if (!rows.isEmpty()) chooseFileDestination(rows.get(index), true, name, key, type);
                  },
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

  private void chooseFileDestination(DeviceServices.Row source, boolean move,
      String returnName, String returnKey, String type) {
    chooseFileDestination(source, move, returnName, returnKey, type, returnKey);
  }

  private void chooseFileDestination(DeviceServices.Row source, boolean move,
      String returnName, String returnKey, String type, String destinationKey) {
    List<DeviceServices.Row> entries = destinationKey.startsWith("content:")
        ? device.documents(destinationKey) : device.files(new File(destinationKey));
    ArrayList<DeviceServices.Row> directories = new ArrayList<>();
    for (DeviceServices.Row entry : entries) if ("文件夹".equals(entry.detail)) directories.add(entry);
    list((move ? "移动到：" : "复制到：") + source.title, directories,
        row -> chooseFileDestination(source, move, returnName, returnKey, type, row.key),
        () -> chooseFileDestination(source, move, returnName, returnKey, type, returnKey),
        fileRowIcons(directories, false));
    foot(move ? "移动到此处" : "复制到此处",
        () -> {
          final int epoch = pageEpoch;
          textPage((move ? "正在移动：" : "正在复制：") + source.title);
          worker.execute(() -> {
            boolean success = device.copyOrMove(source.key, destinationKey, move);
            handler.post(() -> {
              if (epoch != pageEpoch) return;
              if (success) files(returnName, returnKey, type);
              else chooseFileDestination(source, move, returnName, returnKey, type, destinationKey);
            });
          });
        },
        "返回", () -> files(returnName, returnKey, type));
  }

  private void viewFile(DeviceServices.Row row) {
    if (row.title.toLowerCase(Locale.ROOT).endsWith(".mrp")) {
      confirmMrpImport(row);
      return;
    }
    if (isInstallPackageName(row.title)) {
      installPackage(row);
      return;
    }
    if (row.title.toLowerCase(Locale.ROOT).endsWith(".swf")) {
      flashPage();
      openFlashFile(row.title, row.key);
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
                    if (!deliverPageResult(epoch, () -> {
                      body.removeAllViews();
                      ImageView image = new ImageView(this);
                      image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                      image.setImageBitmap(bitmap);
                      body.addView(image, new FrameLayout.LayoutParams(-1, -1));
                    }) && bitmap != null) bitmap.recycle();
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
                    deliverPageResult(epoch, () -> {
                      body.removeAllViews();
                      ScrollView scroll = new ScrollView(this);
                      TextView content = label(text, 19, fg);
                      content.setGravity(Gravity.TOP);
                      content.setPadding(10, 8, 10, 8);
                      scroll.addView(content);
                      body.addView(scroll);
                    });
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
    ArrayList<MediaPlayerPanel.Track> tracks = new ArrayList<>();
    for (MediaLibrary.Entry entry : source)
      tracks.add(new MediaPlayerPanel.Track(entry.title, entry.key, device.uri(entry.key),
          entry.mime, null, entry.artist, entry.album));
    playTracks(tracks, selected);
  }

  /** Online tracks already contain their resolved HTTP URI; never reinterpret their keys. */
  private void playTracks(List<MediaPlayerPanel.Track> source, int selected) {
    if (source == null || source.isEmpty()) return;
    ArrayList<MediaPlayerPanel.Track> tracks = new ArrayList<>(source);
    int start = Math.max(0, Math.min(tracks.size() - 1, selected));
    boolean video = tracks.get(start).isVideo();
    if (resumeRetainedShellResource(video ? "video" : "music") && mediaPanel != null) {
      activeMediaTracks = tracks;
      mediaPanel.setQueue(tracks, start, true);
      return;
    }
    showMediaPlayer(tracks, start, video, false);
  }

  private void showCurrentMusic() {
    if (resumeRetainedShellResource("music")) return;
    showMediaPlayer(Collections.emptyList(), 0, false, true);
  }

  private void showMediaPlayer(List<MediaPlayerPanel.Track> source, int selected,
      boolean video, boolean restore) {
    ArrayList<MediaPlayerPanel.Track> tracks = new ArrayList<>(source);
    int start = tracks.isEmpty() ? 0 : Math.max(0, Math.min(tracks.size() - 1, selected));
    base(video ? "RealPlayer · 视频播放" : "天天动听 · 播放",
        () -> showMediaPlayer(tracks, start, video, !video));
    ttpodScreen = !video;
    if (video) page.setBackgroundColor(Color.BLACK);
    else page.setBackground(TtpodUi.createBackground());
    title.setVisibility(View.GONE);
    ((View) left.getParent()).setVisibility(View.GONE);
    final int epoch = pageEpoch;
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
                if (epoch == pageEpoch) push(() -> mediaHome(video));
              }

              @Override
              public void onOpenList() {
                showCurrentMediaQueue(epoch);
              }

              @Override
              public void onToggleFullscreen() {
                if (epoch == pageEpoch && mediaPanel != null) setMediaFullscreen(!mediaPanel.isFullscreen());
              }

              @Override
              public void onToggleOrientation() {
                if (epoch == pageEpoch && mediaPanel != null)
                  setMediaOrientation(!mediaPanel.isVideoLandscape());
              }

              @Override
              public void onEditText(EditText field, Runnable complete) {
                if (epoch != pageEpoch) return;
                field.setShowSoftInputOnFocus(false);
                inputOverlay("音乐源地址", field.getText().toString(), value -> {
                  if (epoch == pageEpoch) { field.setText(value.trim()); complete.run(); }
                  return true;
                }, () -> {});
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
            },
            video);
    body.addView(mediaPanel, new FrameLayout.LayoutParams(-1, -1));
    mediaPanel.setMuted(muted);
    if (!video && restore) mediaPanel.restoreMusicPlaybackOrSetQueue(tracks, start, false);
    else mediaPanel.setQueue(tracks, start, true);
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
    if (mediaPanel.isVideoMode()) {
      sheet(
          "RealPlayer 选项",
          new String[] {"暂停 / 继续", "上一个视频", "下一个视频", "视频播放列表", "视频库", "添加文件", "添加文件夹", "播放模式", "播放工具", "全屏 / 窗口", "横屏 / 竖屏", "退出"},
          new Runnable[] {
            this::toggleMedia,
            () -> {
              if (mediaPanel != null) mediaPanel.previous();
            },
            () -> {
              if (mediaPanel != null) mediaPanel.next();
            },
            () -> showCurrentMediaQueue(epoch),
            () -> push(() -> mediaHome(true)),
            () -> chooseMediaFiles(true),
            () -> chooseMediaFolder(true),
            () -> mediaModes(epoch, true),
            () -> mediaTools(epoch),
            () -> { if (mediaPanel != null) setMediaFullscreen(!mediaPanel.isFullscreen()); },
            () -> { if (mediaPanel != null) setMediaOrientation(!mediaPanel.isVideoLandscape()); },
            () -> { setMediaFullscreen(false); back(); }
          });
      return;
    }
    sheet(
        "选项",
        new String[] {"1. 歌曲 ▶", "2. 模式 ▶", "3. 工具 ▶", "4. 在线音乐库", "5. 退出播放器"},
        new Runnable[] {
          () -> mediaSongOptions(epoch),
          () -> mediaModes(epoch),
          () -> mediaTools(epoch),
          () -> push(this::onlineMusic),
          this::exitMusicPlayer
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
          "6. 音乐库",
          "7. 添加文件",
          "8. 添加文件夹"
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
          },
          () -> chooseMediaFiles(false),
          () -> chooseMediaFolder(false)
        });
  }

  private void showCurrentMediaQueue(int epoch) {
    if (epoch != pageEpoch || mediaPanel == null) return;
    List<MediaPlayerPanel.Track> queue = mediaPanel.getTracks();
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
        new String[] {"快退 10 秒", "快进 10 秒", "音量 +", "音量 −", "显示歌词", "导入 LRC 歌词", "播放器设置", "按键说明"},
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
          () -> { if (mediaPanel != null) mediaPanel.showLyrics(); },
          () -> chooseLcdFile("lrc", (name, key) -> {
            if (epoch == pageEpoch && mediaPanel != null) mediaPanel.importLyrics(device.uri(key));
          }),
          () -> { if (mediaPanel != null) { mediaPanel.showSettings(); bindMusicSettingsEditor(mediaPanel); } },
          () ->
              notice(
                  "按键操作说明",
                  "方向键：选择屏内控件\n"
                      + "确认：操作选中控件；5：暂停或继续\n"
                      + (mediaPanel != null && mediaPanel.isVideoMode()
                          ? "4、6：上一个 / 下一个视频；长按快退 / 快进\n"
                          : "4、6：上一曲 / 下一曲；长按快退 / 快进\n")
                      + "2、8：调节音量\n"
                      + "进度条：拖动定位\n"
                      + "左软键：选项；右软键：返回\n"
                      + "手机音量键：系统媒体音量")
        });
  }

  private void mediaModes(int epoch) {
    mediaModes(epoch, mediaPanel != null && mediaPanel.isVideoMode());
  }

  private void mediaModes(int epoch, boolean video) {
    if (epoch != pageEpoch) return;
    MediaPresentationPolicy presentation = new MediaPresentationPolicy(video);
    String modePreference = presentation.playbackModePreferenceKey();
    PlaybackPolicy.Mode defaultMode = presentation.defaultPlaybackMode();
    PlaybackPolicy.Mode current = defaultMode;
    if (mediaPanel != null) current = mediaPanel.getMode();
    else
      try {
        current =
            PlaybackPolicy.Mode.valueOf(
                getSharedPreferences("ultra-media-library", MODE_PRIVATE)
                    .getString(modePreference, defaultMode.name()));
      } catch (IllegalArgumentException ignored) {
      }
    PlaybackPolicy.Mode[] modes = PlaybackPolicy.Mode.values();
    String[] labels = new String[modes.length];
    Runnable[] callbacks = new Runnable[modes.length];
    for (int i = 0; i < modes.length; i++) {
      PlaybackPolicy.Mode mode = modes[i];
      labels[i] = (i + 1) + ". " + presentation.modeLabel(mode) + (mode == current ? "  ✓" : "");
      callbacks[i] =
          () -> {
            if (epoch != pageEpoch) return;
            if (mediaPanel != null) mediaPanel.setMode(mode);
            else
              getSharedPreferences("ultra-media-library", MODE_PRIVATE)
                  .edit()
                  .putString(modePreference, mode.name())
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
      boolean video,
      String name,
      List<DeviceServices.Row> rows,
      RowAction action,
      Runnable redraw) {
    if (video) {
      list(name, rows, action, redraw);
      return;
    }
    base(name, redraw);
    mediaChrome(name);
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout content = vertical();
    scroll.addView(content);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    if (rows.isEmpty()) {
      TextView empty = label("列表为空\n选项 → 添加文件 / 扫描媒体", 14, TtpodUi.MUTED);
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
    if (!video) {
      rows.add(0, new DeviceServices.Row("正在播放", "恢复后台音乐与当前播放列表", "now-playing"));
      rows.add(1, new DeviceServices.Row("在线音乐库", "搜索歌曲、歌手与在线歌词", "online"));
      rows.add(new DeviceServices.Row("播放器设置", "歌词字号、显示与音乐源", "settings"));
    }
    rows.add(new DeviceServices.Row("自定义列表", "自己收藏的播放项目", "custom"));
    rows.add(
        new DeviceServices.Row(
            video ? "视频分类" : "歌曲分类", video ? "按视频格式浏览" : "按歌手、专辑与格式浏览", "category"));
    rows.add(new DeviceServices.Row("最近播放", "最近 50 个本地项目", "recent"));
    rows.add(new DeviceServices.Row("添加文件", "在内屏浏览并选择本地媒体", "add"));
    rows.add(new DeviceServices.Row("添加文件夹", "递归加入当前类别，自动跳过重复项目", "add-folder"));
    rows.add(new DeviceServices.Row("扫描媒体", "手机媒体、SD 授权目录与模拟盘", "scan"));
    rows.add(new DeviceServices.Row("浏览文件夹", "在内屏文件管理中打开媒体", "browse"));
    rows.add(
        new DeviceServices.Row(
            video ? "打开天天动听" : "打开 RealPlayer", video ? "前往音乐播放器" : "前往视频播放器", "switch"));
    mediaList(
        video,
        video ? "RealPlayer · 视频库" : "天天动听 · 音乐",
        rows,
        row -> {
          switch (row.key) {
            case "now-playing":
              push(this::showCurrentMusic); break;
            case "online":
              push(this::onlineMusic); break;
            case "settings":
              push(this::musicSettings); break;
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
            case "add-folder":
              chooseMediaFolder(video);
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

  private void exitMusicPlayer() {
    if (mediaPanel != null && !mediaPanel.isVideoMode()) mediaPanel.destroy();
    mediaPanel = null;
    activeMediaTracks = Collections.emptyList();
    back();
  }

  private void onlineMusic() {
    base("天天动听 · 在线音乐库", this::onlineMusic);
    mediaChrome("在线音乐库");
    final int epoch = pageEpoch;
    onlineMusicPage = new TtpodOnlinePage(this, new TtpodOnlinePage.Host() {
      public void onPlay(MediaPlayerPanel.Track track) {
        if (epoch == pageEpoch && track != null)
          push(() -> playTracks(Collections.singletonList(track), 0));
      }
      public void onBack() { if (epoch == pageEpoch) back(); }
      public void onEditText(EditText field, Runnable complete) {
        if (epoch != pageEpoch) return;
        field.setShowSoftInputOnFocus(false);
        inputOverlay("音乐源地址", field.getText().toString(), value -> {
          if (epoch == pageEpoch) { field.setText(value.trim()); complete.run(); }
          return true;
        }, () -> {});
      }
      public void onUserOperation() {
        if (epoch == pageEpoch) playEffect(NokiaSoundEffects.Effect.CONFIRM);
      }
    });
    body.addView(onlineMusicPage, new FrameLayout.LayoutParams(-1, -1));
    TtpodOnlinePage owner = onlineMusicPage;
    EditText query = owner.getQueryField();
    query.setShowSoftInputOnFocus(false);
    query.setOnClickListener(v -> inputOverlay("搜索在线音乐", query.getText().toString(), value -> {
      if (epoch == pageEpoch && onlineMusicPage == owner) {
        owner.setQueryText(value);
        owner.submitSearch();
      }
      return true;
    }, () -> {}));
    acceptAction = owner::submitSearch;
    optionAction = () -> sheet("在线音乐", new String[] {"搜索", "音乐源与歌词设置", "返回"},
        new Runnable[] {owner::submitSearch, () -> push(this::musicSettings), this::back});
    foot("选项", optionAction, "返回", this::back);
  }

  private void musicSettings() {
    base("天天动听 · 设置", this::musicSettings);
    mediaChrome("播放器设置");
    View settings = TtpodSettings.createView(this, this::back);
    body.addView(settings, new FrameLayout.LayoutParams(-1, -1));
    bindMusicSettingsEditor(settings);
    foot("返回", this::back, "返回", this::back);
  }

  private boolean embeddedMusicKey(View root, String key) {
    boolean direction = "UP".equals(key) || "DOWN".equals(key)
        || "LEFT".equals(key) || "RIGHT".equals(key);
    if (!direction && !"OK".equals(key)) return false;
    ArrayList<View> controls = root.getFocusables(View.FOCUS_FORWARD);
    for (int i = controls.size() - 1; i >= 0; i--) {
      View control = controls.get(i);
      if (!control.isShown() || !control.isEnabled() || !control.isClickable()) controls.remove(i);
    }
    if (controls.isEmpty()) return true;
    View focused = root.findFocus();
    int selected = controls.indexOf(focused);
    if ("OK".equals(key)) {
      if (selected < 0) focused = controls.get(0);
      focused.performClick();
      return true;
    }
    int step = "UP".equals(key) || "LEFT".equals(key) ? -1 : 1;
    int next = selected < 0 ? (step < 0 ? controls.size() - 1 : 0)
        : (selected + step + controls.size()) % controls.size();
    View target = controls.get(next);
    for (View control : controls) if (control instanceof TextView && !(control instanceof EditText))
      ((TextView) control).setTextColor(control == target ? 0xff71e7ff : Color.WHITE);
    target.requestFocusFromTouch();
    target.requestRectangleOnScreen(new Rect(0, 0, target.getWidth(), target.getHeight()));
    return true;
  }

  private void bindMusicSettingsEditor(View root) {
    View target = root.findViewWithTag("ttpod-source-endpoint");
    if (!(target instanceof EditText)) return;
    EditText field = (EditText) target;
    field.setShowSoftInputOnFocus(false);
    int epoch = pageEpoch;
    field.setOnClickListener(v -> inputOverlay("音乐源地址", field.getText().toString(), value -> {
      if (epoch == pageEpoch) field.setText(value.trim());
      return true;
    }, () -> {}));
  }

  private void mediaLibraryOptions(boolean video) {
    final int epoch = pageEpoch;
    if (video) {
      sheet(
          "RealPlayer 视频库",
          new String[] {"打开选中项目", "添加文件", "添加文件夹", "扫描视频", "浏览视频文件夹", "播放模式", "按键说明", "退出"},
          new Runnable[] {
            this::accept,
            () -> chooseMediaFiles(true),
            () -> chooseMediaFolder(true),
            () -> requestMediaScan(true),
            () -> push(() -> fileRoots("video/")),
            () -> mediaModes(epoch, true),
            () ->
                notice(
                    "视频库按键",
                    "方向键选择项目，确认键打开；左软键打开选项，右软键返回。\n播放时方向键选择控件，5 暂停/继续，2/8 音量，4/6 前后视频、长按快退/快进。"),
            this::back
          });
      return;
    }
    sheet(
        "选项",
        new String[] {"1. 歌曲 ▶", "2. 模式 ▶", "3. 工具 ▶", "4. 退出"},
        new Runnable[] {
          () ->
              sheet(
                  "歌曲",
                  new String[] {"1. 打开选中列表", "2. 扫描媒体", "3. 添加文件", "4. 添加文件夹", "5. 浏览文件夹"},
                  new Runnable[] {
                    this::accept,
                    () -> requestMediaScan(video),
                    () -> chooseMediaFiles(video),
                    () -> chooseMediaFolder(video),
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
        video,
        video ? "RealPlayer · " + heading : heading,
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
                "添加文件夹",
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
                () -> chooseMediaFolder(video),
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
    List<DeviceServices.Row> rows = new ArrayList<>();
    if (!video) {
      rows.add(new DeviceServices.Row("歌手", "文件标签中的演唱者", "artist"));
      rows.add(new DeviceServices.Row("专辑", "文件标签中的专辑", "album"));
    }
    rows.add(new DeviceServices.Row("格式", video ? "视频文件类型" : "音频文件类型", "format"));
    mediaList(
        video,
        video ? "RealPlayer · 视频分类" : "媒体分类",
        rows,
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
        video,
        video ? "RealPlayer · 视频格式" : "媒体分类",
        rows,
        row -> push(() -> mediaEntriesPage(video, "default", field, row.key)),
        () -> mediaCategoryGroups(video, field));
  }

  private void chooseMediaFiles(boolean video) {
    chooseMediaSource(video, false);
  }

  private void chooseMediaFolder(boolean video) {
    chooseMediaSource(video, true);
  }

  private void chooseMediaSource(boolean video, boolean folder) {
    dismissOverlay();
    final int epoch = pageEpoch;
    ArrayList<MediaImportPicker.Root> roots = new ArrayList<>();
    roots.add(new MediaImportPicker.Root("手机文件 · 应用目录",
        device.defaultFilesDirectory().getAbsolutePath(), false));
    try {
      roots.add(new MediaImportPicker.Root("F: 手机存储",
          PhoneStorage.primaryRoot().getAbsolutePath(), true));
    } catch (IOException | SecurityException ignored) {
    }
    for (EkaRuntime.Drive drive : eka.driveRoots())
      roots.add(new MediaImportPicker.Root(drive.letter + ": " + drive.label,
          drive.root.getAbsolutePath(), false));
    for (DeviceServices.Row row : device.documentRoots())
      roots.add(new MediaImportPicker.Root(row.title + " · 已授权目录", row.key, false));
    MediaImportPicker picker = new MediaImportPicker(this, device, mediaLibrary, worker, handler,
        new MediaImportPicker.Host() {
          @Override
          public boolean isCurrent() {
            return powered && epoch == pageEpoch;
          }

          @Override
          public void show(String heading, String path, String[] labels, Runnable[] actions,
              Runnable backAction, Runnable dismissed) {
            if (!isCurrent()) return;
            // Replacing our own sheet is navigation; external dismissal invalidates this picker.
            overlayCancel = null;
            sheetContent(heading, path, labels, actions);
            overlayMenuBack = backAction;
            overlayCancel = dismissed;
          }

          @Override
          public void close() {
            if (isCurrent()) dismissOverlay();
          }
        }, roots, video, folder);
    picker.open();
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
    base(video ? "RealPlayer · 扫描视频" : "扫描媒体", () -> mediaHome(video));
    if (!video) mediaChrome("扫描音乐");
    foot("扫描中", () -> {}, "返回", this::back);
    TextView progress =
        label(video ? "正在扫描已授权的本地视频…" : "正在扫描已授权的本地音乐…", 21, video ? fg : TtpodUi.FG);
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
              () -> deliverPageResult(epoch, () -> {
                mediaHome(video);
                notice(
                    "扫描完成",
                    "媒体库现有 "
                        + mediaLibrary.entries(video).size()
                        + " 个项目。\n仅读取本机与已授权目录；可通过“添加文件”或“添加文件夹”加入其它媒体。");
              }));
        });
    foot("等待", () -> {}, "返回", this::back);
  }

  private void cameraPage() {
    if (resumeRetainedShellResource("camera")) return;
    base("照相", this::cameraPage);
    if (!require("照相", Manifest.permission.CAMERA)) return;
    final int epoch = pageEpoch;
    camera =
        new CameraPanel(
            this,
            device.defaultFilesDirectory(),
            new CameraPanel.Listener() {
              public void saved(File f) {
                deliverPageResult(epoch, () -> {
                  shell.flash();
                  notice("照片已保存", f.getName() + "\n可在内屏相册 / 手机文件中查看。");
                });
              }

              public void error(String m) {
                deliverPageResult(epoch, () -> notice("照相", m));
              }
            });
    body.addView(camera, new FrameLayout.LayoutParams(-1, -1));
    updateBackdropPlayback();
    camera.setDisplayRotation(lcdRotation);
    optionAction =
        () -> {
          if (camera != null) camera.showOptions();
        };
    acceptAction =
        () -> {
          if (camera != null) camera.capture();
        };
    foot("选项", optionAction, "返回", this::back);
  }

  private void contacts() {
    List<DeviceServices.Row> rows = device.contacts("");
    list("名片夹", rows, row -> push(() -> contact(row)), this::contacts);
    final int epoch = pageEpoch;
    for (int i = 0; i < rows.size() && i < choices.size(); i++) {
      DeviceServices.Row row = rows.get(i);
      TextView item = (TextView) choices.get(i);
      setRowAvatar(item, contactPlaceholder(row.title));
      if (!row.photoUri.isEmpty()) loadContactAvatar(row, epoch, item, null);
    }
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
    LinearLayout details = form();
    details.setGravity(Gravity.CENTER_HORIZONTAL);
    ImageView photo = new ImageView(this);
    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
    photo.setImageBitmap(contactPlaceholder(row.title));
    photo.setContentDescription(row.title + "的头像");
    int photoSize = handsetHeightPx(55, 88);
    details.addView(photo, new LinearLayout.LayoutParams(photoSize, photoSize));
    TextView text = label(row.title + "\n\n" + row.detail, 25, fg);
    text.setGravity(Gravity.CENTER);
    if (handset.isE71()) {
      ScrollView scroll = new ScrollView(this);
      scroll.setFillViewport(true);
      scroll.addView(text, new ScrollView.LayoutParams(-1, -2));
      details.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    } else details.addView(text, new LinearLayout.LayoutParams(-1, 140));
    if (!row.photoUri.isEmpty()) loadContactAvatar(row, pageEpoch, null, photo);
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
                  () -> startCompose(row.key)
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
    rows.add(new DeviceServices.Row("收件箱", "收到的信息", "folder:1"));
    rows.add(new DeviceServices.Row("已发送", "已发送的信息", "folder:2"));
    rows.add(new DeviceServices.Row("发件箱", "待发送、失败或排队中的信息", "folder:4"));
    rows.add(new DeviceServices.Row("草稿箱", "本地保存的信息草稿", "drafts"));
    rows.add(new DeviceServices.Row("会话", "按联系人查看短信往来", "threads"));
    list(
        "信息",
        rows,
        row -> {
          if (row.key.equals("new")) {
            startCompose("");
          } else if (row.key.equals("drafts")) push(this::drafts);
          else if (row.key.equals("threads")) push(this::messageThreads);
          else if (row.key.startsWith("folder:"))
            push(() -> smsFolder(Integer.parseInt(row.key.substring("folder:".length()))));
        },
        this::messages);
    foot(
        "打开",
        this::accept,
        "选项",
        () ->
            sheet(
                "信息",
                new String[] {"打开", "授权收件箱", "刷新", "返回"},
                new Runnable[] {
                  this::accept, () -> require("信息", Manifest.permission.READ_SMS), this::messages,
                  this::back
                }));
  }

  private void messageThreads() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>(device.smsThreads());
    list(
        "会话",
        rows,
        row -> push(() -> conversation(row.key)),
        this::messageThreads);
  }

  private void smsFolder(int type) {
    List<DeviceServices.Row> rows;
    try {
      rows = device.smsFolder(type);
    } catch (IllegalArgumentException unsupported) {
      notice("信息", "不支持这个短信文件夹。");
      return;
    }
    list(
        "信息 · " + (type == 1 ? "收件箱" : type == 2 ? "已发送" : "发件箱"),
        rows,
        row -> notice(row.title, row.detail),
        () -> smsFolder(type));
  }

  private void conversation(String address) {
    List<DeviceServices.Row> rows = device.smsMessages(address);
    list(address, rows, row -> notice(row.title, row.detail), () -> conversation(address));
    foot(
        "回复",
        () -> startCompose(address),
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

  private void startCompose(String address) {
    messageAddress = address == null ? "" : address;
    editingDraftIndex = -1;
    getPreferences(0).edit().remove("composeText").apply();
    push(this::compose);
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
                      if (editingDraftIndex >= 0 && editingDraftIndex < drafts.length())
                        drafts.put(editingDraftIndex, draft);
                      else {
                        drafts.put(draft);
                        editingDraftIndex = drafts.length() - 1;
                      }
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
        row -> openDraft(Integer.parseInt(row.key)),
        this::drafts);
    foot(
        "打开",
        () -> {
          if (index >= 0 && index < rows.size()) openDraft(Integer.parseInt(rows.get(index).key));
        },
        "选项",
        () -> {
          if (index < 0 || index >= rows.size()) {
            notice("草稿箱", "请先选择一条草稿。");
            return;
          }
          final int selectedIndex = Integer.parseInt(rows.get(index).key);
          sheet(
              "草稿箱",
              new String[] {"打开", "删除", "返回"},
              new Runnable[] {
                () -> openDraft(selectedIndex),
                () ->
                    sheetContent(
                        "删除草稿",
                        "确认删除所选草稿？",
                        new String[] {"删除", "取消"},
                        new Runnable[] {
                          () -> {
                            JSONArray current = stored("drafts"), updated = new JSONArray();
                            for (int i = 0; i < current.length(); i++)
                              if (i != selectedIndex) updated.put(current.opt(i));
                            store("drafts", updated);
                            drafts();
                          },
                          () -> {}
                        }),
                () -> {}
              });
        });
  }

  private void openDraft(int draftIndex) {
    JSONObject draft = stored("drafts").optJSONObject(draftIndex);
    if (draft == null) {
      notice("草稿箱", "这条草稿已不存在。");
      drafts();
      return;
    }
    editingDraftIndex = draftIndex;
    messageAddress = draft.optString("to", "");
    getPreferences(0).edit().putString("composeText", draft.optString("body", "")).apply();
    push(this::compose);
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
    EditText e = field(form, "算式", "", false, handset.isE71() ? 46 : 70);
    TextView result = label("", 24, fg);
    fitE71Band(result, .79f);
    form.addView(result, new LinearLayout.LayoutParams(-1, handsetHeightPx(18, 40)));
    innerKeyboard(form, e, true);
    Runnable calculate =
        () -> {
          try {
            double value = AndroidBridge.Expression.evaluate(e.getText().toString());
            String formatted = calculatorFormat(value);
            result.setText("= " + formatted);
            getPreferences(0).edit().putString("calculator-last-result", formatted).apply();
          } catch (IllegalArgumentException ex) {
            notice("计算器", ex.getMessage());
          }
        };
    Runnable options =
        () -> sheet(
            "计算器选项",
            new String[] {"上一个结果", "存储", "提取", "清除存储", "清除屏幕", "平方根", "返回"},
            new Runnable[] {
              () -> {
                String previous = getPreferences(0).getString("calculator-last-result", "");
                if (previous.isEmpty()) notice("计算器", "尚无上一个结果。");
                else e.append(previous);
              },
              () -> {
                try {
                  String value = calculatorFormat(AndroidBridge.Expression.evaluate(e.getText().toString()));
                  getPreferences(0).edit().putString("calculator-memory", value).apply();
                  result.setText("M = " + value);
                } catch (IllegalArgumentException ex) {
                  notice("计算器", ex.getMessage());
                }
              },
              () -> {
                String value = getPreferences(0).getString("calculator-memory", "");
                if (value.isEmpty()) notice("计算器", "记忆中没有数值。");
                else e.append(value);
              },
              () -> {
                getPreferences(0).edit().remove("calculator-memory").apply();
                notice("计算器", "记忆已清除。");
              },
              () -> {
                e.setText("");
                result.setText("");
              },
              () -> {
                try {
                  double value = AndroidBridge.Expression.evaluate(e.getText().toString());
                  if (value < 0) throw new IllegalArgumentException("无法计算负数的平方根。");
                  String root = calculatorFormat(Math.sqrt(value));
                  e.setText(root);
                  result.setText("√ = " + root);
                  getPreferences(0).edit().putString("calculator-last-result", root).apply();
                } catch (IllegalArgumentException ex) {
                  notice("计算器", ex.getMessage());
                }
              },
              this::back
            });
    acceptAction = calculate;
    foot("计算", calculate, "选项", options);
  }

  private String calculatorFormat(double value) {
    if (Double.isNaN(value) || Double.isInfinite(value)) return Double.toString(value);
    return new java.math.BigDecimal(Double.toString(value)).stripTrailingZeros().toPlainString();
  }

  private JSONArray events() {
    return stored("events");
  }

  private final class CalendarDayView extends View {
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect glyphs = new Rect();
    private String day = "", lunar = "";
    private boolean today;

    CalendarDayView() {
      super(MainActivity.this);
      setSoundEffectsEnabled(false);
    }

    void setDate(int value, String label) {
      day = Integer.toString(value);
      lunar = label;
      invalidate();
    }

    @Override
    protected void drawableStateChanged() {
      super.drawableStateChanged();
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      textPaint.setColor(isSelected() ? ink : fg);
      textPaint.setTypeface(
          Typeface.create(
              ThemeTypography.load(MainActivity.this, themeFont),
              today ? Typeface.BOLD : Typeface.NORMAL));
      float split = Math.round(getHeight() * (handset.isE71() ? .55f : .60f));
      drawLine(canvas, day, 19, 0, split);
      drawLine(canvas, lunar, 11, split, getHeight());
    }

    private void drawLine(Canvas canvas, String text, float requested, float top, float bottom) {
      if (text.isEmpty()) return;
      if (handset.isE71()) {
        textPaint.setTextSize(E71Label.fit(textPaint, glyphs, text, bottom - top,
            getWidth() - 2, bottom - top));
        float baseline = E71Label.baseline(textPaint, glyphs, text, top, bottom);
        canvas.drawText(text, (getWidth() - textPaint.measureText(text)) * .5f, baseline, textPaint);
        return;
      }
      textPaint.setTextSize(requested);
      Paint.FontMetrics metrics = textPaint.getFontMetrics();
      float size =
          LcdTextPolicy.fit(
              requested,
              textPaint.measureText(text),
              metrics.bottom - metrics.top,
              Math.max(1, getWidth() - 4),
              Math.max(1, bottom - top - 1));
      textPaint.setTextSize(size);
      metrics = textPaint.getFontMetrics();
      canvas.drawText(
          text,
          (getWidth() - textPaint.measureText(text)) / 2,
          (top + bottom - metrics.top - metrics.bottom) / 2,
          textPaint);
    }
  }

  private void calendarPage(int offset) {
    Calendar selected = Calendar.getInstance();
    selected.add(Calendar.MONTH, offset);
    calendarPage(selected);
  }

  private void calendarPage(Calendar selection) {
    final Calendar selected = (Calendar) selection.clone();
    base("日历", () -> calendarPage(selected));
    boolean e71 = handset.isE71();
    Calendar cal = (Calendar) selected.clone();
    LinearLayout content = vertical();
    body.addView(content, new FrameLayout.LayoutParams(-1, -1));
    TextView month =
        label(new SimpleDateFormat("yyyy 年 MM 月", Locale.CHINA).format(cal.getTime()),
            handset.isE71() ? 18 : 25, fg);
    month.setGravity(Gravity.CENTER);
    month.setIncludeFontPadding(false);
    month.setSingleLine(true);
    if (e71) ((E71Label) month).fitBand(.80f, null);
    content.addView(month, e71 ? new LinearLayout.LayoutParams(-1, 0, 15)
        : new LinearLayout.LayoutParams(-1, 30));
    String[] names = {"一", "二", "三", "四", "五", "六", "日"};
    LinearLayout days = new LinearLayout(this);
    for (String name : names) {
      TextView d = label(name, handset.isE71() ? 12 : 19, fg);
      d.setGravity(Gravity.CENTER);
      d.setIncludeFontPadding(false);
      if (e71) ((E71Label) d).fitBand(.79f, null);
      days.addView(d, new LinearLayout.LayoutParams(0, e71 ? -1 : 24, 1));
    }
    if (e71) content.addView(days, new LinearLayout.LayoutParams(-1, 0, 12));
    else content.addView(days);
    Calendar today = Calendar.getInstance();
    cal.set(Calendar.DAY_OF_MONTH, 1);
    calendarMonth = (Calendar) cal.clone();
    int first = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7;
    int max = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
    LinearLayout calendarGrid = vertical();
    content.addView(calendarGrid, new LinearLayout.LayoutParams(-1, 0, e71 ? 96 : 1));
    int weeks = e71 ? E71Layout.calendarWeeks(first, max) : 6;
    for (int r = 0; r < weeks; r++) {
      LinearLayout row = new LinearLayout(this);
      calendarGrid.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
      for (int col = 0; col < 7; col++) {
        int day = r * 7 + col - first + 1;
        CalendarDayView v = new CalendarDayView();
        row.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
        if (day >= 1 && day <= max) {
          Calendar date = (Calendar) cal.clone();
          date.set(Calendar.DAY_OF_MONTH, day);
          v.setDate(day, lunarShort(date));
          String value = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(date.getTime());
          if (CalendarNavigation.monthOffset(today, date) == 0
              && day == today.get(Calendar.DAY_OF_MONTH)) {
            v.today = true;
            v.setContentDescription(value + "，" + lunarFull(date) + "，今天");
          } else v.setContentDescription(value + "，" + lunarFull(date));
          addChoice(
              v,
              () -> {
                selected.setTimeInMillis(date.getTimeInMillis());
                eventEditor(value);
              });
        }
      }
    }
    calendarLunarLabel = label(lunarFull(selected), handset.isE71() ? 11 : 15, fg);
    calendarLunarLabel.setGravity(Gravity.CENTER);
    calendarLunarLabel.setIncludeFontPadding(false);
    calendarLunarLabel.setSingleLine(true);
    calendarLunarLabel.setEllipsize(TextUtils.TruncateAt.END);
    if (e71) ((E71Label) calendarLunarLabel).fitBand(.81f, null);
    content.addView(calendarLunarLabel, e71 ? new LinearLayout.LayoutParams(-1, 0, 13)
        : new LinearLayout.LayoutParams(-1, 24));
    select(selected.get(Calendar.DAY_OF_MONTH) - 1);
    pageDirection =
        direction -> {
          // Touch/Android focus may have selected a different date since this page was built.
          Calendar date = (Calendar) selected.clone();
          date.set(Calendar.DAY_OF_MONTH, index + 1);
          calendarPage(CalendarNavigation.move(date, direction));
          playEffect(NokiaSoundEffects.Effect.MOVE);
        };
    TextView hint = label("四向选日期 · 确认新建 · 日程 " + events().length() + " 项",
        handset.isE71() ? 10 : 14, fg);
    hint.setGravity(Gravity.CENTER);
    hint.setIncludeFontPadding(false);
    if (e71) ((E71Label) hint).fitBand(.78f, null);
    content.addView(hint, e71 ? new LinearLayout.LayoutParams(-1, 0, 11)
        : new LinearLayout.LayoutParams(-1, 20));
    foot(
        "选项",
        () -> {
          Calendar date = (Calendar) selected.clone();
          date.set(Calendar.DAY_OF_MONTH, index + 1);
          selected.setTimeInMillis(date.getTimeInMillis());
          sheet(
              "日历",
              new String[] {"上一月", "下一月", "新建所选日期日程", "日程列表", "返回今天"},
              new Runnable[] {
                () -> calendarPage(CalendarNavigation.changeMonth(date, -1)),
                () -> calendarPage(CalendarNavigation.changeMonth(date, 1)),
                () ->
                    eventEditor(
                        new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(date.getTime())),
                () -> push(this::eventList),
                () -> calendarPage(0)
              });
        },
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
    acceptAction = () -> push(this::alarms);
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
    if (resumeRetainedShellResource("recorder")) return;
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
    edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetTextPx(21));
    edit.setTypeface(ThemeTypography.load(this, themeFont));
    TtpodSettings.styleInput(edit);
    edit.setPadding(6, 3, 6, 3);
    edit.setHint(hint);
    edit.setText(initial);
    edit.setShowSoftInputOnFocus(false);
    edit.setInputType(
        numeric
            ? android.text.InputType.TYPE_CLASS_PHONE
            : android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    boolean singleLine = numeric || height < 65;
    edit.setSingleLine(singleLine);
    if (handset.isE71()) {
      edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetHeightPx(12, 21));
      edit.setIncludeFontPadding(false);
      if (Build.VERSION.SDK_INT >= 28) edit.setFallbackLineSpacing(true);
      int padding = handsetHeightPx(2, 3);
      edit.setPadding(2 * padding, padding, 2 * padding, padding);
      edit.setGravity(Gravity.LEFT | (singleLine ? Gravity.CENTER_VERTICAL : Gravity.TOP));
    }
    edit.setSelectAllOnFocus(false);
    edit.setFilters(new InputFilter[] {new InputFilter.LengthFilter(65536)});
    edit.setLongClickable(false);
    edit.setCustomSelectionActionModeCallback(blockTextMenu);
    edit.setCustomInsertionActionModeCallback(blockTextMenu);
    int compactHeight = singleLine ? 23 : Math.min(54, Math.max(34, height / 2));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,
        handsetHeightPx(compactHeight, height));
    lp.bottomMargin = handsetHeightPx(2, 4);
    parent.addView(edit, lp);
    formFields.add(edit);
    edit.setOnFocusChangeListener(
        (v, focus) -> {
          if (focus) {
            boolean changedField = editing != edit;
            editing = edit;
            if (changedField) {
              pinyin = null;
              lastDigit = "";
               int inputClass = edit.getInputType() & android.text.InputType.TYPE_MASK_CLASS;
               inputMode = inputClass == android.text.InputType.TYPE_CLASS_PHONE
                   || inputClass == android.text.InputType.TYPE_CLASS_NUMBER ? "123" : "abc";
              if (keyboard != null) renderKeyboard(calculatorKeyboard);
            }
            selectFormControl(edit);
          }
        });
    edit.setOnClickListener(
        v -> {
          editing = edit;
          selectFormControl(edit);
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

  private void preloadPinyinDictionary() {
    if (pinyinDictionary != null || pinyinLoading || imageWorker.isShutdown()) return;
    pinyinLoading = true;
    imageWorker.execute(() -> {
      OfflinePinyinEngine.Dictionary loaded = null;
      String error = "";
      try (InputStream input = getAssets().open(OfflinePinyinEngine.ASSET)) {
        loaded = OfflinePinyinEngine.load(input);
      } catch (IOException failure) {
        error = failure.getMessage();
      }
      final OfflinePinyinEngine.Dictionary result = loaded;
      final String problem = error;
      handler.post(() -> {
        pinyinLoading = false;
        pinyinDictionary = result;
        pinyinError = problem;
        if (!isDestroyed() && keyboard != null && "中文".equals(inputMode))
          renderKeyboard(calculatorKeyboard);
      });
    });
  }

  private boolean ensurePinyinEngine() {
    if (pinyin != null) return true;
    if (pinyinDictionary == null) { preloadPinyinDictionary(); return false; }
    pinyin = new OfflinePinyinEngine(pinyinDictionary);
    pinyin.setPageSize(4);
    return true;
  }

  private boolean hasPendingPinyin() { return pinyin != null && pinyin.hasComposition(); }

  private boolean readyToSubmitText() {
    if (!hasPendingPinyin()) return true;
    Toast.makeText(this, "请先选择候选汉字，或退格清除拼音", Toast.LENGTH_SHORT).show();
    return false;
  }

  private void choosePinyinCandidate(int index) {
    if (!ensurePinyinEngine() || editing == null) return;
    List<OfflinePinyinEngine.Candidate> candidates = pinyin.candidates();
    if (index < 0 || index >= candidates.size()) return;
    String text = candidates.get(index).text;
    // Test the actual field filters before consuming the composing syllables.
    int length = editing.getText().length();
    int start = Math.min(length, Math.max(0, Math.min(editing.getSelectionStart(), editing.getSelectionEnd())));
    int end = Math.min(length, Math.max(start, Math.max(editing.getSelectionStart(), editing.getSelectionEnd())));
    CharSequence accepted = text;
    for (InputFilter filter : editing.getFilters()) {
      CharSequence filtered = filter.filter(accepted, 0, accepted.length(), editing.getText(), start, end);
      if (filtered != null) accepted = filtered;
    }
    if (!text.contentEquals(accepted)) {
      Toast.makeText(this, "此字段的格式或长度限制不允许输入该候选", Toast.LENGTH_SHORT).show();
      return;
    }
    pinyin.select(index);
    insert(text);
    lastDigit = "";
    renderKeyboard(calculatorKeyboard);
  }

  private void keyboardText(String text) {
    lastDigit = "";
    if ("中文".equals(inputMode)) {
      if (!ensurePinyinEngine()) return;
      if (text.matches("[a-zA-Z']")) {
        pinyin.append(text);
        renderKeyboard(calculatorKeyboard);
        return;
      }
      if (hasPendingPinyin()) {
        if (" ".equals(text)) choosePinyinCandidate(0);
        else readyToSubmitText();
        return;
      }
    }
    insert(text);
  }

  private void innerKeyboard(LinearLayout parent, EditText focus, boolean calc) {
    keyboard = vertical();
    keyboard.setMinimumHeight(handsetHeightPx(67, 170));
    parent.addView(keyboard, new LinearLayout.LayoutParams(-1, 0, 1));
    editing = focus;
    pinyin = null;
    lastDigit = "";
    calculatorKeyboard = calc;
    int inputClass = focus.getInputType() & android.text.InputType.TYPE_MASK_CLASS;
    inputMode = calc || inputClass == android.text.InputType.TYPE_CLASS_PHONE
        || inputClass == android.text.InputType.TYPE_CLASS_NUMBER ? "123" : "abc";
    focus.requestFocus();
    renderKeyboard(calc);
    selectFormControl(focus);
  }

  private LinearLayout.LayoutParams keyboardRow(int standardHeight) {
    return handset.isE71() ? new LinearLayout.LayoutParams(-1, 0, 1)
        : new LinearLayout.LayoutParams(-1, standardHeight);
  }

  private void renderKeyboard(boolean calc) {
    if (keyboard == null) return;
    calculatorKeyboard = calc;
    int selectedRow = -1, selectedColumn = 0;
    ArrayList<ArrayList<View>> previousRows = formControlRows();
    for (int r = formFields.size(); r < previousRows.size(); r++) {
      int c = previousRows.get(r).indexOf(formSelection);
      if (c >= 0) {
        selectedRow = r;
        selectedColumn = c;
        break;
      }
    }
    keyboard.removeAllViews();
    LinearLayout toolbar = new LinearLayout(this);
    keyboard.addView(toolbar, keyboardRow(27));
    String[] modes =
        calc
            ? new String[] {"清屏", "←"}
            : editing != null && OfflinePinyinEngine.allowsChinese(editing.getInputType())
                ? new String[] {"123", "abc", "中文", "⇧", "粘贴", "←"}
                : new String[] {"123", "abc", "⇧", "粘贴", "←"};
    for (String mode : modes)
      addKeyboardButton(
          toolbar,
          mode,
          () -> {
            if (mode.equals("←")) erase();
            else if (mode.equals("清屏")) {
              if (editing != null) editing.setText("");
            } else if (mode.equals("⇧")) {
              uppercase = !uppercase;
              renderKeyboard(calc);
            } else if (mode.equals("粘贴")) {
              android.content.ClipboardManager cb =
                  (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
              if (cb.hasPrimaryClip() && cb.getPrimaryClip().getItemCount() > 0)
                insert(cb.getPrimaryClip().getItemAt(0).coerceToText(this).toString());
            } else {
              if (pinyin != null) pinyin.clear();
              lastDigit = "";
              inputMode = mode;
              renderKeyboard(calc);
            }
          });
    if (!calc && "中文".equals(inputMode)) {
      boolean loaded = ensurePinyinEngine();
      TextView composition = label(loaded
          ? (pinyin.hasComposition() ? pinyin.composition() : "输入拼音 · v 代表 ü")
          : (pinyinError.isEmpty() ? "正在加载离线拼音词库…" : "词库加载失败，请切换英文重试"), 17, ink);
      composition.setSingleLine(true);
      fitE71Band(composition, .79f);
      keyboard.addView(composition, keyboardRow(23));
      LinearLayout candidateRow = new LinearLayout(this);
      keyboard.addView(candidateRow, keyboardRow(31));
      addKeyboardButton(candidateRow, "‹", () -> {
        if (pinyin != null) pinyin.previousPage();
        renderKeyboard(calc);
      });
      List<OfflinePinyinEngine.Candidate> candidates = loaded
          ? pinyin.candidates() : Collections.emptyList();
      for (int i = 0; i < candidates.size(); i++) {
        final int selected = i;
        addKeyboardButton(candidateRow, candidates.get(i).text, () -> choosePinyinCandidate(selected));
      }
      addKeyboardButton(candidateRow, "›", () -> {
        if (pinyin != null) pinyin.nextPage();
        renderKeyboard(calc);
      });
    }
    String[] rows =
        calc
            ? new String[] {"789/+", "456*-", "123().", "0=()"}
            : inputMode.equals("123")
                ? new String[] {"1234567890", "+-*/()=.%:", "@#?!,;_&'\""}
                : inputMode.equals("中文")
                    ? new String[] {"qwertyuiop", "asdfghjkl", "zxcvbnm'"}
                    : new String[] {"qwertyuiop", "asdfghjkl", "zxcvbnm,."};
    for (String chars : rows) {
      LinearLayout row = new LinearLayout(this);
      keyboard.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
      for (int i = 0; i < chars.length(); i++) {
        String raw = chars.substring(i, i + 1);
        String ch = uppercase ? raw.toUpperCase(Locale.ROOT) : raw;
        addKeyboardButton(
            row,
            ch,
            () -> {
              if (calc && "=".equals(ch) && acceptAction != null) acceptAction.run();
              else keyboardText(ch);
            });
      }
    }
    LinearLayout last = new LinearLayout(this);
    keyboard.addView(last, keyboardRow(28));
    if (calc) {
      addKeyboardButton(last, "退格", this::erase);
      addKeyboardButton(last, "完成", () -> hideSystemKeyboard());
    } else {
      addKeyboardButton(last, "空格", () -> keyboardText(" "));
      addKeyboardButton(last, "换行", () -> keyboardText("\n"));
      addKeyboardButton(
          last,
          "完成",
          () -> {
            if (!readyToSubmitText()) return;
            hideSystemKeyboard();
            if (keyboardComplete != null) keyboardComplete.run();
            else if (editing != null) editing.clearFocus();
          });
    }
    if (selectedRow >= 0) {
      ArrayList<ArrayList<View>> rebuiltRows = formControlRows();
      ArrayList<View> row = rebuiltRows.get(Math.min(selectedRow, rebuiltRows.size() - 1));
      selectFormControl(row.get(Math.min(selectedColumn, row.size() - 1)));
    } else if (formSelection != null) selectFormControl(formSelection);
  }

  private void addKeyboardButton(LinearLayout row, String text, Runnable run) {
    TextView b = label(text, 19, ink);
    fitE71Band(b, .75f);
    b.setGravity(Gravity.CENTER);
    b.setBackground(gradient(0xfff0ffff, accent));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
    p.setMargins(1, 1, 1, 1);
    row.addView(b, p);
    b.setOnClickListener(
        v -> {
          playKeySound();
          pressAnimation(v);
          final int epoch = pageEpoch;
          run.run();
          if (epoch == pageEpoch && v.isAttachedToWindow()) selectFormControl(v);
        });
  }

  private ArrayList<ArrayList<View>> formControlRows() {
    ArrayList<ArrayList<View>> rows = new ArrayList<>();
    for (EditText field : formFields) {
      ArrayList<View> row = new ArrayList<>();
      row.add(field);
      rows.add(row);
    }
    if (keyboard != null) {
      for (int r = 0; r < keyboard.getChildCount(); r++) {
        View group = keyboard.getChildAt(r);
        if (!(group instanceof ViewGroup)) continue;
        ArrayList<View> row = new ArrayList<>();
        ViewGroup line = (ViewGroup) group;
        for (int c = 0; c < line.getChildCount(); c++) {
          View v = line.getChildAt(c);
          if (v.isClickable() && v.isEnabled() && v.getVisibility() == View.VISIBLE) row.add(v);
        }
        if (!row.isEmpty()) rows.add(row);
      }
    }
    return rows;
  }

  private void selectFormControl(View selected) {
    formSelection = selected;
    for (ArrayList<View> row : formControlRows()) {
      for (View v : row) {
        boolean chosen = v == selected;
        v.setSelected(chosen);
        if (v instanceof EditText) {
          // Focus/navigation runs after field creation and after every keyboard tap.
          // Keep the editor's opaque, readable palette instead of the theme gradient.
          TtpodSettings.styleInput((EditText) v);
        } else {
          GradientDrawable background = gradient(0xffefffff, accent);
          if (chosen) background.setStroke(3, ink);
          v.setBackground(background);
        }
      }
    }
    if (selected != null)
      selected.requestRectangleOnScreen(
          new Rect(0, 0, selected.getWidth(), selected.getHeight()), true);
  }

  private boolean navigateForm(String direction) {
    ArrayList<ArrayList<View>> rows = formControlRows();
    if (rows.isEmpty()) return false;
    View selected = formSelection != null ? formSelection : editing;
    if (selected instanceof EditText && ("LEFT".equals(direction) || "RIGHT".equals(direction))) {
      EditText field = (EditText) selected;
      field.setSelection(
          Math.max(
              0,
              Math.min(
                  field.length(),
                  Math.max(0, field.getSelectionStart()) + ("LEFT".equals(direction) ? -1 : 1))));
      return true;
    }
    int rowIndex = 0, columnIndex = 0;
    int[] widths = new int[rows.size()];
    for (int r = 0; r < rows.size(); r++) {
      widths[r] = rows.get(r).size();
      int c = rows.get(r).indexOf(selected);
      if (c >= 0) {
        rowIndex = r;
        columnIndex = c;
      }
    }
    int[] position = FormNavigation.move(widths, rowIndex, columnIndex, direction);
    View target = rows.get(position[0]).get(position[1]);
    if (target instanceof EditText) {
      target.requestFocus();
      editing = (EditText) target;
    }
    selectFormControl(target);
    playEffect(NokiaSoundEffects.Effect.MOVE);
    return true;
  }

  private boolean scrollReadingPage(View view, String direction) {
    if (view instanceof ScrollView) {
      int distance =
          ("LEFT".equals(direction) || "RIGHT".equals(direction))
              ? Math.max(80, view.getHeight() - 35)
              : 70;
      ((ScrollView) view)
          .smoothScrollBy(
              0, ("UP".equals(direction) || "LEFT".equals(direction)) ? -distance : distance);
      return true;
    }
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        if (scrollReadingPage(group.getChildAt(i), direction)) return true;
      }
    }
    return false;
  }

  private void insert(String text) {
    if (editing == null) return;
    int length = editing.getText().length();
    int start = Math.min(length, Math.max(0, Math.min(editing.getSelectionStart(), editing.getSelectionEnd()))),
        end = Math.min(length, Math.max(start, Math.max(editing.getSelectionStart(), editing.getSelectionEnd())));
    editing.getText().replace(start, end, text);
    editing.requestFocus();
  }

  private void erase() {
    if ("中文".equals(inputMode) && pinyin != null && pinyin.backspace()) {
      lastDigit = "";
      renderKeyboard(calculatorKeyboard);
      return;
    }
    if (editing == null) return;
    int length = editing.getText().length();
    int start = Math.min(length, Math.max(0, Math.min(editing.getSelectionStart(), editing.getSelectionEnd()))),
        end = Math.min(length, Math.max(start, Math.max(editing.getSelectionStart(), editing.getSelectionEnd())));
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
    fitE71Band(number, .84f);
    form.addView(number, new LinearLayout.LayoutParams(-1, handsetHeightPx(26, 67)));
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
        fitE71Band(button, .78f);
        button.setGravity(Gravity.CENTER);
        button.setBackground(gradient(0xffe7ffff, accent));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, -1, 1);
        bp.setMargins(3, 3, 3, 3);
        line.addView(button, bp);
        addChoice(
            button,
            () -> {
              dial += label.substring(0, 1);
              number.setText(dial);
            });
      }
    }
    columns = 3;
    select(0);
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

  private void refreshCallPageIfVisible() {
    if (!powered
        || !"电话".equals(pageName)
        || overlay != null
        || taskSwitcherOpen) return;
    int previousSelection = index;
    callPage();
    if ("电话".equals(pageName) && !choices.isEmpty())
      select(Math.min(previousSelection, choices.size() - 1));
  }

  private int nonSpeakerAudioRoute(CallAudioState audio) {
    if (audio == null) return -1;
    int mask = audio.getSupportedRouteMask();
    if ((mask & CallAudioState.ROUTE_WIRED_HEADSET) != 0) return CallAudioState.ROUTE_WIRED_HEADSET;
    if ((mask & CallAudioState.ROUTE_EARPIECE) != 0) return CallAudioState.ROUTE_EARPIECE;
    if ((mask & CallAudioState.ROUTE_BLUETOOTH) != 0) return CallAudioState.ROUTE_BLUETOOTH;
    return -1;
  }

  private String audioRouteName(int route) {
    if (route == CallAudioState.ROUTE_EARPIECE) return "手机听筒";
    if (route == CallAudioState.ROUTE_WIRED_HEADSET) return "有线耳机";
    if (route == CallAudioState.ROUTE_BLUETOOTH) return "蓝牙设备";
    return "其他音频设备";
  }

  private boolean supportsSpeakerRoute(CallAudioState audio) {
    return audio != null && (audio.getSupportedRouteMask() & CallAudioState.ROUTE_SPEAKER) != 0;
  }

  private void callPage() {
    if (!powered) return;
    if (UltraCallService.active == null) {
      if ("电话".equals(pageName)) home();
      return;
    }
    booting = false;
    releaseBoot();
    base("电话", this::callPage);
    boolean customBackground = applyCallBackground();
    LinearLayout panel = form();
    android.telecom.Call call = UltraCallService.active;
    boolean ringing = call.getState() == android.telecom.Call.STATE_RINGING;
    CallAudioState audio =
        UltraCallService.service == null ? null : UltraCallService.service.getCallAudioState();
    boolean speaker = audio != null && audio.getRoute() == CallAudioState.ROUTE_SPEAKER;
    boolean speakerAvailable = supportsSpeakerRoute(audio);
    int alternateAudioRoute = nonSpeakerAudioRoute(audio);
    boolean canSwitchAudioRoute = speaker ? alternateAudioRoute >= 0 : speakerAvailable;
    boolean callMuted = audio != null && audio.isMuted();
    String callState = UltraCallService.state();
    String number = UltraCallService.number();
    if (handset.isE71()) {
      LinearLayout header = vertical();
      panel.addView(header, new LinearLayout.LayoutParams(-1, handsetHeightPx(49, 150)));
      for (String line : new String[] {callState, number}) {
        TextView state = label(line, 24, customBackground ? Color.WHITE : fg);
        state.setGravity(Gravity.CENTER);
        fitE71Band(state, .80f);
        header.addView(state, new LinearLayout.LayoutParams(-1, 0, 1));
      }
    } else {
      TextView state = label(callState + "\n\n" + number, 31, customBackground ? Color.WHITE : fg);
      state.setGravity(Gravity.CENTER);
      panel.addView(state, new LinearLayout.LayoutParams(-1, 150));
    }
    String routeAction = speaker ? "切换到" + audioRouteName(alternateAudioRoute) : "切换到扬声器";
    String visibleRouteAction = canSwitchAudioRoute ? routeAction : "无可用替代音频路线";
    String[] labels =
        ringing
            ? new String[] {
              "接听", "拒绝", visibleRouteAction, callMuted ? "取消静音" : "静音"
            }
            : new String[] {
              "挂断", visibleRouteAction, callMuted ? "取消静音" : "静音", "发送信息"
            };
    for (String action : labels) {
      TextView button = label(action, 24, ink);
      fitE71Band(button, .73f);
      button.setGravity(Gravity.CENTER);
      button.setBackground(gradient(Color.WHITE, accent));
      button.setEnabled(!action.equals("无可用替代音频路线"));
      panel.addView(button, handset.isE71() ? new LinearLayout.LayoutParams(-1, 0, 1)
          : new LinearLayout.LayoutParams(-1, 39));
      if (action.equals("无可用替代音频路线")) continue;
      addChoice(
          button,
          () -> {
            android.telecom.Call activeCall = UltraCallService.active;
            if (activeCall == null) {
              home();
              return;
            }
            if (action.equals("接听")) activeCall.answer(VideoProfile.STATE_AUDIO_ONLY);
            else if (action.equals("拒绝") || action.equals("挂断")) activeCall.disconnect();
            else if (action.equals(routeAction)) {
              int route = speaker ? alternateAudioRoute : CallAudioState.ROUTE_SPEAKER;
              if (UltraCallService.service != null && route >= 0)
                UltraCallService.service.setAudioRoute(route);
            } else if (action.equals("静音") || action.equals("取消静音")) {
              if (UltraCallService.service != null)
                UltraCallService.service.setMuted(action.equals("静音"));
            } else if (action.equals("发送信息")) {
              startCompose(UltraCallService.number());
            }
          });
    }
    select(0);
    Runnable showOptions =
        () -> {
          String muteAction = callMuted ? "取消静音" : "静音";
          Runnable sendMessage = () -> startCompose(UltraCallService.number());
          Runnable changeMute =
              () -> {
                if (UltraCallService.service != null)
                  UltraCallService.service.setMuted(!callMuted);
              };
          Runnable hangUp =
              () -> {
                if (UltraCallService.active != null) UltraCallService.active.disconnect();
              };
          if (canSwitchAudioRoute) {
            String routeOption = speaker ? "使用" + audioRouteName(alternateAudioRoute) : "使用扬声器";
            sheet(
                "通话选项",
                new String[] {"发送信息", routeOption, muteAction, "挂断"},
                new Runnable[] {
                  sendMessage,
                  () -> {
                    int route = speaker ? alternateAudioRoute : CallAudioState.ROUTE_SPEAKER;
                    if (UltraCallService.service != null && route >= 0)
                      UltraCallService.service.setAudioRoute(route);
                  },
                  changeMute,
                  hangUp
                });
          } else {
            sheet(
                "通话选项",
                new String[] {"发送信息", muteAction, "挂断"},
                new Runnable[] {sendMessage, changeMute, hangUp});
          }
        };
    foot(
        ringing ? "接听" : "选项",
        () -> {
          if (ringing && UltraCallService.active != null)
            UltraCallService.active.answer(VideoProfile.STATE_AUDIO_ONLY);
          else if (!ringing) showOptions.run();
        },
        ringing ? "拒绝" : "挂断",
        () -> {
          if (UltraCallService.active != null) UltraCallService.active.disconnect();
          else home();
        });
  }

  private void ensureThemeBackdrop() {
    if (handset.isQd()) { releaseBackdrop(); return; }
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
      lcd.addView(themeBackdrop, 0, new FrameLayout.LayoutParams(-1, -1));
    }
    themeBackdrop.setBackground(gradient(top, bottom));
  }

  private void updateBackdropPlayback() {
    if (themeBackdrop == null) return;
    if (resumed
        && powered
        && !booting
        && !isRuntimeForeground()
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

  private void e71MediaService(String name, String description, Runnable open) {
    base(name, () -> e71MediaService(name, description, open));
    textPage(description);
    foot("打开", () -> push(open), "返回", this::back);
  }

  private String defaultHomeShortcut(int slot) {
    return (handset.isE71() ? e71Shortcuts : shortcuts)[slot];
  }

  private String homeShortcutKey(int slot) {
    return getPreferences(0).getString("home-slot-key-" + slot, defaultHomeShortcut(slot));
  }

  private String homeShortcutTitle(int slot) {
    return getPreferences(0).getString("home-slot-title-" + slot, defaultHomeShortcut(slot));
  }

  private Bitmap homeShortcutIcon(String key, String caption) {
    Bitmap icon = cachedGameIcons.get(key);
    if (icon != null) return icon;
    if (key.startsWith("android:")) {
      try {
        Drawable drawable = getPackageManager().getApplicationIcon(key.substring(8));
        Bitmap bitmap = Bitmap.createBitmap(44, 44, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, 44, 44);
        drawable.draw(new Canvas(bitmap));
        return bitmap;
      } catch (PackageManager.NameNotFoundException ignored) {
        return iconBitmap("程序管理");
      }
    }
    return iconBitmap(key.startsWith("sis:") || key.startsWith("java:") ? "SIS / Java" : caption);
  }

  private void openHomeShortcut(int slot) {
    String key = homeShortcutKey(slot), name = homeShortcutTitle(slot);
    if (key.startsWith("android:")) {
      Intent intent = getPackageManager().getLaunchIntentForPackage(key.substring(8));
      if (intent == null) notice("快捷方式失效", "应用已卸载或不可启动，请在设置中重新选择。");
      else
        try {
          startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
          notice("无法打开", errorText(e));
        }
    } else if (key.startsWith("java:")) {
      if (!new File(key.substring(5)).isDirectory()) notice("快捷方式失效", "该 Java 程序已被移除，请重新设置。");
      else push(() -> startJava(key.substring(5), name));
    } else if (key.startsWith("sis:")) {
      try {
        int uid = Integer.parseInt(key.substring(4));
        push(() -> startSymbian(uid, name));
      } catch (NumberFormatException e) {
        notice("快捷方式失效", "请重新设置此快捷方式。");
      }
    } else push(() -> launch(key));
  }

  private LcdScreenFilter loadLcdScreenFilter() {
    SharedPreferences preferences = getPreferences(0);
    LcdScreenFilter defaults = LcdScreenFilter.defaults();
    try {
      return LcdScreenFilter.normalize(
          preferences.getBoolean("lcd-filter-enabled", defaults.enabled),
          preferences.getString("lcd-filter-preset", defaults.preset),
          preferences.getInt("lcd-filter-strength", defaults.strength),
          preferences.getInt("lcd-filter-grid", defaults.pixelGrid),
          preferences.getInt("lcd-filter-scanlines", defaults.scanlines),
          preferences.getInt("lcd-filter-backlight", defaults.backlight),
          preferences.getInt("lcd-filter-warmth", defaults.warmth),
          preferences.getInt("lcd-filter-vignette", defaults.vignette),
          preferences.getInt("lcd-filter-glare", defaults.glare),
          preferences.getInt("lcd-filter-pitch", defaults.pitch),
          preferences.getString("lcd-filter-style", defaults.style),
          preferences.getInt("lcd-filter-glass", defaults.glassThickness),
          preferences.getInt("lcd-filter-frost", defaults.frost),
          preferences.getInt("lcd-filter-noise", defaults.noise));
    } catch (ClassCastException e) {
      return defaults;
    }
  }

  private void saveLcdScreenFilter() {
    getPreferences(0).edit()
        .putBoolean("lcd-filter-enabled", lcdScreenFilter.enabled)
        .putString("lcd-filter-preset", lcdScreenFilter.preset)
        .putInt("lcd-filter-strength", lcdScreenFilter.strength)
        .putInt("lcd-filter-grid", lcdScreenFilter.pixelGrid)
        .putInt("lcd-filter-scanlines", lcdScreenFilter.scanlines)
        .putInt("lcd-filter-backlight", lcdScreenFilter.backlight)
        .putInt("lcd-filter-warmth", lcdScreenFilter.warmth)
        .putInt("lcd-filter-vignette", lcdScreenFilter.vignette)
        .putInt("lcd-filter-glare", lcdScreenFilter.glare)
        .putInt("lcd-filter-pitch", lcdScreenFilter.pitch)
        .putString("lcd-filter-style", lcdScreenFilter.style)
        .putInt("lcd-filter-glass", lcdScreenFilter.glassThickness)
        .putInt("lcd-filter-frost", lcdScreenFilter.frost)
        .putInt("lcd-filter-noise", lcdScreenFilter.noise).apply();
  }

  private void setLcdScreenFilter(LcdScreenFilter filter, boolean save) {
    lcdScreenFilter = filter;
    applyEffectiveLcdScreenFilter();
    if (save) saveLcdScreenFilter();
  }

  /** A raw 1x game frame bypasses both pixel filters and the optional LCD glass layer. */
  private boolean foregroundGameIsRaw1x() {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    if (javaRunning && javaTaskId.equals(activeTaskId)) return graphics.getUpscale(true) == 1;
    if (nativeRunning && nativeTaskId.equals(activeTaskId)) return graphics.getUpscale(false) == 1;
    return mrpGame != null && graphics.getMrpUpscale() == 1;
  }

  private void applyEffectiveLcdScreenFilter() {
    boolean raw = foregroundGameIsRaw1x();
    LcdScreenFilter effective = raw ? LcdScreenFilter.defaults() : lcdScreenFilter;
    if (lcd != null) lcd.setScreenFilter(effective);
    LcdRuntimeColorBridge.apply(raw ? null : effective);
  }

  private String lcdFilterValue(LcdScreenFilter.Control control) {
    int value = lcdScreenFilter.value(control);
    if (control == LcdScreenFilter.Control.PITCH) return value + "×";
    if (control == LcdScreenFilter.Control.WARMTH)
      return value == 0 ? "中性" : (value < 0 ? "冷 " : "暖 ") + Math.abs(value);
    return value + "%";
  }

  private void lcdScreenFilterSettings() {
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("滤镜开关", lcdScreenFilter.enabled ? "已启用" : "已关闭", "enabled"));
    rows.add(new DeviceServices.Row("质感预设",
        LcdScreenFilter.presetLabel(lcdScreenFilter.preset), "preset"));
    rows.add(new DeviceServices.Row("渲染风格",
        LcdScreenFilter.styleLabel(lcdScreenFilter.style), "style"));
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      rows.add(new DeviceServices.Row(control.label, lcdFilterValue(control), control.name()));
    rows.add(new DeviceServices.Row("预览与说明", "全 LCD 生效 · 参数自动保存", "preview"));
    rows.add(new DeviceServices.Row("恢复默认", "关闭滤镜并还原参数", "reset"));
    list("LCD全局滤镜", rows, row -> {
      switch (row.key) {
        case "enabled":
          setLcdScreenFilter(lcdScreenFilter.withEnabled(!lcdScreenFilter.enabled), true);
          lcdScreenFilterSettings();
          break;
        case "preset":
          push(this::lcdScreenFilterPresets);
          break;
        case "style":
          push(this::lcdRenderStyles);
          break;
        case "preview":
          push(() -> lcdScreenFilterControl(LcdScreenFilter.Control.STRENGTH));
          break;
        case "reset":
          setLcdScreenFilter(LcdScreenFilter.defaults(), true);
          lcdScreenFilterSettings();
          break;
        default:
          LcdScreenFilter.Control control = LcdScreenFilter.Control.valueOf(row.key);
          push(() -> lcdScreenFilterControl(control));
      }
    }, this::lcdScreenFilterSettings);
    foot("选择", this::accept, "返回", this::back);
  }

  private void lcdScreenFilterPresets() {
    List<DeviceServices.Row> rows = new ArrayList<>();
    for (String id : LcdScreenFilter.presetIds()) {
      String detail;
      switch (id) {
        case LcdScreenFilter.OFF: detail = "关闭滤镜并恢复默认参数"; break;
        case LcdScreenFilter.TFT: detail = "RGB 栅格、轻微纹理与背光"; break;
        case LcdScreenFilter.IPS: detail = "轻纹理、柔和反光与边缘层次"; break;
        case LcdScreenFilter.STN: detail = "较粗纹理、暖色与雾感"; break;
        case LcdScreenFilter.GLASS: detail = "玻璃厚边、表面反射与细微纹理"; break;
        case LcdScreenFilter.GREEN_LCD: detail = "经典绿色单色像素与玻璃表面"; break;
        case LcdScreenFilter.AMBER_LCD: detail = "琥珀单色、扫描纹理与细噪点"; break;
        default: detail = "早期诺基亚的低对比绿灰屏";
      }
      rows.add(new DeviceServices.Row(LcdScreenFilter.presetLabel(id), detail, id));
    }
    list("LCD屏幕风格", rows, row -> {
      setLcdScreenFilter(LcdScreenFilter.preset(row.key), true);
      back();
    }, this::lcdScreenFilterPresets);
    foot("应用", this::accept, "返回", this::back);
  }

  private void lcdRenderStyles() {
    List<DeviceServices.Row> rows = new ArrayList<>();
    for (String style : LcdScreenFilter.styleIds()) {
      String detail = style.equals(lcdScreenFilter.style) ? "当前渲染风格" : "独立调节；保留玻璃与纹理参数";
      if (LcdScreenFilter.LOW_COLOR.equals(style)) detail += " · 降低饱和度";
      rows.add(new DeviceServices.Row(LcdScreenFilter.styleLabel(style), detail, style));
    }
    list("LCD渲染风格", rows, row -> {
      setLcdScreenFilter(lcdScreenFilter.withStyle(row.key).withEnabled(true), true);
      back();
    }, this::lcdRenderStyles);
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(lcdScreenFilter.style)) select(i);
    foot("应用", this::accept, "返回", this::back);
  }

  private void lcdScreenFilterControl(LcdScreenFilter.Control control) {
    base(control.label, () -> lcdScreenFilterControl(control));
    ScrollView scroll = new ScrollView(this);
    LinearLayout form = vertical();
    form.setPadding(12, 8, 12, 8);
    TextView valueLabel = label("", 23, fg);
    form.addView(valueLabel, new LinearLayout.LayoutParams(-1, 32));
    SeekBar slider = new SeekBar(this);
    slider.setContentDescription(control.label);
    slider.setMax(control.max - control.min);
    slider.setProgress(lcdScreenFilter.value(control) - control.min);
    form.addView(slider, new LinearLayout.LayoutParams(-1, 44));
    TextView guide = label("拖动调节；左右键微调。左软键开关对比，调整即启用。", 16, fg);
    form.addView(guide, new LinearLayout.LayoutParams(-1, -2));
    TextView light = label("LCD  Aa 123  中文文字", 22, Color.BLACK);
    light.setBackgroundColor(Color.WHITE);
    form.addView(light, new LinearLayout.LayoutParams(-1, 38));
    LinearLayout bars = new LinearLayout(this);
    for (int color : new int[] {Color.RED, Color.GREEN, Color.BLUE, Color.CYAN,
        Color.MAGENTA, Color.YELLOW, Color.GRAY, Color.WHITE}) {
      View swatch = new View(this);
      swatch.setBackgroundColor(color);
      bars.addView(swatch, new LinearLayout.LayoutParams(0, 26, 1));
    }
    form.addView(bars, new LinearLayout.LayoutParams(-1, 26));
    TextView dark = label("黑底层次  ░ ▒ ▓  Aa", 21, Color.WHITE);
    dark.setBackgroundColor(Color.BLACK);
    form.addView(dark, new LinearLayout.LayoutParams(-1, 36));
    TextView scope = label("模拟内容颜色与像素、背光、厚玻璃、磨砂微纹和固定细噪点。总强度 0% 为原画；磨砂是表面纹理，不模糊文字。参数自动保存。", 15, fg);
    form.addView(scope, new LinearLayout.LayoutParams(-1, -2));
    scroll.addView(form);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar bar, int progress, boolean user) {
        if (user) {
          setLcdScreenFilter(lcdScreenFilter.withControl(control, progress + control.min)
              .withEnabled(true), false);
          updateLcdFilterControlLabel(control, valueLabel);
        }
      }
      public void onStartTrackingTouch(SeekBar bar) {}
      public void onStopTrackingTouch(SeekBar bar) { saveLcdScreenFilter(); }
    });
    pageDirection = direction -> {
      if ("LEFT".equals(direction) || "RIGHT".equals(direction)) {
        int step = control == LcdScreenFilter.Control.PITCH ? 1 : 5;
        int value = control.normalize(lcdScreenFilter.value(control)
            + ("LEFT".equals(direction) ? -step : step));
        slider.setProgress(value - control.min);
        setLcdScreenFilter(lcdScreenFilter.withControl(control, value).withEnabled(true), true);
        updateLcdFilterControlLabel(control, valueLabel);
      } else scrollReadingPage(body, direction);
    };
    updateLcdFilterControlLabel(control, valueLabel);
  }

  private void updateLcdFilterControlLabel(LcdScreenFilter.Control control, TextView label) {
    label.setText(lcdFilterValue(control) + (lcdScreenFilter.enabled ? " · 已启用" : " · 已关闭"));
    foot(lcdScreenFilter.enabled ? "关滤镜" : "启滤镜", () -> {
      setLcdScreenFilter(lcdScreenFilter.withEnabled(!lcdScreenFilter.enabled), true);
      updateLcdFilterControlLabel(control, label);
    }, "返回", this::back);
  }

  private float handsetScaleForContent() {
    if (shell != null && shell.scale > 0) return shell.scale;
    android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
    return Math.max(.01f, Math.min(metrics.widthPixels / (float) handset.width,
        metrics.heightPixels / (float) handset.height));
  }

  private int lcdContentWidth() {
    if (handset.isE71()) return Math.max(1, Math.round(handset.lcdWidth * handsetScaleForContent()));
    return LcdDisplayPolicy.width(lcdRotation, isV5Handset(), false);
  }

  private int lcdContentHeight() {
    if (handset.isE71()) return Math.max(1, Math.round(handset.lcdHeight * handsetScaleForContent()));
    return LcdDisplayPolicy.height(lcdRotation, isV5Handset(), false);
  }

  /** Existing dialogs must also fit when the sensor rotates an already open overlay. */
  private void fitOverlayToLcd() {
    if (overlay == null) return;
    for (int index = 0; index < overlay.getChildCount(); index++) {
      View child = overlay.getChildAt(index);
      if (!(child.getLayoutParams() instanceof FrameLayout.LayoutParams)) continue;
      FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
      int[] preferred = overlayPreferredSizes.get(child);
      if (preferred == null) {
        preferred = new int[] {params.width, params.height};
        overlayPreferredSizes.put(child, preferred);
      }
      int width =
          preferred[0] > 0
              ? Math.min(
                  preferred[0],
                  Math.max(1, lcdContentWidth() - params.leftMargin - params.rightMargin - 12))
              : preferred[0];
      int height =
          preferred[1] > 0
              ? Math.min(
                  preferred[1],
                  Math.max(1, lcdContentHeight() - params.topMargin - params.bottomMargin - 12))
              : preferred[1];
      if (params.width != width || params.height != height) {
        params.width = width;
        params.height = height;
        child.setLayoutParams(params);
      }
    }
  }

  private String gameLayoutKey() {
    return "game-layout-v3:" + handset.id + ":" + gameLayoutId + ":"
        + (lcdRotation % 180 == 0 ? LcdDisplayPolicy.DEFAULT_MODE : "landscape");
  }

  private boolean defaultGameControls() {
    if (portableGames != null) return portableGames.needsVirtualControls();
    if (mrpGame != null || maopaoCommunity != null || brickGame != null) return true;
    return GameLayoutPolicy.needsJavaKeys(gameSourceWidth, gameSourceHeight);
  }

  private int gameOrientationForMode(String mode) {
    if (gameLayoutId.startsWith("java:"))
      return JavaResolutionPolicy.hostRotation(mode, lcdRotationMode, lcdSensorRotation,
          javaOrientationHint, gameSourceWidth, gameSourceHeight);
    return GameLayoutPolicy.rotation(mode, gameSourceWidth, gameSourceHeight, lcdSensorRotation);
  }

  private void applyGameOrientation() {
    if (gameLayoutId.isEmpty() || !gameLayoutVisible || portableGames != null) return;
    String mode = getPreferences(0).getString("game-rotation:" + gameLayoutId, "auto");
    int rotation = gameOrientationForMode(mode);
    if (lcdRotation != rotation) {
      if (shell != null) shell.cancelHold();
      lcdRotation = rotation;
      loadedGameLayoutKey = "";
      loadGameLayout(false);
      restoreLcdGeometry();
    }
  }

  private void beginGameLayout(String id, int width, int height, boolean controls) {
    if (!isV5Handset() || id == null || id.isEmpty()) return;
    String mode = getPreferences(0).getString("game-virtual-keys:" + id, "auto");
    boolean auto = !id.startsWith("sis:")
        && (controls || GameLayoutPolicy.needsJavaKeys(width, height));
    boolean visible = "show".equals(mode) || (!"hide".equals(mode) && auto);
    boolean changed = !id.equals(gameLayoutId) || width != gameSourceWidth
        || height != gameSourceHeight || visible != gameControls;
    gameLayoutId = id;
    gameSourceWidth = Math.max(1, width);
    gameSourceHeight = Math.max(1, height);
    gameControls = visible;
    gameLayoutVisible = true;
    if (changed) loadedGameLayoutKey = "";
    updateLcdSensorListener();
    applyGameOrientation();
    loadGameLayout(false);
    restoreLcdGeometry();
  }

  private void endGameLayout(String id) {
    if (id == null || !id.equals(gameLayoutId)) return;
    gameLayoutVisible = false;
    loadedGameLayoutKey = "";
    updateLcdSensorListener();
    lcdRotation = LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation);
    restoreLcdGeometry();
    if (shell != null) shell.framelessView.invalidate();
  }

  private FramelessLayout defaultGameLayoutForRotation(int rotation) {
    FramelessLayout next = new FramelessLayout(true);
    next.resetGame(LcdDisplayPolicy.PORTRAIT_WIDTH, LcdDisplayPolicy.PORTRAIT_HEIGHT,
        gameSourceWidth, gameSourceHeight, gameControls);
    if (portableGames != null && portableGames.needsVirtualControls())
      V5ControlLayouts.applyConsoleDefaults(next, portableGames.virtualControlProfile());
    int width = rotation % 180 == 0 ? 360 : 640;
    int height = rotation % 180 == 0 ? 640 : 360;
    V5ControlLayouts.fitDirectionPad(next, width, height);
    return next;
  }

  private void loadGameLayout(boolean reset) {
    if (shell == null || !isV5Handset() || !gameLayoutVisible) return;
    ensureNokia700ControlsAttached();
    String key = gameLayoutKey();
    if (!reset && key.equals(loadedGameLayoutKey)) return;
    String saved = reset ? "" : getPreferences(0).getString(key, "");
    FramelessLayout next = saved.isEmpty()
        ? defaultGameLayoutForRotation(lcdRotation) : FramelessLayout.decode(saved, true);
    shell.framelessLayout.replaceWith(next);
    loadedGameLayoutKey = key;
    applyGameViewport();
    shell.framelessView.invalidate();
  }

  private void applyGameViewport() {
    if (!isV5Handset() || !gameLayoutVisible || body == null || shell == null) return;
    View screen = null;
    if (javaViewport != null && javaTaskId.equals(activeTaskId)) screen = javaViewport;
    else if (nativeTexture != null && nativeTaskId.equals(activeTaskId)) screen = nativeTexture;
    else if (portableGames != null) {
      portableGames.setGameScreenBounds(shell.framelessLayout.item(FramelessLayout.LCD));
      ensureNokia700ControlsAttached();
      shell.framelessView.bringToFront();
      if (overlay != null) overlay.bringToFront();
      return;
    } else if (mrpGame != null) screen = mrpGame;
    else if (maopaoCommunity != null) screen = maopaoCommunity;
    else if (brickGame != null) screen = brickGame;
    if (screen == null || screen.getParent() != body) return;
    if (screen == brickGame && brickGame.isOriginalHandheldPresentation()) {
      ViewGroup.LayoutParams current = screen.getLayoutParams();
      if (!(current instanceof FrameLayout.LayoutParams) || current.width != -1 || current.height != -1
          || ((FrameLayout.LayoutParams) current).leftMargin != 0
          || ((FrameLayout.LayoutParams) current).topMargin != 0)
        screen.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
      ensureNokia700ControlsAttached();
      shell.framelessView.bringToFront();
      if (overlay != null) overlay.bringToFront();
      return;
    }
    FramelessLayout.Item item = shell.framelessLayout.item(FramelessLayout.LCD);
    int w = Math.max(1, body.getWidth() > 0 ? body.getWidth() : lcdContentWidth());
    int h = Math.max(1, body.getHeight() > 0 ? body.getHeight() : lcdContentHeight());
    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
        Math.max(1, Math.round(w * item.width)), Math.max(1, Math.round(h * item.height)), Gravity.TOP | Gravity.LEFT);
    params.leftMargin = Math.round(w * item.left);
    params.topMargin = Math.round(h * item.top);
    ViewGroup.LayoutParams old = screen.getLayoutParams();
    if (old instanceof FrameLayout.LayoutParams) {
      FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) old;
      if (p.width == params.width && p.height == params.height
          && p.leftMargin == params.leftMargin && p.topMargin == params.topMargin) {
        ensureNokia700ControlsAttached();
        shell.framelessView.bringToFront();
        if (overlay != null) overlay.bringToFront();
        return;
      }
    }
    screen.setLayoutParams(params);
    ensureNokia700ControlsAttached();
    shell.framelessView.bringToFront();
    if (overlay != null) overlay.bringToFront();
  }

  private void applyLcdGeometry() {
    if (lcd == null || shell == null || !(shell.scale > 0)) return;
    fitOverlayToLcd();
    float left = shell.ox + handset.lcdLeft * shell.scale;
    float top = shell.oy + handset.lcdTop * shell.scale;
    float width = handset.lcdWidth * shell.scale;
    float height = handset.lcdHeight * shell.scale;
    if (handset.isFrameless()) {
      FramelessLayout.Item item = shell.framelessLayout.item(FramelessLayout.LCD);
      left = item.left * shell.getWidth(); top = item.top * shell.getHeight();
      width = item.width * shell.getWidth(); height = item.height * shell.getHeight();
    }
    if (mediaWindowFullscreen) {
      left = 0; top = 0; width = shell.getWidth(); height = shell.getHeight();
    }
    if (!mediaWindowFullscreen && handset.isQd()) {
      // The photographed bezel is slightly wider than 176:208. Keep the QD LCD
      // square-pixel and centered rather than stretching the guest framebuffer.
      float fit = Math.min(width / lcdContentWidth(), height / lcdContentHeight());
      float fittedWidth = lcdContentWidth() * fit;
      float fittedHeight = lcdContentHeight() * fit;
      left += (width - fittedWidth) / 2f;
      top += (height - fittedHeight) / 2f;
      width = fittedWidth;
      height = fittedHeight;
    }
    float[] geometry = LcdDisplayPolicy.transform(
        lcdRotation, left, top, width, height, isV5Handset(), handset.isE71());
    lcd.setPivotX(0);
    lcd.setPivotY(0);
    lcd.setRotation(lcdRotation);
    lcd.setScaleX(geometry[0]);
    lcd.setScaleY(geometry[1]);
    lcd.setTranslationX(geometry[2]);
    lcd.setTranslationY(geometry[3]);
    lcd.invalidateOutline();
    fitBootVideo();
    if (nativeTexture != null) nativeTexture.setDisplayPixelScale(geometry[0], geometry[1]);
    if (javaViewport != null)
      javax.microedition.lcdui.Canvas.setHostPresentationPixelScale(geometry[0], geometry[1]);
  }

  private void restoreLcdGeometry() {
    if (shell == null || lcd == null) return;
    lcd.setContentRotation(lcdRotation, isV5Handset(), handset.isE71());
    // Do not call layout() from resume/focus callbacks: it clears FORCE_LAYOUT before the
    // window traversal can remeasure retained pages and game surfaces.
    lcd.requestContentLayout();
    shell.requestLayout();
    shell.invalidate();
  }

  private boolean usesLcdSensor() {
    if (portableGames != null)
      return portableGames.usesSensorRotation()
          || portableGames.followsHostRotation() && "auto".equals(lcdRotationMode);
    if (gameLayoutVisible && !gameLayoutId.isEmpty())
      return "sensor".equals(getPreferences(0).getString("game-rotation:" + gameLayoutId, "auto"));
    return "auto".equals(lcdRotationMode);
  }

  private void updateLcdSensorListener() {
    if (lcdOrientationListener == null) return;
    if (resumed && usesLcdSensor() && lcdOrientationListener.canDetectOrientation())
      lcdOrientationListener.enable();
    else {
      lcdOrientationListener.disable();
      handler.removeCallbacks(lcdRotationCommit);
    }
  }

  private void resetLcdAutoRotation() {
    handler.removeCallbacks(lcdRotationCommit);
    lcdAutoRotation.reset(lcdSensorRotation);
  }

  private void scheduleLcdAutoRotation() {
    handler.removeCallbacks(lcdRotationCommit);
    if (!resumed || !usesLcdSensor()) return;
    long delay = lcdAutoRotation.nextDelayMillis(SystemClock.elapsedRealtime());
    if (delay >= 0) handler.postDelayed(lcdRotationCommit, Math.max(1, delay));
  }

  private void commitLcdAutoRotation() {
    if (!resumed || !usesLcdSensor()) return;
    lcdSensorRotation = lcdAutoRotation.settle(SystemClock.elapsedRealtime());
    setLcdRotation(LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation));
    scheduleLcdAutoRotation();
  }

  private void setLcdRotation(int rotation) {
    if (mediaWindowFullscreen || browserPreviousLcdRotation >= 0) return;
    if (portableGames != null) {
      portableLcdRotation = handset.isQd() ? 0 : LcdDisplayPolicy.normalizeRotation(rotation);
      if (portableGames.usesSensorRotation()) rotation = LcdDisplayPolicy.rotation("auto", lcdSensorRotation);
      else if (!portableGames.followsHostRotation()) return;
    }
    if (gameLayoutVisible && !gameLayoutId.isEmpty() && portableGames == null) {
      String mode = getPreferences(0).getString("game-rotation:" + gameLayoutId, "auto");
      rotation = gameOrientationForMode(mode);
    }
    int normalized = handset.isQd() ? 0 : LcdDisplayPolicy.normalizeRotation(rotation);
    if (lcdRotation == normalized) return;
    if (isV5Handset() && gameLayoutVisible) {
      if (shell != null) shell.cancelHold();
      releaseRuntimeInput();
      lcdRotation = normalized;
      loadedGameLayoutKey = "";
      loadGameLayout(false);
      if (camera != null) camera.setDisplayRotation(lcdRotation);
      restoreLcdGeometry();
      return;
    }
    if (shell != null) shell.cancelHold();
    releaseRuntimeInput();
    if (browser != null) browser.releaseInputForOverlay();
    lcdRotation = normalized;
    loadGameLayout(false);
    if (camera != null) camera.setDisplayRotation(lcdRotation);
    restoreLcdGeometry();
  }

  private void rotationSettings() {
    if (handset.isQd()) {
      base("QD 屏幕方向", this::rotationSettings);
      textPage("N-Gage QD 自动使用横向机身；中央 LCD 保持 176×208 竖向比例。切换其他机身后恢复原有内屏方向设置。");
      foot("机身", () -> push(this::handsetSettings), "返回", this::back);
      return;
    }
    List<DeviceServices.Row> rows =
        Arrays.asList(
            new DeviceServices.Row("自动旋转", "方向稳定约 0.8 秒后旋转内屏，轻晃和斜放不切换", "auto"),
            new DeviceServices.Row("竖屏", "固定正常竖向显示", "portrait"),
            new DeviceServices.Row("横屏（顺时针）", "仅内容向右旋转 90°", "landscape"),
            new DeviceServices.Row("横屏（逆时针）", "仅内容向左旋转 90°", "landscape-reverse"));
    list(
        "屏幕旋转",
        rows,
        row -> {
          lcdRotationMode = row.key;
          getPreferences(0).edit().putString("lcd-rotation", row.key).apply();
          // Keep the current view while auto mode waits for a fresh, stable sensor direction.
          if ("auto".equals(row.key)) lcdSensorRotation = (360 - lcdRotation) % 360;
          resetLcdAutoRotation();
          if (lcdOrientationListener != null) {
            lcdOrientationListener.disable();
            if (resumed && "auto".equals(row.key) && lcdOrientationListener.canDetectOrientation())
              lcdOrientationListener.enable();
          }
          setLcdRotation(LcdDisplayPolicy.rotation(lcdRotationMode, lcdSensorRotation));
          rotationSettings();
        },
        this::rotationSettings);
    for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(lcdRotationMode)) select(n);
    foot("应用", this::accept, "返回", this::back);
  }

  private static String gameFrameRateLabel(String mode) {
    if ("30".equals(mode)) return "30 FPS";
    if ("60".equals(mode)) return "60 FPS";
    if ("unlimited".equals(mode)) return "无限制";
    return "游戏原生帧数";
  }

  private String mrpFilterSummary(String filter, int scale) {
    String saved = GameGraphicsPolicy.filterLabel(filter);
    return scale == 1 ? "已保存：" + saved + "；1×时旁路" : saved;
  }

  private void gameSettings() {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    list(
        "游戏设置",
        Arrays.asList(
            new DeviceServices.Row("Java 游戏设置", GameGraphicsPolicy.filterLabel(graphics.getFilter(true))
                + " · " + GameGraphicsPolicy.upscaleLabel(graphics.getUpscale(true)), "java"),
            new DeviceServices.Row("Java 内部逻辑分辨率",
                graphics.getJavaInternalWidth() + "×" + graphics.getJavaInternalHeight() + " · 每个 Canvas 像素", "java-resolution"),
            new DeviceServices.Row("SIS 游戏设置", GameGraphicsPolicy.filterLabel(graphics.getFilter(false))
                + " · " + GameGraphicsPolicy.upscaleLabel(graphics.getUpscale(false)), "sis"),
            new DeviceServices.Row("冒泡 / MRP 游戏设置", mrpFilterSummary(graphics.getMrpFilter(), graphics.getMrpUpscale())
                + " · " + GameGraphicsPolicy.mrpPresentationLabel(graphics.getMrpUpscale()), "mrp")),
        row -> push(() -> {
          if ("mrp".equals(row.key)) mrpGraphicsOptions(false);
          else if ("java-resolution".equals(row.key)) javaResolutionOptions();
          else gameTypeSettings("java".equals(row.key));
        }),
        this::gameSettings);
    foot("选择", this::accept, "返回", this::back);
  }

  private void gameTypeSettings(boolean javaGame) {
    GameFrameRateSettings rates = new GameFrameRateSettings(this);
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    List<DeviceServices.Row> rows = new ArrayList<>(Arrays.asList(
        new DeviceServices.Row("帧数限制", gameFrameRateLabel(javaGame ? rates.getJavaMode() : rates.getSisMode()), "fps"),
        new DeviceServices.Row("画面滤镜", GameGraphicsPolicy.filterLabel(graphics.getFilter(javaGame)), "filter"),
        new DeviceServices.Row("复合滤镜", "组合预设与最多三层自定义叠加", "composite"),
        new DeviceServices.Row("渲染分辨率倍率", GameGraphicsPolicy.upscaleLabel(graphics.getUpscale(javaGame)), "upscale")));
    if (javaGame) {
      rows.add(new DeviceServices.Row("内部逻辑分辨率",
          graphics.getJavaInternalWidth() + "×" + graphics.getJavaInternalHeight(), "resolution"));
      rows.add(new DeviceServices.Row("画面比例", graphics.isStretch(true) ? "拉伸全屏" : "保持比例", "aspect"));
    } else if (eka.getProfile().supportsBitmapReconstruction()) {
      rows.add(new DeviceServices.Row("位图自动高清", graphics.isSisBitmapReconstructionEnabled()
          ? "已开启，随 2×、3×、4× 重建重复像素" : "已关闭，仅使用内核倍率和所选滤镜", "bitmap"));
    }
    rows.add(new DeviceServices.Row("当前运行状态", "查看实际渲染倍率、滤镜与兼容回退", "status"));
    rows.add(new DeviceServices.Row("分辨率与滤镜说明", "高倍率绘图、位图重建与复合滤镜", "help"));
    list(
        (javaGame ? "Java" : "SIS") + " 游戏设置",
        rows,
        row -> {
          if ("fps".equals(row.key)) push(() -> gameFrameRateOptions(javaGame));
          else if ("filter".equals(row.key)) push(() -> gameFilterOptions(javaGame));
          else if ("composite".equals(row.key)) push(() -> gameCompositePresets(javaGame));
          else if ("upscale".equals(row.key)) push(() -> gameUpscaleOptions(javaGame));
          else if ("resolution".equals(row.key) && javaGame) push(this::javaResolutionOptions);
          else if ("aspect".equals(row.key) && javaGame) push(this::javaAspectOptions);
          else if ("bitmap".equals(row.key)) {
            graphics.setSisBitmapReconstructionEnabled(!graphics.isSisBitmapReconstructionEnabled());
            applyLiveGameGraphics(false);
            gameTypeSettings(false);
            select(rows.indexOf(row));
          }
          else if ("status".equals(row.key)) {
            String status = javaGame ? javax.microedition.lcdui.Canvas.getRenderScaleStatus()
                + "。" + javax.microedition.lcdui.Canvas.getPresentationStatus()
                : nativePresentation == null ? "尚无运行中的 SIS 画面" : nativePresentation.getGraphicsStatus();
            notice("当前运行状态", status);
          }
          else notice("分辨率与滤镜", "倍率与像素滤镜分别设置：1× 强制旁路游戏重建滤镜及全局 LCD 质感层，保留原生像素；选定滤镜偏好保存在设置中，切换到 2× 以上才恢复。"
              + "Java 2×/3×/4× 会提高 Canvas 文字、矢量与绘图缓冲的栅格精度，逻辑布局尺寸不变；固定分辨率位图只保留源像素，不再偷偷自动做 xBR 类重建。"
              + "SIS、SISX 和 N-Gage 共用 EKA 倍率。5320、E72i 和 QD 默认在所选滤镜前按倍率重建重复像素。要保留原始像素，可关闭“位图自动高清”并选择“原始像素”。“固定画面高清”会强制按逻辑网格重建一次。"
              + "HQX / xBR 是可单独选择的像素边缘重建滤镜，不等同于原生超分辨率；1× 时旁路。复合滤镜最多三层，按顺序执行。"
              + "MRP 的 Mythroad 客体画面保持固定逻辑帧缓冲，1×—4× 只改变呈现/重采样尺寸，并不生成原素材没有的真实超分细节。资源限制和各运行时回退见当前运行状态。");
        },
        () -> gameTypeSettings(javaGame));
    foot("选择", this::accept, "返回", this::back);
  }

  private void javaResolutionOptions() {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    int currentWidth = graphics.getJavaInternalWidth(), currentHeight = graphics.getJavaInternalHeight();
    List<DeviceServices.Row> resolutions = new ArrayList<>();
    int[][] sizes = JavaResolutionPolicy.presets();
    for (int[] size : sizes) resolutions.add(new DeviceServices.Row(size[0] + "×" + size[1],
        "改变 Java 游戏逻辑屏幕尺寸；画面完整适配 LCD", size[0] + "x" + size[1]));
    resolutions.add(new DeviceServices.Row("自定义宽高", "当前：" + currentWidth + "×" + currentHeight
        + "；每边 64..1280", "custom"));
    list("Java 内部逻辑分辨率", resolutions, row -> {
      if ("custom".equals(row.key)) {
        push(this::javaResolutionEditor);
        return;
      }
      String[] parts = row.key.split("x");
      saveJavaResolution(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), false);
    }, this::javaResolutionOptions);
    select(JavaResolutionPolicy.selectionIndex(currentWidth, currentHeight));
    foot("应用", this::accept, "返回", this::back);
  }

  private void javaResolutionEditor() {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    base("自定义 Java 分辨率", this::javaResolutionEditor);
    LinearLayout panel = form();
    LinearLayout dimensions = new LinearLayout(this);
    panel.addView(dimensions, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout widthColumn = vertical(), heightColumn = vertical();
    dimensions.addView(widthColumn, new LinearLayout.LayoutParams(0, -2, 1));
    dimensions.addView(heightColumn, new LinearLayout.LayoutParams(0, -2, 1));
    widthColumn.addView(label("宽度（像素）", 20, fg), new LinearLayout.LayoutParams(-1, handsetHeightPx(16, 25)));
    EditText width = field(widthColumn, "宽度", "" + graphics.getJavaInternalWidth(), true, 46);
    heightColumn.addView(label("高度（像素）", 20, fg), new LinearLayout.LayoutParams(-1, handsetHeightPx(16, 25)));
    EditText height = field(heightColumn, "高度", "" + graphics.getJavaInternalHeight(), true, 46);
    width.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    height.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    width.setSelectAllOnFocus(true);
    height.setSelectAllOnFocus(true);
    TextView message = label("每边 64..1280；上下键切换宽高。", 18, fg);
    panel.addView(message, new LinearLayout.LayoutParams(-1, handsetHeightPx(24, 46)));
    innerKeyboard(panel, width, false);
    width.selectAll();
    Runnable save = () -> {
      final int parsedWidth, parsedHeight;
      try {
        parsedWidth = JavaResolutionPolicy.parseDimension(width.getText().toString());
      } catch (IllegalArgumentException invalid) {
        javaResolutionInputError(width, message, "宽度：" + invalid.getMessage());
        return;
      }
      try {
        parsedHeight = JavaResolutionPolicy.parseDimension(height.getText().toString());
      } catch (IllegalArgumentException invalid) {
        javaResolutionInputError(height, message, "高度：" + invalid.getMessage());
        return;
      }
      saveJavaResolution(parsedWidth, parsedHeight, true);
    };
    keyboardComplete = save;
    foot("保存", save, "取消", this::back);
  }

  private void javaResolutionInputError(EditText field, TextView message, String error) {
    message.setText(error);
    field.requestFocus();
    editing = field;
    selectFormControl(field);
    field.selectAll();
    playEffect(NokiaSoundEffects.Effect.ERROR);
  }

  private void saveJavaResolution(int width, int height, boolean fromEditor) {
    new GameGraphicsSettings(this).setJavaInternalSize(width, height);
    boolean running = javaRunning;
    boolean live = running && setInlineCanvasResolution(width, height);
    String result = live ? "已通知当前游戏尺寸改变；少数固定布局游戏需重新启动。"
        : running ? "当前游戏尚未确认尺寸更新，请重新启动 Java 游戏后应用。"
        : "下次启动 Java 游戏时应用。";
    if (fromEditor) back();
    else javaResolutionOptions();
    notice("Java 内部分辨率已保存", width + "×" + height + "。" + result
        + "此设置不是高清倍率，LCD 内仍完整显示画面。");
  }

  private void javaAspectOptions() {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    List<DeviceServices.Row> rows = Arrays.asList(
        new DeviceServices.Row("保持比例", "按游戏原始比例显示，空余区域留边", "fit"),
        new DeviceServices.Row("拉伸全屏", "铺满内屏可用游戏区域，画面比例可能改变", "stretch"));
    list("Java 画面比例", rows, row -> {
      graphics.setStretch(true, "stretch".equals(row.key));
      String result = applyLiveGameGraphics(true);
      javaAspectOptions();
      notice("Java 画面比例已更新", row.title + "。" + result);
    }, this::javaAspectOptions);
    select(graphics.isStretch(true) ? 1 : 0);
    foot("选择", this::accept, "返回", this::back);
  }

  private void gameFilterOptions(boolean javaGame) {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    String selected = graphics.getFilter(javaGame);
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("复合滤镜", "组合预设 / 自定义最多三层", "composite"));
    if (!javaGame) rows.add(new DeviceServices.Row("固定画面高清",
        "适合位图游戏，按 2× / 3× / 4× 倍率用 HQX 重建像素边缘，1× 关闭", GameGraphicsPolicy.SIS_FIXED));
    for (String filter : GameGraphicsPolicy.filters()) {
      rows.add(new DeviceServices.Row(GameGraphicsPolicy.filterLabel(filter),
          GameGraphicsPolicy.filterDescription(filter), filter));
    }
    list((javaGame ? "Java" : "SIS") + " 画面滤镜", rows,
        row -> {
          if ("composite".equals(row.key)) {
            push(() -> gameCompositePresets(javaGame));
            return;
          }
          graphics.setFilter(javaGame, row.key);
          String result = applyLiveGameGraphics(javaGame);
          if (GameGraphicsPolicy.SIS_FIXED.equals(row.key) && graphics.getUpscale(false) == 1)
            result = "已保存，选择 2×、3× 或 4× 后启用。";
          gameFilterOptions(javaGame);
          notice("滤镜设置已更新", row.title + "。" + result);
        }, () -> gameFilterOptions(javaGame));
    for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(selected)
        || (selected.contains("+") && "composite".equals(rows.get(n).key))) select(n);
    foot("应用", this::accept, "返回", this::back);
  }

  private void gameCompositePresets(boolean javaGame) {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    String selected = graphics.getFilter(javaGame);
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("自定义组合", "选择一至三层，按顺序叠加", "custom"));
    for (String preset : GameGraphicsPolicy.compositePresets())
      rows.add(new DeviceServices.Row(GameGraphicsPolicy.filterLabel(preset),
          GameGraphicsPolicy.filterDescription(preset), preset));
    list((javaGame ? "Java" : "SIS") + " 复合滤镜", rows, row -> {
      if ("custom".equals(row.key)) {
        List<String> draft = new ArrayList<>(Arrays.asList(GameGraphicsPolicy.normalizeFilter(selected).split("\\+")));
        push(() -> gameCompositeEditor(javaGame, draft));
        return;
      }
      graphics.setFilter(javaGame, row.key);
      String result = applyLiveGameGraphics(javaGame);
      gameCompositePresets(javaGame);
      notice("复合滤镜已更新", row.title + "。" + result);
    }, () -> gameCompositePresets(javaGame));
    for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(selected)) select(n);
    foot("选择", this::accept, "返回", this::back);
  }

  private void gameCompositeEditor(boolean javaGame, List<String> draft) {
    String chain = android.text.TextUtils.join("+", draft);
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("应用当前组合", GameGraphicsPolicy.filterLabel(chain), "apply"));
    for (int n = 0; n < draft.size(); n++)
      rows.add(new DeviceServices.Row("第 " + (n + 1) + " 层", GameGraphicsPolicy.filterLabel(draft.get(n)), "" + n));
    if (draft.size() < 3)
      rows.add(new DeviceServices.Row("添加第 " + (draft.size() + 1) + " 层", "最多三层，按列表顺序执行", "" + draft.size()));
    rows.add(new DeviceServices.Row("组合说明", "建议先 HQX / xBR，再锐化或 CRT / Dot", "help"));
    list("自定义复合滤镜", rows, row -> {
      if ("apply".equals(row.key)) {
        GameGraphicsSettings graphics = new GameGraphicsSettings(this);
        graphics.setFilter(javaGame, android.text.TextUtils.join("+", draft));
        String result = applyLiveGameGraphics(javaGame);
        gameCompositeEditor(javaGame, draft);
        notice("复合滤镜已更新", GameGraphicsPolicy.filterLabel(graphics.getFilter(javaGame)) + "。" + result);
      } else if ("help".equals(row.key)) {
        notice("组合顺序", "从第 1 层依次处理。通常先用 HQX / xBR 重建像素边缘，再锐化、平滑或叠加 CRT / Dot。"
            + "首次使用扫描线、Dot 或 CRT 后，后续层固定按显示像素处理，以保持纹理细密。"
            + "多层重建会增加开销，资源不足时会降低中间尺寸或回退滤镜，实际结果见“当前运行状态”。编辑后按“应用当前组合”保存。");
      } else {
        int index = Integer.parseInt(row.key);
        push(() -> gameCompositeLayer(javaGame, draft, index));
      }
    }, () -> gameCompositeEditor(javaGame, draft));
    foot("选择", this::accept, "返回", this::back);
  }

  private void gameCompositeLayer(boolean javaGame, List<String> draft, int index) {
    List<DeviceServices.Row> rows = new ArrayList<>();
    if (index < draft.size() && draft.size() > 1)
      rows.add(new DeviceServices.Row("移除此层", "后面的滤镜依次前移", "remove"));
    for (String filter : GameGraphicsPolicy.filters())
      rows.add(new DeviceServices.Row(GameGraphicsPolicy.filterLabel(filter),
          GameGraphicsPolicy.filterDescription(filter), filter));
    list("选择第 " + (index + 1) + " 层", rows, row -> {
      if ("remove".equals(row.key)) draft.remove(index);
      else if (index < draft.size()) draft.set(index, row.key);
      else draft.add(row.key);
      back();
    }, () -> gameCompositeLayer(javaGame, draft, index));
    if (index < draft.size())
      for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(draft.get(index))) select(n);
    foot("选择", this::accept, "返回", this::back);
  }

  private void gameUpscaleOptions(boolean javaGame) {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    int selected = graphics.getUpscale(javaGame);
    List<DeviceServices.Row> rows = Arrays.asList(
        new DeviceServices.Row("1× 原生渲染", "旁路显式重建滤镜和全局 LCD 质感；暂存的滤镜偏好保留", "1"),
        new DeviceServices.Row("2× 渲染分辨率", javaGame ? "文字、矢量与Canvas绘图缓冲提升至2×栅格" : "向EKA请求原生2×渲染缓冲；受内核与游戏模式支持情况影响", "2"),
        new DeviceServices.Row("3× 渲染分辨率", javaGame ? "文字、矢量与Canvas绘图缓冲提升至3×栅格" : "向EKA请求原生3×渲染缓冲；像素数为逻辑画面的9倍", "3"),
        new DeviceServices.Row("4× 渲染分辨率", javaGame ? "文字、矢量与Canvas绘图缓冲提升至4×栅格" : "向EKA请求原生4×渲染缓冲；像素数为逻辑画面的16倍", "4"));
    list((javaGame ? "Java" : "SIS") + " 渲染分辨率", rows,
        row -> {
          graphics.setUpscale(javaGame, Integer.parseInt(row.key));
          String result = applyLiveGameGraphics(javaGame);
          gameUpscaleOptions(javaGame);
          notice("渲染倍率已更新", row.title + "。" + result);
        }, () -> gameUpscaleOptions(javaGame));
    for (int n = 0; n < rows.size(); n++) if (Integer.toString(selected).equals(rows.get(n).key)) select(n);
    foot("应用", this::accept, "返回", this::back);
  }

  /** Update retained runtime objects as well as the saved defaults; never relaunch a game. */
  private String applyLiveGameGraphics(boolean javaGame) {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    if (javaGame) {
      graphics.applyJava();
      return javaRunning ? javax.microedition.lcdui.Canvas.getRenderScaleStatus()
          + "。返回游戏后下一帧使用新设置。" : "已保存，新启动游戏时使用。";
    }
    if (nativePresentation != null) {
      nativePresentation.updateGraphics(graphics.getFilter(false), graphics.getUpscale(false),
          eka.getProfile().supportsBitmapReconstruction() && graphics.isSisBitmapReconstructionEnabled());
    }
    if (!nativeRunning || !nativeLaunchReady) return "已保存，新启动游戏时使用。";
    boolean applied = eka.setRenderScale(graphics.getUpscale(false));
    if (nativeAttached) updateNativeRenderBuffer();
    return (applied ? "已提交 EKA 原生倍率请求。" : "已选择兼容模式，按固件尺寸调整输出缓冲。")
        + "返回游戏后重绘，无需重启。";
  }

  private void showMrpGraphicsChoices(String title, List<DeviceServices.Row> rows, RowAction action,
      boolean floating, Runnable refresh, Runnable backAction) {
    if (floating) {
      if (mrpGame == null) return;
      String[] labels = new String[rows.size()];
      Runnable[] callbacks = new Runnable[rows.size()];
      for (int n = 0; n < rows.size(); n++) {
        DeviceServices.Row row = rows.get(n);
        labels[n] = row.title + (row.detail.isEmpty() ? "" : "\n" + row.detail);
        callbacks[n] = () -> action.accept(row);
      }
      sheetContent(title, "设置作用于当前 MRP 画面，存档与游戏进度保留。", labels, callbacks);
      overlayMenuBack = backAction;
    } else {
      list(title, rows, action, refresh);
      foot("选择", this::accept, "返回", this::back);
    }
  }

  private void mrpGraphicsOptions(boolean floating) {
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    List<DeviceServices.Row> rows = Arrays.asList(
        new DeviceServices.Row("画面滤镜", mrpFilterSummary(graphics.getMrpFilter(), graphics.getMrpUpscale()), "filter"),
        new DeviceServices.Row("复合滤镜", "组合预设 / 自定义最多三层", "composite"),
        new DeviceServices.Row("呈现缓冲倍率", GameGraphicsPolicy.mrpPresentationLabel(graphics.getMrpUpscale()), "scale"),
        new DeviceServices.Row("画面比例", graphics.isMrpStretch() ? "拉伸全屏" : "保持比例", "aspect"),
        new DeviceServices.Row("当前运行状态", mrpGame == null ? "尚无运行中的 MRP" : mrpGame.getGraphicsStatus(), "status"),
        new DeviceServices.Row("滤镜与倍数说明", "MRP 固定逻辑分辨率；倍率只改变呈现缓冲", "help"));
    showMrpGraphicsChoices("冒泡 / MRP 画面设置", rows, row -> {
      if ("filter".equals(row.key)) {
        if (floating) mrpFilterOptions(true); else push(() -> mrpFilterOptions(false));
      } else if ("composite".equals(row.key)) {
        if (floating) mrpCompositeOptions(true); else push(() -> mrpCompositeOptions(false));
      } else if ("scale".equals(row.key)) {
        if (floating) mrpUpscaleOptions(true); else push(() -> mrpUpscaleOptions(false));
      } else if ("aspect".equals(row.key)) {
        if (floating) mrpAspectOptions(true); else push(() -> mrpAspectOptions(false));
      } else if ("status".equals(row.key)) {
        notice("MRP 运行状态", mrpGame == null ? "已保存默认设置，新启动 MRP 时生效。" : mrpGame.getGraphicsStatus());
      } else notice("MRP 呈现尺寸", "Mythroad 客体继续使用原逻辑帧缓冲。1×—4×只改变呈现缓冲尺寸并重采样，不产生真实超分细节。1×旁路滤镜及 LCD 质感；选用 HQX / xBR 时仅执行明确选择的边缘重建。"
          + "MRP 的逻辑分辨率与存档不变，可选择保持比例或拉伸全屏，触摸坐标随画面映射。原始素材没有的细节不能凭倍率恢复。"
          + "滤镜可单独选择或按顺序叠加最多三层，与 Java / SIS 共用 HQX、xBR、锐化、CRT 等呈现链。"
          + "设置实时应用；当前有效倍率、滤镜及资源不足时的回退见运行状态。");
    }, floating, () -> mrpGraphicsOptions(false), this::mrpOptions);
  }

  private void mrpFilterOptions(boolean floating) {
    List<DeviceServices.Row> rows = new ArrayList<>();
    for (String filter : GameGraphicsPolicy.filters())
      rows.add(new DeviceServices.Row(GameGraphicsPolicy.filterLabel(filter),
          GameGraphicsPolicy.filterDescription(filter), filter));
    showMrpGraphicsChoices("MRP 画面滤镜", rows, row -> {
      new GameGraphicsSettings(this).setMrpFilter(row.key);
      String result = applyLiveMrpGraphics();
      if (!floating) mrpFilterOptions(false);
      notice("MRP 滤镜已更新", row.title + "。" + result);
    }, floating, () -> mrpFilterOptions(false), () -> mrpGraphicsOptions(true));
  }

  private void mrpCompositeOptions(boolean floating) {
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("自定义组合", "选择一至三层，按顺序处理", "custom"));
    for (String preset : GameGraphicsPolicy.compositePresets())
      rows.add(new DeviceServices.Row(GameGraphicsPolicy.filterLabel(preset),
          GameGraphicsPolicy.filterDescription(preset), preset));
    showMrpGraphicsChoices("MRP 复合滤镜", rows, row -> {
      if ("custom".equals(row.key)) {
        List<String> draft = new ArrayList<>(Arrays.asList(new GameGraphicsSettings(this).getMrpFilter().split("\\+")));
        if (floating) mrpCompositeEditor(true, draft); else push(() -> mrpCompositeEditor(false, draft));
      } else {
        new GameGraphicsSettings(this).setMrpFilter(row.key);
        String result = applyLiveMrpGraphics();
        if (!floating) mrpCompositeOptions(false);
        notice("MRP 复合滤镜已更新", row.title + "。" + result);
      }
    }, floating, () -> mrpCompositeOptions(false), () -> mrpGraphicsOptions(true));
  }

  private void mrpCompositeEditor(boolean floating, List<String> draft) {
    List<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("应用当前组合", GameGraphicsPolicy.filterLabel(android.text.TextUtils.join("+", draft)), "apply"));
    for (int n = 0; n < draft.size(); n++) rows.add(new DeviceServices.Row("第 " + (n + 1) + " 层",
        GameGraphicsPolicy.filterLabel(draft.get(n)), Integer.toString(n)));
    if (draft.size() < 3) rows.add(new DeviceServices.Row("添加一层", "最多三层", Integer.toString(draft.size())));
    showMrpGraphicsChoices("MRP 自定义组合", rows, row -> {
      if ("apply".equals(row.key)) {
        new GameGraphicsSettings(this).setMrpFilter(android.text.TextUtils.join("+", draft));
        String result = applyLiveMrpGraphics();
        if (!floating) mrpCompositeEditor(false, draft);
        notice("MRP 组合已更新", result);
        return;
      }
      int layer = Integer.parseInt(row.key);
      List<DeviceServices.Row> filters = new ArrayList<>();
      if (layer < draft.size() && draft.size() > 1)
        filters.add(new DeviceServices.Row("移除此层", "后面的层依次前移", "remove"));
      for (String filter : GameGraphicsPolicy.filters()) filters.add(new DeviceServices.Row(
          GameGraphicsPolicy.filterLabel(filter), GameGraphicsPolicy.filterDescription(filter), filter));
      Runnable chooseLayer = () -> showMrpGraphicsChoices("MRP 第 " + (layer + 1) + " 层", filters, selected -> {
        if ("remove".equals(selected.key)) draft.remove(layer);
        else if (layer < draft.size()) draft.set(layer, selected.key);
        else draft.add(selected.key);
        if (floating) mrpCompositeEditor(true, draft); else back();
      }, floating, () -> mrpCompositeEditor(false, draft), () -> mrpCompositeEditor(true, draft));
      if (floating) chooseLayer.run(); else push(chooseLayer);
    }, floating, () -> mrpCompositeEditor(false, draft), () -> mrpCompositeOptions(true));
  }

  private void mrpUpscaleOptions(boolean floating) {
    List<DeviceServices.Row> rows = new ArrayList<>();
    for (int scale = 1; scale <= 4; scale++) rows.add(new DeviceServices.Row(scale + "× 呈现倍率",
        scale == 1 ? "游戏逻辑帧缓冲原尺寸；1×时绕过滤镜" : "仅扩大呈现缓冲宽高各 " + scale + " 倍；不生成更高分辨率游戏画面，可搭配重建滤镜", Integer.toString(scale)));
    showMrpGraphicsChoices("MRP 呈现缓冲倍率", rows, row -> {
      new GameGraphicsSettings(this).setMrpUpscale(Integer.parseInt(row.key));
      String result = applyLiveMrpGraphics();
      if (!floating) mrpUpscaleOptions(false);
      notice("MRP 呈现倍率已更新", row.title + "。" + result);
    }, floating, () -> mrpUpscaleOptions(false), () -> mrpGraphicsOptions(true));
  }

  private void mrpAspectOptions(boolean floating) {
    List<DeviceServices.Row> rows = Arrays.asList(
        new DeviceServices.Row("保持比例", "按游戏原始比例显示，空余区域留边", "fit"),
        new DeviceServices.Row("拉伸全屏", "铺满内屏可用游戏区域，画面比例可能改变", "stretch"));
    showMrpGraphicsChoices("MRP 画面比例", rows, row -> {
      new GameGraphicsSettings(this).setMrpStretch("stretch".equals(row.key));
      String result = applyLiveMrpGraphics();
      if (!floating) mrpAspectOptions(false);
      notice("MRP 画面比例已更新", row.title + "。" + result);
    }, floating, () -> mrpAspectOptions(false), () -> mrpGraphicsOptions(true));
  }

  private String applyLiveMrpGraphics() {
    if (mrpGame == null) return "已保存，新启动 MRP 时使用。";
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    mrpGame.setStretchToFill(graphics.isMrpStretch());
    mrpGame.updateGraphics(graphics.getMrpFilter(), graphics.getMrpUpscale());
    applyEffectiveLcdScreenFilter();
    return "已提交当前画面，无需重新启动游戏。";
  }

  private void gameFrameRateOptions(boolean javaGame) {
    GameFrameRateSettings settings = new GameFrameRateSettings(this);
    String selected = javaGame ? settings.getJavaMode() : settings.getSisMode();
    List<DeviceServices.Row> rows = Arrays.asList(
        new DeviceServices.Row("游戏原生帧数", "沿用游戏或其运行配置的帧率", "native"),
        new DeviceServices.Row("30 FPS", "最高 30 帧／秒", "30"),
        new DeviceServices.Row("60 FPS", "最高 60 帧／秒", "60"),
        new DeviceServices.Row("无限制", javaGame ? "不额外限制游戏绘制帧数" : "使用 SIS 内核最高帧率：255 FPS", "unlimited"));
    list(
        (javaGame ? "Java" : "SIS") + " 帧数限制",
        rows,
        row -> {
          if (javaGame) settings.setJavaMode(row.key);
          else settings.setSisMode(row.key);
          gameFrameRateOptions(javaGame);
          notice("帧数设置已保存", gameFrameRateLabel(row.key) + "，下次启动" + (javaGame ? " Java" : " SIS") + " 游戏时生效。");
        },
        () -> gameFrameRateOptions(javaGame));
    for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(selected)) select(n);
    foot("应用", this::accept, "返回", this::back);
  }

  private void homeSettings() {
    list(
        "主页设置",
        Arrays.asList(
            new DeviceServices.Row("六个快捷方式", "内置应用、已安装 SIS / Java 或 Android 应用", "shortcuts"),
            new DeviceServices.Row("时钟样式", homeClockName(), "clock"),
            new DeviceServices.Row(
                "主页农历", getPreferences(0).getBoolean("home-lunar", true) ? "已显示" : "已隐藏", "lunar")),
        row -> {
          if (row.key.equals("shortcuts")) push(this::homeShortcutSettings);
          else if (row.key.equals("clock")) push(this::homeClockSettings);
          else {
            getPreferences(0)
                .edit()
                .putBoolean("home-lunar", !getPreferences(0).getBoolean("home-lunar", true))
                .apply();
            homeSettings();
          }
        },
        this::homeSettings);
  }

  private String homeClockName() {
    String style = getPreferences(0).getString("home-clock-style", "digital");
    return "analog".equals(style) ? "模拟时钟" : "hybrid".equals(style) ? "模拟 + 数字" : "数字时钟";
  }

  private void homeClockSettings() {
    List<DeviceServices.Row> rows =
        Arrays.asList(
            new DeviceServices.Row("数字时钟", "大号时分显示", "digital"),
            new DeviceServices.Row("模拟时钟", "经典指针表盘", "analog"),
            new DeviceServices.Row("模拟 + 数字", "指针与数字同时显示", "hybrid"));
    list(
        "主页时钟",
        rows,
        row -> {
          getPreferences(0).edit().putString("home-clock-style", row.key).apply();
          homeClockSettings();
        },
        this::homeClockSettings);
    String selected = getPreferences(0).getString("home-clock-style", "digital");
    for (int n = 0; n < rows.size(); n++) if (rows.get(n).key.equals(selected)) select(n);
    foot("应用", this::accept, "返回", this::back);
  }

  private void homeShortcutSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    for (int n = 0; n < shortcuts.length; n++)
      rows.add(new DeviceServices.Row("快捷方式 " + (n + 1), homeShortcutTitle(n), "" + n));
    list(
        "六个快捷方式",
        rows,
        row -> push(() -> shortcutCategories(Integer.parseInt(row.key))),
        this::homeShortcutSettings);
    optionAction =
        () ->
            sheet(
                "快捷方式",
                new String[] {"更改所选位置", "恢复六项默认设置"},
                new Runnable[] {
                  this::accept,
                  () -> {
                    SharedPreferences.Editor editor = getPreferences(0).edit();
                    for (int n = 0; n < shortcuts.length; n++)
                      editor.remove("home-slot-key-" + n).remove("home-slot-title-" + n);
                    editor.apply();
                    homeShortcutSettings();
                  }
                });
    foot("选项", optionAction, "返回", this::back);
  }

  private void saveHomeShortcut(int slot, DeviceServices.Row row) {
    getPreferences(0)
        .edit()
        .putString("home-slot-key-" + slot, row.key)
        .putString("home-slot-title-" + slot, row.title)
        .apply();
    homeShortcutSettings();
  }

  private void shortcutCategories(int slot) {
    list(
        "快捷方式 " + (slot + 1),
        Arrays.asList(
            new DeviceServices.Row("内置应用", "选择菜单中的功能", "builtin"),
            new DeviceServices.Row("SIS / Java 应用", "选择已安装程序或游戏", "runtime"),
            new DeviceServices.Row("Android 应用", "打开手机上的其他应用", "android")),
        row -> {
          if (row.key.equals("builtin")) {
            LinkedHashSet<String> names = new LinkedHashSet<>();
            names.addAll(Arrays.asList(mainItems));
            names.addAll(Arrays.asList(tools));
            names.addAll(Arrays.asList(connections));
            names.addAll(Arrays.asList(handset.isE71() ? e71Multimedia : multimedia));
            names.addAll(Arrays.asList("时钟", "相册", "视频", "照相", "贪吃蛇", "主页设置", "主题字体", "通话背景"));
            ArrayList<DeviceServices.Row> builtins = new ArrayList<>();
            for (String name : names) builtins.add(new DeviceServices.Row(name, "内置应用", name));
            push(
                () ->
                    list(
                        "选择内置应用",
                        builtins,
                        app -> saveHomeShortcut(slot, app),
                        () -> shortcutCategories(slot)));
          } else if (row.key.equals("android")) chooseAndroidShortcut(slot);
          else chooseRuntimeShortcut(slot);
        },
        () -> shortcutCategories(slot));
  }

  private void chooseAndroidShortcut(int slot) {
    Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    ArrayList<DeviceServices.Row> apps = new ArrayList<>();
    HashSet<String> packages = new HashSet<>();
    for (ResolveInfo info : getPackageManager().queryIntentActivities(launcher, 0)) {
      String pkg = info.activityInfo.packageName;
      if (pkg.equals(getPackageName()) || !packages.add(pkg)) continue;
      apps.add(
          new DeviceServices.Row(
              info.loadLabel(getPackageManager()).toString(), "Android 应用", "android:" + pkg));
    }
    Collections.sort(apps, (a, b) -> a.title.compareToIgnoreCase(b.title));
    push(
        () ->
            list(
                "选择 Android 应用",
                apps,
                row -> saveHomeShortcut(slot, row),
                () -> chooseAndroidShortcut(slot)));
  }

  private void chooseRuntimeShortcut(int slot) {
    requestInstalledAppsRefresh();
    showRuntimeShortcut(slot);
  }

  private void showRuntimeShortcut(int slot) {
    ArrayList<DeviceServices.Row> apps = new ArrayList<>();
    if (cachedGames != null)
      for (DeviceServices.Row app : cachedGames)
        if (app.key.startsWith("sis:") || app.key.startsWith("java:")) apps.add(app);
    list(
        "选择已安装程序",
        apps,
        row -> saveHomeShortcut(slot, row),
        () -> chooseRuntimeShortcut(slot),
        cachedGameIcons);
    watchInstalledCatalogPage(() -> showRuntimeShortcut(slot));
    if (!installedCatalog.isCurrent()) title.setText("已安装程序 · 正在读取");
    if (installedCatalogError != null) title.setText("已安装程序 · 读取失败，可重新进入重试");
  }

  private void fontSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    String[] names = ThemeTypography.names();
    for (int n = 0; n < ThemeTypography.count(); n++) {
      String key = ThemeTypography.key(n);
      rows.add(new DeviceServices.Row(names[n], key.equals(themeFont) ? "当前字体" : "应用至主题界面", key));
    }
    rows.add(new DeviceServices.Row("导入字体文件…", "选择 TTF / OTF / TTC 中文字体", "import"));
    list(
        "主题字体",
        rows,
        row -> {
          if (row.key.equals("import")
              || (row.key.equals("custom")
                  && !new File(getFilesDir(), "theme-font.bin").isFile())) {
            chooseAppearanceFile(true);
            return;
          }
          themeFont = row.key;
          getPreferences(0).edit().putString("theme_font", themeFont).apply();
          ThemeTypography.apply(lcd, themeFont);
          fontSettings();
          shell.invalidate();
        },
        this::fontSettings);
    for (int n = 0; n < ThemeTypography.count() && n < choices.size(); n++)
      if (choices.get(n) instanceof TextView)
        ((TextView) choices.get(n)).setTypeface(ThemeTypography.load(this, ThemeTypography.key(n)));
    select(ThemeTypography.indexOf(themeFont));
    foot("应用", this::accept, "返回", this::back);
  }

  private void callBackgroundSettings() {
    boolean custom = new File(getFilesDir(), "call-background.jpg").isFile();
    list(
        "通话背景",
        Arrays.asList(
            new DeviceServices.Row("选择图片", custom ? "当前使用自定义图片" : "当前跟随主题", "choose"),
            new DeviceServices.Row("预览通话界面", "预览背景与通话按钮", "preview"),
            new DeviceServices.Row("恢复主题背景", "仅清除本应用保存的通话背景", "reset")),
        row -> {
          if (row.key.equals("choose")) chooseAppearanceFile(false);
          else if (row.key.equals("preview")) push(this::callPage);
          else {
            File image = new File(getFilesDir(), "call-background.jpg");
            if (image.exists() && !image.delete()) {
              notice("恢复失败", "无法清除通话背景。");
              return;
            }
            callBackgroundBitmap = null;
            callBackgroundSettings();
          }
        },
        this::callBackgroundSettings);
  }

  private void chooseAppearanceFile(boolean font) {
    Intent intent =
        new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(font ? "*/*" : "image/*");
    try {
      startActivityForResult(intent, font ? THEME_FONT_FILE : CALL_BACKGROUND_IMAGE);
    } catch (ActivityNotFoundException e) {
      notice("文件选择", "此设备没有系统文件选择器。");
    }
  }

  private void importAppearanceFile(Uri uri, boolean font) {
    final int epoch = pageEpoch;
    imageWorker.execute(
        () -> {
          File temporary =
              new File(
                  getFilesDir(), font ? "theme-font-import.bin" : "call-background-import.jpg");
          try {
            if (font) {
              try (InputStream in = getContentResolver().openInputStream(uri);
                  OutputStream out = new FileOutputStream(temporary)) {
                if (in == null) throw new IOException("无法读取字体");
                byte[] buffer = new byte[8192];
                int count;
                long total = 0;
                while ((count = in.read(buffer)) != -1) {
                  total += count;
                  if (total > 32L * 1024 * 1024) throw new IOException("字体超过 32 MiB");
                  out.write(buffer, 0, count);
                }
              }
              byte[] magic = new byte[4];
              try (InputStream in = new FileInputStream(temporary)) {
                if (in.read(magic) != 4) throw new IOException("字体文件不完整");
              }
              String signature = new String(magic, java.nio.charset.StandardCharsets.ISO_8859_1);
              if (!(magic[0] == 0 && magic[1] == 1 && magic[2] == 0 && magic[3] == 0)
                  && !signature.equals("OTTO")
                  && !signature.equals("ttcf")) throw new IOException("请选择有效的 TTF / OTF / TTC 字体");
              Typeface.createFromFile(temporary);
            } else {
              Bitmap image = decodeContactOrImage(uri.toString(), 1280);
              if (image == null) throw new IOException("无法解码所选图片");
              try (OutputStream out = new FileOutputStream(temporary)) {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 92, out))
                  throw new IOException("图片保存失败");
              } finally {
                image.recycle();
              }
            }
            File target = new File(getFilesDir(), font ? "theme-font.bin" : "call-background.jpg");
            if (!temporary.renameTo(target)) throw new IOException("无法替换应用内文件，原有设置已保留");
            handler.post(
                () -> {
                  if (isDestroyed()) return;
                  if (font) {
                    ThemeTypography.clearCache();
                    themeFont = "custom";
                    getPreferences(0).edit().putString("theme_font", themeFont).apply();
                    ThemeTypography.apply(lcd, themeFont);
                  } else callBackgroundBitmap = null;
                  if (epoch == pageEpoch) {
                    if (font) fontSettings();
                    else callBackgroundSettings();
                  }
                });
          } catch (Exception | OutOfMemoryError e) {
            if (temporary.isFile()) temporary.delete();
            handler.post(
                () -> {
                  if (!isDestroyed()) notice("导入失败", errorText(e));
                });
          }
        });
  }

  private boolean applyCallBackground() {
    File file = new File(getFilesDir(), "call-background.jpg");
    if (!file.isFile()) return false;
    if (callBackgroundBitmap == null)
      callBackgroundBitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
    if (callBackgroundBitmap == null) return false;
    ImageView image = new ImageView(this);
    image.setImageBitmap(callBackgroundBitmap);
    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
    image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    body.addView(image, new FrameLayout.LayoutParams(-1, -1));
    View shade = new View(this);
    shade.setBackgroundColor(0x88000000);
    body.addView(shade, new FrameLayout.LayoutParams(-1, -1));
    return true;
  }

  private Map<String, Bitmap> fileRowIcons(List<DeviceServices.Row> rows, boolean roots) {
    HashMap<String, Bitmap> icons = new HashMap<>();
    for (DeviceServices.Row row : rows) {
      String name = row.title.toLowerCase(Locale.ROOT);
      String type =
          roots
              ? "存储卡"
              : row.detail.equals("文件夹")
                  ? "文件管理"
                  : name.matches(".*\\.(sis|sisx|jar|jad)$")
                      ? "SIS / Java"
                      : name.matches(".*\\.(jpg|jpeg|png|webp|gif|bmp|heic)$")
                          ? "相册"
                          : name.matches(".*\\.(mp3|aac|m4a|ogg|wav|flac|amr|mid|midi)$")
                              ? "播放器"
                              : name.matches(".*\\.(mp4|3gp|mkv|avi|webm|mov)$")
                                  ? "视频"
                                  : name.endsWith(".swf") ? "Flash播..." : "备忘录";
      Bitmap icon = iconBitmap(type);
      if (icon != null) icons.put(row.key, icon);
    }
    return icons;
  }

  private void storageGrants() {
    List<DeviceServices.Row> roots = device.documentRoots();
    list(
        "管理存储授权",
        roots,
        row ->
            sheetContent(
                "取消目录授权",
                row.title + "\n" + row.detail + "\n文件会保留；此应用将停止访问该目录。",
                new String[] {"取消此目录授权", "保留"},
                new Runnable[] {
                  () -> {
                    if (device.revokeDirectoryGrant(row.key)) {
                      history.clear();
                      storageGrants();
                    }
                  },
                  () -> {}
                }),
        this::storageGrants,
        fileRowIcons(roots, true));
    foot("取消授权", this::accept, "返回", this::back);
  }

  private Bitmap contactPlaceholder(String name) {
    Bitmap result = Bitmap.createBitmap(88, 88, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(result);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(
        Color.HSVToColor(new float[] {(name.hashCode() & 0x7fffffff) % 360, .48f, .72f}));
    canvas.drawCircle(44, 44, 43, paint);
    paint.setColor(Color.WHITE);
    paint.setTextSize(38);
    paint.setTextAlign(Paint.Align.CENTER);
    paint.setTypeface(ThemeTypography.load(this, themeFont));
    String initial =
        name.trim().isEmpty()
            ? "?"
            : name.trim().substring(0, name.trim().offsetByCodePoints(0, 1));
    canvas.drawText(initial, 44, 44 - (paint.ascent() + paint.descent()) / 2, paint);
    return result;
  }

  private void setRowAvatar(TextView view, Bitmap image) {
    BitmapDrawable drawable = new BitmapDrawable(getResources(), image);
    drawable.setBounds(0, 0, 44, 44);
    view.setCompoundDrawables(drawable, null, null, null);
    view.setCompoundDrawablePadding(9);
  }

  private void loadContactAvatar(
      DeviceServices.Row row, int epoch, TextView item, ImageView detail) {
    imageWorker.execute(
        () -> {
          if (epoch != pageEpoch) return;
          Bitmap image = null;
          try {
            image = decodeContactOrImage(row.photoUri, 128);
          } catch (Exception | OutOfMemoryError ignored) {
          }
          if (image == null) return;
          final Bitmap result = image;
          handler.post(
              () -> {
                if (epoch != pageEpoch || isDestroyed()) {
                  result.recycle();
                  return;
                }
                if (item != null) setRowAvatar(item, result);
                if (detail != null) detail.setImageBitmap(result);
              });
        });
  }

  private Bitmap decodeContactOrImage(String source, int size) throws IOException {
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inJustDecodeBounds = true;
    try (InputStream in = device.open(source)) {
      BitmapFactory.decodeStream(in, null, options);
    }
    if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("无法识别图片");
    options.inSampleSize = 1;
    while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > size)
      options.inSampleSize *= 2;
    options.inJustDecodeBounds = false;
    try (InputStream in = device.open(source)) {
      return BitmapFactory.decodeStream(in, null, options);
    }
  }

  private String lunarFull(Calendar date) {
    try {
      return ChineseLunarCalendar.fromGregorian(
              date.get(Calendar.YEAR),
              date.get(Calendar.MONTH) + 1,
              date.get(Calendar.DAY_OF_MONTH))
          .fullText();
    } catch (IllegalArgumentException e) {
      return "此日期超出农历支持范围";
    }
  }

  private String lunarShort(Calendar date) {
    try {
      return ChineseLunarCalendar.fromGregorian(
              date.get(Calendar.YEAR),
              date.get(Calendar.MONTH) + 1,
              date.get(Calendar.DAY_OF_MONTH))
          .shortLabel();
    } catch (IllegalArgumentException e) {
      return "";
    }
  }

  private void themes() {
    base("主题模式", this::themes);
    ScrollView scroll = new ScrollView(this);
    LinearLayout rows = vertical();
    scroll.addView(rows);
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    for (int n = 0; n < ShellThemes.count(); n++) {
      final int choice = n;
      TextView item = label((n == theme ? "✓  " : "    ") + ShellThemes.name(n), 22, fg);
      item.setPadding(10, 0, 8, 0);
      Bitmap preview = ThemeIcons.load(this, ThemeIcons.defaultStyleForTheme(n), "信息");
      if (preview != null) {
        BitmapDrawable drawable = new BitmapDrawable(getResources(), preview);
        int side = handsetHeightPx(24, 42);
        drawable.setBounds(0, 0, side, side);
        item.setCompoundDrawables(drawable, null, null, null);
        item.setCompoundDrawablePadding(12);
      }
      rows.addView(item, new LinearLayout.LayoutParams(-1, handsetHeightPx(32, 74)));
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
    rows.addView(style, new LinearLayout.LayoutParams(-1, handsetHeightPx(28, 60)));
    addChoice(style, () -> push(this::iconStyles));
    TextView background = label("自定义背景  ›", 24, fg);
    background.setPadding(12, 0, 0, 0);
    rows.addView(background, new LinearLayout.LayoutParams(-1, handsetHeightPx(28, 60)));
    addChoice(background, () -> push(this::backgroundSettings));
    TextView font = label("字体设置  ›  " + ThemeTypography.name(themeFont), 23, fg);
    font.setPadding(12, 0, 0, 0);
    rows.addView(font, new LinearLayout.LayoutParams(-1, handsetHeightPx(28, 60)));
    addChoice(font, () -> push(this::fontSettings));
    TextView corners = label("屏幕圆角  ›  " + lcdCornerRadius, 23, fg);
    corners.setPadding(12, 0, 0, 0);
    rows.addView(corners, new LinearLayout.LayoutParams(-1, handsetHeightPx(28, 60)));
    addChoice(corners, () -> push(this::lcdCornerSettings));
    TextView material = label("LCD 质感与风格  ›", 23, fg);
    material.setPadding(12, 0, 0, 0);
    rows.addView(material, new LinearLayout.LayoutParams(-1, handsetHeightPx(28, 60)));
    addChoice(material, () -> push(this::lcdScreenFilterSettings));
    select(theme);
    foot("应用", this::accept, "返回", this::back);
  }

  private void setLcdCornerRadius(int radius) {
    lcdCornerRadius = LcdAppearancePolicy.normalizeRadius(radius);
    getPreferences(0).edit().putInt("lcd-corner-radius", lcdCornerRadius).apply();
    lcd.invalidateOutline();
    lcd.invalidate();
  }

  private void lcdCornerSettings() {
    base("屏幕圆角", this::lcdCornerSettings);
    LinearLayout form = vertical();
    form.setPadding(12, 12, 12, 12);
    TextView value = label("圆角半径  " + lcdCornerRadius, 25, fg);
    form.addView(value, new LinearLayout.LayoutParams(-1, 44));
    SeekBar slider = new SeekBar(this);
    slider.setContentDescription("屏幕圆角半径");
    slider.setMax(LcdAppearancePolicy.MAX_RADIUS);
    slider.setProgress(lcdCornerRadius);
    form.addView(slider, new LinearLayout.LayoutParams(-1, 48));
    TextView guide = label("0 为直角；拖动或左右键调节。实时应用到整块 LCD，自动保存，旋转后保留。", 20, fg);
    form.addView(guide, new LinearLayout.LayoutParams(-1, -2));
    body.addView(form, new FrameLayout.LayoutParams(-1, -1));
    slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar bar, int progress, boolean user) {
        if (!user) return;
        setLcdCornerRadius(progress);
        value.setText("圆角半径  " + lcdCornerRadius);
      }
      public void onStartTrackingTouch(SeekBar bar) {}
      public void onStopTrackingTouch(SeekBar bar) {}
    });
    pageDirection = direction -> {
      if ("LEFT".equals(direction) || "RIGHT".equals(direction)) {
        setLcdCornerRadius(lcdCornerRadius + ("LEFT".equals(direction) ? -1 : 1));
        slider.setProgress(lcdCornerRadius);
        value.setText("圆角半径  " + lcdCornerRadius);
      }
    };
    foot("默认", () -> {
      setLcdCornerRadius(LcdAppearancePolicy.DEFAULT_RADIUS);
      slider.setProgress(lcdCornerRadius);
      value.setText("圆角半径  " + lcdCornerRadius);
    }, "返回", this::back);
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

  private void handsetSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    if ((handset.isFrameless() || isV5Handset())) rows.add(new DeviceServices.Row(
        isV5Handset() ? "编辑 LCD 虚拟按键" : "编辑屏幕与虚拟键",
        "拖动、四角缩放、透明度、显示隐藏", "edit-frameless"));
    HandsetModel[] availableModels = HandsetModel.forEdition(BuildConfig.DEVICE_EDITION.equals("v5"));
    for (HandsetModel model : availableModels)
      rows.add(
          new DeviceServices.Row(
              model.label, model == handset ? "当前机身" : model.powerHint(), model.id));
    list(
        "机身外观",
        rows,
        row -> {
          if ("edit-frameless".equals(row.key)) { shell.framelessView.setEditing(true); return; }
          HandsetModel next = HandsetModel.restore(row.key, BuildConfig.DEVICE_EDITION.equals("v5"));
          if (handset == next) { handsetSettings(); return; }
          if (runtimePackageBusy) {
            notice("软件包正在处理", "请等待安装或卸载结束后切换机身。");
            return;
          }
          boolean familyChanged = (handset.isQd() != next.isQd())
              || (isV5Handset() != isV5Handset(next))
              || handset.isE71() != next.isE71();
          if (familyChanged) {
            dismissOverlay();
            discardTaskSessions();
            releaseContent();
            releaseBackdrop();
            history.clear();
            folderSelections.clear();
          }
          shell.framelessView.setEditing(false);
          shell.resetFeedback();
          handset = next;
          getPreferences(0).edit().putString("handset-model", handset.id).apply();
          if (familyChanged) {
            eka = new EkaRuntime(this, runtimeProfile(handset));
            cachedGames = null;
            cachedGameIcons = Collections.emptyMap();
            installedCatalogPageRefresh = null;
            installedCatalog.invalidate();
            installedCatalogError = null;
            applyColors();
          }
          applyHandsetOrientation();
          shell.setContentDescription(handset.label + " 机身，" + handset.powerHint());
          shell.requestLayout();
          shell.invalidate();
          if (familyChanged) {
            home();
            requestInstalledAppsRefresh();
          } else handsetSettings();
        },
        this::handsetSettings);
    for (int i = 0; i < rows.size(); i++) if (rows.get(i).key.equals(handset.id)) select(i);
    foot("应用", this::accept, "返回", this::back);
  }

  private void vibrationSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("开启按键震动", keyVibration ? "当前设置 · 跟随系统触感反馈设置" : "选择开启", "on"));
    rows.add(new DeviceServices.Row("关闭按键震动", keyVibration ? "选择关闭" : "当前设置", "off"));
    list(
        "按键震动",
        rows,
        row -> {
          keyVibration = "on".equals(row.key);
          getPreferences(0).edit().putBoolean("key-vibration", keyVibration).apply();
          shell.setHapticFeedbackEnabled(keyVibration);
          if (keyVibration) keyHaptic(false);
          vibrationSettings();
        },
        this::vibrationSettings);
    select(keyVibration ? 0 : 1);
    foot("应用", this::accept, "返回", this::back);
  }

  private void showHandsetGuide() {
    if (handset.isFrameless()) { shell.framelessView.setEditing(true); return; }
    if (handsetGuide != null) return;
    shell.cancelHold();
    handsetGuide =
        new HandsetGuideView(
            this,
            handset,
            () -> {
              if (handsetGuide == null) return;
              shell.removeView(handsetGuide);
              handsetGuide = null;
              getPreferences(0).edit().putBoolean("handset-guide-seen", true).apply();
              if (powered && !booting && overlay == null && !choices.isEmpty()) select(index);
              shell.requestLayout();
            });
    shell.addView(handsetGuide);
    shell.requestLayout();
  }

  private void soundSettings() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(
        new DeviceServices.Row("按键震动", keyVibration ? "已开启 · 选择设置" : "已关闭 · 选择设置", "vibration"));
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
            case "vibration":
              push(this::vibrationSettings);
              return;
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
    if (mrpGame != null) mrpGame.setMuted(muted);
    if (brickGame != null) brickGame.setMuted(muted);
    soundEffects.setMuted(muted);
    if (mediaPanel != null) mediaPanel.setMuted(muted);
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values()) {
      if (snapshot.media != null) snapshot.media.setMuted(muted);
      if (snapshot.mrp != null) snapshot.mrp.setMuted(muted);
      if (snapshot.brick != null) snapshot.brick.setMuted(muted);
    }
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
    if (flashHome) {
      flashPage();
      return;
    }
    final String browserTaskId = "browser";
    if (taskSessions.containsKey(browserTaskId)) {
      if (!browserTaskId.equals(activeTaskId)) switchToTask(browserTaskId);
      if (browser != null) {
        if (url != null && !url.isEmpty()) browser.open(url);
        return;
      }
    }
    base("浏览器", () -> webPage(url));
    setBrowserImeEnabled(false);
    final BrowserPanel[] owner = new BrowserPanel[1];
    BrowserPanel panel =
        new BrowserPanel(
            this,
            new BrowserPanel.Host() {
              private boolean isCurrentPanel() {
                return owner[0] != null && browser == owner[0];
              }

              @Override
              public void onUserOperation() {
                if (isCurrentPanel()) playEffect(NokiaSoundEffects.Effect.CONFIRM);
              }

              @Override
              public void showMessage(String heading, String message) {
                if (isCurrentPanel()) notice(heading, message);
              }

              @Override
              public void onTitleChanged(String value) {
                if (!isCurrentPanel() || title == null) return;
                String display = value == null || value.trim().isEmpty() ? "浏览器" : value.trim();
                title.setText(display);
                TaskSession session = taskSessions.get(browserTaskId);
                if (session != null) session.updateTitle(display);
              }

              @Override
              public void onManualImeChanged(boolean enabled) {
                if (isCurrentPanel()) setBrowserImeEnabled(enabled);
              }

              @Override
              public void onFullscreenChanged(boolean fullscreen) {
                if (!isCurrentPanel()) return;
                retainedBrowserFullscreen.put(browserTaskId, fullscreen);
                setBrowserLcdFullscreen(fullscreen);
              }

              @Override
              public void onOrientationRequested(boolean landscape) {
                if (isCurrentPanel()) setMediaOrientation(landscape);
              }

              @Override
              public void onExitRequested() {
                if (!isCurrentPanel()) return;
                browser = null;
                browserHeld = "";
                browserLastFocus = null;
                setBrowserImeEnabled(false);
                finishTask(browserTaskId);
                resetMediaDisplay();
                back();
              }
            });
    owner[0] = panel;
    browser = panel;
    body.addView(browser, new FrameLayout.LayoutParams(-1, -1));
    registerTask(
        browserTaskId,
        TaskSession.Kind.BROWSER,
        "浏览器",
        iconBitmap("浏览器"));
    retainedBrowserFullscreen.put(browserTaskId, false);
    updateBackdropPlayback();
    if (url != null && !url.isEmpty()) browser.open(url);
    optionAction =
        () -> {
          if (browser != null) browser.showMenu();
        };
    foot("选项", optionAction, "返回", this::back);
  }

  private void flashPage() {
    if (flashPlayer != null && flashPlayer.isRunning()) return;
    if (resumeRetainedShellResource("flash")) return;
    base("Flash 播放器", this::flashPage);
    setBrowserImeEnabled(false);
    final String flashTaskId = "flash";
    final FlashPanel[] owner = new FlashPanel[1];
    FlashPanel panel = new FlashPanel(this, new FlashPanel.Host() {
      private boolean isCurrentPanel() {
        return owner[0] != null && flashPlayer == owner[0];
      }

      @Override
      public void onOpenLocalRequested() {
        if (!isCurrentPanel()) return;
        chooseLcdFile("swf", (name, key) -> {
          if (isCurrentPanel()) openFlashFile(name, key);
        });
      }

      @Override
      public void onExitRequested() {
        if (!isCurrentPanel()) return;
        flashPlayer = null;
        browserHeld = "";
        browserLastFocus = null;
        finishTask(flashTaskId);
        resetMediaDisplay();
        back();
      }

      @Override
      public void onOrientationRequested(boolean landscape) {
        if (isCurrentPanel()) setMediaOrientation(landscape);
      }

      @Override
      public void onTitleChanged(String value) {
        if (!isCurrentPanel()) return;
        String display = value == null || value.trim().isEmpty() ? "Flash 播放器" : value.trim();
        if (title != null) title.setText(display);
        TaskSession session = taskSessions.get(flashTaskId);
        if (session != null) session.updateTitle(display);
      }

      @Override
      public void onUserOperation() {
        if (isCurrentPanel()) playEffect(NokiaSoundEffects.Effect.CONFIRM);
      }

      @Override
      public void showMessage(String heading, String message) {
        if (isCurrentPanel()) notice(heading, message);
      }
    });
    owner[0] = panel;
    flashPlayer = panel;
    body.addView(panel, new FrameLayout.LayoutParams(-1, -1));
    registerTask(flashTaskId, TaskSession.Kind.SHELL, "Flash 播放器", iconBitmap("Flash 播放器"));
    if (resumed) panel.onResume();
    else panel.onPause();
    optionAction = () -> {
      if (flashPlayer == panel) panel.showMenu();
    };
    foot("选项", optionAction, "返回", this::back);
    updateBackdropPlayback();
  }

  private void openFlashFile(String name, String key) {
    if (key == null || key.isEmpty()) return;
    if (flashPlayer == null || !flashPlayer.isRunning()) flashPage();
    if (flashPlayer == null) return;
    Uri uri = Uri.parse(key);
    if ("content".equalsIgnoreCase(uri.getScheme())) flashPlayer.openLocalDocument(uri);
    else if ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
      flashPlayer.open(key);
    else if ("file".equalsIgnoreCase(uri.getScheme())) flashPlayer.openLocal(new File(uri.getPath()));
    else flashPlayer.openLocal(new File(key));
  }

  private void chooseLcdFile(String extension, LcdFilePicker.Selection selection) {
    dismissOverlay();
    final int epoch = pageEpoch;
    ArrayList<MediaImportPicker.Root> roots = new ArrayList<>();
    roots.add(new MediaImportPicker.Root("手机文件 · 应用目录",
        device.defaultFilesDirectory().getAbsolutePath(), false));
    try {
      roots.add(new MediaImportPicker.Root("F: 手机存储",
          PhoneStorage.primaryRoot().getAbsolutePath(), true));
    } catch (IOException | SecurityException ignored) {
    }
    for (EkaRuntime.Drive drive : eka.driveRoots())
      roots.add(new MediaImportPicker.Root(drive.letter + ": " + drive.label,
          drive.root.getAbsolutePath(), false));
    for (DeviceServices.Row row : device.documentRoots())
      roots.add(new MediaImportPicker.Root(row.title + " · 已授权目录", row.key, false));
    LcdFilePicker picker = new LcdFilePicker(this, device, worker, handler,
        new MediaImportPicker.Host() {
          @Override
          public boolean isCurrent() {
            return powered && epoch == pageEpoch;
          }

          @Override
          public void show(String heading, String path, String[] labels, Runnable[] actions,
              Runnable backAction, Runnable dismissed) {
            if (!isCurrent()) return;
            overlayCancel = null;
            sheetContent(heading, path, labels, actions);
            overlayMenuBack = backAction;
            overlayCancel = dismissed;
          }

          @Override
          public void close() {
            if (isCurrent()) dismissOverlay();
          }
        }, roots, extension, selection);
    picker.open();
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

  private ArrayList<TaskSession> liveTaskSessions() {
    ArrayList<TaskSession> live = new ArrayList<>();
    Iterator<Map.Entry<String, TaskSession>> entries = taskSessions.entrySet().iterator();
    while (entries.hasNext()) {
      Map.Entry<String, TaskSession> entry = entries.next();
      TaskSession session = entry.getValue();
      boolean available = session.isLive();
      if (session.kind == TaskSession.Kind.BROWSER) {
        Object view =
            entry.getKey().equals(activeTaskId) ? browser : retainedTaskViews.get(entry.getKey());
        if (view instanceof BrowserPanel) {
          session.updateTitle(((BrowserPanel) view).getCurrentTitle());
          available &= ((BrowserPanel) view).isRunning();
        } else available = false;
      } else if (session.kind == TaskSession.Kind.SYMBIAN) {
        available &= nativeRunning;
      } else if (session.kind == TaskSession.Kind.JAVA) {
        available &= javaRunning;
      } else if (session.kind == TaskSession.Kind.SHELL) {
        available &= entry.getKey().equals(activeTaskId) || retainedShellTasks.containsKey(entry.getKey());
      }
      if (!available) {
        session.finish();
        entries.remove();
        retainedTaskViews.remove(entry.getKey());
        retainedTaskIcons.remove(entry.getKey());
        retainedBrowserFullscreen.remove(entry.getKey());
        if (entry.getKey().equals(activeTaskId)) activeTaskId = "";
      } else live.add(session);
    }
    return live;
  }

  private void releaseTaskInputForOverlay() {
    if (shell != null) shell.cancelHold();
    TaskSession session = taskSessions.get(activeTaskId);
    if (session != null) session.releaseInput();
    if (browser != null) browser.releaseInputForOverlay();
    if (flashPlayer != null) flashPlayer.releaseInputForOverlay();
    browserHeld = "";
    releaseRuntimeInput();
    releaseMrpInput();
    if (mrpGame != null) mrpGame.onHostPause();
    if (portableGames != null) portableGames.setOverlayPaused(true);
    releaseBrickInput();
    if (!mediaHeld.isEmpty()) {
      if (mediaPanel != null) mediaPanel.handleKey(mediaHeld, false);
      mediaHeld = "";
    }
  }

  private void showTaskSwitcher() {
    cancelMenuNavigation();
    if (!powered || booting || overlay != null) return;
    ArrayList<TaskSession> tasks = liveTaskSessions();
    if (tasks.isEmpty()) {
      notice("后台任务", "当前没有可切换的应用或游戏。");
      return;
    }
    dismissOverlay();
    releaseTaskInputForOverlay();
    if (brickGame != null) brickGame.onHostPause();
    taskSwitcherSnapshot.clear();
    taskSwitcherSnapshot.addAll(tasks);
    taskSwitcherOpen = true;
    overlay = new FrameLayout(this);
    overlay.setClickable(true);
    overlay.setFocusable(true);
    overlay.setBackgroundColor(0x77000000);
    overlay.setOnClickListener(v -> dismissTaskSwitcher());
    lcd.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

    LinearLayout panel = vertical();
    panel.setPadding(7, 4, 7, 3);
    panel.setBackground(gradient(top, bottom));
    panel.setOnClickListener(v -> {});
    int footerHeight =
        left != null
                && left.getParent() instanceof View
                && ((View) left.getParent()).getVisibility() == View.VISIBLE
            ? 40
            : 0;
    FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(-1, 112, Gravity.BOTTOM);
    panelParams.bottomMargin = footerHeight;
    overlay.addView(panel, panelParams);

    TextView heading = label("后台任务", 17, fg);
    heading.setTypeface(ThemeTypography.load(MainActivity.this, themeFont), Typeface.BOLD);
    panel.addView(heading, new LinearLayout.LayoutParams(-1, 21));
    HorizontalScrollView strip = new HorizontalScrollView(this);
    strip.setHorizontalScrollBarEnabled(false);
    strip.setFillViewport(false);
    panel.addView(strip, new LinearLayout.LayoutParams(-1, 66));
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    strip.addView(row, new HorizontalScrollView.LayoutParams(-2, -1));

    taskSwitcherIndex = 0;
    for (int i = 0; i < tasks.size(); i++) {
      TaskSession session = tasks.get(i);
      if (session.id.equals(activeTaskId)) taskSwitcherIndex = i;
      LinearLayout tile = vertical();
      tile.setGravity(Gravity.CENTER);
      tile.setPadding(2, 1, 2, 1);
      tile.setFocusable(true);
      tile.setFocusableInTouchMode(true);
      tile.setTag("task-switcher-item");
      tile.setContentDescription(
          session.title() + (session.state() == TaskSession.State.FOREGROUND ? "，前台" : "，后台"));
      LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(66, -1);
      tileParams.rightMargin = 3;
      row.addView(tile, tileParams);
      Bitmap icon = retainedTaskIcons.get(session.id);
      if (icon == null)
        icon =
            taskIcon(session.id, session.kind == TaskSession.Kind.BROWSER ? "浏览器" : "SIS / Java");
      Icon glyph = new Icon(session.title(), false, icon);
      tile.addView(glyph, new LinearLayout.LayoutParams(48, 42));
      TextView caption = label(shorten(session.title(), 8), 13, fg);
      caption.setGravity(Gravity.CENTER);
      caption.setSingleLine(true);
      caption.setEllipsize(TextUtils.TruncateAt.END);
      tile.addView(caption, new LinearLayout.LayoutParams(-1, 19));
      final int position = i;
      tile.setOnFocusChangeListener(
          (v, focused) -> {
            if (focused) {
              taskSwitcherIndex = position;
              for (int child = 0; child < row.getChildCount(); child++) {
                View item = row.getChildAt(child);
                item.setBackground(item == v ? gradient(0xffd9f3eb, accent) : null);
              }
            }
          });
      tile.setOnClickListener(
          v -> {
            taskSwitcherIndex = position;
            activateSelectedTask();
          });
    }
    TextView hint = label("◀ / ▶ 选择 · 确认切换 · C 清除结束", 12, fg);
    hint.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
    panel.addView(hint, new LinearLayout.LayoutParams(-1, 18));
    if (row.getChildCount() > 0) {
      row.getChildAt(taskSwitcherIndex).requestFocusFromTouch();
      strip.post(
          () ->
              strip.smoothScrollTo(Math.max(0, taskSwitcherIndex * 69 - strip.getWidth() / 2), 0));
    }
  }

  private void dismissTaskSwitcher() {
    if (!taskSwitcherOpen) return;
    dismissOverlay();
  }

  private void moveTaskSwitcher(int delta) {
    if (!taskSwitcherOpen || overlay == null) return;
    ArrayList<View> items = new ArrayList<>();
    for (View view : overlay.getFocusables(View.FOCUS_FORWARD))
      if ("task-switcher-item".equals(view.getTag())) items.add(view);
    if (items.isEmpty()) return;
    taskSwitcherIndex = TaskPolicy.moveSelection(taskSwitcherIndex, items.size(), delta);
    View selected = items.get(taskSwitcherIndex);
    selected.requestFocusFromTouch();
    selected.requestRectangleOnScreen(
        new Rect(0, 0, selected.getWidth(), selected.getHeight()), true);
  }

  private void switchToTask(String id) {
    TaskSession session = taskSessions.get(id);
    if (session == null || !session.isLive()) {
      dismissTaskSwitcher();
      notice("任务已结束", "该程序已退出，任务条已刷新。");
      return;
    }
    if (id.equals(activeTaskId)) {
      dismissTaskSwitcher();
      return;
    }
    dismissTaskSwitcher();
    retainShellPageForEnd();
    parkActiveTask();
    if (session.kind == TaskSession.Kind.SHELL) {
      ShellTaskSnapshot snapshot = retainedShellTasks.remove(id);
      if (snapshot == null || snapshot.destroyed) {
        finishTask(id);
        notice("任务已结束", "该页面已释放。");
        return;
      }
      releaseContent();
      for (int child = lcd.getChildCount() - 1; child >= 0; child--)
        if (lcd.getChildAt(child) != themeBackdrop) lcd.removeViewAt(child);
      activeTaskId = id;
      session.foreground();
      applyEffectiveLcdScreenFilter();
      snapshot.restore();
      updateBackdropPlayback();
      return;
    }
    View retained = retainedTaskViews.get(id);
    if (session.kind == TaskSession.Kind.BROWSER) {
      if (!(retained instanceof BrowserPanel) || !((BrowserPanel) retained).isRunning()) {
        finishTask(id);
        notice("浏览器会话已结束", "无法恢复已释放的网页视图。");
        return;
      }
      base("浏览器", () -> switchToTask(id));
      retainedTaskViews.remove(id);
      browser = (BrowserPanel) retained;
      activeTaskId = id;
      session.foreground();
      applyEffectiveLcdScreenFilter();
      body.addView(browser, new FrameLayout.LayoutParams(-1, -1));
      title.setText(session.title());
      optionAction =
          () -> {
            if (browser != null) browser.showMenu();
          };
      foot("选项", optionAction, "返回", this::back);
      boolean fullscreen = Boolean.TRUE.equals(retainedBrowserFullscreen.get(id));
      Integer rotation = retainedBrowserRotation.get(id);
      if (rotation != null) setBrowserLcdOrientation(rotation == 90);
      setBrowserLcdFullscreen(fullscreen);
      // A windowed browser may also have an explicit LCD orientation.
      if (!fullscreen && rotation != null) setBrowserLcdOrientation(rotation == 90);
      browser.resumeFromTaskSwitch();
      updateBackdropPlayback();
      return;
    }
    if (session.kind == TaskSession.Kind.SYMBIAN) {
      if (!(retained instanceof SisPresentationView) || !nativeRunning) {
        finishTask(id);
        notice("游戏会话不可恢复", "原生运行时视图已结束；不会通过重启伪装成后台会话。");
        return;
      }
      runtimeBase(session.title(), () -> switchToTask(id));
      retainedTaskViews.remove(id);
      nativeTexture = (SisPresentationView) retained;
      activeTaskId = id;
      session.foreground();
      applyEffectiveLcdScreenFilter();
      body.addView(nativeTexture, new FrameLayout.LayoutParams(-1, -1));
      nativeSurface = nativeTexture.getInputSurface();
      attachNativeSurface();
      updateBackdropPlayback();
      return;
    }
    if (session.kind == TaskSession.Kind.JAVA) {
      if (!(retained instanceof FrameLayout) || !javaRunning) {
        finishTask(id);
        notice("Java 会话不可恢复", "MIDlet 宿主视图已结束；不会通过重启伪装成后台会话。");
        return;
      }
      runtimeBase(session.title(), () -> switchToTask(id));
      retainedTaskViews.remove(id);
      javaViewport = (FrameLayout) retained;
      activeTaskId = id;
      session.foreground();
      applyEffectiveLcdScreenFilter();
      body.addView(javaViewport, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
      setInlineGuestChromeVisible(false);
      setGuestEditorImeEnabled(isJavaNativeScreen() && !isInlineHostKeyboardEnabled());
      resumeInlinePresentationAfterInput();
      updateBackdropPlayback();
    }
  }

  private void handleTaskSwitcherKey(String key) {
    if (key.equals("LEFT") || key.equals("UP")) moveTaskSwitcher(-1);
    else if (key.equals("RIGHT") || key.equals("DOWN")) moveTaskSwitcher(1);
    else if (key.equals("OK") || key.equals("POWER") || key.equals("SOFT_LEFT")) {
      activateSelectedTask();
    } else if (key.equals("CLEAR")) {
      closeSelectedTask();
    } else if (key.equals("SOFT_RIGHT") || key.equals("END") || key.equals("MENU")) {
      dismissTaskSwitcher();
    }
  }

  private void activateSelectedTask() {
    TaskSession selected =
        TaskPolicy.selectedTask(taskSwitcherSnapshot, taskSwitcherIndex, taskSessions);
    if (selected == null) {
      refreshTaskSwitcher();
      return;
    }
    switchToTask(selected.id);
  }

  private void refreshTaskSwitcher() {
    dismissTaskSwitcher();
    if (!liveTaskSessions().isEmpty()) showTaskSwitcher();
  }

  private void closeSelectedTask() {
    TaskSession selected =
        TaskPolicy.selectedTask(taskSwitcherSnapshot, taskSwitcherIndex, taskSessions);
    if (selected == null) {
      refreshTaskSwitcher();
      return;
    }
    final String id = selected.id;
    final boolean foreground = id.equals(activeTaskId);
    dismissTaskSwitcher();
    selected.releaseInput();
    View retained = retainedTaskViews.get(id);
    if (selected.kind == TaskSession.Kind.BROWSER) {
      BrowserPanel target =
          foreground ? browser : retained instanceof BrowserPanel ? (BrowserPanel) retained : null;
      if (target != null) {
        target.releaseInputForOverlay();
        if (target.getParent() instanceof ViewGroup)
          ((ViewGroup) target.getParent()).removeView(target);
        target.destroy();
      }
      if (foreground) {
        browser = null;
        browserHeld = "";
        browserLastFocus = null;
        setBrowserImeEnabled(false);
      }
    } else if (selected.kind == TaskSession.Kind.SYMBIAN && id.equals(nativeTaskId)) {
      releaseRuntimeInput();
      detachNativeSurface();
      closeNativeSession();
      nativeTexture = null;
    } else if (selected.kind == TaskSession.Kind.JAVA && id.equals(javaTaskId)) {
      releaseRuntimeInput();
      // Remove identity before close: its synchronous completion must not redirect a different
      // task.
      finishTask(id);
      javaRunning = false;
      javaClosePending = true;
      closeInlineMidlet();
      javaViewport = null;
    }
    if (foreground && selected.kind == TaskSession.Kind.SHELL && mediaPanel != null) {
      // Closing a task is explicit Stop, unlike ordinary navigation or END parking.
      mediaPanel.destroy();
      mediaPanel = null;
      activeMediaTracks = Collections.emptyList();
    }
    if (retained != null && retained.getParent() instanceof ViewGroup)
      ((ViewGroup) retained.getParent()).removeView(retained);
    finishTask(id);
    if (foreground) home();
    else updateBackdropPlayback();
    if (!liveTaskSessions().isEmpty()) handler.post(this::showTaskSwitcher);
  }

  private boolean isBrowserInput(KeyEvent event) {
    int code = event.getKeyCode();
    return (browser != null && browser.isMappedHardwareKey(event))
        || (flashPlayer != null && flashPlayer.isMappedHardwareKey(event))
        || (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER)
        || code == KeyEvent.KEYCODE_ENTER
        || code == KeyEvent.KEYCODE_DEL
        || code == KeyEvent.KEYCODE_ESCAPE
        || code == KeyEvent.KEYCODE_SPACE
        || event.getUnicodeChar() != 0;
  }

  private boolean dispatchBrowserInput(KeyEvent event) {
    ViewGroup panel = browser != null ? browser : flashPlayer;
    if (panel == null) return false;
    View focused = browser != null ? browser.getInputFocus() : panel.findFocus();
    if (focused != null) browserLastFocus = focused;
    boolean handled = browser != null ? browser.dispatchGameKey(event) : flashPlayer.dispatchGameKey(event);
    if (handled || panel.dispatchKeyEvent(event)) {
      focused = browser != null ? browser.getInputFocus() : panel.findFocus();
      if (focused != null) browserLastFocus = focused;
      return true;
    }
    View scope = panel.findViewWithTag(browser != null ? "browser-panel-overlay" : "flash-panel-overlay");
    if (scope == null) scope = panel;
    ArrayList<View> focusable = scope.getFocusables(View.FOCUS_FORWARD);
    focusable.remove(scope);
    focused = browser != null ? browser.getInputFocus() : panel.findFocus();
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
    if (browser == null && flashPlayer == null) return false;
    if (browser != null ? browser.dispatchHandsetKey(key, down) : flashPlayer.dispatchHandsetKey(key, down)) return true;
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

  interface InputConfiguration {
    void accept(EditText value);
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
    inputOverlay(heading, initial, save, cancel, value -> {});
  }

  private void inputOverlay(String heading, String initial, TextResult save, Runnable cancel,
      InputConfiguration configure) {
    dismissOverlay();
    inputOverlayFormState = new InputOverlayFormState();
    releaseRuntimeInput();
    releaseMrpInput();
    if (mrpGame != null) mrpGame.onHostPause();
    if (portableGames != null) portableGames.setOverlayPaused(true);
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    overlay = new FrameLayout(this);
    overlay.setClickable(true);
    overlay.setBackgroundColor(0xdd001132);
    lcd.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout card = vertical();
    card.setPadding(10, 8, 10, 8);
    card.setBackground(gradient(top, bottom));
    ScrollView entryScroll = new ScrollView(this);
    entryScroll.setFillViewport(true);
    entryScroll.addView(card, new ScrollView.LayoutParams(-1, -2));
    overlay.addView(
        entryScroll, new FrameLayout.LayoutParams(336, lcdContentHeight() - 16, Gravity.CENTER));
    TextView header = label(heading, 24, fg);
    card.addView(header, new LinearLayout.LayoutParams(-1, handsetHeightPx(19, 32)));
    EditText value = field(card, heading, initial, false, 75);
    configure.accept(value);
    innerKeyboard(card, value, false);
    LinearLayout controls = new LinearLayout(this);
    card.addView(controls, new LinearLayout.LayoutParams(-1, handsetHeightPx(20, 36)));
    final FrameLayout inputWindow = overlay;
    final boolean[] submitting = {false};
    Runnable submit = () -> {
      if (overlay != inputWindow || submitting[0] || !readyToSubmitText()) return;
      submitting[0] = true;
      try {
        if (save.apply(value.getText().toString()) && overlay == inputWindow) {
          overlayCancel = null;
          dismissOverlay();
        }
      } finally {
        submitting[0] = false;
      }
    };
    addKeyboardButton(controls, "确定", submit);
    overlaySubmit = submit;
    keyboardComplete = submit;
    addKeyboardButton(controls, "取消", () -> {
      if (overlay == inputWindow) dismissOverlay();
    });
    overlayCancel = () -> {
      if (!submitting[0]) cancel.run();
    };
  }

  /** A native service request owns one editor and one completion, like upstream EKA. */
  private void guestInputOverlay(String heading, String initial, TextResult save, Runnable cancel,
      InputConfiguration configure) {
    dismissOverlay();
    inputOverlayFormState = new InputOverlayFormState();
    releaseRuntimeInput();
    releaseMrpInput();
    if (mrpGame != null) mrpGame.onHostPause();
    if (portableGames != null) portableGames.setOverlayPaused(true);
    if (page != null) page.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    final FrameLayout window = new FrameLayout(this);
    overlay = window;
    guestServiceInputWindow = window;
    window.setClickable(true);
    window.setBackgroundColor(0x99001132);
    lcd.addView(window, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout card = vertical();
    card.setPadding(10, 8, 10, 8);
    card.setBackground(themeBackground());
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.addView(card, new ScrollView.LayoutParams(-1, -2));
    window.addView(scroll, new FrameLayout.LayoutParams(312,
        lcdContentHeight() - 16, Gravity.CENTER));
    card.addView(label(heading, 20, fg),
        new LinearLayout.LayoutParams(-1, handsetHeightPx(19, 30)));
    EditText value = field(card, heading, initial, false, 80);
    configure.accept(value);
    value.setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetTextPx(19));
    value.setGravity(Gravity.TOP | Gravity.LEFT);
    value.setShowSoftInputOnFocus(false);
    innerKeyboard(card, value, false);
    final boolean[] completed = {false};
    Runnable submit = () -> {
      if (overlay != window || completed[0] || !readyToSubmitText()) return;
      completed[0] = true;
      try {
        if (save.apply(value.getText().toString()) && overlay == window) {
          overlayCancel = null;
          dismissOverlay();
        } else completed[0] = false;
      } catch (RuntimeException error) {
        completed[0] = false;
        throw error;
      }
    };
    LinearLayout controls = new LinearLayout(this);
    card.addView(controls, new LinearLayout.LayoutParams(-1, handsetHeightPx(20, 36)));
    addKeyboardButton(controls, "确定", submit);
    addKeyboardButton(controls, "取消", () -> { if (overlay == window) dismissOverlay(); });
    overlaySubmit = submit;
    keyboardComplete = submit;
    overlayCancel = () -> { if (!completed[0]) { completed[0] = true; cancel.run(); } };
    overlayLastFocus = value;
    value.requestFocus();
    setGuestEditorImeEnabled(false);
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
    bindNativeHost("", nativeSessionGeneration);
  }

  private boolean isCurrentNativeSession(String taskId, long generation) {
    return nativeRunning
        && TaskPolicy.acceptsSessionCallback(
            taskId, generation, nativeTaskId, nativeSessionGeneration);
  }

  private void submitNativeInput(String taskId, long generation, long requestId, String text) {
    // JNI completion takes the EKA control/kernel locks. Never wait for those on Android UI.
    if (worker.isShutdown() || !isCurrentNativeSession(taskId, generation)
        || !com.github.eka2l1.emu.Emulator.isInputRequestCurrent(requestId)) return;
    worker.execute(() -> {
      if (!isCurrentNativeSession(taskId, generation)
          || !com.github.eka2l1.emu.Emulator.isInputRequestCurrent(requestId)) return;
      com.github.eka2l1.emu.Emulator.submitInput(text);
    });
  }

  private void bindNativeHost(String hostTaskId, long hostGeneration) {
    com.github.eka2l1.emu.Emulator.setInputCompletionExecutor(worker);
    final String sessionId = hostTaskId == null ? "" : hostTaskId;
    final long sessionGeneration = hostGeneration;
    com.github.eka2l1.emu.Emulator.host =
        new com.github.eka2l1.emu.Emulator.Host() {
          public void input(String value, int max) {
            com.github.eka2l1.emu.Emulator.showInputDialog(value, max);
          }

          public void showGuestInput(long requestId, String value, int max) {
            handler.post(
                () -> {
                  if (!isCurrentNativeSession(sessionId, sessionGeneration)
                      || !com.github.eka2l1.emu.Emulator.isInputRequestCurrent(requestId)) return;
                  if (!sessionId.equals(activeTaskId)) {
                    submitNativeInput(sessionId, sessionGeneration, requestId, "");
                    return;
                  }
                  guestInputOverlay(
                      "输入文字",
                      value,
                      text -> {
                        submitNativeInput(sessionId, sessionGeneration, requestId,
                            max > 0 ? text.substring(0, Math.min(text.length(), max)) : text);
                        return true;
                      },
                      () -> submitNativeInput(sessionId, sessionGeneration, requestId, ""),
                      editor -> {
                        if (max > 0)
                          editor.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
                      });
                  nativeInputOverlay = overlay;
                  nativeInputRequestId = requestId;
                });
          }

          public void question(long id, String text, String yes, String no) {
            handler.post(
                () -> {
                  if (!isCurrentNativeSession(sessionId, sessionGeneration)) return;
                  if (!sessionId.equals(activeTaskId)) {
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
            if (!isCurrentNativeSession(sessionId, sessionGeneration)
                || !sessionId.equals(activeTaskId)) return;
            try {
              MainActivity.this.requestPermissionsAndWait(
                  new String[] {Manifest.permission.RECORD_AUDIO});
            } catch (InterruptedException interrupted) {
              Thread.currentThread().interrupt();
            }
          }

          public void dismissInput() {
            dismissGuestInput(nativeInputRequestId);
          }

          public void dismissGuestInput(long requestId) {
            handler.post(
                () -> {
                  if (isCurrentNativeSession(sessionId, sessionGeneration)
                      && sessionId.equals(activeTaskId)
                      && requestId > 0 && requestId == nativeInputRequestId
                      && nativeInputOverlay != null && overlay == nativeInputOverlay) {
                    overlayCancel = null;
                    dismissOverlay();
                  }
                });
          }

          public void dismissQuestion(long id) {
            handler.post(
                () -> {
                  if (isCurrentNativeSession(sessionId, sessionGeneration)
                      && sessionId.equals(activeTaskId)
                      && questionId == id) dismissOverlay();
                });
          }

          public void exited() {
            handler.post(() -> onNativeTaskFinished(sessionId, sessionGeneration));
          }

          public boolean openWeb(String url) {
            if (!isCurrentNativeSession(sessionId, sessionGeneration)) return false;
            handler.post(
                () -> {
                  if (isCurrentNativeSession(sessionId, sessionGeneration)
                      && sessionId.equals(activeTaskId)) push(() -> webPage(url));
                });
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

  private void checkQdInstalledAppsOnDisk() {
    if (!resumed || !powered || booting || !handset.isQd() || qdDiskCheckPending
        || installedCatalogDestroyed || worker.isShutdown() || !installedCatalog.isCurrent()
        || runtimePackageBusy || nativeRunning || javaRunning || nativeClosePending || javaClosePending)
      return;
    long now = SystemClock.elapsedRealtime();
    if (now - qdLastDiskCheck < 2000) return;
    qdLastDiskCheck = now;
    qdDiskCheckPending = true;
    final EkaRuntime checkRuntime = eka;
    worker.execute(() -> {
      boolean changed = false;
      try {
        if (!installedCatalogDestroyed && !runtimePackageBusy && !nativeRunning && !javaRunning
            && !nativeClosePending && !javaClosePending)
          changed = checkRuntime.installedAppsChangedOnDisk();
      } catch (IOException | IllegalStateException error) {
        android.util.Log.w("InstalledCatalog", "Unable to inspect QD game folders", error);
      }
      final boolean refresh = changed;
      handler.post(() -> {
        qdDiskCheckPending = false;
        if (refresh && eka == checkRuntime && handset.isQd() && resumed && powered && !booting
            && !installedCatalogDestroyed && !runtimePackageBusy && !nativeRunning && !javaRunning
            && !nativeClosePending && !javaClosePending)
          invalidateInstalledApps();
      });
    });
  }

  private void invalidateInstalledApps() {
    installedCatalog.invalidate();
    installedCatalogError = null;
    requestInstalledAppsRefresh();
  }

  private void watchInstalledCatalogPage(Runnable redraw) {
    installedCatalogPageEpoch = pageEpoch;
    installedCatalogPageRefresh = redraw;
  }

  private void redrawInstalledCatalogPage() {
    if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
    for (ShellTaskSnapshot snapshot : retainedShellTasks.values())
      if (!snapshot.destroyed && snapshot.catalogRefresh != null
          && snapshot.catalogEpoch == snapshot.epoch) snapshot.catalogRefreshPending = true;
    if (overlay != null) return;
    if (installedCatalogPageRefresh != null && installedCatalogPageEpoch == pageEpoch)
      installedCatalogPageRefresh.run();
  }

  private void deferInstalledAppsLoad(long token) {
    handler.post(
        () -> {
          if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
          installedCatalog.finish(token, false);
          // A close-completion callback may have run while this load still owned the slot.
          requestInstalledAppsRefresh();
        });
  }

  /** One shared worker load for cold-start, boot, game list and shortcut picker requests. */
  private void requestInstalledAppsRefresh() {
    if (installedCatalogDestroyed || isDestroyed() || isFinishing() || worker.isShutdown()) return;
    if (nativeRunning || javaRunning || nativeClosePending || javaClosePending) return;
    final long revision = installedCatalog.request();
    if (revision == InstalledCatalogLoadPolicy.NO_LOAD) return;
    installedCatalogError = null;
    final EkaRuntime loadRuntime = eka;
    worker.execute(
        () -> {
          if (installedCatalogDestroyed) return;
          if (nativeRunning || javaRunning || nativeClosePending || javaClosePending) {
            deferInstalledAppsLoad(revision);
            return;
          }
          try {
            loadRuntime.prepare((stage, done, total) -> {});
            if (installedCatalogDestroyed) return;
            if (nativeRunning || javaRunning || nativeClosePending || javaClosePending) {
              deferInstalledAppsLoad(revision);
              return;
            }
            ArrayList<DeviceServices.Row> rows = new ArrayList<>();
            rows.add(new DeviceServices.Row("贪吃蛇", "内置游戏", "snake"));
            HashMap<String, Bitmap> appIcons = new HashMap<>();
            loadRuntime.refreshInstalledAppsWhenIdle(!nativeRunning && !javaRunning);
            for (EkaRuntime.App app : loadRuntime.apps()) {
              // RM-670 ships a large set of firmware utilities. V5's game list must expose
              // user-installed SIS software, not the 700 ROM/system registrations.
              if (isV5Handset() && app.system) continue;
              String key = "sis:" + app.uid;
              rows.add(new DeviceServices.Row(app.title, "塞班 · SIS", key));
              Bitmap icon = launcherIcon(loadRuntime.appIcon(app));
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
                    handset.isE71() ? "安装 SIS / Java" : "安装 SIS / Java / N-Gage",
                    handset.isE71() ? "SIS / SISX / JAR / JAD / ZIP" : "SIS / SISX / JAR / JAD / .n-gage / ZIP", "files"));
            handler.post(
                () -> {
                  if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
                  InstalledCatalogLoadPolicy.Completion completion = installedCatalog.finish(revision, true);
                  if (completion == InstalledCatalogLoadPolicy.Completion.STALE) {
                    requestInstalledAppsRefresh();
                    return;
                  }
                  if (completion != InstalledCatalogLoadPolicy.Completion.PUBLISHED) return;
                  cachedGames = rows;
                  cachedGameIcons = appIcons;
                  redrawInstalledCatalogPage();
                });
          } catch (Exception | LinkageError error) {
            handler.post(
                () -> {
                  if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
                  InstalledCatalogLoadPolicy.Completion completion = installedCatalog.finish(revision, false);
                  if (completion == InstalledCatalogLoadPolicy.Completion.STALE) {
                    requestInstalledAppsRefresh();
                    return;
                  }
                  if (completion != InstalledCatalogLoadPolicy.Completion.FAILED) return;
                  installedCatalogError = errorText(error);
                  android.util.Log.w("InstalledCatalog", "Unable to refresh installed apps", error);
                  redrawInstalledCatalogPage();
                });
          }
        });
  }

  private void runtimeManager() {
    requestInstalledAppsRefresh();
    showRuntimeManager();
  }

  private void showRuntimeManager() {
    ArrayList<DeviceServices.Row> initialRows = new ArrayList<>();
    initialRows.add(new DeviceServices.Row("贪吃蛇", "内置游戏", "snake"));
    initialRows.add(new DeviceServices.Row(handset.isE71() ? "安装 SIS / Java" : "安装 SIS / Java / N-Gage",
        "从文件管理安装游戏与程序", "files"));
    folder("游戏", cachedGames == null ? initialRows : cachedGames, cachedGameIcons, this::openGame);
    currentPage = this::runtimeManager;
    watchInstalledCatalogPage(this::showRuntimeManager);
    if (!installedCatalog.isCurrent()) title.setText("游戏 · 正在读取");
    if (installedCatalogError != null) title.setText("游戏 · 读取失败，可选刷新重试");
  }

  private void openGame(DeviceServices.Row row) {
    if ("snake".equals(row.key)) push(this::snakePage);
    else if ("files".equals(row.key)) push(this::installationCenter);
    else if (row.key.startsWith("sis:"))
      startSymbian(Integer.parseInt(row.key.substring(4)), row.title);
    else if (row.key.startsWith("java:")) startJava(row.key.substring(5), row.title);
  }

  private DeviceServices.Row selectedInstalledGame() {
    if (qdShell != null && folderRows != null) {
      String key = qdShell.getSelectedKey();
      for (DeviceServices.Row row : folderRows)
        if (row.key.equals(key) && InstalledGameFiles.isInstalledGame(row.key)) return row;
    }
    if (folderRows == null || index < 0 || index >= folderRows.size()) return null;
    DeviceServices.Row row = folderRows.get(index);
    return InstalledGameFiles.isInstalledGame(row.key) ? row : null;
  }

  private boolean canModifyGamePackages(String action) {
    if (runtimePackageBusy) {
      notice("软件包正在处理", "请等待当前安装或卸载完成。");
      return false;
    }
    if (nativeRunning || javaRunning || nativeClosePending || javaClosePending || hasLiveRuntimeTask()) {
      notice("请先退出游戏", "SIS / Java 程序仍在前台、后台或正在关闭。请先从任务列表退出运行中的游戏，再" + action + "软件包。");
      return false;
    }
    return true;
  }

  private void confirmUninstallGame(DeviceServices.Row row) {
    if (row == null || !InstalledGameFiles.isInstalledGame(row.key) || !canModifyGamePackages("卸载")) return;
    sheetContent(
        "确认卸载",
        "卸载“" + row.title + "”？\n将删除该游戏/程序的已安装文件、对应目录及同包组件，并移除图标。"
            + (row.key.startsWith("java:") ? "Java 存档和配置也会删除。" : "")
            + "原始 SIS / JAR 安装文件不受影响。",
        new String[] {"确认卸载", "取消"},
        new Runnable[] {() -> performUninstallGame(row), () -> {}});
  }

  private void performUninstallGame(DeviceServices.Row row) {
    if (!canModifyGamePackages("卸载")) return;
    runtimePackageBusy = true;
    base("正在卸载", this::runtimeManager);
    textPage(row.title + "\n\n正在删除已安装软件包，请稍候…");
    int epoch = pageEpoch;
    foot("等待", () -> {}, "返回", this::back);
    worker.execute(
        () -> {
          LinkedHashSet<String> removed = new LinkedHashSet<>();
          removed.add(row.key);
          Throwable failure = null;
          boolean packageRemoved = false;
          try {
            if (nativeRunning || javaRunning || nativeClosePending || javaClosePending)
              throw new IOException("游戏仍在运行，尚未删除软件包");
            if (row.key.startsWith("java:")) {
              InstalledGameFiles.deleteJavaPackage(new File(getFilesDir(), "j2me"), row.key.substring(5));
              packageRemoved = true;
              forgetJavaEntry(row.key.substring(5));
            } else {
              eka.prepare((stage, done, total) -> {});
              for (Long uid : eka.uninstallApp(Integer.parseInt(row.key.substring(4))))
                removed.add("sis:" + (int) (long) uid);
              packageRemoved = true;
            }
          } catch (Exception | LinkageError error) {
            failure = error;
          }
          final Throwable uninstallFailure = failure;
          final boolean removedPackage = packageRemoved;
          handler.post(
              () -> {
                runtimePackageBusy = false;
                if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
                if (removedPackage) forgetUninstalledGameIcons(removed);
                invalidateInstalledApps();
                if (epoch == pageEpoch || "游戏".equals(pageName)) {
                  runtimeManager();
                  if (uninstallFailure == null) notice("卸载完成", row.title + " 的已安装软件包已删除。");
                  else notice("卸载失败", errorText(uninstallFailure) + "\n请刷新游戏列表后检查；已删除的文件不会自动恢复。");
                }
              });
        });
  }

  private void forgetJavaEntry(String installedPath) throws JSONException, IOException {
    JSONArray saved = new JSONArray(getPreferences(0).getString("java-apps", "[]"));
    JSONArray retained = new JSONArray();
    for (int n = 0; n < saved.length(); n++) {
      JSONObject app = saved.getJSONObject(n);
      if (!installedPath.equals(app.getString("path"))) retained.put(app);
    }
    if (!getPreferences(0).edit().putString("java-apps", retained.toString()).commit())
      throw new IOException("Java 软件包已删除，但应用列表保存失败");
  }

  private void forgetUninstalledGameIcons(Set<String> removed) {
    if (cachedGames != null) {
      ArrayList<DeviceServices.Row> remaining = new ArrayList<>();
      for (DeviceServices.Row row : cachedGames) if (!removed.contains(row.key)) remaining.add(row);
      cachedGames = remaining;
    }
    HashMap<String, Bitmap> icons = new HashMap<>(cachedGameIcons);
    for (String key : removed) { icons.remove(key); retainedTaskIcons.remove(key); }
    cachedGameIcons = icons;
    for (String folder : new ArrayList<>(folderSelections.keySet()))
      if (removed.contains(folderSelections.get(folder))) folderSelections.remove(folder);
    SharedPreferences.Editor editor = getPreferences(0).edit();
    for (int slot = 0; slot < shortcuts.length; slot++)
      if (removed.contains(getPreferences(0).getString("home-slot-key-" + slot, "")))
        editor.remove("home-slot-key-" + slot).remove("home-slot-title-" + slot);
    editor.apply();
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

  private static boolean isInstallPackageName(String name) {
    if (name == null) return false;
    String lower = name.toLowerCase(Locale.ROOT);
    return InstallPackagePolicy.acceptsFileName(name) || lower.endsWith(".jar") || lower.endsWith(".jad");
  }

  private void installationCenter() {
    ArrayList<DeviceServices.Row> rows = new ArrayList<>();
    rows.add(new DeviceServices.Row("选择 SIS / Java 安装包", "SIS / SISX / JAR / JAD", "package"));
    if (!handset.isE71()) rows.add(new DeviceServices.Row(handset.isQd() ? "安装 N-Gage 一代卡带" : "安装 N-Gage 2 游戏",
        handset.isQd() ? "ZIP · System → QD E:；无 System 时导入 apps"
            : ".n-gage / ZIP · 复制后手动打开游戏平台", "ngage"));
    if (!handset.isQd() && !handset.isE71()) rows.add(new DeviceServices.Row("查看 N-Gage 2 待安装包",
        "检查 E:/n-gage，手动打开平台自动安装", "continue-ngage"));
    rows.add(new DeviceServices.Row("从内屏文件管理选择", "手机文件、已授权目录与当前设备模拟盘", "files"));
    rows.add(new DeviceServices.Row("从手机文件管理器选择", "Android 系统单文件授权，无需存储或媒体权限", "phone-picker"));
    if (!handset.isE71()) rows.add(new DeviceServices.Row("N-Gage 安装说明", handset.isQd()
        ? "当前 RH-29 / S60v1 / EKA1" : "当前 RM-409 / S60v3 / EKA2", "help"));
    list(handset.isE71() ? "安装 SIS / Java" : "安装 SIS / Java / N-Gage", rows, row -> {
      if ("files".equals(row.key)) chooseInstallPackage();
      else if ("phone-picker".equals(row.key)) chooseInstallPackageFromPhone();
      else if ("continue-ngage".equals(row.key)) continueNgageInstall();
      else if ("help".equals(row.key)) notice("N-Gage 安装", handset.isQd()
          ? "当前使用 RH-29 N-Gage QD 固件，用户盘采用默认共享 C:/D:/E:。卡带 ZIP 中有 System 文件夹时，将它解压到 E: 盘根目录；没有 System 时识别 apps，放入 E:/system/apps。目录名不区分大小写。SIS 按当前固件安装；S60v3 / N-Gage 2 软件请切换 5320 机身。"
          : "选择 .n-gage 或含安装包的 ZIP，文件会复制到当前固件的 E:/n-gage/。复制后请手动打开 N-Gage 游戏平台，进入平台后由它自动安装；宿主不再自动打开安装器。复制不代表安装完成，一代卡带请切换 N-Gage QD 机身。");
      else chooseInstallPackage();
    }, this::installationCenter);
    foot("选择", this::accept, "返回", this::back);
  }

  private void continueNgageInstall() {
    if (!canModifyGamePackages("检查待安装包")) return;
    runtimePackageBusy = true;
    final EkaRuntime runtime = eka;
    final int epoch = pageEpoch;
    worker.execute(() -> {
      try {
        runtime.prepare((stage, done, total) -> {});
        int pendingCount = runtime.pendingNgage2Packages().size();
        handler.post(() -> {
          runtimePackageBusy = false;
          if (installedCatalogDestroyed || isDestroyed() || isFinishing() || runtime != eka) return;
          if (epoch == pageEpoch) notice("N-Gage 待安装包",
              "当前固件 E:/n-gage/ 中有 " + pendingCount + " 个待安装包。\n\n"
                  + (pendingCount == 0 ? "请先复制 .n-gage 文件。"
                      : "请手动打开 N-Gage 游戏平台，进入后由平台自动安装。"));
        });
      } catch (Exception | LinkageError error) {
        handler.post(() -> {
          runtimePackageBusy = false;
          if (!installedCatalogDestroyed && runtime == eka) notice("N-Gage 安装", errorText(error));
        });
      }
    });
  }

  private void chooseInstallPackage() {
    if (!canModifyGamePackages("安装")) return;
    push(() -> fileRoots("packages"));
  }

  private void chooseInstallPackageFromPhone() {
    if (!canModifyGamePackages("安装")) return;
    cancelMenuNavigation();
    try {
      startActivityForResult(InstallDocumentPicker.intent(), INSTALL_PACKAGE_DOCUMENT);
    } catch (ActivityNotFoundException | SecurityException error) {
      notice("选择安装包", "系统文件选择器不可用。可返回内屏选择应用文件或已授权目录中的安装包。");
    }
  }

  private String queryDisplayName(Uri uri) {
    try (android.database.Cursor cursor = getContentResolver().query(uri,
        new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
      if (cursor != null && cursor.moveToFirst()) {
        int column = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
        if (column >= 0) {
          String name = cursor.getString(column);
          if (name != null && !name.isEmpty()) return name;
        }
      }
    } catch (RuntimeException ignored) { }
    String name = uri.getLastPathSegment();
    return name == null || name.isEmpty() ? "selected-package.sis" : name;
  }

  private void installPackage(DeviceServices.Row row) {
    base("安装程序", () -> installPackage(row));
    textPage(row.title + (handset.isE71()
        ? "\n\nSIS / Java 安装到 E72i 私有运行环境。安装后的程序可在“游戏”文件夹运行。"
        : "\n\nSIS / Java 安装到私有运行环境；N-Gage 一代卡带解压到 QD 独立 E: 盘，二代安装包复制后需手动打开 N-Gage 游戏平台。安装后的程序可在“游戏”文件夹运行。"));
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
          List<String> segments = selected.getPathSegments();
          if (segments.size() < 2 || !"tree".equals(segments.get(0)))
            throw new IOException("单文件授权无法读取同目录 JAR；请直接选择 JAR，或从已授权目录打开 JAD");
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
      InstallDocumentPicker.copy(in, out);
    }
  }

  private void performInstall(DeviceServices.Row row) {
    if (!canModifyGamePackages("安装")) return;
    runtimePackageBusy = true;
    dismissOverlay();
    base("正在安装", () -> installPackage(row));
    textPage(row.title + "\n\n正在准备文件并安装，请稍候…");
    int epoch = pageEpoch;
    foot("等待", () -> {}, "返回", this::back);
    worker.execute(
        () -> {
          File staged = null;
          try {
            if (nativeRunning || javaRunning || nativeClosePending || javaClosePending)
              throw new IOException("游戏仍在运行，尚未安装软件包");
            staged = stagePackage(row);
            String message;
            boolean pendingNgage2;
            if (row.title.toLowerCase(Locale.ROOT).matches(".*[.](jar|jad)$")) {
              message = installJava(staged);
              pendingNgage2 = false;
            } else {
              EkaRuntime.Progress progress = (stage, done, total) -> handler.post(() -> {
                if (epoch == pageEpoch) title.setText(stage);
              });
              eka.prepare(progress);
              EkaRuntime.InstallResult installed = eka.installAuto(staged, progress);
              message = installed.message;
              pendingNgage2 = installed.kind == InstallPackagePolicy.Kind.NGAGE2;
            }
            final String installedMessage = message;
            final boolean copiedNgage2 = pendingNgage2;
            handler.post(
                () -> {
                  runtimePackageBusy = false;
                  if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
                  invalidateInstalledApps();
                  if (epoch != pageEpoch && "游戏".equals(pageName) && !nativeRunning && !javaRunning)
                    runtimeManager();
                  if (copiedNgage2)
                    sheetContent("N-Gage 安装包已复制", installedMessage,
                        new String[] {"知道了"}, new Runnable[] {() -> {
                          if (epoch == pageEpoch) installationCenter();
                        }});
                  else if (epoch == pageEpoch)
                    sheetContent(
                        "安装完成",
                        installedMessage,
                        new String[] {"打开游戏文件夹", "关闭"},
                        new Runnable[] {this::runtimeManager, () -> installPackage(row)});
                });
          } catch (Exception | LinkageError e) {
            handler.post(
                () -> {
                  runtimePackageBusy = false;
                  if (installedCatalogDestroyed || isDestroyed() || isFinishing()) return;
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

  private Bitmap taskIcon(String id, String fallback) {
    Bitmap icon = retainedTaskIcons.get(id);
    if (icon == null) icon = cachedGameIcons.get(id);
    if (icon == null) icon = iconBitmap(fallback);
    return icon;
  }

  private boolean blockSecondRuntime(String requestedId) {
    if (runtimePackageBusy) {
      notice("软件包正在处理", "请等待当前安装或卸载完成后再启动游戏。");
      return true;
    }
    if (nativeClosePending || javaClosePending) {
      notice("程序仍在关闭", "上一运行会话正在释放资源，请稍后再启动程序。");
      return true;
    }
    if (TaskPolicy.canStartRuntime(requestedId, taskSessions.values())) return false;
    for (TaskSession session : taskSessions.values()) {
      if (session.isLive() && session.isRuntime()) {
        notice("已有程序运行", session.title() + " 的运行会话仍保留。请先从任务条切回并退出它，再启动另一个 Symbian / Java 程序。");
        return true;
      }
    }
    return false;
  }

  private void startSymbian(int uid, String name) {
    String taskId = "sis:" + uid;
    if (taskSessions.containsKey(taskId)) {
      switchToTask(taskId);
      return;
    }
    if (blockSecondRuntime(taskId)) return;
    runtimeBase(name, () -> startSymbian(uid, name));
    final long sessionGeneration = ++nativeSessionGeneration;
    nativeTaskId = taskId;
    nativeClosePending = false;
    nativeLaunchReady = false;
    nativeRunning = true;
    if (isV5Handset()) beginGameLayout(taskId, 360, 640, false);
    bindNativeHost(taskId, sessionGeneration);
    registerTask(taskId, TaskSession.Kind.SYMBIAN, name, taskIcon(taskId, "SIS / Java"));
    updateBackdropPlayback();
    GameGraphicsSettings graphics = new GameGraphicsSettings(this);
    final SisPresentationView sessionTexture = new SisPresentationView(this,
        graphics.getFilter(false), graphics.getUpscale(false),
        eka.getProfile().supportsBitmapReconstruction() && graphics.isSisBitmapReconstructionEnabled(),
        new SisPresentationView.Listener() {
          @Override public void onSurfaceReady(Surface surface) {
            if (!isCurrentNativeSession(taskId, sessionGeneration)) return;
            nativeSurface = surface; // Borrowed from the presentation view; never release here.
            attachNativeSurface();
            TaskSession launching = taskSessions.get(taskId);
            if (launching == null || !launching.requestLaunch()) return;
            worker.execute(
                () -> {
                  if (installedCatalogDestroyed || !isCurrentNativeSession(taskId, sessionGeneration)) return;
                  try {
                    // A cold-start home shortcut may be selected before catalogue prewarming ends.
                    // Prepare/reset on the same serialized worker, before any surface JNI or launch.
                    eka.prepare((stage, done, total) -> {});
                    if (installedCatalogDestroyed || !isCurrentNativeSession(taskId, sessionGeneration)) return;
                    eka.refreshInstalledAppsWhenIdle(!javaRunning);
                    handler.post(
                        () -> {
                          if (installedCatalogDestroyed || isDestroyed() || isFinishing()
                              || !isCurrentNativeSession(taskId, sessionGeneration)) return;
                          nativeLaunchReady = true;
                          attachNativeSurface();
                          worker.execute(
                              () -> {
                                if (installedCatalogDestroyed
                                    || !isCurrentNativeSession(taskId, sessionGeneration)) return;
                                try {
                                  new GameFrameRateSettings(MainActivity.this).applySis(eka, uid);
                                  eka.launchUid(uid);
                                } catch (Exception | LinkageError error) {
                                  symbianLaunchFailed(taskId, sessionGeneration, error);
                                }
                              });
                        });
                  } catch (Exception | LinkageError error) {
                    symbianLaunchFailed(taskId, sessionGeneration, error);
                  }
                });
          }

          @Override public void onSurfaceSizeChanged() {
            if (isCurrentNativeSession(taskId, sessionGeneration)) attachNativeSurface();
          }

          @Override public void onSurfaceDestroyed() {
            if (!isCurrentNativeSession(taskId, sessionGeneration)) return;
            detachNativeSurface();
            nativeSurface = null;
          }

          @Override public void onRenderError(String message) {
            android.util.Log.w("SisPresentation", message);
            if (isCurrentNativeSession(taskId, sessionGeneration) && message.contains("using linear"))
              notice("滤镜兼容提示", "当前设备无法启用所选滤镜，已回退为平滑滤镜。游戏继续运行。");
          }

          @Override public void onRenderFatal(String message) {
            symbianLaunchFailed(taskId, sessionGeneration,
                new IllegalStateException("SIS 画面输出初始化或恢复失败：" + message));
          }
        });
    nativeTexture = sessionTexture;
    nativePresentation = sessionTexture;
    sessionTexture.setOnTouchListener(sisTouchInput);
    body.addView(sessionTexture, new FrameLayout.LayoutParams(-1, -1));
    applyGameViewport();
    foot("左软键", () -> tapRuntime("SOFT_LEFT"), "右软键", () -> tapRuntime("SOFT_RIGHT"));
    title.setOnClickListener(v -> runtimeExitMenu());
  }

  private void symbianLaunchFailed(String taskId, long generation, Throwable error) {
    handler.post(
        () -> {
          if (installedCatalogDestroyed || isDestroyed() || isFinishing()
              || !isCurrentNativeSession(taskId, generation)) return;
          onNativeTaskFinished(taskId, generation);
          notice("运行失败", errorText(error));
        });
  }

  private void attachNativeSurface() {
    if (!nativeRunning || !nativeLaunchReady || !resumed || nativeSurface == null || nativeTexture == null
        || nativeTexture.getWidth() <= 0 || nativeTexture.getHeight() <= 0) return;
    if (nativeAttached) {
      updateNativeRenderBuffer();
      handler.removeCallbacks(nativeRenderBufferRefresh);
      handler.postDelayed(nativeRenderBufferRefresh, 250);
      return;
    }
    eka.setRenderScale(new GameGraphicsSettings(this).getUpscale(false));
    com.github.eka2l1.emu.Emulator.setScreenParams(Color.BLACK, 100, 1, 2, "", 0, true);
    updateNativeRenderBuffer();
    nativeAttached = true;
    handler.removeCallbacks(nativeRenderBufferRefresh);
    handler.postDelayed(nativeRenderBufferRefresh, 250);
  }

  /** Preserve native detail before presentation; the TextureView keeps its own display size. */
  private void updateNativeRenderBuffer() {
    if (nativeSurface == null || nativeTexture == null) return;
    nativeTexture.setDisplayPixelScale(lcd.getScaleX(), lcd.getScaleY());
    int requestedScale = new GameGraphicsSettings(this).getUpscale(false);
    boolean nativeScale = eka.usesNativeRenderScale();
    int[] size = nativeScale ? eka.getRenderBufferSize() : eka.getProfile().defaultBufferSize(requestedScale);
    boolean bufferSizeKnown = size != null;
    // Keep the last producer on a transient query miss, including across pause/reattach.
    // The initial Surface must exist before the core can report its first guest mode.
    int appliedScale = bufferSizeKnown || nativeBufferWidth == 0 ? requestedScale : nativeBufferRenderScale;
    if (size == null) size = nativeBufferWidth > 0 && nativeBufferHeight > 0
        ? new int[] {nativeBufferWidth, nativeBufferHeight} : eka.getProfile().defaultBufferSize(requestedScale);
    int width = size[0], height = size[1];
    nativeTexture.setBufferMode(nativeScale, bufferSizeKnown);
    boolean resize = !nativeAttached || width != nativeBufferWidth || height != nativeBufferHeight;
    boolean rescale = bufferSizeKnown && appliedScale != nativeBufferRenderScale;
    if (resize || rescale) {
      sisTouchInput.disable();
      if (bufferSizeKnown && isV5Handset() && nativeTaskId.equals(activeTaskId)) {
        beginGameLayout(nativeTaskId, Math.max(1, width / appliedScale),
            Math.max(1, height / appliedScale), GameLayoutPolicy.needsJavaKeys(
                Math.max(1, width / appliedScale), Math.max(1, height / appliedScale)));
      }
      if (resize) {
        nativeTexture.setSourceSize(width, height);
        com.github.eka2l1.emu.Emulator.surfaceChanged(nativeSurface, width, height);
      }
      com.github.eka2l1.emu.Emulator.surfaceRedrawNeeded();
      nativeBufferWidth = width;
      nativeBufferHeight = height;
      nativeBufferRenderScale = appliedScale;
    }
    sisTouchInput.configure(width, height, appliedScale,
        isV5Handset() && overlay == null && !taskSwitcherOpen);
  }

  private void detachNativeSurface() {
    sisTouchInput.cancel();
    handler.removeCallbacks(nativeRenderBufferRefresh);
    // Keep guest producer geometry through pause/reattach. A busy native query on resume
    // must not replace a known guest-sized buffer with physical TextureView pixels.
    if (nativeAttached) {
      com.github.eka2l1.emu.Emulator.surfaceDestroyed();
      nativeAttached = false;
    }
  }

  private void closeNativeSession() {
    final EkaRuntime closingRuntime = eka;
    final boolean installingNgage2 = nativeTaskId.equals("sis:" + InstallPackagePolicy.NGAGE_INSTALLER_UID);
    com.github.eka2l1.emu.Emulator.invalidatePendingInput();
    detachNativeSurface();
    nativeBufferWidth = nativeBufferHeight = 0;
    nativeBufferRenderScale = 1;
    nativeLaunchReady = false;
    nativeRunning = false;
    nativeTaskId = "";
    final long closingGeneration = ++nativeSessionGeneration;
    nativeClosePending = true;
    nativeSurface = null;
    SisPresentationView closingView = nativePresentation;
    nativePresentation = null;
    if (closingView != null) closingView.release();
    worker.execute(
        () -> {
          String failure = null;
          try {
            if (!com.github.eka2l1.emu.Emulator.closeSessionNative())
              failure = "原生会话仍在关闭，请稍后重试";
            else if (installingNgage2) closingRuntime.markInstalledAppsChanged();
          } catch (RuntimeException error) {
            failure = errorText(error);
          }
          final String closeFailure = failure;
          handler.post(
              () -> {
                if (nativeSessionGeneration != closingGeneration) return;
                if (closeFailure == null) {
                  nativeClosePending = false;
                  if (installingNgage2 && closingRuntime == eka) invalidateInstalledApps();
                  else requestInstalledAppsRefresh();
                } else notice("运行时释放失败", "尚未确认原生会话已释放：" + closeFailure);
              });
        });
  }

  private void releaseRuntimeInput() {
    TaskSession owner = taskSessions.get(activeTaskId);
    if (owner != null && owner.isRuntime()) owner.releaseInput();
    for (String key : new ArrayList<>(runtimePressedKeys)) runtimeKey(key, false);
    runtimePressedKeys.clear();
    runtimeHeld = "";
  }

  private void stopRuntime() {
    releaseRuntimeInput();
    if (nativeRunning) {
      detachNativeSurface();
      closeNativeSession();
    }
    nativeTexture = null;
    if (javaRunning) {
      javaRunning = false;
      javaClosePending = true;
      closeInlineMidlet();
    }
  }

  @Override
  protected int[] getInlineFallbackCanvasResolution() {
    if (handset != null && isV5Handset()) return new int[] {360, 640};
    if (handset != null && handset.isQd()) return new int[] {208, 176};
    return null;
  }

  @Override
  protected void onInlineCanvasResolutionChanged(int width, int height, boolean automatic,
      String orientationHint) {
    if (!javaRunning) return;
    javaOrientationHint = orientationHint == null ? "" : orientationHint;
    if (javaTaskId.equals(activeTaskId) && javaViewport != null) {
      beginGameLayout(javaTaskId, width, height, GameLayoutPolicy.needsJavaKeys(width, height));
    } else if (javaTaskId.equals(gameLayoutId)) {
      gameSourceWidth = width;
      gameSourceHeight = height;
      gameControls = GameLayoutPolicy.needsJavaKeys(width, height);
      loadedGameLayoutKey = "";
    }
  }

  private void startJava(String path, String name) {
    String taskId = "java:" + path;
    if (taskSessions.containsKey(taskId)) {
      switchToTask(taskId);
      return;
    }
    if (blockSecondRuntime(taskId)) return;
    runtimeBase(name, () -> startJava(path, name));
    javaSessionGeneration++;
    javaTaskId = taskId;
    javaRunning = true;
    javaClosePending = false;
    registerTask(taskId, TaskSession.Kind.JAVA, name, taskIcon(taskId, "SIS / Java"));
    updateBackdropPlayback();
    FrameLayout viewport =
        new FrameLayout(this) {
          @Override
          protected void onMeasure(int widthSpec, int heightSpec) {
            javax.microedition.lcdui.Canvas.setHostPresentationPixelScale(lcd.getScaleX(), lcd.getScaleY());
            // The runtime fits or stretches guest pixels inside the complete handset LCD.
            // Constraining this parent to 3:4 makes the stretch option unable to fill the LCD.
            super.onMeasure(widthSpec, heightSpec);
          }
        };
    javaViewport = viewport;
    body.addView(viewport, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
    setInlineGuestChromeVisible(false);
    try {
      new GameFrameRateSettings(this).applyJava();
      new GameGraphicsSettings(this).applyJava();
      GameGraphicsSettings javaGraphics = new GameGraphicsSettings(this);
      setInlineDefaultCanvasResolution(javaGraphics.getJavaInternalWidth(), javaGraphics.getJavaInternalHeight());
      if (isV5Handset())
        beginGameLayout(taskId, javaGraphics.getJavaInternalWidth(), javaGraphics.getJavaInternalHeight(),
            GameLayoutPolicy.needsJavaKeys(javaGraphics.getJavaInternalWidth(), javaGraphics.getJavaInternalHeight()));
      javax.microedition.lcdui.Canvas.setHostPresentationPixelScale(lcd.getScaleX(), lcd.getScaleY());
      launchInlineMidlet(path, name, viewport);
    } catch (RuntimeException error) {
      onInlineRuntimeError(errorText(error), error);
    }
    foot("左软键", () -> tapRuntime("SOFT_LEFT"), "右软键", () -> tapRuntime("SOFT_RIGHT"));
    title.setOnClickListener(v -> runtimeExitMenu());
  }

  private void onNativeTaskFinished(String taskId, long sessionGeneration) {
    if (!isCurrentNativeSession(taskId, sessionGeneration)) return;
    TaskSession session = taskSessions.get(taskId);
    if (session == null || session.kind != TaskSession.Kind.SYMBIAN) return;
    boolean wasForeground = taskId.equals(activeTaskId);
    View retained = retainedTaskViews.remove(taskId);
    if (retained != null && retained.getParent() instanceof ViewGroup)
      ((ViewGroup) retained.getParent()).removeView(retained);
    if (nativeTexture != null && nativeTexture.getParent() instanceof ViewGroup)
      ((ViewGroup) nativeTexture.getParent()).removeView(nativeTexture);
    releaseRuntimeInput();
    endGameLayout(taskId);
    finishTask(taskId);
    nativeTexture = null;
    detachNativeSurface();
    closeNativeSession();
    if (wasForeground) runtimeManager();
  }

  private void runtimeExitMenu() {
    boolean javaGame = javaRunning;
    if (isV5Handset() && gameLayoutVisible) {
      sheet("运行程序", new String[] {"继续", "游戏设置", "屏幕方向", "虚拟按键", "编辑游戏画面与按键", "退出程序"},
          new Runnable[] {() -> {}, () -> push(() -> gameTypeSettings(javaGame)),
              this::gameRotationOptions, this::gameVirtualKeyOptions, this::editGameLayout,
              this::exitActiveRuntime});
    } else sheet("运行程序", new String[] {"继续", "游戏设置", "退出程序"},
        new Runnable[] {() -> {}, () -> push(() -> gameTypeSettings(javaGame)), this::exitActiveRuntime});
  }

  private void editGameLayout() {
    if (!isV5Handset() || !gameLayoutVisible || shell == null) return;
    loadGameLayout(false);
    shell.framelessView.setEditing(true);
  }

  private void gameVirtualKeyOptions() {
    if (gameLayoutId.isEmpty()) return;
    String key = "game-virtual-keys:" + gameLayoutId;
    sheet("游戏虚拟按键", new String[] {"自动", "显示", "隐藏"}, new Runnable[] {
        () -> setGameVirtualKeyMode(key, "auto"),
        () -> setGameVirtualKeyMode(key, "show"),
        () -> setGameVirtualKeyMode(key, "hide")});
  }

  private void setGameVirtualKeyMode(String key, String mode) {
    getPreferences(0).edit().putString(key, mode).apply();
    beginGameLayout(gameLayoutId, gameSourceWidth, gameSourceHeight, defaultGameControls());
    if (shell != null) shell.framelessView.invalidate();
  }

  private void gameRotationOptions() {
    if (gameLayoutId.isEmpty()) return;
    String key = "game-rotation:" + gameLayoutId;
    sheet("游戏屏幕方向", new String[] {"自动", "竖屏", "横屏", "横屏反向", "跟随传感器"},
        new Runnable[] {() -> setGameRotation(key, "auto"), () -> setGameRotation(key, "portrait"),
            () -> setGameRotation(key, "landscape"), () -> setGameRotation(key, "landscape-reverse"),
            () -> setGameRotation(key, "sensor")});
  }

  private void setGameRotation(String key, String mode) {
    getPreferences(0).edit().putString(key, mode).apply();
    applyGameOrientation();
  }

  private void exitActiveRuntime() {
    String taskId = activeTaskId;
    if (nativeRunning || javaRunning) stopRuntime();
    endGameLayout(taskId);
    if (!taskId.isEmpty()) finishTask(taskId);
    runtimeManager();
  }

  private void tapRuntime(String key) {
    if (runtimeKey(key, true)) scheduleRuntimeKeyUp(key);
  }

  private void scheduleRuntimeKeyUp(String key) {
    final TaskSession owner = taskSessions.get(activeTaskId);
    final long generation = owner == null ? -1 : owner.inputGeneration();
    handler.postDelayed(
        () -> {
          if (TaskPolicy.canDeliverInput(owner, taskSessions.get(activeTaskId), generation))
            runtimeKey(key, false);
        },
        90);
  }

  private boolean runtimeKey(String key, boolean down) {
    if (EightWayDirectionPolicy.isChord(key)) {
      boolean handled = false;
      for (String part : key.split("\\+")) handled |= runtimeKey(part, down);
      return handled;
    }
    int editorCode = androidRuntimeKey(key);
    if (!down && javaEditorHandsetKeys.containsKey(editorCode)) {
      EditText owner = javaEditorHandsetKeys.remove(editorCode);
      if (owner == getInlineTextInputEditor()) dispatchInlineTextInputKey(editorCode, false);
      runtimePressedKeys.remove(key);
      return true;
    }
    TaskSession currentRuntime = taskSessions.get(activeTaskId);
    if ((!nativeRunning && !javaRunning)
        || activeTaskId.isEmpty()
        || currentRuntime == null
        || !currentRuntime.isRuntime()
        || (down && overlay != null)
        || key.equals("POWER")) return false;
    if (key.equals("MENU")) {
      if (down) runtimeExitMenu();
      return true;
    }
    int code = nativeKey(key);
    if (code < 0) return true;
    if (nativeRunning && !nativeLaunchReady) return true;
    if (nativeRunning) com.github.eka2l1.emu.Emulator.pressKey(code, down ? 0 : 1);
    else {
      int androidCode = androidRuntimeKey(key);
      EditText editor = getInlineTextInputEditor();
      if (androidCode != KeyEvent.KEYCODE_UNKNOWN && editor != null
          && dispatchInlineTextInputKey(androidCode, down)) {
        if (down) { javaEditorHandsetKeys.put(androidCode, editor); runtimePressedKeys.add(key); }
        else runtimePressedKeys.remove(key);
        return true;
      }
      if (androidCode != KeyEvent.KEYCODE_UNKNOWN) {
        if (down) inlineKeyDown(androidCode);
        else inlineKeyUp(androidCode);
      }
    }
    if (down) runtimePressedKeys.add(key);
    else runtimePressedKeys.remove(key);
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
      case "EDIT":
        return 0x12;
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
      case "EDIT":
        return KeyEvent.KEYCODE_SHIFT_LEFT;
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
    final String taskId = javaTaskId;
    final long generation = javaSessionGeneration;
    handler.post(
        () -> {
          if (!TaskPolicy.acceptsSessionCallback(
              taskId, generation, javaTaskId, javaSessionGeneration)) return;
          finishJavaTask(taskId, generation);
          notice("Java 运行失败", message);
        });
  }

  @Override
  protected void onInlineMidletFinished() {
    final String taskId = javaTaskId;
    final long generation = javaSessionGeneration;
    if (Looper.myLooper() == Looper.getMainLooper()) finishJavaTask(taskId, generation);
    else handler.post(() -> finishJavaTask(taskId, generation));
  }

  private void finishJavaTask(String taskId, long generation) {
    if (!TaskPolicy.acceptsSessionCallback(taskId, generation, javaTaskId, javaSessionGeneration))
      return;
    boolean wasForeground = taskId.equals(activeTaskId);
    if (wasForeground) releaseRuntimeInput();
    endGameLayout(taskId);
    finishTask(taskId);
    javaRunning = false;
    javaClosePending = false;
    javaTaskId = "";
    javaSessionGeneration++;
    javaViewport = null;
    requestInstalledAppsRefresh();
    if (wasForeground) runtimeManager();
  }

  @Override
  protected void onInlineExitRequested() {
    final String taskId = javaTaskId;
    final long generation = javaSessionGeneration;
    handler.post(
        () -> {
          if (!javaRunning
              || !TaskPolicy.acceptsSessionCallback(
                  taskId, generation, javaTaskId, javaSessionGeneration)) return;
          if (taskId.equals(activeTaskId)) exitActiveRuntime();
          else {
            stopRuntime();
            finishTask(taskId);
          }
        });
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
              if (overlay == pending) dismissOverlay();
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
  protected boolean isInlineHostKeyboardEnabled() { return true; }

  @Override
  protected boolean onInlineHostTextInputRequested(EditText editor) {
    if (!resumed || !powered || !javaRunning || !javaTaskId.equals(activeTaskId)
        || !isInlineTextInputActive(editor) || overlay != null) return false;
    inputOverlayFormState = new InputOverlayFormState();
    releaseRuntimeInput();
    releaseMrpInput();
    final FrameLayout window = new FrameLayout(this);
    overlay = window;
    javaInlineInputWindow = window;
    javaInlineInputEditor = editor;
    // Keep the original TextBox/Form editor attached and visible above this keyboard.
    // Inserting through its live Editable preserves MIDP TextWatchers, filters and caret.
    lcd.addView(window, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout card = vertical();
    card.setPadding(5, 4, 5, 4);
    card.setBackground(themeBackground());
    window.addView(card, new FrameLayout.LayoutParams(-1,
        Math.min(238, lcdContentHeight() - 48), Gravity.BOTTOM));
    formFields.add(editor);
    innerKeyboard(card, editor, false);
    Runnable complete = () -> {
      if (overlay != window || javaInlineInputEditor != editor
          || !isInlineTextInputActive(editor) || !readyToSubmitText()) return;
      dismissInlineHostTextInput();
      // Same completion path as the original visible Done/IME action. Form completion
      // ends a field; TextBox alone may dispatch its unambiguous original OK command.
      if (isInlineTextInputActive(editor)) finishInlineTextInput();
    };
    keyboardComplete = complete;
    overlaySubmit = complete;
    overlayCancel = this::dismissInlineHostTextInput;
    overlayLastFocus = editor;
    setGuestEditorImeEnabled(false);
    return true;
  }

  @Override
  protected void onInlineHostTextInputClosed(EditText editor) {
    if (javaInlineInputEditor != editor || javaInlineInputWindow == null) return;
    if (overlay == javaInlineInputWindow) {
      overlayCancel = null;
      dismissOverlay();
    } else {
      javaInlineInputWindow = null;
      javaInlineInputEditor = null;
    }
  }

  @Override
  protected void onInlineInputVisibilityChanged(boolean visible) {
    setGuestEditorImeEnabled(visible && !isInlineHostKeyboardEnabled()
        && javaRunning && javaTaskId.equals(activeTaskId) && overlay == null);
    if (!visible) dismissInlineHostTextInput();
  }

  private boolean isJavaNativeScreen() {
    javax.microedition.lcdui.Displayable current = getCurrent();
    return javaRunning && javaTaskId.equals(activeTaskId) && current != null
        && !(current instanceof javax.microedition.lcdui.Canvas);
  }

  private boolean isNativeEditorHardwareKey(KeyEvent event) {
    int code = event.getKeyCode();
    return (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER)
        || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        || code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_FORWARD_DEL
        || code == KeyEvent.KEYCODE_TAB || code == KeyEvent.KEYCODE_SPACE
        || code == KeyEvent.KEYCODE_SHIFT_LEFT || code == KeyEvent.KEYCODE_SHIFT_RIGHT
        || event.getUnicodeChar() != 0;
  }

  private void setGuestEditorImeEnabled(boolean enabled) {
    Window window = getWindow();
    if (enabled) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
      // Keep the handset fixed while Android pans the focused native guest editor into view.
      window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
          | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    } else {
      if (lcd != null) hideSystemKeyboard();
      window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
      window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
          | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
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

  private void openSourceLicenses() {
    try {
      JSONArray components = new JSONObject(readBundledLicense("open-source/catalog.json"))
          .getJSONArray("components");
      List<DeviceServices.Row> rows = new ArrayList<>();
      for (int i = 0; i < components.length(); i++) {
        JSONObject component = components.getJSONObject(i);
        rows.add(new DeviceServices.Row(component.getString("title"),
            component.getString("license"), Integer.toString(i)));
      }
      list("开源协议", rows,
          row -> {
            JSONObject component = components.optJSONObject(Integer.parseInt(row.key));
            if (component != null) push(() -> openSourceComponent(component));
          }, this::openSourceLicenses);
      foot("查看", this::accept, "返回", this::back);
    } catch (IOException | JSONException e) {
      notice("开源协议", "无法读取随包协议。" + errorText(e));
    }
  }

  private void openSourceComponent(JSONObject component) {
    try {
      String name = component.getString("title");
      List<DeviceServices.Row> rows = new ArrayList<>();
      List<Runnable> actions = new ArrayList<>();
      rows.add(new DeviceServices.Row("组件说明", component.getString("license"), "0"));
      actions.add(() -> push(() -> licenseTextPage(name,
          component.optString("description") + "\n\n" + component.optString("license"))));
      JSONArray documents = component.getJSONArray("documents");
      for (int i = 0; i < documents.length(); i++) {
        JSONObject document = documents.getJSONObject(i);
        String heading = document.getString("title"), path = document.getString("path");
        rows.add(new DeviceServices.Row(heading, "离线阅读 · 协议 / 版权原文",
            Integer.toString(actions.size())));
        actions.add(() -> {
          try {
            String text = readBundledLicense(path);
            if (path.endsWith(".html")) text = Html.fromHtml(text).toString();
            String content = text;
            push(() -> licenseTextPage(heading, content));
          } catch (IOException e) {
            notice("无法打开协议", errorText(e));
          }
        });
      }
      JSONArray sources = component.optJSONArray("sources");
      if (sources != null) for (int i = 0; i < sources.length(); i++) {
        JSONObject source = sources.getJSONObject(i);
        String heading = source.getString("title"), url = source.getString("url");
        if (!url.startsWith("https://") && !url.startsWith("http://"))
          throw new IOException("Invalid license source URL");
        rows.add(new DeviceServices.Row(heading, url, Integer.toString(actions.size())));
        actions.add(() -> push(() -> webPage(url, false)));
      }
      list(name, rows, row -> actions.get(Integer.parseInt(row.key)).run(),
          () -> openSourceComponent(component));
      foot("查看", this::accept, "返回", this::back);
    } catch (IOException | JSONException e) {
      notice("开源协议", "组件资料无法读取。" + errorText(e));
    }
  }

  private String readBundledLicense(String path) throws IOException {
    try (Reader reader = new InputStreamReader(getAssets().open(path), "UTF-8")) {
      StringBuilder text = new StringBuilder();
      char[] buffer = new char[4096];
      int count;
      while ((count = reader.read(buffer)) != -1) {
        if (text.length() + count > 1024 * 1024)
          throw new IOException("License document exceeds reading limit");
        text.append(buffer, 0, count);
      }
      return text.toString();
    }
  }

  private void licenseTextPage(String name, String text) {
    base(name, () -> licenseTextPage(name, text));
    ScrollView scroll = new ScrollView(this);
    TextView content = label(text, 16, fg);
    content.setPadding(12, 10, 12, 12);
    content.setGravity(Gravity.TOP);
    content.setLineSpacing(2, 1.05f);
    scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
    body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    foot("翻页", () -> scroll.pageScroll(View.FOCUS_DOWN), "返回", this::back);
  }

  private void help() {
    base("使用说明", this::help);
    textPage(
        handset.powerHint()
            + "\n\n"
            + "方向键选择，中心确认，菜单键打开菜单，右软键返回。\n\n"
            + "待机横排快捷方式可左右选择，按下进入日程和使用说明列表，中心确认打开。\n\n"
            + "主菜单 → 工具 → 设置 → 机身外观，可切换机身并自动保存。"
            + (isV5Handset() ? "V5 可选 N97 和 700。"
                : "可选 Ultra、N88、N79、5730、5320、N82、N-Gage QD、E71 和无机身模式。QD 自动横屏。"
                    + "N88 的 A、B、X、Y 分别对应 5、8、*、#。左侧上下键为菜单和相机，右侧为音量加减。"
                    + "5730 左侧三个媒体键分别为上一曲、播放/暂停、下一曲。")
            + "按键震动可独立开启或关闭，跟随 Android 触感设置。内置软件保留声音设置；仅在 SIS / Java"
            + " 外部软件运行期间关闭机身按键提示音，软件自身音乐不受影响。\n\n"
            + "日历四向选择日期，跨边界自动翻月，确认新建所选日期日程。编辑页上下选择输入框或键盘行，左右移动光标或选键，确认输入；左软键保存或计算。\n\n"
            + "文件、短信、联系人、拍照、媒体、录音、备忘录、主题和浏览器均显示在机身内。天天动听用于音乐，RealPlayer"
            + " 用于视频。主题模式提供七套配色，自定义背景优先显示。\n\n"
            + "文本可用内屏键盘或数字键多击输入。切换“中文”后输入拼音并选候选字词，‹/› 翻页；数字键 2–9 多击拼音字母，0 选首项，1 分隔音节，* / # 翻页。姓名可逐字选择，v 代表 ü。\n\n"
            + "拨号时可选择手机电话或 Ultra；只有机身内通话需申请默认电话角色。浏览器可双指缩放并调用手机输入法。短信需要 SIM 卡和系统权限；文件目录首次授权需"
            + " Android 授权页。\n\n"
            + "SIS/SISX/JAR/JAD 可从文件管理直接安装。默认设备为 S60v3 Nokia"
            + " 5320，程序管理隐藏固件系统软件。已安装程序显示在“游戏”文件夹；选项可切换方格或列表。运行时按菜单键退出。");
    foot("按键向导", this::showHandsetGuide, "返回", this::back);
  }

  private void startBoot() {
    if (powered) return;
    installedCatalog.boot();
    requestInstalledAppsRefresh();
    powered = true;
    booting = true;
    soundEffects.playStartup(true);
    history.clear();
    releaseContent();
    releaseBackdrop();
    releaseBoot();
    lcd.removeAllViews();
    lcd.setBackgroundColor(Color.WHITE);
    String startupVideo = handset.startupVideoAsset();
    TextureView texture = new TextureView(this);
    bootTexture = texture;
    texture.setOpaque(false);
    texture.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
      if (bootTexture == view) fitBootVideo();
    });
    final int epoch = pageEpoch;
    texture.setSurfaceTextureListener(
        new TextureView.SurfaceTextureListener() {
          public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) {
            if (!booting || epoch != pageEpoch || bootTexture != texture) return;
            try {
              MediaPlayer player = new MediaPlayer();
              bootPlayer = player;
              try (android.content.res.AssetFileDescriptor fd =
                  getAssets().openFd(startupVideo)) {
                player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
              }
              bootSurface = new Surface(surface);
              player.setSurface(bootSurface);
              player.setVolume(muted ? 0 : 1, muted ? 0 : 1);
              player.setOnVideoSizeChangedListener((mp, width, height) -> {
                if (mp != bootPlayer || width <= 0 || height <= 0) return;
                bootVideoWidth = width;
                bootVideoHeight = height;
                fitBootVideo();
              });
              player.setOnPreparedListener(mp -> {
                if (mp != bootPlayer) return;
                if (mp.getVideoWidth() > 0 && mp.getVideoHeight() > 0) {
                  bootVideoWidth = mp.getVideoWidth();
                  bootVideoHeight = mp.getVideoHeight();
                  fitBootVideo();
                }
                bootReady = true;
                if (booting && resumed) mp.start();
              });
              player.setOnCompletionListener(mp -> {
                if (mp == bootPlayer) finishBoot(null);
              });
              player.setOnErrorListener((mp, what, extra) -> {
                if (mp == bootPlayer) finishBoot("此设备无法解码内置视频。");
                return true;
              });
              player.prepareAsync();
            } catch (IOException | RuntimeException error) {
              finishBoot(errorText(error));
            }
          }

          public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int w, int h) {
            if (bootTexture == texture) fitBootVideo();
          }

          public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            if (bootTexture == texture) releaseBootPlayer();
            return true;
          }

          public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
        });
    lcd.addView(texture, new FrameLayout.LayoutParams(-1, -1));
    shell.invalidate();
  }

  private void finishBoot(String error) {
    booting = false;
    releaseBoot();
    home();
    if (error != null) notice("开机动画", error);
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
    discardTaskSessions();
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

  private boolean canRepeatMenuNavigation() {
    if (!powered || booting || !resumed || !menuWindowFocused) return false;
    if (overlay != null || taskSwitcherOpen) return true;
    // Each embedded player/runtime owns its press/release and optional repeat loop.
    return portableGames == null && !isRuntimeForeground() && mrpGame == null
        && brickGame == null && snakeView == null && browser == null
        && flashPlayer == null && mediaPanel == null && camera == null;
  }

  private MenuNavigationRepeat menuNavigation() {
    if (menuNavigation == null) menuNavigation = new MenuNavigationRepeat(
        new MenuNavigationRepeat.Scheduler() {
          public void postDelayed(Runnable action, long delay) { handler.postDelayed(action, delay); }
          public void removeCallbacks(Runnable action) { handler.removeCallbacks(action); }
        }, new MenuNavigationRepeat.Host() {
          public boolean canMove() { return canRepeatMenuNavigation(); }
          public void move(String direction) { key(direction); }
        });
    return menuNavigation;
  }

  private boolean beginMenuNavigation(String source, String direction) {
    return MenuNavigationRepeat.isDirection(direction) && canRepeatMenuNavigation()
        && menuNavigation().press(source, direction);
  }

  private boolean releaseMenuNavigation(String source) {
    return menuNavigation != null && menuNavigation.release(source);
  }

  void cancelMenuNavigation() {
    if (menuNavigation != null) menuNavigation.cancel();
  }

  private void key(String key) {
    if (key.isEmpty() || !powered || booting) return;
    if (handset.isN88() && (key.equals("VOLUME_UP") || key.equals("VOLUME_DOWN"))) {
      AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
      if (audio != null) audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
          key.equals("VOLUME_UP") ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
          AudioManager.FLAG_SHOW_UI);
      return;
    }
    if (isV5Handset() && key.equals("BACK")) {
      back();
      return;
    }
    if (isV5Handset() && key.equals("HOME")) {
      home();
      return;
    }
    if (portableGames != null && overlay == null && !taskSwitcherOpen) {
      PortableGamesPage target = portableGames;
      String owner = "portable-tap:" + (++portableTapSerial);
      target.handleKey(key, true, owner);
      handler.postDelayed(() -> { if (portableGames == target) target.handleKey(key, false, owner); }, 90);
      return;
    }
    if (handset.usesEndAsPower() && key.equals("POWER")) {
      key("END");
      return;
    }
    if (taskSwitcherOpen) {
      handleTaskSwitcherKey(key);
      return;
    }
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
      if (brickGame != null && (key.equals("LEFT") || key.equals("RIGHT"))
          && scrollReadingPage(overlay, key)) return;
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
    if (qdShell != null && !key.equals("END") && !key.equals("CALL")
        && !key.equals("MENU") && !key.equals("EDIT")) {
      final QdShellView target = qdShell;
      if (!target.isMenuVisible() && key.equals("OK")) {
        openMainMenu();
        return;
      }
      boolean consumed = target.handleKey(key.equals("OK") ? "CENTER" : key, true);
      target.handleKey(key.equals("OK") ? "CENTER" : key, false);
      if (consumed) return;
      if (!target.isMenuVisible() && key.length() == 1 && "0123456789*#".contains(key)) {
        dial = key; push(this::dialer); return;
      }
    }
    if (key.equals("EDIT")) {
      if (javaRunning && javaTaskId.equals(activeTaskId)) requestInlineTextInput();
      else if (editing != null) {
        inputMode = "123".equals(inputMode) ? "abc" : "abc".equals(inputMode) ? "中文" : "123";
        lastDigit = "";
        if (keyboard != null) renderKeyboard(calculatorKeyboard);
      }
      return;
    }
    if (mrpCommand(key)) return;
    if (brickCommand(key)) return;
    if (key.equals("END") && camera != null && camera.handleKey("BACK")) return;
    if (camera != null && camera.handleKey(key)) return;
    if (browserKey(key, true)) {
      final BrowserPanel target = browser;
      final FlashPanel flashTarget = flashPlayer;
      final TaskSession owner = taskSessions.get(activeTaskId);
      final long generation = owner == null ? -1 : owner.inputGeneration();
      handler.postDelayed(
          () -> {
            if (browser == target && flashPlayer == flashTarget
                && TaskPolicy.canDeliverInput(owner, taskSessions.get(activeTaskId), generation))
              browserKey(key, false);
          },
          90);
      return;
    }
    if (key.equals("END")) {
      if (UltraCallService.active != null) UltraCallService.active.disconnect();
      else home();
      return;
    }
    if (runtimeKey(key, true)) {
      scheduleRuntimeKeyUp(key);
      return;
    }
    if (onlineMusicPage != null && onlineMusicPage.handleKey(key)) return;
    if (onlineMusicPage != null && embeddedMusicKey(onlineMusicPage, key)) return;
    if ("天天动听 · 设置".equals(pageName) && embeddedMusicKey(body, key)) return;
    if (mediaPanel != null && mediaPanel.handleKey(key, true)) {
      final MediaPlayerPanel target = mediaPanel;
      handler.postDelayed(
          () -> {
            if (mediaPanel == target) target.handleKey(key, false);
          },
          90);
      return;
    }
    if (key.equals("CALL")) {
      if ("拨号".equals(pageName)) confirmCall();
      else if (UltraCallService.active != null) callPage();
      else push(this::dialer);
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
      DeviceServices.Row selectedGame = selectedInstalledGame();
      if (selectedGame != null) {
        confirmUninstallGame(selectedGame);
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
      openMainMenu();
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
    if (key.equals("MEDIA") || key.equals("MEDIA_PREVIOUS") || key.equals("MEDIA_NEXT")) {
      // Active players consume all three controls above, including their matching key-up.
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
      if (pageDirection != null) pageDirection.accept(key);
      else if (navigateForm(key)) {
        // Fields and the on-screen keyboard share a visible directional cursor.
      } else if ("待机".equals(pageName) && choices.size() == shortcuts.length + 2) {
        select(HomeNavigation.move(index, homeShortcutIndex, key));
      } else if (!choices.isEmpty()) {
        select(
            index
                + (key.equals("LEFT")
                    ? -1
                    : key.equals("RIGHT") ? 1 : key.equals("UP") ? -columns : columns));
      } else scrollReadingPage(body, key);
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
    if ("中文".equals(inputMode)) {
      if (!ensurePinyinEngine()) return;
      if ("0".equals(digit)) {
        if (hasPendingPinyin()) choosePinyinCandidate(0);
        else insert(" ");
        return;
      }
      if ("1".equals(digit)) { keyboardText("'"); return; }
      if ("*".equals(digit) || "#".equals(digit)) {
        if ("*".equals(digit)) pinyin.previousPage();
        else pinyin.nextPage();
        lastDigit = "";
        renderKeyboard(calculatorKeyboard);
        return;
      }
      int number = digit.charAt(0) - '0';
      if (number < 2 || number > 9) return;
      String[] letters = {"", "", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"};
      long now = SystemClock.uptimeMillis();
      if (digit.equals(lastDigit) && now - lastTap < 700 && pinyin.hasComposition()) {
        pinyin.backspace();
        tapIndex = (tapIndex + 1) % letters[number].length();
      } else tapIndex = 0;
      pinyin.append(letters[number].charAt(tapIndex));
      lastDigit = digit;
      lastTap = now;
      renderKeyboard(calculatorKeyboard);
      return;
    }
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
    if (shell != null && handset.isFrameless() && shell.framelessView.isEditing()) {
      shell.framelessView.setEditing(false);
      return;
    }
    if (handsetGuide != null) {
      handsetGuide.closeGuide();
      return;
    }
    if (!powered) {
      super.onBackPressed();
      return;
    }
    back();
  }

  @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
    if (shell != null && event.getActionMasked() == MotionEvent.ACTION_MOVE
        && (event.getSource() & android.view.InputDevice.SOURCE_JOYSTICK)
            == android.view.InputDevice.SOURCE_JOYSTICK) {
      ExternalGamepad state = shell.gamepads.get(event.getDeviceId());
      if (state == null) {
        state = new ExternalGamepad();
        shell.gamepads.put(event.getDeviceId(), state);
      }
      int oldX = state.horizontal(), oldY = state.vertical();
      state.update(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y),
          event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y));
      dispatchJoystickAxis(event, oldX, state.horizontal(), KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT);
      dispatchJoystickAxis(event, oldY, state.vertical(), KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN);
      return true;
    }
    return super.dispatchGenericMotionEvent(event);
  }

  private void dispatchJoystickAxis(MotionEvent event, int before, int after, int negative, int positive) {
    if (before == after) return;
    if (before != 0) dispatchKeyEvent(new KeyEvent(event.getDownTime(), event.getEventTime(),
        KeyEvent.ACTION_UP, before < 0 ? negative : positive, 0, 0, event.getDeviceId(), 0,
        0, android.view.InputDevice.SOURCE_JOYSTICK));
    if (after != 0) dispatchKeyEvent(new KeyEvent(event.getDownTime(), event.getEventTime(),
        KeyEvent.ACTION_DOWN, after < 0 ? negative : positive, 0, 0, event.getDeviceId(), 0,
        0, android.view.InputDevice.SOURCE_JOYSTICK));
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    if (powered && resumed && !booting && overlay == null && !taskSwitcherOpen
        && portableGames != null && portableGames.hardware(event)) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
        playKeySound(); keyHaptic(false);
        String control = BrowserKeyMapping.controlForEvent(event.getKeyCode());
        if (control != null) shell.pulse(control);
      }
      return true;
    }
    String externalSource = event.getDeviceId() + ":"
        + (((event.getSource() & android.view.InputDevice.SOURCE_JOYSTICK)
            == android.view.InputDevice.SOURCE_JOYSTICK) ? "axis:" : "") + event.getKeyCode();
    int mapped = ExternalGamepad.keyCode(event.getKeyCode());
    if (mapped != event.getKeyCode()) {
      event = new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), mapped,
          event.getRepeatCount(), event.getMetaState(), event.getDeviceId(), event.getScanCode(),
          event.getFlags(), event.getSource());
    }
    if (event.getAction() == KeyEvent.ACTION_UP && shell != null
        && shell.externalRuntimeKeys.containsKey(externalSource)) {
      String released = shell.externalRuntimeKeys.remove(externalSource);
      if (!shell.externalRuntimeKeys.containsValue(released)
          && !shell.runtimeTouchHeld(released)) runtimeKey(released, false);
      shell.invalidate();
      return true;
    }
    if (powered && !booting && event.getKeyCode() == KeyEvent.KEYCODE_ENDCALL) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
        endToStandby();
      return true;
    }
    if (handsetGuide != null && handsetGuide.handleKey(event)) return true;
    if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
      if (event.getAction() == KeyEvent.ACTION_DOWN) {
        if (event.getRepeatCount() == 0) shell.beginHold("MENU", 425, 1190);
        return true;
      }
      if (event.getAction() == KeyEvent.ACTION_UP) {
        if (shell.pressed.equals("MENU")) shell.endHold(true);
        return true;
      }
      return true;
    }
    if (powered
        && !booting
        && overlay == null
        && !taskSwitcherOpen
        && (browser != null || flashPlayer != null)
        && isBrowserInput(event)
        && dispatchBrowserInput(event)) {
      if (event.getAction() == KeyEvent.ACTION_DOWN
          && event.getRepeatCount() == 0
          && (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) {
        playKeySound();
        keyHaptic(false);
      }
      return true;
    }
    int hardwareCode = event.getKeyCode();
    if (event.getAction() == KeyEvent.ACTION_UP && javaEditorHardwareKeys.containsKey(hardwareCode)) {
      EditText owner = javaEditorHardwareKeys.remove(hardwareCode);
      if (owner == getInlineTextInputEditor() && overlay == null && !taskSwitcherOpen)
        super.dispatchKeyEvent(event);
      return true;
    }
    if (javaRunning && javaTaskId.equals(activeTaskId) && overlay == null
        && !taskSwitcherOpen && getInlineTextInputEditor() != null
        && isNativeEditorHardwareKey(event)) {
      EditText owner = getInlineTextInputEditor();
      boolean consumed = super.dispatchKeyEvent(event);
      if (consumed && event.getAction() == KeyEvent.ACTION_DOWN)
        javaEditorHardwareKeys.put(hardwareCode, owner);
      return consumed;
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
      case KeyEvent.KEYCODE_STAR:
        value = "*";
        break;
      case KeyEvent.KEYCODE_POUND:
        value = "#";
        break;
      case KeyEvent.KEYCODE_CALL:
        value = "CALL";
        break;
      case KeyEvent.KEYCODE_ENDCALL:
        value = "END";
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
      case KeyEvent.KEYCODE_CLEAR:
        value = "CLEAR";
        break;
      default:
        if (event.getKeyCode() >= KeyEvent.KEYCODE_0 && event.getKeyCode() <= KeyEvent.KEYCODE_9)
          value = "" + (event.getKeyCode() - KeyEvent.KEYCODE_0);
    }
    if (value.isEmpty() && powered && resumed && !booting && overlay == null
        && !taskSwitcherOpen && mrpGame != null) {
      switch (event.getKeyCode()) {
        case KeyEvent.KEYCODE_VOLUME_UP: value = "VOLUME_UP"; break;
        case KeyEvent.KEYCODE_VOLUME_DOWN: value = "VOLUME_DOWN"; break;
        case KeyEvent.KEYCODE_CAMERA: value = "CAMERA"; break;
        case KeyEvent.KEYCODE_MEDIA_PLAY:
        case KeyEvent.KEYCODE_MEDIA_PAUSE:
        case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: value = "MEDIA"; break;
        case KeyEvent.KEYCODE_MEDIA_PREVIOUS: value = "MEDIA_PREVIOUS"; break;
        case KeyEvent.KEYCODE_MEDIA_NEXT: value = "MEDIA_NEXT"; break;
      }
    }
    if (value.isEmpty()) return super.dispatchKeyEvent(event);
    if (powered && !booting && overlay == null && !taskSwitcherOpen
        && ((javaRunning && javaTaskId.equals(activeTaskId))
            || (nativeRunning && nativeTaskId.equals(activeTaskId)))
        && !value.equals("POWER") && !value.equals("MENU") && !value.equals("END")) {
      if (event.getAction() == KeyEvent.ACTION_DOWN) {
        if (!shell.externalRuntimeKeys.containsKey(externalSource)) {
          boolean alreadyDown = shell.externalRuntimeKeys.containsValue(value)
              || shell.runtimeTouchHeld(value);
          if (alreadyDown || runtimeKey(value, true)) {
            shell.externalRuntimeKeys.put(externalSource, value);
            shell.pulse(value);
            if (!alreadyDown) { playKeySound(); keyHaptic(false); }
            return true;
          }
        } else return true;
      }
    }
    if (powered && !booting && overlay == null && !taskSwitcherOpen && mrpGame != null
        && mrpKeyCode(value) != KeyEvent.KEYCODE_UNKNOWN) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
        playKeySound(); keyHaptic(false); shell.pulse(value);
        if (mrpKey(value, true, "physical:" + externalSource))
          shell.externalMrpKeys.put(externalSource, value);
      } else if (event.getAction() == KeyEvent.ACTION_UP) {
        shell.externalMrpKeys.remove(externalSource);
        mrpKey(value, false, "physical:" + externalSource);
      }
      return true;
    }
    if (powered && !booting && overlay == null && !taskSwitcherOpen && brickGame != null
        && brickKeyCode(value) != KeyEvent.KEYCODE_UNKNOWN) {
      if (event.getAction() == KeyEvent.ACTION_DOWN) {
        if (event.getRepeatCount() == 0) {
          playKeySound();
          keyHaptic(false);
          shell.pulse(value);
          if (brickKey(value, true, "physical:" + externalSource))
            shell.externalBrickKeys.put(externalSource, value);
        }
      } else if (event.getAction() == KeyEvent.ACTION_UP) {
        shell.externalBrickKeys.remove(externalSource);
        brickKey(value, false, "physical:" + externalSource);
      }
      return true;
    }
    if (powered
        && !booting
        && overlay == null
        && !taskSwitcherOpen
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
        && !taskSwitcherOpen
        && mediaPanel != null
        && mediaPanel.handleKey(value, event.getAction() == KeyEvent.ACTION_DOWN)) {
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
        playKeySound();
        keyHaptic(false);
        shell.pulse(value);
      }
      return true;
    }
    if (MenuNavigationRepeat.isDirection(value)) {
      String owner = "menu-hardware:" + externalSource;
      if (event.getAction() == KeyEvent.ACTION_UP && releaseMenuNavigation(owner)) return true;
      if (canRepeatMenuNavigation()) {
        // Android's repeat events are consumed; one owner-controlled timer moves the menu.
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) return true;
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) { playKeySound(); keyHaptic(false); }
        shell.pulse(value);
        if (beginMenuNavigation(owner, value)) return true;
      }
    }
    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
      if (value.equals("POWER")) shell.beginHold(value, 425, 1190);
      else {
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) {
          playKeySound();
          keyHaptic(false);
        }
        shell.pulse(value);
        key(value);
      }
    } else if (event.getAction() == KeyEvent.ACTION_UP
        && (value.equals("POWER") || shell.pressed.equals("POWER"))) shell.endHold(false);
    return true;
  }

  private MaopaoCommunityView maopaoCommunity;
  private MrpPackageStore mrpPackages;
  private MrpGameView mrpGame;
  private String mrpAppId = "";
  private String pendingMrpResourceId = "";
  private volatile String mrpResourceBusyId = "";
  private boolean mrpImportBusy;
  private final Map<String, Integer> mrpPressedKeys = new LinkedHashMap<>();

  private MrpPackageStore mrpStore() throws IOException {
    if (mrpPackages == null) mrpPackages = new MrpPackageStore(getFilesDir());
    return mrpPackages;
  }

  private void portableGamesPage(String category) {
    if (resumeRetainedShellResource("portable:" + category)) return;
    runtimeBase("korean".equals(category) ? "韩版模拟器" : "小型主机", () -> portableGamesPage(category));
    portableLcdRotation = lcdRotation;
    final PortableGamesPage[] owner = new PortableGamesPage[1];
    portableGames = new PortableGamesPage(this, device, category, new PortableGamesPage.Host() {
      public void exit() {
        if (owner[0] == null || portableGames != owner[0]) return;
        PortableGamesPage leaving = portableGames; portableGames = null;
        if (leaving != null) leaving.destroy();
        if (portableLcdRotation >= 0) { lcdRotation = portableLcdRotation; portableLcdRotation = -1; restoreLcdGeometry(); }
        if (!history.isEmpty()) history.pop().run(); else openMainMenu();
      }
      public void lcdOrientation(String orientation) {
        if (owner[0] == null || portableGames != owner[0] || portableLcdRotation < 0) return;
        int rotation = "landscape".equals(orientation) ? 90 : "portrait".equals(orientation) ? 0 : portableLcdRotation;
        if (rotation != lcdRotation) { lcdRotation = rotation; restoreLcdGeometry(); }
      }
      public void requestPhoneStorage() {
        if (portableGames != owner[0]) return;
        pendingPhoneStorageType = "portable";
        pendingPortableStorageOwner = owner[0];
        if (Build.VERSION.SDK_INT < 30) requestPermissions(PhoneStorage.legacyPermissions(), PHONE_STORAGE_ACCESS);
        else try { startActivityForResult(PhoneStorage.accessSettingsIntent(MainActivity.this), PHONE_STORAGE_ACCESS); }
        catch (ActivityNotFoundException | SecurityException failure) {
          pendingPhoneStorageType = null;
          pendingPortableStorageOwner = null;
          notice("存储授权", "系统未提供此授权页面，可在内屏选择添加存储目录。");
        }
      }
      public void requestDirectory() { device.chooseDirectory(); }
      public void gameLayout(String gameId, int width, int height, boolean active) {
        if (active) beginGameLayout(gameId, width, height,
            owner[0] != null && owner[0].needsVirtualControls());
        else if (gameLayoutId.equals(gameId)) {
          gameLayoutVisible = false;
          if (shell != null) shell.framelessView.invalidate();
        }
      }
      public void editGameLayout() {
        if (shell != null) shell.framelessView.setEditing(true);
      }
      public boolean isV5Edition() { return isV5Handset(); }
    });
    owner[0] = portableGames;
    body.addView(portableGames, new FrameLayout.LayoutParams(-1, -1));
    leftAction = portableGames::options; rightAction = portableGames::back;
    optionAction = portableGames::options;
    if (resumed) portableGames.onHostResume();
  }

  private boolean portableKey(String key, boolean down, String owner) {
    if (portableGames == null) return false;
    if (!EightWayDirectionPolicy.isChord(key)) return portableGames.handleKey(key, down, owner);
    boolean handled = false;
    for (String part : key.split("\\+"))
      handled |= portableGames.handleKey(part, down, owner + ":" + part);
    return handled;
  }

  private void maopaoCommunityPage() {
    runtimeBase("冒泡社区", this::maopaoCommunityPage);
    maopaoCommunity = new MaopaoCommunityView(this, new MaopaoCommunityView.Listener() {
      public void onImport() { push(() -> fileRoots("mrp")); }
      public void onRun(String id) { runMrp(id); }
      public void onRemove(String id) { confirmMrpRemove(id); }
      public void onExit() { backFromMaopao(); }
      public void onHelp() { mrpHelp(); }
      public void onGraphicsSettings() { push(() -> mrpGraphicsOptions(false)); }
    });
    body.addView(maopaoCommunity, new FrameLayout.LayoutParams(-1, -1));
    if (isV5Handset()) beginGameLayout("mrp:community", 240, MrpGameView.GUEST_HEIGHT, true);
    applyGameViewport();
    leftAction = () -> key("SOFT_LEFT");
    rightAction = () -> mrpCommand("SOFT_RIGHT");
    optionAction = this::mrpCommunityOptions;
    final MaopaoCommunityView target = maopaoCommunity;
    worker.execute(() -> {
      try {
        List<MaopaoCommunityView.Entry> rows = new ArrayList<>();
        for (MrpPackageStore.Entry entry : mrpStore().list())
          rows.add(new MaopaoCommunityView.Entry(entry.id, entry.title,
              entry.sourceName + " · " + (entry.size / 1024) + " KB", true, false));
        handler.post(() -> { if (maopaoCommunity == target) target.setEntries(rows); });
      } catch (Exception error) {
        handler.post(() -> { if (maopaoCommunity == target) notice("读取 MRP 失败", error.getMessage()); });
      }
    });
  }

  private void backFromMaopao() {
    // The community's home soft key says Exit; it does not reopen an import/browser trail.
    openMainMenu();
  }

  private void confirmMrpImport(DeviceServices.Row row) {
    if (mrpImportBusy) { notice("MRP 安装", "正在保存安装包，请稍候。"); return; }
    sheetContent("安装 MRP", "将“" + row.title + "”保存到冒泡社区？安装后可从社区运行。",
        new String[] {"安装", "取消"}, new Runnable[] {() -> importMrp(row), () -> {}});
  }

  private void importMrp(DeviceServices.Row row) { importMrp(row, null); }

  private void importMrp(DeviceServices.Row row, String replaceId) {
    if (mrpImportBusy) return;
    mrpImportBusy = true;
    final int epoch = pageEpoch;
    notice("MRP 安装", "正在读取并校验“" + row.title + "”…");
    worker.execute(() -> {
      try (InputStream input = device.open(row.key)) {
        MrpPackageStore.Entry entry = replaceId == null
            ? mrpStore().importPackage(input, row.title, row.key)
            : mrpStore().replacePackage(replaceId, input, row.title, row.key);
        handler.post(() -> {
          mrpImportBusy = false;
          if (!mrpPageCurrent(epoch)) return;
          maopaoCommunityPage();
          sheetContent("安装完成", entry.title + " 已安装到冒泡社区。",
              new String[] {"立即运行", "返回社区"},
              new Runnable[] {() -> runMrp(entry.id), () -> {}});
        });
      } catch (MrpPackageStore.ConflictException conflict) {
        handler.post(() -> {
          mrpImportBusy = false;
          if (!mrpPageCurrent(epoch)) return;
          sheetContent("MRP 已安装", conflict.getMessage() + "\n\n覆盖安装将保留原应用存档。",
              new String[] {"覆盖安装", "取消"},
              new Runnable[] {() -> importMrp(row, conflict.existingId), () -> {}});
        });
      } catch (Exception error) {
        handler.post(() -> {
          mrpImportBusy = false;
          if (mrpPageCurrent(epoch)) notice("MRP 安装失败", error.getMessage());
        });
      }
    });
  }

  private boolean mrpPageCurrent(int epoch) {
    return epoch == pageEpoch && powered && !isFinishing() && !isDestroyed();
  }

  private void confirmMrpRemove(String id) {
    sheetContent("卸载 MRP", "卸载这个应用并删除它的存档？",
        new String[] {"卸载", "取消"}, new Runnable[] {() -> {
          final int epoch = pageEpoch;
          worker.execute(() -> {
            try {
              mrpStore().remove(id);
              handler.post(() -> { if (mrpPageCurrent(epoch)) maopaoCommunityPage(); });
            } catch (Exception error) {
              handler.post(() -> { if (mrpPageCurrent(epoch)) notice("卸载失败", error.getMessage()); });
            }
          });
        }, () -> {}});
  }

  private void runMrp(String id) {
    if (resumeRetainedShellResource("mrp")) return;
    if (id.equals(mrpResourceBusyId)) {
      notice("mythroad 资源", "正在导入这个应用的资源，完成后即可启动。"); return;
    }
    final MrpPackageStore.Entry entry;
    final File save;
    try { entry = mrpStore().find(id); save = mrpStore().saveRoot(id); }
    catch (Exception error) { notice("运行 MRP 失败", error.getMessage()); return; }
    runtimeBase(entry.title, this::maopaoCommunityPage);
    mrpAppId = id;
    final MrpGameView[] owner = new MrpGameView[1];
    MrpGameView view = new MrpGameView(this, new MrpGameView.Listener() {
      public void onStarted() {
        if (mrpGame == owner[0] && (!resumed || overlay != null)) mrpGame.onHostPause();
        else if (retainedMrpOwner(owner[0]) != null) owner[0].onHostPause();
      }
      public void onExit() {
        if (mrpGame == owner[0]) maopaoCommunityPage();
        else finishRetainedMrp(owner[0]);
      }
      public void onError(String message) {
        if (mrpGame != owner[0]) { finishRetainedMrp(owner[0]); return; }
        maopaoCommunityPage(); notice("运行 MRP 失败", message);
      }
      private FrameLayout guestDialog;
      public void onDialog(String title, String message, int type) {
        if (mrpGame != owner[0]) {
          deferRetainedMrpUi(owner[0], () -> onDialog(title, message, type));
          return;
        }
        final boolean[] answered = {false};
        sheetContent(title, message, new String[] {"确定", "取消"}, new Runnable[] {
            () -> { answered[0] = true; if (mrpGame == owner[0]) mrpGame.replyDialog(true, ""); },
            () -> { answered[0] = true; if (mrpGame == owner[0]) mrpGame.replyDialog(false, ""); }});
        guestDialog = overlay;
        overlayCancel = () -> handler.post(() -> {
          if (!answered[0] && mrpGame == owner[0]) {
            answered[0] = true; mrpGame.replyDialog(false, "");
          }
        });
      }
      public void onHideDialog() {
        ShellTaskSnapshot background = retainedMrpOwner(owner[0]);
        if (background != null) background.pendingMrpUi.clear();
        if (mrpGame == owner[0] && guestDialog != null && overlay == guestDialog) {
          overlayCancel = null; dismissOverlay();
        }
        guestDialog = null;
      }
      public void onTextInput(String title, String initial, int type, int maxLength) {
        if (mrpGame != owner[0]) {
          deferRetainedMrpUi(owner[0], () -> onTextInput(title, initial, type, maxLength));
          return;
        }
        guestInputOverlay(title, initial, value -> {
          if (value.length() > maxLength && maxLength > 0) return false;
          if (mrpGame == owner[0]) mrpGame.replyDialog(true, value);
          return true;
        }, () -> { if (mrpGame == owner[0]) mrpGame.replyDialog(false, ""); }, value -> {
          if (type == 1) value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
          else if (type == 2) {
            value.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            value.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
          }
          if (maxLength > 0) value.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxLength)});
        });
        guestDialog = overlay;
      }
    });
    owner[0] = view; mrpGame = view;
    if (isV5Handset()) beginGameLayout("mrp:" + id, 240, MrpGameView.GUEST_HEIGHT, true);
    body.addView(view, new FrameLayout.LayoutParams(-1, -1));
    view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      updateMrpDisplayPixelScale();
      applyGameViewport();
    });
    applyGameViewport();
    updateMrpDisplayPixelScale();
    view.setMuted(muted);
    GameGraphicsSettings mrpGraphics = new GameGraphicsSettings(this);
    view.updateGraphics(mrpGraphics.getMrpFilter(), mrpGraphics.getMrpUpscale());
    optionAction = this::mrpOptions;
    rightAction = () -> mrpCommand("SOFT_RIGHT");
    view.start(entry.file, save);
    if (!resumed) view.onHostPause();
  }

  private void updateMrpDisplayPixelScale() {
    if (mrpGame == null || shell == null) return;
    float[] axes = LcdDisplayPolicy.transform(lcdRotation, 0, 0,
        handset.lcdWidth * shell.scale, handset.lcdHeight * shell.scale,
        isV5Handset(), handset.isE71());
    mrpGame.setDisplayPixelScale(axes[0], axes[1]);
  }

  private void mrpCommunityOptions() {
    sheet("冒泡社区", new String[] {"导入 mythroad 资源", "滤镜与高清设置", "机身按键与联网说明", "返回社区"},
        new Runnable[] {() -> push(this::mrpResourceApps), () -> push(() -> mrpGraphicsOptions(false)),
            this::mrpHelp, () -> {}});
  }

  private void mrpResourceApps() {
    List<DeviceServices.Row> rows = new ArrayList<>();
    try {
      for (MrpPackageStore.Entry entry : mrpStore().list()) rows.add(new DeviceServices.Row(
          entry.title, "选择原 mythroad 目录或其父目录，补入资源并保留已有存档", entry.id));
    } catch (IOException error) { notice("读取 MRP 失败", errorText(error)); return; }
    if (rows.isEmpty()) { notice("mythroad 资源", "请先在冒泡社区安装一个 MRP，再为它导入资源目录。"); return; }
    list("mythroad 资源 · 选择应用", rows, row -> chooseMrpResourceDirectory(row.key), this::mrpResourceApps);
  }

  private void chooseMrpResourceDirectory(String id) {
    if (!mrpResourceBusyId.isEmpty()) { notice("mythroad 资源", "正在导入资源，请等待完成。"); return; }
    if (mrpGame != null && id.equals(mrpAppId)) {
      notice("mythroad 资源", "请先退出这个 MRP，再导入资源，避免和游戏同时写入存档。"); return;
    }
    pendingMrpResourceId = id;
    try {
      startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
          Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION), MRP_RESOURCE_DIRECTORY);
    } catch (ActivityNotFoundException error) {
      pendingMrpResourceId = "";
      notice("目录选择失败", "设备没有系统目录授权组件。");
    }
  }

  private MrpResourceImporter.Node mrpResourceNode(androidx.documentfile.provider.DocumentFile document) {
    return new MrpResourceImporter.Node() {
      public String name() { return document.getName(); }
      public boolean directory() { return document.isDirectory(); }
      public List<MrpResourceImporter.Node> children() throws IOException {
        if (!document.canRead()) throw new IOException("目录读取权限已失效。");
        List<MrpResourceImporter.Node> children = new ArrayList<>();
        for (androidx.documentfile.provider.DocumentFile child : document.listFiles()) {
          if (children.size() >= 32768) throw new IOException("资源目录条目过多。");
          children.add(mrpResourceNode(child));
        }
        return children;
      }
      public InputStream open() throws IOException { return getContentResolver().openInputStream(document.getUri()); }
    };
  }

  private void importMrpResourceDirectory(String id, Uri tree) {
    if (!mrpResourceBusyId.isEmpty()) { notice("mythroad 资源", "已有资源导入正在进行。"); return; }
    if (mrpGame != null && id.equals(mrpAppId)) {
      notice("mythroad 资源", "这个 MRP 正在运行，请退出后重新导入。"); return;
    }
    mrpResourceBusyId = id;
    final int epoch = pageEpoch;
    notice("导入 mythroad", "正在补入资源；已有同名文件和存档会保留。");
    worker.execute(() -> {
      String message;
      boolean success = false;
      try {
        androidx.documentfile.provider.DocumentFile root =
            androidx.documentfile.provider.DocumentFile.fromTreeUri(this, tree);
        MrpPackageStore store = mrpStore();
        MrpResourceImporter.Result result = MrpResourceImporter.copy(
            root == null ? null : mrpResourceNode(root),
            (path, input) -> store.importMythroadResource(id, path, input));
        message = result.summary() + "下次启动此 MRP 时使用；其他应用的资源与存档独立保留。";
        success = true;
      } catch (Exception error) {
        message = errorText(error) + " 已完成的文件会保留，可重新导入补齐；已有文件未覆盖。";
      }
      mrpResourceBusyId = "";
      final String resultMessage = message;
      final boolean completed = success;
      handler.post(() -> {
        if (mrpPageCurrent(epoch)) notice(completed ? "mythroad 导入完成" : "mythroad 导入未完成", resultMessage);
      });
    });
  }

  private void mrpOptions() {
    if (mrpGame == null) return;
    sheet("MRP 运行", new String[] {"继续运行", "滤镜与高清设置", "机身按键说明", "退出到冒泡社区"},
        new Runnable[] {() -> {}, () -> mrpGraphicsOptions(true), this::mrpHelp, this::maopaoCommunityPage});
  }

  private void mrpHelp() {
    sheetContent("冒泡社区 · 使用说明",
        "从内部文件管理器选择 .mrp 安装，已安装应用在社区的本地列表中运行。\n\n"
        + "需要外部资源时，在社区菜单选择“导入 mythroad 资源”，选中对应应用，再选择原 mythroad 目录或其父目录。资源复制到该应用的独立目录，下次启动时读取；已有同名文件和存档不会覆盖。\n\n"
        + "方向、机身中键确认、0–9、*、#、左右软键、拨号、挂机和 C 键均传入 MRP。数字键保留原始数字含义，由应用决定操作；系统返回键传为右软键，让应用处理自己的返回。\n\n"
        + "机身菜单键打开运行选项；长按菜单键打开任务切换。短按电源为确认（使用挂机键作电源的机型为挂机）；长按电源打开电源菜单。侧面音乐/相机键对应确认，音量/曲目键对应上下。\n\n"
        + "支持同时按住方向和动作；弹窗、切后台及退出会释放按键并暂停运行。已接入 IPv4 DNS、TCP、UDP 与应用通过 TCP 使用的 HTTP；引擎未内置 TLS/IPv6，旧 WAP 代理、停运服务器和原机型认证不会自动恢复。社区列表显示本地真实安装内容。",
        new String[] {"知道了"}, new Runnable[] {() -> {}});
  }

  private int mrpKeyCode(String key) {
    if (key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9')
      return KeyEvent.KEYCODE_0 + key.charAt(0) - '0';
    switch (key) {
      case "UP": case "VOLUME_UP": case "PREVIOUS": case "MEDIA_PREVIOUS": return KeyEvent.KEYCODE_DPAD_UP;
      case "DOWN": case "VOLUME_DOWN": case "NEXT": case "MEDIA_NEXT": return KeyEvent.KEYCODE_DPAD_DOWN;
      case "LEFT": return KeyEvent.KEYCODE_DPAD_LEFT;
      case "RIGHT": return KeyEvent.KEYCODE_DPAD_RIGHT;
      case "POWER": return handset.usesEndAsPower() ? KeyEvent.KEYCODE_ENDCALL : KeyEvent.KEYCODE_DPAD_CENTER;
      case "OK": case "CAMERA": case "PROFILE": case "MEDIA": case "MUSIC": case "PLAY": return KeyEvent.KEYCODE_DPAD_CENTER;
      case "SOFT_LEFT": return KeyEvent.KEYCODE_SOFT_LEFT;
      case "SOFT_RIGHT": return KeyEvent.KEYCODE_SOFT_RIGHT;
      case "CALL": return KeyEvent.KEYCODE_CALL;
      case "END": return KeyEvent.KEYCODE_ENDCALL;
      case "CLEAR": return KeyEvent.KEYCODE_DEL;
      case "*": return KeyEvent.KEYCODE_STAR;
      case "#": return KeyEvent.KEYCODE_POUND;
      default: return KeyEvent.KEYCODE_UNKNOWN;
    }
  }

  private boolean mrpKey(String key, boolean down, String owner) {
    if (EightWayDirectionPolicy.isChord(key)) {
      boolean handled = false;
      for (String part : key.split("\\+"))
        handled |= mrpKey(part, down, owner + ":" + part);
      return handled;
    }
    int code = mrpKeyCode(key);
    if (mrpGame == null || code == KeyEvent.KEYCODE_UNKNOWN) return false;
    if (down) {
      if (overlay != null || !resumed) return false;
      if (mrpPressedKeys.containsKey(owner)) return true;
      boolean held = mrpPressedKeys.containsValue(code);
      mrpPressedKeys.put(owner, code);
      if (!held) mrpGame.keyDown(code);
    } else {
      Integer held = mrpPressedKeys.remove(owner);
      if (held != null && !mrpPressedKeys.containsValue(held)) mrpGame.keyUp(held);
    }
    return true;
  }

  private void releaseMrpInput() {
    if (shell != null) shell.releaseMrpTouches();
    mrpPressedKeys.clear();
    if (mrpGame != null) mrpGame.releaseAllKeys();
  }

  private boolean mrpCommand(String key) {
    if (mrpGame != null) {
      if (key.equals("MENU")) { mrpOptions(); return true; }
      final MrpGameView target = mrpGame;
      String owner = "tap:" + (++brickTapSerial);
      if (mrpKey(key, true, owner)) {
        handler.postDelayed(() -> { if (mrpGame == target) mrpKey(key, false, owner); }, 90);
        return true;
      }
      return true;
    }
    if (maopaoCommunity != null) {
      if (key.equals("MENU")) { mrpCommunityOptions(); return true; }
      int code = mrpKeyCode(key);
      final MaopaoCommunityView target = maopaoCommunity;
      target.keyDown(code); target.keyUp(code);
      return true;
    }
    return false;
  }

  private void brickGamePage() {
    if (resumeRetainedShellResource("brick")) return;
    if (brickGame != null && "砖块模拟器".equals(pageName)) return;
    runtimeBase("砖块模拟器", this::brickGamePage);
    brickGame = new BrickGameView(this);
    boolean originalHandheld = isV5Handset();
    brickGame.setOriginalHandheldPresentation(originalHandheld);
    brickGame.setMuted(muted);
    if (originalHandheld)
      beginGameLayout("builtin:brick", 360, 641, false);
    body.addView(brickGame, new FrameLayout.LayoutParams(-1, -1));
    applyGameViewport();
    leftAction = () -> tapBrickKey("SOFT_LEFT");
    rightAction = this::brickGameOptions;
    acceptAction = () -> tapBrickKey("OK");
    optionAction = this::brickGameOptions;
    if (!resumed) brickGame.onHostPause();
    else brickGame.onHostResume();
    if (!getPreferences(0).getBoolean("brick-help-seen", false)) brickGameHelp();
  }

  private void brickGameHelp() {
    sheetContent("砖块模拟器 · 按键帮助",
        "原版五合一：A 方块 / B 赛车 / C 贪吃蛇 / D 打砖块 / E 过河。\n\n"
            + "选择画面：5 或确认键切换 A–E；上下或 2/8 调速度，左右或 4/6 调级别；左软键、拨号键或 0 开始。\n\n"
            + "游戏中：方向键或 2/4/6/8 移动；5/确认键为旋转、发射或加速；左软键/0 暂停或继续。\n\n"
            + "1 重看帮助；3 或 # 切声音；7/9 重新选游戏；* 为动作。右软键/C 打开选项。菜单键回主菜单，挂机键回待机，长按电源仍打开电源菜单。\n\n"
            + "帮助、选项或切后台会暂停，返回后按左软键/0 继续。",
        new String[] {"知道了"}, new Runnable[] {
          () -> getPreferences(0).edit().putBoolean("brick-help-seen", true).apply()});
  }

  private void brickGameOptions() {
    if (brickGame == null) return;
    sheet("砖块模拟器", new String[] {"返回游戏", "按键帮助", "重新选游戏",
        brickGame.isSoundEnabled() ? "关闭游戏声音" : "开启游戏声音", "退出"},
        new Runnable[] {() -> {}, this::brickGameHelp, this::confirmBrickReset,
            () -> { if (brickGame != null) brickGame.toggleSound(); }, this::back});
  }

  private void confirmBrickReset() {
    sheetContent("重新选游戏", "结束当前局，返回 A–E 选择画面？最高分会保留。",
        new String[] {"重新选择", "取消"}, new Runnable[] {
          () -> { if (brickGame != null) brickGame.resetToMenu(); }, () -> {}});
  }

  private int brickKeyCode(String key) {
    switch (key) {
      case "UP": case "2": return KeyEvent.KEYCODE_DPAD_UP;
      case "DOWN": case "8": return KeyEvent.KEYCODE_DPAD_DOWN;
      case "LEFT": case "4": return KeyEvent.KEYCODE_DPAD_LEFT;
      case "RIGHT": case "6": return KeyEvent.KEYCODE_DPAD_RIGHT;
      case "OK": case "POWER": case "5": case "*": return KeyEvent.KEYCODE_DPAD_CENTER;
      case "SOFT_LEFT": case "CALL": case "0": return KeyEvent.KEYCODE_SOFT_LEFT;
      default: return KeyEvent.KEYCODE_UNKNOWN;
    }
  }

  private boolean brickKey(String key, boolean down) {
    return brickKey(key, down, "key:" + key);
  }

  private boolean brickKey(String key, boolean down, String owner) {
    if (EightWayDirectionPolicy.isChord(key)) {
      boolean handled = false;
      for (String part : key.split("\\+"))
        handled |= brickKey(part, down, owner + ":" + part);
      return handled;
    }
    if (brickGame == null) return false;
    int code = brickKeyCode(key);
    if (code == KeyEvent.KEYCODE_UNKNOWN) return false;
    if (down) {
      if (overlay != null || !resumed) return false;
      if (brickPressedKeys.containsKey(owner)) return true;
      // Touch pointers, hardware keys and aliases independently own the same original control.
      boolean alreadyDown = brickPressedKeys.containsValue(code);
      brickPressedKeys.put(owner, code);
      return alreadyDown || brickGame.keyDown(code);
    }
    Integer releasedCode = brickPressedKeys.remove(owner);
    if (releasedCode == null || brickPressedKeys.containsValue(releasedCode)) return true;
    return brickGame.keyUp(releasedCode);
  }

  private void releaseBrickInput() {
    if (shell != null) shell.releaseBrickTouches();
    if (brickGame != null)
      for (Integer code : new HashSet<>(brickPressedKeys.values())) brickGame.keyUp(code);
    brickPressedKeys.clear();
    brickHeld = "";
  }

  private void tapBrickKey(String key) {
    BrickGameView target = brickGame;
    String owner = "tap:" + (++brickTapSerial);
    if (brickKey(key, true, owner)) handler.postDelayed(() -> {
      if (target == brickGame) brickKey(key, false, owner);
    }, 90);
  }

  private boolean brickCommand(String key) {
    if (brickGame == null) return false;
    switch (key) {
      case "1": brickGameHelp(); return true;
      case "3": case "#": brickGame.toggleSound(); return true;
      case "7": case "9": confirmBrickReset(); return true;
      case "SOFT_RIGHT": case "CLEAR": brickGameOptions(); return true;
      case "CAMERA": case "MEDIA": case "MEDIA_PREVIOUS": case "MEDIA_NEXT":
      case "PROFILE": brickGameOptions(); return true;
      default:
        if (brickKeyCode(key) == KeyEvent.KEYCODE_UNKNOWN) return false;
        tapBrickKey(key);
        return true;
    }
  }

  private SnakeView snakeView;

  private void snakePage() {
    if (resumeRetainedShellResource("snake")) return;
    base("贪吃蛇", this::snakePage);
    snakeView = new SnakeView();
    if (isV5Handset()) beginGameLayout("builtin:snake", 360, 640, false);
    body.addView(snakeView, new FrameLayout.LayoutParams(-1, -1));
    applyGameViewport();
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
    updateQdStatus();
    if (title == null || cellular == null) return;
    List<CellularStatus.SimStatus> cards = cellular.cards();
    int shown = Math.min(2, cards.size());
    if (handset.isE71()) title.requestLayout();
    else {
      title.setPadding(shown > 1 ? 51 : 27, 0, 24, 0);
      title.setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetTextPx(shown > 1 ? 19 : 24));
    }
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
      setTextSize(TypedValue.COMPLEX_UNIT_PX, handsetTextPx(24));
      setTextColor(fg);
      setGravity(Gravity.CENTER_VERTICAL);
      setIncludeFontPadding(false);
      setSingleLine(true);
      setEllipsize(TextUtils.TruncateAt.END);
      setPadding(27, 0, 24, 0);
    }

    private final boolean standby = handset.isE71() && "待机".equals(pageName);
    private final SimpleDateFormat dateFormat = standby
        ? new SimpleDateFormat("E dd.MM.yyyy", Locale.CHINA) : null;
    private String dateText = "";
    private float dateSize;

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
      if (handset.isE71()) {
        int height = MeasureSpec.getSize(heightSpec);
        boolean dual = cellular != null && cellular.cards().size() > 1;
        int start = Math.round(height * (dual ? 1.32f : .77f));
        int end = Math.round(height * .64f);
        if (standby) {
          dateText = dateFormat.format(new Date());
          statusPaint.setTypeface(getTypeface());
          statusPaint.setTextSize(height * .61f);
          float limit = MeasureSpec.getSize(widthSpec) * .38f;
          dateSize = LcdTextPolicy.fit(statusPaint.getTextSize(), statusPaint.measureText(dateText),
              statusPaint.descent() - statusPaint.ascent(), limit, height - 2);
          statusPaint.setTextSize(dateSize);
          end += Math.round(statusPaint.measureText(dateText) + height * .55f);
        }
        setPadding(start, 0, end, 0);
        setTextSize(TypedValue.COMPLEX_UNIT_PX, height * (dual ? .61f : .76f));
      }
      super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      List<CellularStatus.SimStatus> cards =
          cellular == null ? Collections.emptyList() : cellular.cards();
      if (standby) {
        statusPaint.setStyle(Paint.Style.FILL);
        statusPaint.setTextSize(dateSize);
        statusPaint.setColor(fg);
        statusPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(dateText, getWidth() - getHeight() * .94f,
            (getHeight() - statusPaint.ascent() - statusPaint.descent()) / 2f, statusPaint);
      }
      float scale = handset.isE71() ? getHeight() / 40f : 1f;
      if (scale <= 0) return;
      int save = canvas.save();
      canvas.scale(scale, scale);
      if (cards.isEmpty()) {
        drawSignal(canvas, 4,
            cellular == null ? -1 : cellular.level(), "", false);
      } else {
        for (int i = 0; i < Math.min(2, cards.size()); i++) {
          CellularStatus.SimStatus card = cards.get(i);
          String slot = card.slotIndex < 0 ? "S" : Integer.toString(card.slotIndex + 1);
          drawSignal(canvas, 4 + i * 23,
              card.level, slot, card.defaultData);
        }
      }
      statusPaint.setColor(fg);
      statusPaint.setStrokeWidth(1.4f);
      BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
      int percent =
          battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
      float x = getWidth() / scale - 15f;
      float batteryWidth = 10f, batteryHeight = 19f;
      statusPaint.setStyle(Paint.Style.STROKE);
      canvas.drawRect(x, 12f, x + batteryWidth,
          12f + batteryHeight, statusPaint);
      statusPaint.setStyle(Paint.Style.FILL);
      canvas.drawRect(x + batteryWidth * .3f, 8f,
          x + batteryWidth * .7f, 12f, statusPaint);
      if (percent >= 0 && percent <= 100) {
        float height = (batteryHeight - 5f) * percent / 100f;
        canvas.drawRect(x + 3, 12f + batteryHeight - 3 - height,
            x + batteryWidth - 3, 12f + batteryHeight - 3, statusPaint);
      }
      canvas.restoreToCount(save);
    }

    private void drawSignal(Canvas canvas, float x, int level, String slot, boolean defaultData) {
      int bars = level < 0 ? 0 : Math.round(level * 7f / 4f);
      statusPaint.setStyle(Paint.Style.FILL);
      for (int i = 0; i < 7; i++) {
        statusPaint.setColor(i < bars ? fg : 0x44ffffff);
        float width = 3 + i * 1.6f;
        canvas.drawRoundRect(x, 23 - i * 3, x + width, 25 - i * 3,
            1.5f, 1.5f, statusPaint);
      }
      statusPaint.setColor(fg);
      statusPaint.setTextSize(10f);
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
    private android.animation.ValueAnimator focusAnimator, backgroundAnimator;
    private float backgroundPhase;
    private final TextPaint captionPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private android.animation.ValueAnimator captionAnimator;
    private float captionScrollX, captionCycle;
    private final Rect captionBounds = new Rect();
    private boolean materialPresentation;

    void setMaterialPresentation() {
      materialPresentation = true;
      requestLayout();
      invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
      int width = MeasureSpec.getSize(widthSpec);
      int height = materialPresentation ? 132 : caption ? (handset.isE71() ? 74 : 84) : (handset.isE71() ? 54 : 48);
      setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(height, heightSpec));
    }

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
        stopBackgroundAnimation();
        stopCaptionAnimation();
        invalidate();
        return;
      }
      updateBackgroundAnimation();
      updateCaptionAnimation();
      focusAnimator = android.animation.ValueAnimator.ofFloat(focus, 1);
      focusAnimator.setDuration(IconSelectionStyle.ENTER_MILLIS);
      focusAnimator.addUpdateListener(
          animation -> {
            if (selectionState.acceptsAnimation(generation) && isSelected()) {
              focus = (float) animation.getAnimatedValue();
              invalidate();
            }
          });
      focusAnimator.start();
    }

    private void configureCaptionPaint() {
      captionPaint.setTypeface(ThemeTypography.load(MainActivity.this, themeFont));
      if (handset.isE71() && !materialPresentation) {
        float band = getHeight() * (1f - E71Layout.CAPTION_START);
        // Keep the same size across adjacent captions. Longer names scroll on selection.
        float size = E71Label.fit(captionPaint, captionBounds, name, band * .74f,
            Float.MAX_VALUE, band);
        captionPaint.setTextSize(size);
        float width = captionPaint.measureText(name);
        if (width > captionWidth() && width * .84f <= captionWidth())
          captionPaint.setTextSize(size * captionWidth() / width);
      } else captionPaint.setTextSize(handsetTextPx(materialPresentation ? 14 : 20));
      captionPaint.setTextAlign(Paint.Align.LEFT);
    }

    private float captionPadding() {
      return handset.isE71() && !materialPresentation ? getWidth() * .045f : 5f;
    }

    private float captionWidth() {
      return Math.max(1f, getWidth() - 2 * captionPadding());
    }

    private void stopCaptionAnimation() {
      if (captionAnimator != null) {
        captionAnimator.cancel();
        captionAnimator = null;
      }
      captionScrollX = 0f;
      captionCycle = 0f;
    }

    private void updateCaptionAnimation() {
      if (!caption || !isSelected() || !isAttachedToWindow() || !isShown()
          || getWindowVisibility() != View.VISIBLE || getWidth() <= 0) {
        stopCaptionAnimation();
        return;
      }
      configureCaptionPaint();
      float textWidth = captionPaint.measureText(name);
      float available = captionWidth();
      if (!IconCaptionPolicy.shouldScroll(caption, true, textWidth, available)) {
        stopCaptionAnimation();
        return;
      }
      float cycle = textWidth + 28f;
      if (captionAnimator != null && Math.abs(captionCycle - cycle) < 1f) return;
      stopCaptionAnimation();
      captionCycle = cycle;
      captionAnimator = android.animation.ValueAnimator.ofFloat(0f, cycle);
      captionAnimator.setDuration(Math.max(2600L, Math.min(15000L, (long) (cycle * 48f))));
      captionAnimator.setStartDelay(550L);
      captionAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
      captionAnimator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
      captionAnimator.addUpdateListener(
          animation -> {
            if (isSelected() && selectionState.isSelected()) {
              captionScrollX = (float) animation.getAnimatedValue();
              invalidate();
            }
          });
      captionAnimator.start();
    }

    private void stopBackgroundAnimation() {
      if (backgroundAnimator != null) {
        backgroundAnimator.cancel();
        backgroundAnimator = null;
      }
      backgroundPhase = 0f;
    }

    private void updateBackgroundAnimation() {
      if (selectionState == null) return;
      if (!selectionState.isSelected()
          || !isAttachedToWindow()
          || !isShown()
          || getWindowVisibility() != View.VISIBLE) {
        stopBackgroundAnimation();
        return;
      }
      if (backgroundAnimator != null) return;
      final long generation = selectionState.select(true);
      backgroundAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
      backgroundAnimator.setDuration(IconSelectionStyle.SHIMMER_MILLIS);
      backgroundAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
      backgroundAnimator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
      backgroundAnimator.addUpdateListener(
          animation -> {
            if (selectionState.acceptsAnimation(generation) && isSelected()) {
              backgroundPhase = (float) animation.getAnimatedValue();
              invalidate();
            }
          });
      backgroundAnimator.start();
    }

    @Override
    protected void onAttachedToWindow() {
      super.onAttachedToWindow();
      updateBackgroundAnimation();
      updateCaptionAnimation();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
      super.onSizeChanged(w, h, oldw, oldh);
      updateCaptionAnimation();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
      super.onVisibilityChanged(changedView, visibility);
      updateBackgroundAnimation();
      updateCaptionAnimation();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
      super.onWindowVisibilityChanged(visibility);
      updateBackgroundAnimation();
      updateCaptionAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
      selectionState.detach();
      stopBackgroundAnimation();
      stopCaptionAnimation();
      if (focusAnimator != null) {
        focusAnimator.cancel();
        focusAnimator = null;
      }
      animate().cancel();
      super.onDetachedFromWindow();
    }

    private void drawSelectionBackground(Canvas canvas, float w, float h, float progress) {
      if (materialPresentation) {
        RectF tile = new RectF(8, 8, w - 8, h - 8);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawRoundRect(tile, 3f, 3f, paint);
        if (isSelected()) {
          paint.setColor(0x22000000);
          canvas.drawRoundRect(tile, 3f, 3f, paint);
        }
        paint.setColor(0x14000000);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        canvas.drawRoundRect(tile, 3f, 3f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
      } else if (handset.isE71() && !caption) {
        float stroke = Math.max(1f, w * .055f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xffc9ecff);
        paint.setStrokeWidth(stroke);
        canvas.drawRoundRect(stroke, stroke, w - stroke, h - stroke, stroke, stroke, paint);
        paint.setStyle(Paint.Style.FILL);
      } else {
        float[] bounds = IconSelectionStyle.bounds(w, h, progress);
        RectF tile = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
        if (handset.isE71()) tile.set(w * .025f, h * .02f, w * .975f, h * .98f);
        float radius = handset.isE71() ? h * .03f
            : Math.min(9f, Math.min(tile.width(), tile.height()) * .17f);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        paint.setShader(new LinearGradient(tile.left, tile.top, tile.left, tile.bottom,
            IconSelectionStyle.top(theme), IconSelectionStyle.bottom(theme), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(tile, radius, radius, paint);
        paint.setShader(null);
        paint.setColor(IconSelectionStyle.border(theme));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        canvas.drawRoundRect(tile, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
      }
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      float w = getWidth(), h = getHeight();
      boolean e71 = handset.isE71() && !materialPresentation;
      float size = e71 ? E71Layout.iconSize(w, h, caption)
          : materialPresentation ? 48f : caption ? 47f : 36f;
      float cy = materialPresentation ? 45f
          : caption ? (e71 ? h * E71Layout.CAPTION_START * .5f : 30f) : h / 2;
      float highlight = selectionState.highlightProgress(focus);
      boolean selected = isSelected() && highlight > 0f;
      if (selected) drawSelectionBackground(canvas, w, h, highlight);
      int foreground = selected ? IconSelectionStyle.foreground(theme) : fg;
      float zoom = e71 ? 1f : 1 + focus * .11f;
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
        paint.setColor(foreground);
        paint.setTextSize(size * .65f);
        paint.setTypeface(
            Typeface.create(ThemeTypography.load(MainActivity.this, themeFont), Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(glyph(name), w / 2, cy + size * .24f, paint);
      }
      canvas.restore();
      if (caption) {
        configureCaptionPaint();
        captionPaint.setColor(foreground);
        float available = captionWidth();
        float captionTop = materialPresentation ? 86f : e71 ? h * E71Layout.CAPTION_START : 57f;
        Paint.FontMetrics metrics = captionPaint.getFontMetrics();
        float baseline = e71 ? E71Label.baseline(captionPaint, captionBounds, name, captionTop, h)
            : (h + captionTop - metrics.bottom - metrics.top) * .5f;
        canvas.save();
        canvas.clipRect(captionPadding(), captionTop, w - captionPadding(), h);
        float textWidth = captionPaint.measureText(name);
        if (textWidth <= available) {
          captionPaint.setTextAlign(Paint.Align.CENTER);
          canvas.drawText(name, w / 2f, baseline, captionPaint);
        } else if (IconCaptionPolicy.shouldScroll(caption, isSelected(), textWidth, available)
            && captionAnimator != null) {
          captionPaint.setTextAlign(Paint.Align.LEFT);
          float x = captionPadding() - captionScrollX;
          canvas.drawText(name, x, baseline, captionPaint);
          canvas.drawText(name, x + textWidth + 28f, baseline, captionPaint);
        } else {
          captionPaint.setTextAlign(Paint.Align.CENTER);
          CharSequence shortened =
              android.text.TextUtils.ellipsize(
                  name, captionPaint, available, android.text.TextUtils.TruncateAt.END);
          canvas.drawText(shortened.toString(), w / 2f, baseline, captionPaint);
        }
        canvas.restore();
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
      case "砖块模拟器":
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
    final HandsetSkinRenderer skinRenderer = new HandsetSkinRenderer();
    final FramelessLayout framelessLayout = FramelessLayout.decode(
        getPreferences(0).getString(isV5Handset()
            ? "nokia700-virtual-layout-v2" : "frameless-layout-v1", ""), isV5Handset());
    final FramelessView framelessView;
    final Map<String, String> externalRuntimeKeys = new LinkedHashMap<>();
    final Map<String, String> externalMrpKeys = new LinkedHashMap<>(), externalBrickKeys = new LinkedHashMap<>();
    final Map<Integer, ExternalGamepad> gamepads = new LinkedHashMap<>();
    float scale, ox, oy, downX, downY;
    String pressed = "", released = "";
    final Map<Integer, String> portableTouchKeys = new LinkedHashMap<>();
    final Map<Integer, Long> portableTouchPressTimes = new LinkedHashMap<>();
    final Map<Integer, float[]> portableTouchPositions = new LinkedHashMap<>();
    final Set<Integer> portableDirectionPointers = new LinkedHashSet<>();
    boolean portableTouchGesture;
    final Map<Integer, String> runtimeTouchKeys = new LinkedHashMap<>();
    final Map<Integer, Long> runtimeTouchPressTimes = new LinkedHashMap<>();
    final Map<Integer, float[]> runtimeTouchPositions = new LinkedHashMap<>();
    final Map<Integer, float[]> browserTouchPositions = new LinkedHashMap<>();
    final Map<Integer, float[]> brickTouchPositions = new LinkedHashMap<>();
    final Map<Integer, float[]> mrpTouchPositions = new LinkedHashMap<>();
    boolean runtimeTouchGesture;
    int runtimeEscapePointer = -1;
    final Map<Integer, String> browserTouchKeys = new LinkedHashMap<>();
    final Map<Integer, Long> browserTouchPressTimes = new LinkedHashMap<>();
    boolean browserTouchGesture;
    int browserEscapePointer = -1;
    final Map<Integer, String> mrpTouchKeys = new LinkedHashMap<>();
    final Map<Integer, Long> mrpTouchPressTimes = new LinkedHashMap<>();
    boolean mrpTouchGesture;
    int mrpEscapePointer = -1;
    final Map<Integer, String> brickTouchKeys = new LinkedHashMap<>();
    final Map<Integer, Long> brickTouchPressTimes = new LinkedHashMap<>();
    boolean brickTouchGesture;
    int brickEscapePointer = -1;
    // A direction contact survives neutral space until this pointer ends.
    final Set<Integer> runtimeDirectionPointers = new LinkedHashSet<>();
    final Set<Integer> browserDirectionPointers = new LinkedHashSet<>();
    final Set<Integer> brickDirectionPointers = new LinkedHashSet<>();
    final Set<Integer> mrpDirectionPointers = new LinkedHashSet<>();
    int holdPointer = -1;
    boolean directionHoldGesture;
    boolean holding, fired;
    long pressAt, releaseAt;
    float releaseStrength = 1;
    final List<TouchRelease> touchReleases = new ArrayList<>();
    final class TouchRelease {
      final String key;
      final float[] point, bounds;
      final long at;
      final float strength;
      TouchRelease(String key, float[] point, float[] bounds, long at, float strength) {
        this.key = key; this.point = point; this.bounds = bounds;
        this.at = at; this.strength = strength;
      }
    }
    final Runnable hold =
        () -> {
          if (holding && pressed.equals("POWER")
              && power.fire(SystemClock.uptimeMillis())) {
            fired = true;
            keyHaptic(true);
            if (!powered) startBoot();
            else if (!booting) powerMenu();
            invalidate();
          }
        };
    final Runnable endPowerHold =
        () -> {
          if (holding && pressed.equals("END") && handset.usesEndAsPower()
              && power.fire(SystemClock.uptimeMillis())) {
            fired = true;
            keyHaptic(true);
            if (!powered) startBoot();
            else if (!booting) powerMenu();
            invalidate();
          }
        };
    final Runnable menuHold =
        () -> {
          if (holding
              && pressed.equals("MENU")
              && TaskPolicy.isLongMenuPress(SystemClock.uptimeMillis() - pressAt)) {
            fired = true;
            keyHaptic(true);
            showTaskSwitcher();
            invalidate();
          }
        };

    private String controlProfile() {
      if (portableGames != null && portableGames.needsVirtualControls())
        return portableGames.virtualControlProfile();
      if (brickGame != null && brickGame.isOriginalHandheldPresentation()) return V5ControlLayouts.BRICK;
      return "";
    }

    private String directionPadStyle() {
      if (!isV5Handset() || gameLayoutId.isEmpty()) return "separate";
      String fallback = "joystick";
      return getPreferences(0).getString("game-direction-pad-v2:" + gameLayoutId, fallback);
    }

    private boolean showVirtualKeys() {
      if (!isV5Handset() || !powered || booting || overlay != null || taskSwitcherOpen
          || !gameLayoutVisible) return false;
      boolean targetActive = gameLayoutId.equals(activeTaskId)
          || gameLayoutId.startsWith("mrp:") && (mrpGame != null || maopaoCommunity != null)
          || gameLayoutId.equals("builtin:brick") && brickGame != null
          || portableGames != null && portableGames.needsVirtualControls();
      if (!targetActive || brickGame != null && brickGame.isOriginalHandheldPresentation()) return false;
      String mode = getPreferences(0).getString("game-virtual-keys:" + gameLayoutId, "auto");
      if ("hide".equals(mode)) return false;
      if ("show".equals(mode) || gameControls) return true;
      for (String key : FramelessLayout.KEYS) {
        FramelessLayout.Item item = framelessLayout.item(key);
        if (item != null && item.visibilityCustomized && item.visible) return true;
      }
      return false;
    }

    private String[] virtualKeys() {
      if (!showVirtualKeys()) return new String[0];
      LinkedHashSet<String> candidates = new LinkedHashSet<>();
      if (portableGames != null && portableGames.needsVirtualControls()) {
        String profile = portableGames.virtualControlProfile();
        String[] defaults = "KOREAN".equals(profile)
            ? new String[] {"UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT",
                "CLEAR", "CALL", "END", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#"}
            : V5ControlLayouts.consoleDefaults(profile);
        for (String key : defaults) if (portableGames.supportsVirtualKey(key)) candidates.add(key);
        if ("show".equals(getPreferences(0).getString("game-virtual-keys:" + gameLayoutId, "auto")))
          for (String key : FramelessLayout.KEYS) if (portableGames.supportsVirtualKey(key)) candidates.add(key);
      } else {
        Collections.addAll(candidates, FramelessLayout.KEYS);
        String mode = getPreferences(0).getString("game-virtual-keys:" + gameLayoutId, "auto");
        if (!"show".equals(mode)) {
          candidates.remove("CALL"); candidates.remove("END"); candidates.remove("POWER");
          candidates.remove("CAMERA");
        }
      }
      return candidates.toArray(new String[0]);
    }

    private String virtualKeyLabel(String key) {
      if (portableGames != null && portableGames.needsVirtualControls())
        return portableGames.virtualKeyLabel(key);
      if (isV5Handset() && "OK".equals(key)) return "确认";
      return FramelessView.label(key);
    }

    Shell() {
      super(MainActivity.this);
      setWillNotDraw(false);
      setClipChildren(false);
      setFocusable(true);
      setSoundEffectsEnabled(false);
      setHapticFeedbackEnabled(keyVibration);
      framelessView = new FramelessView(MainActivity.this, framelessLayout, new FramelessView.Host() {
        public boolean enabled() { return (handset.isFrameless() || isV5Handset()); }
        public boolean nokia700Layout() { return isV5Handset(); }
        public boolean showVirtualKeys() { return Shell.this.showVirtualKeys(); }
        public String[] virtualKeys() { return Shell.this.virtualKeys(); }
        public String virtualKeyLabel(String key) { return Shell.this.virtualKeyLabel(key); }
        public String controlProfile() { return Shell.this.controlProfile(); }
        public String directionPadStyle() { return Shell.this.directionPadStyle(); }
        public boolean editableScreen() {
          return handset.isFrameless() || gameLayoutVisible
              && (brickGame == null || !brickGame.isOriginalHandheldPresentation());
        }
        public void resetLayout() { if (isV5Handset() && gameLayoutVisible) loadGameLayout(true); }
        public boolean contentFullscreen() { return mediaWindowFullscreen; }
        public boolean pureVideoFullscreen() {
          return mediaPanel != null && mediaPanel.isVideoMode() && mediaPanel.isFullscreen();
        }
        public boolean keyPressed(String key) {
          return holding && key.equals(pressed) || runtimeTouchKeys.containsValue(key)
              || browserTouchKeys.containsValue(key) || mrpTouchKeys.containsValue(key)
              || brickTouchKeys.containsValue(key) || portableTouchKeys.containsValue(key)
              || externalRuntimeKeys.containsValue(key);
        }
        public boolean dispatchKeys(MotionEvent event) {
          if (!isV5Handset()) return Shell.this.onTouchEvent(event);
          MotionEvent transformed = MotionEvent.obtain(event);
          transformed.transform(lcd.getMatrix());
          transformed.offsetLocation(lcd.getLeft(), lcd.getTop());
          try { return Shell.this.onTouchEvent(transformed); }
          finally { transformed.recycle(); }
        }
        public void beginEditing() { cancelHold(); if (mediaWindowFullscreen) setMediaFullscreen(false); }
        public void geometryChanged() { applyLcdGeometry(); applyGameViewport(); framelessView.invalidate(); }
        public void saveLayout() {
          String key = isV5Handset() && gameLayoutVisible
              ? gameLayoutKey() : isV5Handset()
                  ? "nokia700-virtual-layout-v2" : "frameless-layout-v1";
          getPreferences(0).edit().putString(key, framelessLayout.encode()).apply();
        }
      });
      addView(framelessView);
      setContentDescription(handset.label + " 机身，" + handset.powerHint());
    }

    @Override
    protected void onMeasure(int w, int h) {
      setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
      if (handset.isE71() && getMeasuredWidth() > 0 && getMeasuredHeight() > 0)
        scale = Math.min(getMeasuredWidth() / (float) handset.width,
            getMeasuredHeight() / (float) handset.height);
      if (lcd != null) {
        loadGameLayout(false);
        lcd.setContentRotation(lcdRotation, isV5Handset(), handset.isE71());
        lcd.measure(
            MeasureSpec.makeMeasureSpec(lcdContentWidth(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(lcdContentHeight(), MeasureSpec.EXACTLY));
      }
      if (handsetGuide != null)
        handsetGuide.measure(
            MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
      float widthScale = getWidth() / (float) handset.width;
      float heightScale = getHeight() / (float) handset.height;
      scale = Math.min(widthScale, heightScale);
      if (handset.isQd() && getWidth() > getHeight()) {
        // QD fills a wide viewport, but squarer windows must retain every physical key.
        // These calibrated outermost controls also enclose the other keys and the LCD.
        float[] pad = handset.feedbackBounds("LEFT", 0, 0);
        float[] rightKey = handset.keyBounds("9", 0, 0);
        float[] topKey = handset.keyBounds("CLEAR", 0, 0);
        float[] bottomKey = handset.keyBounds("POWER", 0, 0);
        float safeLeft = Math.min(pad[0], handset.lcdLeft);
        float safeRight = Math.max(rightKey[2], handset.lcdLeft + handset.lcdWidth);
        float safeTop = Math.min(topKey[1], handset.lcdTop);
        float safeBottom = Math.max(bottomKey[3], handset.lcdTop + handset.lcdHeight);
        float safeWidth = 2 * Math.max(handset.width / 2f - safeLeft,
            safeRight - handset.width / 2f);
        float safeHeight = 2 * Math.max(handset.height / 2f - safeTop,
            safeBottom - handset.height / 2f);
        scale = Math.min(Math.max(widthScale, heightScale),
            Math.min(getWidth() / safeWidth, getHeight() / safeHeight));
      }
      // Body, LCD, guide, and inverse touch mapping share this centered transform.
      ox = (getWidth() - handset.width * scale) / 2;
      oy = (getHeight() - handset.height * scale) / 2;
      if (handset.isFrameless()) {
        scale = 1; ox = 0; oy = 0;
      }
      lcd.layout(0, 0, lcd.getMeasuredWidth(), lcd.getMeasuredHeight());
      applyLcdGeometry();
      framelessView.setVisibility((handset.isFrameless() || isV5Handset()) ? View.VISIBLE : View.GONE);
      if (isV5Handset()) {
        ensureNokia700ControlsAttached();
        framelessView.bringToFront();
        if (overlay != null) overlay.bringToFront();
        if (handsetGuide != null) {
          handsetGuide.updateGeometry(handset, scale, ox, oy);
          handsetGuide.layout(0, 0, getWidth(), getHeight());
        }
        return;
      }
      framelessView.measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(getHeight(), MeasureSpec.EXACTLY));
      framelessView.layout(0, 0, getWidth(), getHeight());
      framelessView.bringToFront();
      if (handsetGuide != null) {
        handsetGuide.updateGeometry(handset, scale, ox, oy);
        handsetGuide.layout(0, 0, getWidth(), getHeight());
      }
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
             canvas.drawColor(Color.BLACK);
      if (handset.isFrameless()) return;
      canvas.save();
      canvas.translate(ox, oy);
      canvas.scale(scale, scale);
      Bitmap image = assets.get(handset.assetName);
      paint.setColor(Color.WHITE);
      canvas.drawBitmap(image, null, new Rect(0, 0, handset.width, handset.height), paint);
      long now = SystemClock.uptimeMillis();
      float amount =
          holding
              ? HandsetPressMotion.pressAmount(now - pressAt)
              : releaseStrength * HandsetPressMotion.releaseAmount(now - releaseAt);
      String key = holding ? pressed : released;
      if (!key.isEmpty() && amount > 0 && !(handset.wholePadFeedback(key) && physicalPadHeld(key, browserTouchKeys, browserTouchPositions))
          && !(handset.wholePadFeedback(key) && physicalPadHeld(key, runtimeTouchKeys, runtimeTouchPositions))
          && !(handset.wholePadFeedback(key) && physicalPadHeld(key, mrpTouchKeys, mrpTouchPositions))
          && !(handset.wholePadFeedback(key) && physicalPadHeld(key, brickTouchKeys, brickTouchPositions))
          && !(handset.wholePadFeedback(key) && physicalPadHeld(key, portableTouchKeys, portableTouchPositions))
          && !brickTouchKeys.containsValue(key) && !mrpTouchKeys.containsValue(key)
          && !runtimeTouchKeys.containsValue(key) && !portableTouchKeys.containsValue(key)) {
        if (handset.wholePadFeedback(key)) drawRocker(canvas, image, key, amount);
        else drawPressedKey(canvas, image, key, amount);
      }
      drawTouchReleases(canvas, image, now);
      for (Map.Entry<Integer, Long> touch : browserTouchPressTimes.entrySet()) {
        String touchKey = browserTouchKeys.get(touch.getKey());
        if (touchKey == null) continue;
        drawTouchFeedback(canvas, image, touchKey, browserTouchPositions.get(touch.getKey()),
            HandsetPressMotion.pressAmount(now - touch.getValue()));
        if (now - touch.getValue() < HandsetPressMotion.PRESS_MILLIS) postInvalidateOnAnimation();
      }
      for (Map.Entry<Integer, Long> touch : brickTouchPressTimes.entrySet()) {
        String touchKey = brickTouchKeys.get(touch.getKey());
        if (touchKey == null) continue;
        float touchAmount = HandsetPressMotion.pressAmount(now - touch.getValue());
        drawTouchFeedback(canvas, image, touchKey,
            brickTouchPositions.get(touch.getKey()), touchAmount);
        if (now - touch.getValue() < HandsetPressMotion.PRESS_MILLIS) postInvalidateOnAnimation();
      }
      for (Map.Entry<Integer, Long> touch : mrpTouchPressTimes.entrySet()) {
        String touchKey = mrpTouchKeys.get(touch.getKey());
        if (touchKey == null) continue;
        float touchAmount = HandsetPressMotion.pressAmount(now - touch.getValue());
        drawTouchFeedback(canvas, image, touchKey,
            mrpTouchPositions.get(touch.getKey()), touchAmount);
        if (now - touch.getValue() < HandsetPressMotion.PRESS_MILLIS) postInvalidateOnAnimation();
      }
      for (Map.Entry<Integer, Long> touch : portableTouchPressTimes.entrySet()) {
        String touchKey = portableTouchKeys.get(touch.getKey());
        if (touchKey == null) continue;
        drawTouchFeedback(canvas, image, touchKey, portableTouchPositions.get(touch.getKey()),
            HandsetPressMotion.pressAmount(now - touch.getValue()));
        if (now - touch.getValue() < HandsetPressMotion.PRESS_MILLIS) postInvalidateOnAnimation();
      }
      for (Map.Entry<Integer, Long> touch : runtimeTouchPressTimes.entrySet()) {
        String touchKey = runtimeTouchKeys.get(touch.getKey());
        if (touchKey == null) continue;
        drawTouchFeedback(canvas, image, touchKey, runtimeTouchPositions.get(touch.getKey()),
            HandsetPressMotion.pressAmount(now - touch.getValue()));
        if (now - touch.getValue() < HandsetPressMotion.PRESS_MILLIS) postInvalidateOnAnimation();
      }
      if ((holding && now - pressAt < HandsetPressMotion.PRESS_MILLIS)
          || (!holding && amount > 0 && !key.isEmpty())) postInvalidateOnAnimation();
      canvas.restore();
    }

    private void drawTouchFeedback(Canvas canvas, Bitmap image, String key, float[] point, float amount) {
      float[] bounds = point == null ? handset.keyBounds(key, downX, downY) : null;
      float x = point == null ? (bounds[0] + bounds[2]) / 2 : point[0];
      float y = point == null ? (bounds[1] + bounds[3]) / 2 : point[1];
      skinRenderer.drawFeedback(canvas, image, handset, key, x, y, amount);
    }

    private void drawRocker(Canvas canvas, Bitmap image, String key, float amount) {
      skinRenderer.drawFeedback(canvas, image, handset, key, downX, downY, amount);
    }

    private void drawPressedKey(Canvas canvas, Bitmap image, String key, float amount) {
      skinRenderer.drawFeedback(canvas, image, handset, key, downX, downY, amount);
    }

    String touchKeyAt(float x, float y) {
      if (isV5Handset()) {
        String physical = handset.keyAt(x, y);
        if (!physical.isEmpty() || !showVirtualKeys()) return physical;
        float[] point = LcdDisplayPolicy.contentPoint(lcdRotation,
            ox + scale * x, oy + scale * y,
            new float[] {lcd.getScaleX(), lcd.getScaleY(), lcd.getTranslationX(), lcd.getTranslationY()});
        return framelessView.virtualKeyAt(point[0] / lcdContentWidth(), point[1] / lcdContentHeight());
      }
      if (handset.isFrameless())
        return getWidth() > 0 && getHeight() > 0
            ? framelessLayout.keyAt(x / getWidth(), y / getHeight(), false) : "";
      String key = handset.keyAt(x, y);
      if (!gameLayoutId.isEmpty() && gameLayoutVisible && lcdRotation != 0
          && (isRuntimeForeground() || portableGames != null || brickGame != null || mrpGame != null)
          && isDirectionKey(key))
        return LcdDisplayPolicy.direction(key, lcdRotation);
      return key;
    }

    @Override public void invalidate() {
      super.invalidate();
      if (framelessView != null) framelessView.invalidate();
    }

    void resetFeedback() {
      cancelHold();
      released = "";
      releaseStrength = 0;
      touchReleases.clear();
      invalidate();
    }

    void beginHold(String key, float x, float y) {
      cancelHold();
      pressed = key;
      downX = x;
      downY = y;
      pressAt = SystemClock.uptimeMillis();
      holding = true;
      fired = false;
      playKeySound();
      if (key.equals("POWER")) {
        power.press(SystemClock.uptimeMillis());
        handler.postDelayed(hold, PowerButton.HOLD_MILLIS);
      } else if (key.equals("MENU")) {
        handler.postDelayed(menuHold, TaskPolicy.MENU_HOLD_MILLIS);
      } else if (key.equals("END") && handset.usesEndAsPower()) {
        power.press(SystemClock.uptimeMillis());
        handler.postDelayed(endPowerHold, PowerButton.HOLD_MILLIS);
      } else if (key.equals("END") || (handset.isN88() && key.startsWith("VOLUME_"))) {
        // Handled on release by the host, even when a guest runtime is active.
      } else if (powered && !booting && overlay == null && brickKey(key, true)) {
        brickHeld = key;
        fired = true;
      } else if (powered && !booting && overlay == null && runtimeKey(key, true)) {
        runtimeHeld = key;
        fired = true;
      } else if (powered && !booting && overlay == null && browserKey(key, true)) {
        browserHeld = key;
        fired = true;
      } else if (powered
          && !booting
          && overlay == null
          && mediaPanel != null
          && mediaPanel.handleKey(key, true)) {
        mediaHeld = key;
        fired = true;
      }
      keyHaptic(false);
      invalidate();
    }

    void cancelHold() { cancelHold(true); }

    void cancelHold(boolean releaseExternal) {
      cancelMenuNavigation();
      if (releaseExternal) {
        if (portableGames != null) portableGames.releaseKeys();
        for (String key : new java.util.LinkedHashSet<>(externalRuntimeKeys.values()))
          if (!runtimeTouchHeld(key)) runtimeKey(key, false);
        externalRuntimeKeys.clear();
        for (Map.Entry<String, String> key : externalMrpKeys.entrySet())
          mrpKey(key.getValue(), false, "physical:" + key.getKey());
        externalMrpKeys.clear();
        for (Map.Entry<String, String> key : externalBrickKeys.entrySet())
          brickKey(key.getValue(), false, "physical:" + key.getKey());
        externalBrickKeys.clear();
        for (ExternalGamepad pad : gamepads.values()) pad.reset();
        gamepads.clear();
      }
      releasePortableTouches();
      releaseRuntimeTouches();
      releaseBrowserTouches();
      releaseMrpTouches();
      releaseBrickTouches();
      if (!brickHeld.isEmpty()) {
        brickKey(brickHeld, false);
        brickHeld = "";
      }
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
      handler.removeCallbacks(endPowerHold);
      handler.removeCallbacks(menuHold);
      power.cancel();
      if (holding) {
        released = pressed;
        releaseAt = SystemClock.uptimeMillis();
        releaseStrength = Math.max(.35f, HandsetPressMotion.pressAmount(releaseAt - pressAt));
      }
      holding = false;
      pressed = "";
      holdPointer = -1;
      directionHoldGesture = false;
      invalidate();
    }

    void endHold(boolean activate) {
      String key = pressed;
      long elapsed = holding ? SystemClock.uptimeMillis() - pressAt : 0;
      boolean consumed = fired;
      boolean longMenu = key.equals("MENU") && TaskPolicy.isLongMenuPress(elapsed);
      boolean runShortMenu =
          key.equals("MENU") && TaskPolicy.shouldRunShortMenuAction(elapsed, consumed);
      cancelHold();
      if (!activate) return;
      if (longMenu) {
        if (!consumed) {
          keyHaptic(true);
          showTaskSwitcher();
        }
      } else if (key.equals("MENU")) {
        if (runShortMenu) MainActivity.this.key(key);
      } else if (!consumed) {
        MainActivity.this.key(key);
      }
    }

    void pulse(String key) {
      float[] bounds =
          handset.keyBounds(key, key.equals("MENU") ? 55 : handset.width / 2f, handset.height / 2f);
      downX = (bounds[0] + bounds[2]) / 2;
      downY = (bounds[1] + bounds[3]) / 2;
      released = key;
      releaseAt = SystemClock.uptimeMillis();
      releaseStrength = 1;
      invalidate();
    }

    private boolean physicalTouchHeld(String key, float[] bounds,
        Map<Integer, String> keys, Map<Integer, float[]> positions) {
      for (Map.Entry<Integer, String> contact : keys.entrySet()) {
        boolean sameControl = key.equals(contact.getValue());
        if (!sameControl && handset.wholePadFeedback(key)
            && handset.wholePadFeedback(contact.getValue())) {
          float[] point = positions.get(contact.getKey());
          sameControl = point != null && Arrays.equals(bounds,
              handset.feedbackBounds(contact.getValue(), point[0], point[1]));
        }
        if (!sameControl) continue;
        float[] point = positions.get(contact.getKey());
        if (point == null) continue;
        if (handset.wholePadFeedback(key)) {
          if (Arrays.equals(bounds, handset.feedbackBounds(contact.getValue(), point[0], point[1])))
            return true;
        } else if (Arrays.equals(bounds, handset.keyBounds(key, point[0], point[1]))) return true;
      }
      return false;
    }

    private boolean physicalTouchHeld(String key, float[] bounds) {
      return physicalTouchHeld(key, bounds, runtimeTouchKeys, runtimeTouchPositions)
          || physicalTouchHeld(key, bounds, browserTouchKeys, browserTouchPositions)
          || physicalTouchHeld(key, bounds, mrpTouchKeys, mrpTouchPositions)
          || physicalTouchHeld(key, bounds, brickTouchKeys, brickTouchPositions)
          || physicalTouchHeld(key, bounds, portableTouchKeys, portableTouchPositions);
    }


    private boolean physicalPadHeld(String key, Map<Integer, String> keys,
        Map<Integer, float[]> positions) {
      float[] bounds = handset.feedbackBounds(key, downX, downY);
      for (Map.Entry<Integer, String> contact : keys.entrySet()) {
        float[] at = positions.get(contact.getKey());
        if (at != null && handset.wholePadFeedback(contact.getValue())
            && Arrays.equals(bounds, handset.feedbackBounds(contact.getValue(), at[0], at[1]))) return true;
      }
      return false;
    }

    private void pulseAt(String key, float[] point, Long started) {
      float[] bounds = point == null
          ? (handset.wholePadFeedback(key) ? handset.feedbackBounds(key, downX, downY)
              : handset.keyBounds(key, downX, downY))
          : (handset.wholePadFeedback(key) ? handset.feedbackBounds(key, point[0], point[1])
              : handset.keyBounds(key, point[0], point[1]));
      if (physicalTouchHeld(key, bounds)) return;
      float[] anchor = point == null
          ? new float[] {(bounds[0] + bounds[2]) / 2, (bounds[1] + bounds[3]) / 2}
          : point.clone();
      long now = SystemClock.uptimeMillis();
      float strength = started == null ? 1
          : Math.max(.35f, HandsetPressMotion.pressAmount(now - started));
      for (Iterator<TouchRelease> iterator = touchReleases.iterator(); iterator.hasNext();) {
        TouchRelease release = iterator.next();
        if (release.key.equals(key) && Arrays.equals(release.bounds, bounds)) iterator.remove();
      }
      touchReleases.add(new TouchRelease(key, anchor, bounds, now, strength));
      invalidate();
    }

    private void drawTouchReleases(Canvas canvas, Bitmap image, long now) {
      for (Iterator<TouchRelease> iterator = touchReleases.iterator(); iterator.hasNext();) {
        TouchRelease release = iterator.next();
        float amount = release.strength * HandsetPressMotion.releaseAmount(now - release.at);
        if (amount <= 0 || physicalTouchHeld(release.key, release.bounds)) {
          iterator.remove();
          continue;
        }
        drawTouchFeedback(canvas, image, release.key, release.point, amount);
        postInvalidateOnAnimation();
      }
    }

    void flash() {
      View flash = new View(MainActivity.this);
      flash.setBackgroundColor(Color.WHITE);
      lcd.addView(flash, new FrameLayout.LayoutParams(-1, -1));
      flash.animate().alpha(0).setDuration(240).withEndAction(() -> lcd.removeView(flash)).start();
    }

    private boolean isDirectionKey(String key) {
      return "UP".equals(key) || "DOWN".equals(key) || "LEFT".equals(key)
          || "RIGHT".equals(key) || EightWayDirectionPolicy.isChord(key);
    }

    private boolean changedCap(String key, float startX, float startY, float x, float y) {
      return !key.isEmpty()
          && !Arrays.equals(handset.keyBounds(key, startX, startY), handset.keyBounds(key, x, y));
    }

    private void moveTouchContacts(MotionEvent event, Map<Integer, String> keys,
        Map<Integer, float[]> positions, Set<Integer> directionPointers,
        TouchContactAction begin, TouchContactAction release) {
      Set<Integer> pointers = new LinkedHashSet<>(keys.keySet());
      pointers.addAll(directionPointers);
      for (Integer pointer : pointers) {
        int index = event.findPointerIndex(pointer);
        boolean direction = directionPointers.contains(pointer);
        float x = index < 0 ? 0 : (event.getX(index) - ox) / scale;
        float y = index < 0 ? 0 : (event.getY(index) - oy) / scale;
        String next = index < 0 ? "" : touchKeyAt(x, y);
        if (direction && !isDirectionKey(next)) next = "";
        float[] origin = positions.get(pointer);
        if (index < 0 || !next.equals(keys.get(pointer))
            || (origin != null && changedCap(next, origin[0], origin[1], x, y))) {
          release.accept(pointer);
          if (direction && index >= 0) {
            directionPointers.add(pointer);
            if (!next.isEmpty()) begin.accept(index);
          }
        }
      }
    }

    private void dispatchHostDirection(String key) {
      if (!EightWayDirectionPolicy.isChord(key)) {
        MainActivity.this.key(key);
        return;
      }
      int split = key.indexOf('+');
      MainActivity.this.key(key.substring(0, split));
      MainActivity.this.key(key.substring(split + 1));
    }

    private void beginDirectionHold(String key, float x, float y, int pointer) {
      beginHold(key, x, y);
      holdPointer = pointer;
      directionHoldGesture = true;
      if (!fired && powered && !booting) {
        fired = true;
        if (!beginMenuNavigation("touch:" + pointer, key)) dispatchHostDirection(key);
      }
    }

    private boolean canBeginRuntimeTouch(String key) {
      return powered && !booting && overlay == null && !taskSwitcherOpen
          && isRuntimeForeground() && !key.isEmpty() && !"MENU".equals(key)
          && !"POWER".equals(key) && !"END".equals(key)
          && (nativeKey(key) >= 0 || EightWayDirectionPolicy.isChord(key));
    }

    private boolean runtimeTouchHeld(String key) {
      for (String held : runtimeTouchKeys.values()) {
        if (held.equals(key)) return true;
        int split = held.indexOf('+');
        if (split > 0 && (held.substring(0, split).equals(key)
            || held.substring(split + 1).equals(key))) return true;
      }
      return false;
    }

    // Two physical pads can share one axis, e.g. LEFT and UP+LEFT held together.
    private boolean dispatchRuntimeContact(String key, boolean down) {
      if (EightWayDirectionPolicy.isChord(key)) {
        int split = key.indexOf('+');
        boolean vertical = dispatchRuntimeContact(key.substring(0, split), down);
        boolean horizontal = dispatchRuntimeContact(key.substring(split + 1), down);
        return vertical || horizontal;
      }
      return runtimeTouchHeld(key) || externalRuntimeKeys.containsValue(key) || runtimeKey(key, down);
    }

    private void beginRuntimeTouch(MotionEvent event, int index) {
      float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
      String key = touchKeyAt(x, y);
      int pointer = event.getPointerId(index);
      if (!canBeginRuntimeTouch(key) || runtimeTouchKeys.containsKey(pointer)) return;
      if (!dispatchRuntimeContact(key, true)) return;
      runtimeTouchKeys.put(pointer, key);
      if (isDirectionKey(key)) runtimeDirectionPointers.add(pointer);
      runtimeTouchPositions.put(pointer, new float[] {x, y});
      runtimeTouchPressTimes.put(pointer, SystemClock.uptimeMillis());
      playKeySound(); keyHaptic(false); invalidate();
    }

    private void releaseRuntimeTouch(int pointer) {
      runtimeDirectionPointers.remove(pointer);
      String key = runtimeTouchKeys.remove(pointer);
      Long started = runtimeTouchPressTimes.remove(pointer);
      float[] point = runtimeTouchPositions.remove(pointer);
      if (key == null) return;
      dispatchRuntimeContact(key, false);
      pulseAt(key, point, started);
    }

    private void releaseRuntimeTouches() {
      for (Integer pointer : new ArrayList<>(runtimeTouchKeys.keySet())) releaseRuntimeTouch(pointer);
      runtimeDirectionPointers.clear();
      runtimeTouchGesture = false;
      runtimeEscapePointer = -1;
    }

    private boolean handleRuntimeTouch(MotionEvent event) {
      int action = event.getActionMasked();
      if (runtimeEscapePointer >= 0) {
        int index = event.findPointerIndex(runtimeEscapePointer);
        if (action == MotionEvent.ACTION_CANCEL || index < 0) cancelHold();
        else if (action == MotionEvent.ACTION_MOVE
            && !pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
                (event.getY(index) - oy) / scale))) cancelHold();
        else if ((action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP)
            && event.getPointerId(event.getActionIndex()) == runtimeEscapePointer) {
          boolean valid = pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
              (event.getY(index) - oy) / scale));
          endHold(valid);
        }
        return true;
      }
      if (action == MotionEvent.ACTION_POINTER_DOWN) {
        int index = event.getActionIndex();
        float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
        String key = touchKeyAt(x, y);
        if ("MENU".equals(key) || "POWER".equals(key) || "END".equals(key)) {
          int pointer = event.getPointerId(index);
          cancelHold(); beginHold(key, x, y);
          runtimeTouchGesture = true; runtimeEscapePointer = pointer;
        } else beginRuntimeTouch(event, index);
      } else if (action == MotionEvent.ACTION_MOVE) {
        moveTouchContacts(event, runtimeTouchKeys, runtimeTouchPositions, runtimeDirectionPointers,
            index -> beginRuntimeTouch(event, index), this::releaseRuntimeTouch);
      } else if (action == MotionEvent.ACTION_POINTER_UP) {
        releaseRuntimeTouch(event.getPointerId(event.getActionIndex()));
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        releaseRuntimeTouches();
        if (action == MotionEvent.ACTION_UP) performClick();
      }
      return true;
    }

    private boolean canBeginBrowserTouch(String key) {
      if (!(powered && !booting && overlay == null && !taskSwitcherOpen
          && (browser != null || flashPlayer != null)
          && !"MENU".equals(key) && !"POWER".equals(key) && !"END".equals(key))) return false;
      if (!EightWayDirectionPolicy.isChord(key))
        return browser != null ? browser.hasHandsetMapping(key) : flashPlayer.hasHandsetMapping(key);
      int split = key.indexOf('+');
      String vertical = key.substring(0, split), horizontal = key.substring(split + 1);
      return (browser != null ? browser.hasHandsetMapping(vertical) && browser.hasHandsetMapping(horizontal)
          : flashPlayer.hasHandsetMapping(vertical) && flashPlayer.hasHandsetMapping(horizontal));
    }

    private boolean browserComponentHeld(String component, int exceptPointer) {
      for (Map.Entry<Integer, String> contact : browserTouchKeys.entrySet()) {
        if (contact.getKey() == exceptPointer) continue;
        String held = contact.getValue();
        if (component.equals(held) || (EightWayDirectionPolicy.isChord(held)
            && (held.startsWith(component + "+") || held.endsWith("+" + component)))) return true;
      }
      return false;
    }

    private boolean dispatchBrowserContact(String key, boolean down, int pointer) {
      String[] components = EightWayDirectionPolicy.isChord(key)
          ? key.split("\\+") : new String[] {key};
      boolean ok = true;
      for (String component : components) {
        if (down ? !browserComponentHeld(component, pointer)
            : !browserComponentHeld(component, pointer)) {
          boolean sent = browser != null ? browser.dispatchHandsetKey(component, down)
              : flashPlayer != null && flashPlayer.dispatchHandsetKey(component, down);
          ok &= sent;
          if (!sent && down) break;
        }
      }
      return ok;
    }

    private void beginBrowserTouch(MotionEvent event, int index) {
      float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
      String key = touchKeyAt(x, y);
      int pointer = event.getPointerId(index);
      if (!canBeginBrowserTouch(key) || browserTouchKeys.containsKey(pointer)) return;
      if (!dispatchBrowserContact(key, true, pointer)) return;
      browserTouchKeys.put(pointer, key);
      if (isDirectionKey(key)) browserDirectionPointers.add(pointer);
      browserTouchPositions.put(pointer, new float[] {x, y});
      browserTouchPressTimes.put(pointer, SystemClock.uptimeMillis());
      playKeySound(); keyHaptic(false); invalidate();
    }

    private void releaseBrowserTouch(int pointerId) {
      browserDirectionPointers.remove(pointerId);
      String key = browserTouchKeys.remove(pointerId);
      float[] point = browserTouchPositions.remove(pointerId);
      if (key == null) return;
      Long started = browserTouchPressTimes.remove(pointerId);
      dispatchBrowserContact(key, false, pointerId);
      pulseAt(key, point, started);
    }

    private void releaseBrowserTouches() {
      for (Integer pointer : new ArrayList<>(browserTouchKeys.keySet())) releaseBrowserTouch(pointer);
      browserDirectionPointers.clear();
      browserTouchGesture = false;
      browserEscapePointer = -1;
    }

    private boolean handleBrowserTouch(MotionEvent event) {
      if (browserEscapePointer >= 0) {
        int pointer = browserEscapePointer;
        int index = event.findPointerIndex(pointer);
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL || index < 0) cancelHold();
        else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
            && !pressed.equals(touchKeyAt((event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale)))
          cancelHold();
        else if ((event.getActionMasked() == MotionEvent.ACTION_POINTER_UP || event.getActionMasked() == MotionEvent.ACTION_UP)
            && event.getPointerId(event.getActionIndex()) == pointer) {
          boolean valid = pressed.equals(touchKeyAt((event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale));
          endHold(valid);
        }
        return true;
      }
      if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
        int index = event.getActionIndex();
        float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
        String key = touchKeyAt(x, y);
        if ("MENU".equals(key) || "POWER".equals(key) || "END".equals(key)) {
          int pointer = event.getPointerId(index);
          // Handset escape keys can always interrupt a browser chord.
          cancelHold(); beginHold(key, x, y);
          browserTouchGesture = true; browserEscapePointer = pointer;
          return true;
        }
      }
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_POINTER_DOWN:
          beginBrowserTouch(event, event.getActionIndex()); break;
        case MotionEvent.ACTION_MOVE:
          moveTouchContacts(event, browserTouchKeys, browserTouchPositions, browserDirectionPointers,
              index -> beginBrowserTouch(event, index), this::releaseBrowserTouch);
          break;
        case MotionEvent.ACTION_POINTER_UP:
          releaseBrowserTouch(event.getPointerId(event.getActionIndex())); break;
        case MotionEvent.ACTION_UP:
          releaseBrowserTouches(); performClick(); break;
        case MotionEvent.ACTION_CANCEL:
          releaseBrowserTouches(); break;
        default: break;
      }
      return true;
    }

    private boolean canBeginBrickTouch(String key) {
      return powered && !booting && overlay == null && !taskSwitcherOpen && brickGame != null
          && !"POWER".equals(key) && (brickKeyCode(key) != KeyEvent.KEYCODE_UNKNOWN
              || EightWayDirectionPolicy.isChord(key));
    }

    private void beginBrickTouch(MotionEvent event, int index) {
      String key = touchKeyAt((event.getX(index) - ox) / scale,
          (event.getY(index) - oy) / scale);
      int pointer = event.getPointerId(index);
      if (!canBeginBrickTouch(key) || brickTouchKeys.containsKey(pointer)) return;
      if (!brickKey(key, true, "touch:" + pointer)) return;
      brickTouchKeys.put(pointer, key);
      if (isDirectionKey(key)) brickDirectionPointers.add(pointer);
      brickTouchPositions.put(pointer, new float[] {
          (event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale});
      brickTouchPressTimes.put(pointer, SystemClock.uptimeMillis());
      playKeySound(); keyHaptic(false); invalidate();
    }

    private void releaseBrickTouch(int pointer) {
      brickDirectionPointers.remove(pointer);
      String key = brickTouchKeys.remove(pointer);
      float[] point = brickTouchPositions.remove(pointer);
      Long started = brickTouchPressTimes.remove(pointer);
      if (key == null) return;
      brickKey(key, false, "touch:" + pointer);
      pulseAt(key, point, started);
    }

    private void releaseBrickTouches() {
      for (Integer pointer : new ArrayList<>(brickTouchKeys.keySet())) releaseBrickTouch(pointer);
      brickDirectionPointers.clear();
      brickTouchGesture = false;
      brickEscapePointer = -1;
    }

    private boolean handleBrickTouch(MotionEvent event) {
      int action = event.getActionMasked();
      if (brickEscapePointer >= 0) {
        int index = event.findPointerIndex(brickEscapePointer);
        if (action == MotionEvent.ACTION_CANCEL || index < 0) cancelHold();
        else if (action == MotionEvent.ACTION_MOVE
            && !pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
                (event.getY(index) - oy) / scale))) cancelHold();
        else if ((action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP)
            && event.getPointerId(event.getActionIndex()) == brickEscapePointer) {
          boolean valid = pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
              (event.getY(index) - oy) / scale));
          endHold(valid);
        }
        return true;
      }
      if (action == MotionEvent.ACTION_POINTER_DOWN) {
        int index = event.getActionIndex();
        float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
        String key = touchKeyAt(x, y);
        if ("MENU".equals(key) || "POWER".equals(key)) {
          int pointer = event.getPointerId(index);
          cancelHold(); beginHold(key, x, y);
          brickTouchGesture = true; brickEscapePointer = pointer;
          return true;
        }
        if (canBeginBrickTouch(key)) beginBrickTouch(event, index);
        else if (!key.isEmpty()) MainActivity.this.key(key);
      } else if (action == MotionEvent.ACTION_MOVE) {
        moveTouchContacts(event, brickTouchKeys, brickTouchPositions, brickDirectionPointers,
            index -> beginBrickTouch(event, index), this::releaseBrickTouch);
      } else if (action == MotionEvent.ACTION_POINTER_UP) {
        releaseBrickTouch(event.getPointerId(event.getActionIndex()));
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        releaseBrickTouches();
        if (action == MotionEvent.ACTION_UP) performClick();
      }
      return true;
    }

    private boolean canBeginPortableTouch(String key) {
      return powered && resumed && !booting && overlay == null && !taskSwitcherOpen
          && portableGames != null && canHoldPortableDirection(key);
    }

    private boolean canHoldPortableDirection(String key) {
      if (!EightWayDirectionPolicy.isChord(key)) return portableGames.canHoldKey(key);
      for (String part : key.split("\\+"))
        if (!portableGames.canHoldKey(part)) return false;
      return true;
    }

    private void beginPortableTouch(MotionEvent event, int index) {
      String key = touchKeyAt((event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale);
      int pointer = event.getPointerId(index);
      if (!canBeginPortableTouch(key) || portableTouchKeys.containsKey(pointer)) return;
      if (!portableKey(key, true, "portable-touch:" + pointer)) return;
      portableTouchKeys.put(pointer, key);
      if (isDirectionKey(key)) portableDirectionPointers.add(pointer);
      portableTouchPositions.put(pointer, new float[] {(event.getX(index) - ox) / scale,
          (event.getY(index) - oy) / scale});
      portableTouchPressTimes.put(pointer, SystemClock.uptimeMillis());
      playKeySound(); keyHaptic(false); invalidate();
    }

    private void releasePortableTouch(int pointer) {
      portableDirectionPointers.remove(pointer);
      String key = portableTouchKeys.remove(pointer);
      float[] point = portableTouchPositions.remove(pointer);
      Long started = portableTouchPressTimes.remove(pointer);
      if (key == null) return;
      portableKey(key, false, "portable-touch:" + pointer);
      pulseAt(key, point, started);
    }

    private void releasePortableTouches() {
      for (Integer pointer : new ArrayList<>(portableTouchKeys.keySet())) releasePortableTouch(pointer);
      portableDirectionPointers.clear(); portableTouchGesture = false;
    }

    private boolean handlePortableTouch(MotionEvent event) {
      int action = event.getActionMasked();
      if (action == MotionEvent.ACTION_POINTER_DOWN) {
        int index = event.getActionIndex();
        String key = touchKeyAt((event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale);
        if (canBeginPortableTouch(key)) beginPortableTouch(event, index);
        else if (!key.isEmpty()) MainActivity.this.key(key);
      } else if (action == MotionEvent.ACTION_MOVE) {
        moveTouchContacts(event, portableTouchKeys, portableTouchPositions, portableDirectionPointers,
            index -> beginPortableTouch(event, index), this::releasePortableTouch);
      } else if (action == MotionEvent.ACTION_POINTER_UP) {
        releasePortableTouch(event.getPointerId(event.getActionIndex()));
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        releasePortableTouches();
        if (action == MotionEvent.ACTION_UP) performClick();
      }
      return true;
    }

    private boolean canBeginMrpTouch(String key) {
      return powered && !booting && overlay == null && !taskSwitcherOpen && mrpGame != null
          && !"POWER".equals(key) && !"MENU".equals(key) && !"END".equals(key)
          && (mrpKeyCode(key) != KeyEvent.KEYCODE_UNKNOWN || EightWayDirectionPolicy.isChord(key));
    }

    private void beginMrpTouch(MotionEvent event, int index) {
      String key = touchKeyAt((event.getX(index) - ox) / scale,
          (event.getY(index) - oy) / scale);
      int pointer = event.getPointerId(index);
      if (!canBeginMrpTouch(key) || mrpTouchKeys.containsKey(pointer)) return;
      if (!mrpKey(key, true, "mrp-touch:" + pointer)) return;
      mrpTouchKeys.put(pointer, key);
      if (isDirectionKey(key)) mrpDirectionPointers.add(pointer);
      mrpTouchPositions.put(pointer, new float[] {
          (event.getX(index) - ox) / scale, (event.getY(index) - oy) / scale});
      mrpTouchPressTimes.put(pointer, SystemClock.uptimeMillis());
      playKeySound(); keyHaptic(false); invalidate();
    }

    private void releaseMrpTouch(int pointer) {
      mrpDirectionPointers.remove(pointer);
      String key = mrpTouchKeys.remove(pointer);
      float[] point = mrpTouchPositions.remove(pointer);
      Long started = mrpTouchPressTimes.remove(pointer);
      if (key == null) return;
      mrpKey(key, false, "mrp-touch:" + pointer);
      pulseAt(key, point, started);
    }

    private void releaseMrpTouches() {
      for (Integer pointer : new ArrayList<>(mrpTouchKeys.keySet())) releaseMrpTouch(pointer);
      mrpDirectionPointers.clear();
      mrpTouchGesture = false;
      mrpEscapePointer = -1;
    }

    private boolean handleMrpTouch(MotionEvent event) {
      int action = event.getActionMasked();
      if (mrpEscapePointer >= 0) {
        int index = event.findPointerIndex(mrpEscapePointer);
        if (action == MotionEvent.ACTION_CANCEL || index < 0) cancelHold();
        else if (action == MotionEvent.ACTION_MOVE
            && !pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
                (event.getY(index) - oy) / scale))) cancelHold();
        else if ((action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP)
            && event.getPointerId(event.getActionIndex()) == mrpEscapePointer) {
          boolean valid = pressed.equals(touchKeyAt((event.getX(index) - ox) / scale,
              (event.getY(index) - oy) / scale));
          endHold(valid);
        }
        return true;
      }
      if (action == MotionEvent.ACTION_POINTER_DOWN) {
        int index = event.getActionIndex();
        float x = (event.getX(index) - ox) / scale, y = (event.getY(index) - oy) / scale;
        String key = touchKeyAt(x, y);
        if ("MENU".equals(key) || "POWER".equals(key)) {
          int pointer = event.getPointerId(index);
          cancelHold(); beginHold(key, x, y);
          mrpTouchGesture = true; mrpEscapePointer = pointer;
          return true;
        }
        if (canBeginMrpTouch(key)) beginMrpTouch(event, index);
        else if (!key.isEmpty()) MainActivity.this.key(key);
      } else if (action == MotionEvent.ACTION_MOVE) {
        moveTouchContacts(event, mrpTouchKeys, mrpTouchPositions, mrpDirectionPointers,
            index -> beginMrpTouch(event, index), this::releaseMrpTouch);
      } else if (action == MotionEvent.ACTION_POINTER_UP) {
        releaseMrpTouch(event.getPointerId(event.getActionIndex()));
      } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        releaseMrpTouches();
        if (action == MotionEvent.ACTION_UP) performClick();
      }
      return true;
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
      float x = (e.getX() - ox) / scale, y = (e.getY() - oy) / scale;
      if (portableTouchGesture) return handlePortableTouch(e);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canBeginPortableTouch(touchKeyAt(x, y))) {
        cancelHold(false); portableTouchGesture = true; beginPortableTouch(e, 0); return true;
      }
      if (runtimeTouchGesture) return handleRuntimeTouch(e);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canBeginRuntimeTouch(touchKeyAt(x, y))) {
        cancelHold(false); runtimeTouchGesture = true; beginRuntimeTouch(e, 0); return true;
      }
      if (mrpTouchGesture) return handleMrpTouch(e);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canBeginMrpTouch(touchKeyAt(x, y))) {
        cancelHold(false); mrpTouchGesture = true; beginMrpTouch(e, 0); return true;
      }
      if (brickTouchGesture) return handleBrickTouch(e);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canBeginBrickTouch(touchKeyAt(x, y))) {
        cancelHold(false); brickTouchGesture = true; beginBrickTouch(e, 0); return true;
      }
      if (browserTouchGesture) return handleBrowserTouch(e);
      if (e.getActionMasked() == MotionEvent.ACTION_DOWN && canBeginBrowserTouch(touchKeyAt(x, y))) {
        cancelHold(false); browserTouchGesture = true; beginBrowserTouch(e, 0); return true;
      }
      int index = e.findPointerIndex(holdPointer);
      if (index >= 0) {
        x = (e.getX(index) - ox) / scale;
        y = (e.getY(index) - oy) / scale;
      }
      switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          String key = touchKeyAt(x, y);
          if (key.isEmpty()) return false;
          if (isDirectionKey(key)) beginDirectionHold(key, x, y, e.getPointerId(0));
          else {
            beginHold(key, x, y);
            holdPointer = e.getPointerId(0);
          }
          return true;
        case MotionEvent.ACTION_MOVE:
          if (index < 0) cancelHold();
          else if (directionHoldGesture) {
            String next = touchKeyAt(x, y);
            if (!isDirectionKey(next)) next = "";
            if (!next.equals(pressed) || changedCap(next, downX, downY, x, y)) {
              int pointer = holdPointer;
              cancelHold();
              if (!next.isEmpty()) beginDirectionHold(next, x, y, pointer);
              else {
                holdPointer = pointer;
                directionHoldGesture = true;
              }
            }
          } else if (holding && (!pressed.equals(touchKeyAt(x, y))
              || changedCap(pressed, downX, downY, x, y))) cancelHold();
          return true;
        case MotionEvent.ACTION_POINTER_UP:
          if (e.getPointerId(e.getActionIndex()) != holdPointer)
            return holding || directionHoldGesture;
          // The captured finger can finish while another finger is still down.
        case MotionEvent.ACTION_UP:
          boolean valid = index >= 0 && holding && pressed.equals(touchKeyAt(x, y))
              && !changedCap(pressed, downX, downY, x, y);
          endHold(valid);
          performClick();
          return true;
        case MotionEvent.ACTION_CANCEL:
          cancelHold();
          return true;
        default:
          return holding || directionHoldGesture;
      }
    }

    @Override
    public boolean performClick() {
      super.performClick();
      return true;
    }
  }

  private RectF keyBounds(String key, float x, float y) {
    float[] bounds = handset.keyBounds(key, x, y);
    return new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
  }
}
