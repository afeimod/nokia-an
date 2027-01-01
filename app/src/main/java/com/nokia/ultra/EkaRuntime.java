package com.nokia.ultra;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.util.Log;
import com.github.eka2l1.emu.Emulator;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Owns first-run setup and the small, synchronous EKA2L1 API used by the Nokia shell.
 *
 * <p>Call {@link #prepare(Progress)} on a background executor before creating a native rendering
 * surface. It installs the bundled Nokia 5320 / RM-409 and N-Gage QD / RH-29 firmware into the
 * private {@code files/eka/data} directory, then selects the requested firmware identity. Both
 * devices use upstream's shared C:/D:/E: roots and device-specific ROM/Z:. Existing user files
 * are never replaced.
 *
 * <p>After preparation, use {@link #apps()}, {@link #launch(App)}, {@link #driveRoots()}, and
 * {@link #install(File)} from a worker thread. JNI application enumeration returns alternating
 * decimal UID and caption strings. ROM registrations are identified by the UID stored in Symbian
 * registration-resource headers on Z:, with current C:/D:/E: registrations taking precedence over
 * same-UID ROM copies.
 */
public final class EkaRuntime {
  private static final String TAG = "EkaRuntime";
  private static final String ASSET_PRESET = "presets/nokia-5320.zip.";
  private static final int ASSET_5320_PARTS = 5;
  private static final String ASSET_700_PRESET = "presets/nokia-700.zip.";
  private static final int ASSET_700_PARTS = 4;
  private static final String ASSET_E72I_ROM = "presets/e72i/E72I.ROM.";
  private static final int ASSET_E72I_ROM_PARTS = 2;
  private static final String ASSET_E72I_RPKG = "presets/e72i/E72I.RPKG.";
  private static final int ASSET_E72I_RPKG_PARTS = 4;
  private static final String ASSET_CONTENT = "eka-content";
  private static final String CONFIG_NAME = "config.yml";
  private static final String READY_NAME = ".eka-ready";
  private static final String OBSERVED_NAME = ".eka-installed-uids";
  private static final String CHINESE_LANGUAGE_MARKER = ".zh-cn-v1";
  private static final long MIN_FIRST_RUN_BYTES = 400L * 1024L * 1024L;
  private static final long MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L;
  private static final long MAX_ENTRY_BYTES = 256L * 1024L * 1024L;
  private static final int MAX_ARCHIVE_ENTRIES = 30000;
  private static final Charset UTF8 = Charset.forName("UTF-8");

  /** Receives setup stages from the same background thread that calls prepare(). */
  public interface Progress {
    void onProgress(String stage, int completed, int total);
  }

  /** Installed Symbian application identity. UID keeps the native 32-bit bit pattern. */
  public static final class App {
    public final int uid;
    public final String title;
    public final boolean system;

    private App(int uid, String title, boolean system) {
      this.uid = uid;
      this.title = title;
      this.system = system;
    }

    public long unsignedUid() {
      return uid & 0xffffffffL;
    }

    public String uidHex() {
      return String.format(Locale.ROOT, "%08X", unsignedUid());
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /** A filesystem root that exists inside the emulated data tree. */
  public static final class Drive {
    public final char letter;
    public final File root;
    public final String label;

    private Drive(char letter, File root, String label) {
      this.letter = letter;
      this.root = root;
      this.label = label;
    }

    @Override
    public String toString() {
      return label;
    }
  }

  /**
   * Returns the persistent JL-Mod installed MIDlet icon file, or {@code null} when the installed
   * application has no usable extracted icon. This method only checks the file; decode it on a
   * worker thread in the caller so installed-JAR image decoding never blocks the UI thread.
   */
  public static File javaMidletIconFile(File installedAppDir) {
    if (installedAppDir == null || !installedAppDir.isDirectory()) return null;
    try {
      File appDir = installedAppDir.getCanonicalFile();
      File icon = new File(appDir, "icon.png").getCanonicalFile();
      if (!appDir.equals(icon.getParentFile()) || !icon.isFile() || icon.length() <= 0) return null;
      return icon;
    } catch (IOException ignored) {
      return null;
    }
  }

  public enum Profile {
    NOKIA_5320("rm-409", "Nokia 5320", false, 240, 320),
    NGAGE_QD("rh-29", "N-Gage QD", false, 176, 208),
    NOKIA_700("rm-670", "Nokia 700 V5", true, 360, 640),
    NOKIA_E72I("rm-530", "Nokia E72i · 用户固件", true, 320, 240);
    public final String firmwareCode;
    public final String title;
    public final boolean isolatedDrives;
    private final int screenWidth, screenHeight;
    Profile(String firmwareCode, String title, boolean isolatedDrives, int width, int height) {
      screenWidth = width;
      screenHeight = height;
      this.firmwareCode = firmwareCode;
      this.title = title;
      this.isolatedDrives = isolatedDrives;
    }

    // These firmwares commonly present software-rendered bitmaps or direct screen writes.
    boolean supportsBitmapReconstruction() {
      return this == NOKIA_5320 || this == NOKIA_E72I || this == NGAGE_QD;
    }

    // The legacy launcher derives its render factor from the fitted producer viewport.
    // Its mode list only enumerates supported modes. Host rotation never selects a guest mode.
    int[] defaultBufferSize(int scale) {
      if (scale < 1 || scale > 8) throw new IllegalArgumentException("Invalid render scale");
      return new int[] {screenWidth * scale, screenHeight * scale};
    }
  }

  private final Context context;
  private final AssetManager assets;
  private final File root;
  private final Profile profile;
  private boolean prepared;
  private boolean nativeScaleAccepted;
  private final InstalledAppsRefresh installedAppsRefresh = new InstalledAppsRefresh();
  private List<String> qdAppsSnapshot;

  /** Uses the app-private directory {@code Context.getFilesDir()/eka}. */
  public EkaRuntime(Context context) {
    this(context, Profile.NOKIA_5320);
  }

  /** Profiles share one native core root and upstream C:/D:/E:, with firmware-specific ROM/Z:. */
  public EkaRuntime(Context context, Profile profile) {
    if (context == null || profile == null) throw new IllegalArgumentException("context and profile are required");
    this.context = context.getApplicationContext();
    this.assets = this.context.getAssets();
    this.root = new File(this.context.getFilesDir(), "eka");
    this.profile = profile;
  }

  public Profile getProfile() { return profile; }

  /** Upstream drive root: shared C:/D:/E: and firmware-specific Z:. */
  public File driveRoot(char letter) {
    char drive = Character.toLowerCase(letter);
    if (drive != 'c' && drive != 'd' && drive != 'e' && drive != 'z')
      throw new IllegalArgumentException("Unsupported device drive");
    String path = drive == 'z' ? "z/" + profile.firmwareCode
        : (profile.isolatedDrives ? profile.firmwareCode + "/" : "") + drive;
    return new File(root, "data/drives/" + path);
  }

  public File packageRegistryDirectory() { return new File(driveRoot('c'), "sys/install/sisregistry"); }

  public synchronized SisPackageRegistry.Plan inspectPackageOwnership(int uid, String[] packages)
      throws IOException {
    requireInitialized();
    return SisPackageRegistry.inspectDrives(driveRoot('c').getParentFile(), uid, packages);
  }

  /**
   * Removes one verified installed application/package on the serialized runtime worker. The
   * caller must first confirm that no guest game is running. Uses only pinned JNI methods and a
   * preflighted Java completion for files/registrations older native cores leave behind.
   * Returns all removed application UIDs for clearing launcher icons and shortcuts.
   */
  public synchronized Set<Long> uninstallApp(int appUid) throws IOException {
    requireInitialized();
    refreshInstalledAppsWhenIdle(true);
    SisPackageRegistry.Plan plan = SisPackageRegistry.inspectRemovalDrives(
        driveRoot('c').getParentFile(), appUid, Emulator.getPackages());
    installedAppsRefresh.installationAttempted();
    Throwable removalFailure = null;
    try {
      for (SisPackageRegistry.Package installed : plan.packages)
        Emulator.uninstallPackage(installed.uid, installed.index);
      plan.completeRemoval(Emulator.getPackages());
      Set<Long> observed = readObservedUids();
      observed.removeAll(plan.ownedAppUids);
      writeObservedUids(observed);
    } catch (IOException | RuntimeException | LinkageError error) {
      removalFailure = error;
      throw error;
    } finally {
      try {
        // Native is void and may have partly changed files even when Java verification fails.
        // A failed reset leaves InstalledAppsRefresh pending so the next idle retry can recover.
        refreshInstalledAppsWhenIdle(true);
      } catch (IOException | RuntimeException | LinkageError error) {
        if (removalFailure != null) removalFailure.addSuppressed(error);
        else throw error;
      }
    }
    // Do not trust the old Apparc snapshot. Re-enumeration happens only after a successful reset.
    for (App remaining : apps()) {
      if (plan.ownedAppUids.contains(remaining.unsignedUid()))
        throw new IOException("应用注册图标仍在，未确认卸载完成：" + remaining.title);
    }
    return plan.ownedAppUids;
  }

  /** Returns the emulator root; it is {@code files/eka}. */
  public File getRoot() {
    return root;
  }

  /**
   * Performs safe first-run setup and initializes the EKA core. This method is synchronous by
   * design; callers must run it on their background executor. A successful return means the native
   * core is initialized and first-run readiness is committed.
   *
   * @throws IOException when extraction, staging, config setup, or readiness commit fails
   * @throws IllegalStateException when the native core cannot initialize
   */
  public synchronized void prepare(Progress progress) throws IOException {
    if (prepared && Emulator.isInitialized()) {
      Emulator.selectFirmware(profile.firmwareCode);
      return;
    }
    ensureDirectory(root);
    final File transaction = new File(root, ".eka-setup-" + UUID.randomUUID().toString());
    ensureDirectory(transaction);
    try {
      String setupTitle = profile == Profile.NOKIA_700 ? "检查诺基亚 700 固件数据"
          : profile == Profile.NOKIA_E72I ? "准备 E72i EKA 固件数据" : "检查诺基亚 5320 数据";
      progress(progress, setupTitle, 0, 4);
      installPresetIfNeeded(transaction, progress);
      // The V5 edition carries only the RM-670 device tree. Other editions retain the paired
      // QD ROM, and the standard 5320 edition also carries its N-Gage 2 client closure.
      if (profile != Profile.NOKIA_700) {
        try (InputStream qd = assets.open("presets/ngage-qd.zip")) {
          EkaFirmwareStore.installQd(root, qd);
        }
      }
      if (profile == Profile.NOKIA_5320) {
        try (InputStream client = assets.open("presets/ngage2-client.zip")) {
          EkaFirmwareStore.repairNgage2Client(root, client);
        }
      }
      progress(progress, "准备 EKA 资源", 2, 4);
      stageAssets(ASSET_CONTENT, root);
      writeDefaultConfigIfMissing();
      ensureDriveDirectories();
      // Upgrade an already imported E72i before the core opens its fonts/registries.
      if (profile == Profile.NOKIA_E72I
          && new File(driveRoot('z'), "resource/bootdata/languages.txt").isFile())
        installE72iDefaults();
      progress(progress, "启动 EKA 内核", 3, 4);
      if (!Emulator.isInitialized()) {
        prepareFirmwareLanguages(root);
        Emulator.initialize(context, root.getAbsolutePath());
      }
      if (!Emulator.isInitialized()) throw new IllegalStateException("EKA 内核没有进入就绪状态");
      ensureE72iDeviceInstalled();
      if (profile == Profile.NOKIA_E72I) installE72iDefaults();
      Emulator.selectFirmware(profile.firmwareCode);
      writeReadyMarker();
      if (profile == Profile.NGAGE_QD) qdAppsSnapshot = currentQdAppsSnapshot();
      prepared = true;
      progress(progress, profile.title + " 已就绪", 4, 4);
    } catch (IOException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new IllegalStateException("准备 " + profile.title + " 运行环境失败：" + message(e), e);
    } finally {
      if (!deleteOwnedTree(transaction)) throw new IOException("无法清理本次 EKA 初始化临时目录：" + transaction);
    }
  }

  /** Explicit idempotent core check for code that already called prepare(). */
  public synchronized void initialize() {
    if (!prepared || !new File(root, READY_NAME).isFile())
      throw new IllegalStateException("请先在后台调用 prepare() 完成首次初始化");
    if (!Emulator.isInitialized()) Emulator.initialize(context, root.getAbsolutePath());
    if (!Emulator.isInitialized()) throw new IllegalStateException("EKA 内核尚未初始化");
    Emulator.selectFirmware(profile.firmwareCode);
  }

  /**
   * Requests an immediate, guest-relative 1x..8x native render scale for the live EKA session.
   * The value is applied by EKA's native presentation path; it does not change the guest screen
   * mode, logical input geometry, or retained session lifetime. Returns false when
   * the core is not prepared or the loaded native library lacks the scale API.
   */
  public synchronized boolean setRenderScale(int scale) {
    nativeScaleAccepted = scale >= 1 && scale <= 8 && prepared && Emulator.isInitialized()
        && Emulator.setRenderScale(scale);
    return nativeScaleAccepted;
  }

  synchronized boolean usesNativeRenderScale() {
    return nativeScaleAccepted;
  }

  /**
   * Current guest-mode render-buffer size in native pixels (logical screen mode * render scale),
   * or null until EKA has produced a screen frame / when running an older native library.
   */
  public synchronized int[] getRenderBufferSize() {
    if (!prepared || !Emulator.isInitialized()) return null;
    int[] size = Emulator.getRenderBufferSize();
    return size != null && size.length == 2 && size[0] > 0 && size[1] > 0 ? size : null;
  }

  /**
   * Refreshes a registry changed by this instance's SIS installer, only when the caller confirms
   * that no Symbian or Java game is running. Call on the serialized runtime worker before apps().
   *
   * <p>The pinned JNI has no standalone registry rescan. Its session reset rebuilds guest servers
   * and launcher server references; the next getApps() initializes/scans the new app-list server.
   * This is performed once per installation attempt or detected QD registration change, never on
   * an unchanged ordinary resume/list reload.
   * Returns false when no refresh is pending or the runtime is busy; a failed native reset throws
   * and leaves the refresh pending. prepare() is not required again after a successful reset.
   */
  public synchronized boolean refreshInstalledAppsWhenIdle(boolean runtimeIdle) throws IOException {
    requireInitialized();
    List<String> snapshot = profile == Profile.NGAGE_QD ? currentQdAppsSnapshot() : null;
    if (snapshot != null && !snapshot.equals(qdAppsSnapshot)) installedAppsRefresh.installationAttempted();
    if (installedAppsRefresh.refreshWhenIdle(runtimeIdle, Emulator::closeSessionNative)) {
      if (snapshot != null) qdAppsSnapshot = snapshot;
      return true;
    }
    if (runtimeIdle && installedAppsRefresh.isPending()) throw new IOException("EKA 无法刷新安装后的应用注册表");
    return false;
  }

  /** Metadata-only QD change probe for a serialized worker; never resets a running guest. */
  public synchronized boolean installedAppsChangedOnDisk() throws IOException {
    requireInitialized();
    return profile == Profile.NGAGE_QD && !currentQdAppsSnapshot().equals(qdAppsSnapshot);
  }

  private List<String> currentQdAppsSnapshot() throws IOException {
    return qdRegistrationSnapshot(driveRoot('c'), driveRoot('d'), driveRoot('e'));
  }

  /** Marks an external SIS mutation so a failed session reset remains pending for retry. */
  public synchronized void markInstalledAppsChanged() {
    requireInitialized();
    installedAppsRefresh.installationAttempted();
  }

  /** Returns registered apps; the 700 edition also exposes protected ROM system apps. */
  public synchronized List<App> apps() throws IOException {
    requireInitialized();
    String[] pairs = Emulator.getApps();
    if (pairs == null) throw new IOException("EKA 未返回应用列表");
    if ((pairs.length & 1) != 0) throw new IOException("EKA 应用列表格式错误（UID/name 数量不匹配）");

    File data = new File(root, "data");
    Set<Long> romUids = collectRegistrationUidsForCatalog(data, 'z', true);
    Set<Long> liveUserUids = collectRegistrationUidsForCatalog(data, 'c', false);
    liveUserUids.addAll(collectRegistrationUidsForCatalog(data, 'd', false));
    liveUserUids.addAll(collectRegistrationUidsForCatalog(data, 'e', false));
    Set<Long> observed = readObservedUids();
    observed.addAll(liveUserUids);

    ArrayList<App> result = new ArrayList<>();
    HashSet<Long> seen = new HashSet<>();
    for (int i = 0; i < pairs.length; i += 2) {
      long uid;
      try {
        uid = Long.parseLong(pairs[i]);
      } catch (NumberFormatException e) {
        throw new IOException("EKA 返回无效应用 UID：" + pairs[i], e);
      }
      if (uid < 0 || uid > 0xffffffffL) throw new IOException("EKA 返回超范围应用 UID：" + pairs[i]);
      boolean userRegistration = liveUserUids.contains(uid);
      boolean system = romUids.contains(uid) && !userRegistration;
      if (system && profile != Profile.NOKIA_700) continue;
      if (!seen.add(uid)) continue;
      String name = pairs[i + 1] == null ? "" : pairs[i + 1].trim();
      if (system && profile == Profile.NOKIA_700) name = Nokia700AppNames.title(uid, name);
      if (name.isEmpty()) name = String.format(Locale.ROOT, "应用 %08X", uid);
      result.add(new App((int) uid, name, system));
      if (!romUids.contains(uid)) observed.add(uid);
    }
    Collections.sort(
        result,
        new Comparator<App>() {
          @Override
          public int compare(App a, App b) {
            return a.title.compareToIgnoreCase(b.title);
          }
        });
    writeObservedUids(observed);
    return Collections.unmodifiableList(result);
  }

  /**
   * Loads the registered SIS application's native icon. Invoke this on a worker thread: the pinned
   * EKA JNI performs application-registry icon lookup and decoding. The returned Bitmap preserves
   * the native icon's alpha; callers may scale a copy for presentation.
   *
   * <p>A missing/undecodable icon is local to this row and returns {@code null}; it does not abort
   * application enumeration or other icon requests.
   */
  public synchronized Bitmap appIcon(App app) {
    if (app == null) {
      Log.w(TAG, "Skipping SIS icon lookup for a null application");
      return null;
    }
    try {
      requireInitialized();
      return Emulator.getAppIcon(app.unsignedUid());
    } catch (RuntimeException | LinkageError error) {
      Log.w(TAG, "Unable to load SIS icon for UID " + app.uidHex(), error);
      return null;
    }
  }

  /**
   * Applies the persisted launch policy via EKA's existing per-app compat fps API.
   * Call on the serialized runtime worker, while no guest app is running, before launchApp.
   * Native restores the original compat scalar (or the core's 60 Hz default).
   * Unlimited selects 255 Hz: this pinned core stores refresh_rate in uint8_t and
   * maps fps=0 to 1, so it cannot express an actual unbounded guest frame rate.
   * The native setting is consumed on application focus; this is not a live control.
   */
  public synchronized void applyFrameRate(int appUid, String mode) throws IOException {
    requireInitialized();
    SisFrameRateConfig.apply(root, appUid, mode);
    Emulator.updateAppSetting(appUid);
  }

  /** Launches an app by its native Symbian UID bit pattern. */
  public void launch(App app) {
    if (app == null) throw new IllegalArgumentException("app is required");
    launchUid(app.uid);
  }

  /**
   * The pinned Android launch path takes only UID3. Apparc owns the registered drive, DLL
   * runner, entry path and command line; the host must not derive an executable from a title,
   * install-directory name or AIF file. Keep the signed Java int's original 32-bit pattern.
   */
  public synchronized void launchUid(int uid) {
    requireInitialized();
    Emulator.launchApp(uid);
  }

  /** Returns present C:/D:/E:/Z: roots in this profile's guest filesystem. */
  public List<Drive> driveRoots() {
    ArrayList<Drive> result = new ArrayList<>();
    addDrive(result, 'c', driveRoot('c'), "C: 手机存储");
    addDrive(result, 'd', driveRoot('d'), "D: 手机内存");
    addDrive(result, 'e', driveRoot('e'), "E: 存储卡");
    addDrive(result, 'z', driveRoot('z'), "Z: 系统 ROM");
    return Collections.unmodifiableList(result);
  }

  /** A native SIS completion and a pending N-Gage2 client import are distinct outcomes. */
  public static final class InstallResult {
    public final InstallPackagePolicy.Kind kind;
    public final String message;
    public final boolean requiresClientLaunch;
    public final int clientUid;

    private InstallResult(InstallPackagePolicy.Kind kind, String message, boolean requiresClientLaunch) {
      this.kind = kind;
      this.message = message;
      this.requiresClientLaunch = requiresClientLaunch;
      this.clientUid = requiresClientLaunch ? InstallPackagePolicy.NGAGE_INSTALLER_UID : 0;
    }
  }

  /** Legacy caller adapter; N-Gage2 results prompt the user to open Games manually. */
  public synchronized String install(File source) throws IOException {
    return installAuto(source, null).message;
  }

  public synchronized InstallResult installAuto(File source) throws IOException {
    return installAuto(source, null);
  }

  /**
   * Recognizes SIS/SISX, .n-gage and card ZIPs. Invoke on the serialized runtime worker,
   * with no guest session running, just like install(File). A pending .n-gage container is copied
   * to the current device's E: inbox and survives temporary-plan cleanup; it never requests a client launch.
   */
  public synchronized InstallResult installAuto(File source, Progress progress) throws IOException {
    requireInitialized();
    try (InstallPackagePolicy.Plan plan = InstallPackagePolicy.prepare(source, root,
        (stage, done, total) -> progress(progress, stage, done, total))) {
      switch (plan.kind) {
        case SIS:
          progress(progress, "安装 Symbian SIS/SISX", 0, 1);
          installSis(plan.payload);
          progress(progress, "SIS/SISX 安装完成", 1, 1);
          return new InstallResult(plan.kind, "安装成功：" + source.getName(), false);
        case NGAGE_CARD:
          if (profile != Profile.NGAGE_QD)
            throw new IOException("已识别一代 N-Gage 卡带；请切换 N-Gage QD 后安装，未写入游戏数据");
          progress(progress, "安装 N-Gage QD 卡带", 0, 1);
          NgageCardInstaller.install(plan.payload, driveRoot('e'));
          installedAppsRefresh.installationAttempted();
          refreshInstalledAppsWhenIdle(true);
          progress(progress, "N-Gage QD 卡带安装完成", 1, 1);
          return new InstallResult(plan.kind, "卡带已安装到 N-Gage QD：" + source.getName(), false);
        case NGAGE2:
          if (profile != Profile.NOKIA_5320)
            throw new IOException("N-Gage2 仅支持 Nokia 5320 固件；E72i 已移除 N-Gage 平台，未导入游戏数据");
          progress(progress, "复制 N-Gage2 安装包", 0, 1);
          InstallPackagePolicy.importNgage2(plan.payload, driveRoot('e'));
          // Use the active device's E: inbox. Copy only; the user opens Games manually so its
          // own auto-installer handles the pending container. Never launch/reset the guest here.
          progress(progress, "N-Gage2 安装包已复制", 1, 1);
          return new InstallResult(plan.kind,
              "安装包已复制到当前固件 E:\\n-gage\\，请手动启动 N-Gage 游戏平台以触发自动安装；复制不代表安装完成", false);
        default:
          throw new IOException("无法识别安装包类型");
      }
    } catch (LinkageError error) {
      throw new IOException("当前 EKA 内核缺少所需安装接口：" + message(error), error);
    }
  }

  /**
   * Explicit manual-open adapter for old callers. It only returns the Games platform identity;
   * importing a container never calls this method or launches the platform/importer automatically.
   */
  public synchronized App continueNgage2Installation() throws IOException {
    requireInitialized();
    if (profile != Profile.NOKIA_5320)
      throw new IOException("请在 Nokia 5320 中继续 N-Gage2 安装");
    if (pendingNgage2Packages().isEmpty()) throw new IOException("E:\\n-gage 没有待安装的 .n-gage 文件");
    return new App(InstallPackagePolicy.NGAGE_CLIENT_UID, "N-Gage 游戏平台", false);
  }

  /** Durable pending import inventory; never interprets an imported file as an installed title. */
  public synchronized List<File> pendingNgage2Packages() throws IOException {
    requireInitialized();
    ArrayList<File> result = new ArrayList<>();
    if (profile != Profile.NOKIA_5320) return Collections.unmodifiableList(result);
    File[] roots = driveRoot('e').listFiles();
    if (roots == null) throw new IOException("无法读取 N-Gage2 E: 驱动器");
    File directory = null;
    for (File candidate : roots) if (candidate.getName().equalsIgnoreCase("n-gage")) {
      if (directory != null || !candidate.isDirectory()) throw new IOException("N-Gage2 导入目录无效或存在大小写冲突");
      directory = candidate;
    }
    if (directory == null) return Collections.unmodifiableList(result);
    File[] files = directory.listFiles();
    if (files == null) throw new IOException("无法读取 N-Gage2 导入目录");
    for (File file : files) if (file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".n-gage"))
      result.add(file);
    Collections.sort(result);
    return Collections.unmodifiableList(result);
  }

  private void installSis(File installFile) throws IOException {
    int code;
    try {
      code = Emulator.installApp(installFile.getAbsolutePath());
    } catch (RuntimeException e) {
      throw new IOException("EKA 安装 SIS 失败：" + message(e), e);
    } finally {
      // Native installers may have written some registration files even when they fail/cancel.
      installedAppsRefresh.installationAttempted();
    }
    if (code != 0) {
      String reason = code == 1 ? "安装已取消"
          : code == 2 ? "SIS 文件无效，或安装目标写入/关闭失败；请检查存储空间"
          : "EKA 安装错误 " + code;
      throw new IOException(reason + "（native result=" + code + "）");
    }
    Set<Long> observed = readObservedUids();
    File data = new File(root, "data");
    observed.addAll(collectRegistrationUids(data, 'c', false));
    observed.addAll(collectRegistrationUids(data, 'd', false));
    observed.addAll(collectRegistrationUids(data, 'e', false));
    writeObservedUids(observed);
  }

  private void requireInitialized() {
    if (!prepared || !Emulator.isInitialized())
      throw new IllegalStateException("EKA 尚未就绪，请先调用 prepare() 并等待成功");
    if (!Emulator.isFirmwareSelected(profile.firmwareCode))
      throw new IllegalStateException("EKA 当前设备已切换；丢弃旧 " + profile.title + " 运行时任务");
  }

  private void installPresetIfNeeded(File transaction, Progress progress) throws IOException {
    Profile presetProfile = profile == Profile.NOKIA_E72I ? Profile.NOKIA_5320 : profile;
    File data = new File(root, "data");
    if (data.isDirectory() && new File(data, "devices.yml").isFile()) return;
    if (data.exists()) {
      throw new IOException("现有 eka/data 不完整；为保护用户数据，已停止且没有覆盖它：" + data);
    }
    long available = new android.os.StatFs(root.getAbsolutePath()).getAvailableBytes();
    long requiredBytes = presetProfile == Profile.NOKIA_700 ? 250L * 1024L * 1024L
        : profile == Profile.NOKIA_E72I ? 700L * 1024L * 1024L : MIN_FIRST_RUN_BYTES;
    if (available < requiredBytes) {
      throw new IOException(
          "首次安装 " + presetProfile.title + " 至少需要约 " + (requiredBytes / (1024L * 1024L))
              + " MB 可用空间；当前可用 " + (available / (1024L * 1024L)) + " MB");
    }
    File staged = new File(transaction, "preset-data");
    ensureDirectory(staged);
    try (InputStream raw = openPreset(presetProfile);
        ZipInputStream zip = new ZipInputStream(new BufferedInputStream(raw))) {
      byte[] buffer = new byte[32768];
      ZipEntry entry;
      int entries = 0;
      long expanded = 0;
      while ((entry = zip.getNextEntry()) != null) {
        if (++entries > MAX_ARCHIVE_ENTRIES) throw new IOException(presetProfile.title + " 预置 ZIP 文件数量超限");
        String name = validateZipEntry(entry.getName());
        if (!name.startsWith("data/")) throw new IOException("预置包含不允许的顶层路径：" + name);
        File target = new File(staged, name);
        requireContained(staged, target);
        if (entry.isDirectory()) {
          ensureDirectory(target);
          zip.closeEntry();
          continue;
        }
        File parent = target.getParentFile();
        ensureDirectory(parent);
        long fileBytes = 0;
        try (FileOutputStream out = new FileOutputStream(target)) {
          int count;
          while ((count = zip.read(buffer)) != -1) {
            fileBytes += count;
            expanded += count;
            if (fileBytes > MAX_ENTRY_BYTES || expanded > MAX_ARCHIVE_BYTES)
              throw new IOException(presetProfile.title + " 预置 ZIP 解压大小超限");
            out.write(buffer, 0, count);
          }
          out.getFD().sync();
        }
        zip.closeEntry();
        if ((entries % 500) == 0)
          progress(progress, "解压 " + presetProfile.title + " 预置", entries, MAX_ARCHIVE_ENTRIES);
      }
    } catch (IOException e) {
      deleteOwnedTree(staged);
      throw new IOException("无法安全解压 " + presetProfile.title + " 预置：" + message(e), e);
    }
    File stagedData = new File(staged, "data");
    File devices = new File(stagedData, "devices.yml");
    boolean nokia700 = presetProfile == Profile.NOKIA_700;
    File rom = new File(stagedData, "roms/" + presetProfile.firmwareCode + "/SYM.ROM");
    File zDrive = new File(stagedData, "drives/z/" + presetProfile.firmwareCode);
    if (!devices.isFile() || !rom.isFile() || !zDrive.isDirectory()) {
      deleteOwnedTree(staged);
      throw new IOException(presetProfile.title + " 预置缺少设备描述、ROM 或 Z: 驱动器");
    }
    if (nokia700) {
      String metadata = new String(readFile(devices), UTF8);
      if (!metadata.contains("RM-670:") || !metadata.contains("model: 700")
          || metadata.contains("RH-29:") || metadata.contains("RM-409:")) {
        deleteOwnedTree(staged);
        throw new IOException("诺基亚 700 预置的 devices.yml 含有错误设备或非700固件");
      }
      if (!new File(stagedData, "drives/rm-670/c").isDirectory()
          || !new File(stagedData, "drives/rm-670/e").isDirectory()) {
        deleteOwnedTree(staged);
        throw new IOException("诺基亚 700 预置缺少独立用户 C:／E: 数据盘");
      }
    }
    if (data.exists()) {
      deleteOwnedTree(staged);
      throw new IOException("eka/data 在解压过程中出现；为保护现有数据，没有替换它");
    }
    if (!stagedData.renameTo(data)) {
      deleteOwnedTree(staged);
      throw new IOException("无法原子发布 " + presetProfile.title + " 数据目录");
    }
    deleteOwnedTree(staged);
  }

  // EKA reads every installed device's language table before selecting the active device.
  // Its loader opens the literal lowercase path, even on case-sensitive Android storage.
  static void prepareFirmwareLanguages(File root) throws IOException {
    File z = SafeStoragePaths.normalize(new File(root, "data/drives/z"));
    for (Profile device : new Profile[] {Profile.NOKIA_700, Profile.NOKIA_E72I}) {
      normalizeBootdata(SafeStoragePaths.child(z, new File(z, device.firmwareCode)));
    }

    // Only the stock RM-409 table defaults to English. Preserve other variants and edits.
    File table = SafeStoragePaths.child(z,
        new File(z, Profile.NOKIA_5320.firmwareCode + "/resource/bootdata/languages.txt"));
    String stock = "\ufeff158,d\r\n30\r\n31";
    if (table.isFile() && table.length() == stock.length() * 2
        && stock.equals(new String(readFile(table), StandardCharsets.UTF_16LE))) {
      writeAtomicReplace(table, "\ufeff158\r\n30\r\n31,d".getBytes(StandardCharsets.UTF_16LE));
    }
  }

  private static File normalizeBootdata(File drive) throws IOException {
    File lower = SafeStoragePaths.child(drive, new File(drive, "resource/bootdata"));
    if (!lower.exists()) {
      File original = SafeStoragePaths.child(drive, new File(drive, "resource/Bootdata"));
      if (original.isDirectory() && !original.renameTo(lower))
        throw new IOException("无法修复固件语言目录：" + original);
    }
    return lower;
  }

  private void installE72iDefaults() throws IOException {
    try (InputStream cleanup = assets.open("presets/e72i-ngage-remove.files")) {
      EkaFirmwareStore.removeE72iNgage(root, cleanup);
    }
    try (InputStream defaults = assets.open("presets/e72i-defaults.zip");
         InputStream inventory = assets.open("presets/e72i-defaults.files")) {
      EkaFirmwareStore.installE72iDefaults(root, defaults, inventory);
    }
  }

  private void ensureE72iDeviceInstalled() throws IOException {
    if (profile != Profile.NOKIA_E72I) return;
    String[] installed = Emulator.getDeviceFirmwareCodes();
    if (installed != null) for (String code : installed)
      if (profile.firmwareCode.equalsIgnoreCase(code)) return;
    File importDirectory = new File(root, "user-firmware/e72i");
    ensureDirectory(importDirectory);
    File rom = new File(importDirectory, "E72I.ROM");
    File rpkg = new File(importDirectory, "E72I.RPKG");
    copyAssetPartsIfMissing(ASSET_E72I_ROM, ASSET_E72I_ROM_PARTS, rom);
    copyAssetPartsIfMissing(ASSET_E72I_RPKG, ASSET_E72I_RPKG_PARTS, rpkg);
    if (rom.length() < 40L * 1024 * 1024 || rpkg.length() < 100L * 1024 * 1024)
      throw new IOException("内置 E72i 固件文件不完整；请重新安装应用包。");
    // The RPKG extractor reuses existing directories case-insensitively, then registers
    // the device immediately. Seed the spelling before it reads Bootdata/languages.txt.
    ensureDirectory(normalizeBootdata(SafeStoragePaths.normalize(new File(root, "data/drives/z/temp"))));
    int result = Emulator.installDevice(rpkg.getAbsolutePath(), rom.getAbsolutePath(), true, true);
    if (result != 0)
      throw new IOException("E72i 固件安装失败，EKA 错误码 " + result
          + "；ROM/RPKG 必须来自同一固件包。");
    installed = Emulator.getDeviceFirmwareCodes();
    boolean found = false;
    if (installed != null) for (String code : installed)
      if (profile.firmwareCode.equalsIgnoreCase(code)) found = true;
    if (!found) throw new IOException("E72i 固件安装后没有发现 RM-530 设备；为避免加载错误固件已停止。");
  }

  private InputStream openPreset(Profile presetProfile) throws IOException {
    if (presetProfile == Profile.NOKIA_700)
      return openAssetParts(ASSET_700_PRESET, ASSET_700_PARTS);
    return openAssetParts(ASSET_PRESET, ASSET_5320_PARTS);
  }

  private InputStream openAssetParts(String prefix, int count) throws IOException {
    ArrayList<InputStream> parts = new ArrayList<>();
    try {
      for (int i = 0; i < count; i++)
        parts.add(assets.open(prefix + String.format(Locale.ROOT, "%03d", i)));
      return new SequenceInputStream(Collections.enumeration(parts));
    } catch (IOException error) {
      for (InputStream part : parts)
        try {
          part.close();
        } catch (IOException ignored) {
        }
      throw error;
    }
  }

  private void stageAssets(String assetPath, File destination) throws IOException {
    String[] children = assets.list(assetPath);
    if (children == null || children.length == 0) {
      copyAssetIfMissing(assetPath, destination);
      return;
    }
    ensureDirectory(destination);
    for (String child : children) {
      if (child == null || child.isEmpty() || child.equals(".") || child.equals(".."))
        throw new IOException("应用资源目录包含无效路径：" + assetPath);
      stageAssets(assetPath + "/" + child, new File(destination, child));
    }
  }

  private void copyAssetPartsIfMissing(String prefix, int count, File destination)
      throws IOException {
    if (destination.exists()) return;
    File parent = destination.getParentFile();
    ensureDirectory(parent);
    File temp = new File(parent, ".eka-asset-" + UUID.randomUUID().toString());
    try (InputStream in = new BufferedInputStream(openAssetParts(prefix, count));
        FileOutputStream out = new FileOutputStream(temp)) {
      byte[] buffer = new byte[16384];
      int read;
      while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
      out.getFD().sync();
    } catch (IOException e) {
      temp.delete();
      throw new IOException("复制 EKA 分包资源失败（" + prefix + "）:" + message(e), e);
    }
    if (destination.exists()) {
      temp.delete();
      return;
    }
    if (!temp.renameTo(destination)) {
      temp.delete();
      if (!destination.isFile()) throw new IOException("无法原子安装 EKA 资源：" + destination);
    }
  }

  private void copyAssetIfMissing(String assetPath, File destination) throws IOException {
    if (destination.exists()) return;
    File parent = destination.getParentFile();
    ensureDirectory(parent);
    File temp = new File(parent, ".eka-asset-" + UUID.randomUUID().toString());
    try (InputStream in = new BufferedInputStream(assets.open(assetPath));
        FileOutputStream out = new FileOutputStream(temp)) {
      byte[] buffer = new byte[16384];
      int count;
      while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
      out.getFD().sync();
    } catch (IOException e) {
      temp.delete();
      throw new IOException("复制 EKA 资源失败（" + assetPath + "）：" + message(e), e);
    }
    if (destination.exists()) {
      temp.delete();
      return;
    }
    if (!temp.renameTo(destination)) {
      temp.delete();
      if (!destination.isFile()) throw new IOException("无法原子安装 EKA 资源：" + destination);
    }
  }

  private void writeDefaultConfigIfMissing() throws IOException {
    File config = new File(root, CONFIG_NAME);
    if (config.exists()) {
      if (!config.isFile() || config.length() == 0) throw new IOException("EKA config.yml 已存在但无效");
    } else {
      String text =
          "# Nokia firmware defaults; existing user configuration is preserved.\n"
              + "device: 0\n"
              + "data-storage: data\n"
              + "hide-system-apps: " + (profile != Profile.NOKIA_700) + "\n"
              + "language: 31\n";
      writeAtomicIfMissing(config, text.getBytes(UTF8));
    }

    File marker = new File(root, CHINESE_LANGUAGE_MARKER);
    if (marker.exists()) {
      if (!marker.isFile()) throw new IOException("EKA 中文语言迁移标记不是文件：" + marker);
      return; // A saved user choice after the one-time migration is authoritative.
    }

    byte[] existing = readFile(config);
    byte[] migrated = withChineseSystemLanguage(existing);
    if (migrated != existing) writeAtomicReplace(config, migrated);
    writeAtomicIfMissing(marker, "zh-CN / Symbian language 31\n".getBytes(UTF8));
  }

  /**
   * Performs the one-time default-language migration while leaving every other config byte alone.
   * Existing explicit language values are changed only in the returned copy; callers must publish
   * the migration marker after that copy has been committed successfully.
   */
  static byte[] withChineseSystemLanguage(byte[] existing) throws IOException {
    if (existing == null) throw new IOException("EKA config.yml 内容缺失");
    String text = new String(existing, UTF8);
    String[] lines = text.split("(?<=\\n)", -1);
    StringBuilder output = new StringBuilder(text.length() + 32);
    boolean foundLanguage = false;
    boolean changed = false;
    for (String line : lines) {
      int end = line.length();
      if (end > 0 && line.charAt(end - 1) == '\n') end--;
      if (end > 0 && line.charAt(end - 1) == '\r') end--;
      String body = line.substring(0, end);
      int start = body.startsWith("\ufeff") ? 1 : 0;
      if (start < body.length()
          && body.charAt(start) != '#'
          && !Character.isWhitespace(body.charAt(start))) {
        int colon = body.indexOf(':', start);
        if (colon > start && body.substring(start, colon).trim().equals("language")) {
          foundLanguage = true;
          String tail = body.substring(colon + 1);
          int commentAt = tail.indexOf('#');
          String valueAndWhitespace = commentAt < 0 ? tail : tail.substring(0, commentAt);
          int valueStart = 0;
          while (valueStart < valueAndWhitespace.length()
              && Character.isWhitespace(valueAndWhitespace.charAt(valueStart))) valueStart++;
          int valueEnd = valueAndWhitespace.length();
          while (valueEnd > valueStart
              && Character.isWhitespace(valueAndWhitespace.charAt(valueEnd - 1))) valueEnd--;
          String leading = valueAndWhitespace.substring(0, valueStart);
          String trailing = valueAndWhitespace.substring(valueEnd);
          String replacementLeading = leading.isEmpty() ? " " : leading;
          String comment =
              commentAt < 0 ? "" : (trailing.isEmpty() ? " " : "") + tail.substring(commentAt);
          String newLine =
              body.substring(0, colon + 1)
                  + replacementLeading
                  + "31"
                  + trailing
                  + comment
                  + line.substring(end);
          output.append(newLine);
          if (!newLine.equals(line)) changed = true;
          continue;
        }
      }
      output.append(line);
    }

    if (!foundLanguage) {
      if (text.length() > 0
          && text.charAt(text.length() - 1) != '\n'
          && text.charAt(text.length() - 1) != '\r') output.append('\n');
      output.append("language: 31\n");
      changed = true;
    }
    return changed ? output.toString().getBytes(UTF8) : existing;
  }

  private static byte[] readFile(File file) throws IOException {
    try (InputStream input = new BufferedInputStream(new FileInputStream(file));
        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[8192];
      int count;
      while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
      return output.toByteArray();
    }
  }

  private void ensureDriveDirectories() throws IOException {
    for (String drive : new String[] {"c", "d", "e"}) {
      File dir = driveRoot(drive.charAt(0));
      if (!dir.exists() && !dir.mkdirs()) throw new IOException("无法创建访客驱动器目录：" + dir);
      if (!dir.isDirectory()) throw new IOException("访客驱动器路径不是目录：" + dir);
    }
  }

  private void writeReadyMarker() throws IOException {
    File marker = new File(root, READY_NAME);
    byte[] bytes = ("eka-runtime-v1\n" + profile.firmwareCode + "\n").getBytes(UTF8);
    writeAtomicIfMissing(marker, bytes);
  }

  private void writeObservedUids(Set<Long> uids) throws IOException {
    ArrayList<Long> sorted = new ArrayList<>(uids);
    Collections.sort(sorted);
    StringBuilder text = new StringBuilder();
    for (Long uid : sorted) text.append(Long.toHexString(uid)).append('\n');
    writeAtomicReplace(new File(root, observedName()), text.toString().getBytes(UTF8));
  }

  private String observedName() {
    return profile == Profile.NOKIA_5320 ? OBSERVED_NAME : OBSERVED_NAME + "-" + profile.firmwareCode;
  }

  private Set<Long> readObservedUids() throws IOException {
    File file = new File(root, observedName());
    HashSet<Long> result = new HashSet<>();
    if (!file.isFile()) return result;
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        try {
          long uid = Long.parseLong(line.trim(), 16);
          if (uid >= 0 && uid <= 0xffffffffL) result.add(uid);
        } catch (NumberFormatException ignored) {
          // Ignore only malformed lines in our own append-safe cache, not native data.
        }
      }
    }
    return result;
  }

  private Set<Long> collectRegistrationUids(File data, char drive, boolean rom) throws IOException {
    File drivePath = driveRoot(rom ? 'z' : drive);
    File base = registrationPath(drivePath, "private", "10003a3f");
    HashSet<Long> result = new HashSet<>();
    collectRsc(registrationPath(base, "apps"), result);
    collectRsc(registrationPath(base, "import", "apps"), result);
    if (profile == Profile.NGAGE_QD)
      collectLegacyRegistrations(NgageCardInstaller.appsDirectory(drivePath), result);
    return result;
  }

  private Set<Long> collectRegistrationUidsForCatalog(File data, char drive, boolean rom) {
    try {
      return collectRegistrationUids(data, drive, rom);
    } catch (IOException error) {
      // EKA's app list is authoritative for launchability. A corrupt or linked registration
      // inventory must not make every SIS and Java row disappear; only ROM/user classification
      // is uncertain until the underlying registration tree is repaired.
      Log.w(TAG, "Unable to classify registered applications on " + drive + ":", error);
      return Collections.emptySet();
    }
  }

  /** Resolve Symbian's case-insensitive paths without changing the supplied ROM tree. */
  static File registrationPath(File root, String... segments) throws IOException {
    // Context.getFilesDir() may spell Android's OS-owned /data/user/0 <-> /data/data alias.
    // Normalize only that trusted prefix before child() checks the guest-controlled directories.
    root = SafeStoragePaths.normalize(root);
    File current = root;
    for (String segment : segments) {
      File next = new File(current, segment);
      File match = null;
      if (current.isDirectory()) {
        File[] children = current.listFiles();
        if (children == null) throw new IOException("无法读取应用注册目录：" + current);
        for (File child : children) {
          if (!child.getName().equalsIgnoreCase(segment)) continue;
          if (match != null) throw new IOException("应用注册目录大小写冲突：" + current);
          match = child;
        }
      }
      if (match != null) next = match;
      SafeStoragePaths.child(root, next);
      current = next;
    }
    return current;
  }

  /** Stable, bounded registration inventory; resources and game binaries are never content-hashed. */
  static List<String> qdRegistrationSnapshot(File... drives) throws IOException {
    ArrayList<String> result = new ArrayList<>();
    int count = 0;
    for (int drive = 0; drive < drives.length; drive++) {
      File apps = NgageCardInstaller.appsDirectory(drives[drive]);
      if (!apps.exists()) continue;
      if (!apps.isDirectory()) throw new IOException("QD 应用注册路径不是目录");
      result.add(drive + ":" + apps.getPath());
      File[] directories = apps.listFiles();
      if (directories == null) throw new IOException("无法读取 QD 应用注册目录");
      for (File directory : directories) {
        if (++count > MAX_ARCHIVE_ENTRIES) throw new IOException("QD 应用注册文件数量超过限制");
        SafeStoragePaths.child(apps, directory);
        if (!directory.isDirectory()) continue;
        String key = drive + ":" + directory.getName();
        result.add(key + "/");
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("无法读取 QD 应用目录");
        for (File file : files) {
          if (++count > MAX_ARCHIVE_ENTRIES) throw new IOException("QD 应用注册文件数量超过限制");
          String name = file.getName().toLowerCase(Locale.ROOT);
          if (!(name.endsWith(".app") || name.endsWith(".aif") || name.endsWith(".rsc")
              || name.matches(".*\\.r[0-9a-z]{2,3}$"))) continue;
          SafeStoragePaths.child(apps, file);
          if (!file.isFile()) continue;
          String entry = key + "/" + file.getName() + ":" + file.length() + ":" + file.lastModified();
          if (name.endsWith(".aif")) {
            byte[] header = new byte[12];
            try (InputStream input = new FileInputStream(file)) {
              int offset = 0, n;
              while (offset < header.length && (n = input.read(header, offset, header.length - offset)) > 0)
                offset += n;
              entry += ":" + (offset == header.length ? legacyRegistrationUidFromHeader(header) : -1);
            }
          }
          result.add(entry);
        }
      }
    }
    Collections.sort(result);
    return result;
  }

  /** EKA1 discovers application UID3 through AIF headers in one directory per app. */
  private void collectLegacyRegistrations(File apps, Set<Long> target) throws IOException {
    if (!apps.exists()) return;
    File[] directories = apps.listFiles();
    if (directories == null) throw new IOException("无法读取 QD 应用注册目录");
    for (File directory : directories) {
      SafeStoragePaths.child(apps, directory);
      if (!directory.isDirectory()) continue;
      File[] files = directory.listFiles();
      if (files == null) throw new IOException("无法读取 QD 应用目录");
      for (File file : files) {
        if (!file.isFile() || !file.getName().toLowerCase(Locale.ROOT).endsWith(".aif")) continue;
        SafeStoragePaths.child(apps, file);
        byte[] header = new byte[12];
        try (InputStream input = new FileInputStream(file)) {
          int at = 0, n;
          while (at < header.length && (n = input.read(header, at, header.length - at)) > 0) at += n;
          if (at != header.length) continue;
        }
        long uid = legacyRegistrationUidFromHeader(header);
        if (uid > 0) target.add(uid);
      }
    }
  }

  static long legacyRegistrationUidFromHeader(byte[] header) {
    return NgageCardInstaller.legacyUid(header);
  }

  private void collectRsc(File directory, Set<Long> target) throws IOException {
    if (!directory.exists()) return;
    if (!directory.isDirectory()) throw new IOException("应用注册路径不是目录：" + directory);
    File[] children = directory.listFiles();
    if (children == null) throw new IOException("无法读取应用注册目录：" + directory);
    for (File file : children) {
      String lower = file.getName().toLowerCase(Locale.ROOT);
      if (!(lower.endsWith(".rsc") || lower.matches(".*\\.r[0-9a-z]{2,3}$"))) continue;
      SafeStoragePaths.child(directory, file);
      if (!file.isFile()) continue;
      Long uid = registrationUid(file);
      if (uid != null && uid != 0) target.add(uid);
    }
  }

  /** Symbian E32 registration-resource header stores the 32-bit UID at byte offset 8. */
  private Long registrationUid(File file) throws IOException {
    byte[] header = new byte[12];
    try (InputStream in = new FileInputStream(file)) {
      int offset = 0;
      while (offset < header.length) {
        int n = in.read(header, offset, header.length - offset);
        if (n < 0) break;
        offset += n;
      }
      if (offset < header.length) return null;
    }
    long uid = registrationUidFromHeader(header);
    return uid < 0 ? null : uid;
  }

  private static void addDrive(List<Drive> output, char letter, File root, String label) {
    if (root.isDirectory()) output.add(new Drive(letter, root, label));
  }

  private static void writeAtomicIfMissing(File target, byte[] content) throws IOException {
    if (target.exists()) return;
    writeAtomicReplace(target, content);
  }

  private static void writeAtomicReplace(File target, byte[] content) throws IOException {
    File parent = target.getParentFile();
    ensureDirectory(parent);
    File temp = new File(parent, "." + target.getName() + ".tmp-" + UUID.randomUUID().toString());
    try (FileOutputStream out = new FileOutputStream(temp)) {
      out.write(content);
      out.getFD().sync();
    } catch (IOException e) {
      temp.delete();
      throw e;
    }
    if (!temp.renameTo(target)) {
      temp.delete();
      throw new IOException("无法原子提交文件：" + target);
    }
  }

  private static void ensureDirectory(File dir) throws IOException {
    if (dir == null) throw new IOException("目标目录没有父目录");
    if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory())
      throw new IOException("无法创建目录：" + dir);
    if (!dir.isDirectory()) throw new IOException("路径不是目录：" + dir);
  }

  static long registrationUidFromHeader(byte[] header) {
    return SisPackageRegistry.registrationUidFromHeader(header);
  }

  static boolean hideRomRegistration(long uid, Set<Long> romUids, Set<Long> userUids) {
    return romUids.contains(uid) && !userUids.contains(uid);
  }

  static String validateZipEntry(String entry) throws IOException {
    if (entry == null || entry.isEmpty() || entry.indexOf('\0') >= 0)
      throw new IOException("ZIP 中包含空路径");
    String normalized = entry.replace('\\', '/');
    if (normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*"))
      throw new IOException("ZIP 中包含绝对路径：" + entry);
    String[] pieces = normalized.split("/", -1);
    for (String piece : pieces)
      if (piece.equals("..") || piece.equals(".")) throw new IOException("ZIP 中包含路径穿越：" + entry);
    return normalized;
  }

  private static void requireContained(File base, File target) throws IOException {
    String basePath = base.getCanonicalPath() + File.separator;
    String targetPath = target.getCanonicalPath();
    if (!targetPath.startsWith(basePath)) throw new IOException("ZIP 路径越界：" + target);
  }

  private static boolean deleteOwnedTree(File file) {
    if (file == null || !file.exists()) return true;
    if (file.isDirectory()) {
      File[] children = file.listFiles();
      if (children == null) return false;
      for (File child : children) if (!deleteOwnedTree(child)) return false;
    }
    return file.delete();
  }

  private static void progress(Progress progress, String stage, int done, int total) {
    if (progress != null) progress.onProgress(stage, done, total);
  }

  private static String message(Throwable error) {
    String value = error.getMessage();
    return value == null || value.trim().isEmpty() ? error.getClass().getSimpleName() : value;
  }
}
