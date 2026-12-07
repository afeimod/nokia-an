package com.nokia.ultra;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Single embedded Unicorn/Mythroad session. All native lifecycle calls are serialized. */
final class MrpRuntime implements AutoCloseable {
  private static final ExecutorService ENGINE = Executors.newSingleThreadExecutor(r -> {
    Thread thread = new Thread(r, "MRP-host-lifecycle"); thread.setDaemon(true); return thread;
  });
  // Native stop/join may wait for guest teardown. Audio release must never sit behind it.
  private static final ExecutorService AUDIO = Executors.newSingleThreadExecutor(r -> {
    Thread thread = new Thread(r, "MRP-host-audio"); thread.setDaemon(true); return thread;
  });
  private static volatile MrpRuntime active;
  private static final Throwable LOAD_ERROR;
  static {
    Throwable error = null;
    try { System.loadLibrary("nokia_mrp"); } catch (UnsatisfiedLinkError | SecurityException failure) { error = failure; }
    LOAD_ERROR = error;
  }
  private final Context context;
  private final MrpGameView.Listener listener;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final Set<Integer> held = new HashSet<>();
  private volatile boolean closed, started, paused, muted, requested;
  private MediaPlayer player;
  private File soundFile;
  private boolean resumeSound;

  MrpRuntime(Context context, MrpGameView.Listener listener) {
    this.context = context.getApplicationContext(); this.listener = listener;
  }
  private void deliver(Runnable action) { ui.post(() -> { if (!closed) action.run(); }); }
  void start(File packageFile, File saveRoot) {
    if (closed || requested) return;
    requested = true;
    ENGINE.execute(() -> {
      if (closed) return;
      if (LOAD_ERROR != null) { deliver(() -> listener.onError("MRP 原生引擎加载失败：" + LOAD_ERROR)); return; }
      if (active != null && active != this) { deliver(() -> listener.onError("另一 MRP 游戏尚未退出")); return; }
      try {
        if (packageFile == null || !packageFile.isFile()) throw new IOException("MRP 文件不存在");
        if (saveRoot == null || (!saveRoot.isDirectory() && !saveRoot.mkdirs())) throw new IOException("无法创建 MRP 存档目录");
        File root = saveRoot.getCanonicalFile();
        File marker = new File(root, ".nokia-mrp-runtime-6315fea7");
        if (!marker.isFile() || !new File(root,"cfunction.ext").isFile()) {
          copyAssets(context.getAssets(), "mrp/fs", root);
          if (!marker.createNewFile() && !marker.isFile()) throw new IOException("无法保存运行时版本标记");
        }
        if (!new File(root, "cfunction.ext").isFile()) throw new IOException("缺少真实 Mythroad cfunction.ext");
        // Mythroad prefixes relative package names with its guest working directory.
        String startupName = startupName(packageFile);
        File guest = new File(root, "mythroad/" + startupName);
        if (!packageFile.getCanonicalFile().equals(guest.getCanonicalFile())) {
          try (InputStream in = new FileInputStream(packageFile)) { copy(in, guest); }
        }
        if (closed) return;
        active = this;
        nativeConfigure(16, 100, MrpGameView.GUEST_WIDTH, MrpGameView.GUEST_HEIGHT);
        nativeStart(root.getAbsolutePath(), startupName);
        if (paused) nativePause();
      } catch (IOException | RuntimeException | LinkageError error) {
        if (active == this) { try { nativeStop(); } catch (LinkageError ignored) {} active = null; }
        deliver(() -> listener.onError("MRP 启动失败：" + error.getMessage()));
      }
    });
  }
  /** Keep launcher self-references and sidecar names; legacy fallback remains game.mrp. */
  private static String startupName(File packageFile) throws IOException {
    String name = packageFile.getName();
    File manifest = new File(packageFile.getParentFile(), "entry.properties");
    if (manifest.isFile() && manifest.length() <= 32768) {
      Properties record = new Properties();
      try (InputStream input = new FileInputStream(manifest)) { record.load(input); }
      if (packageFile.getName().equals(record.getProperty("payload")))
        name = record.getProperty("sourceName", name);
    }
    // JNI and legacy C filename APIs agree on ASCII. For a Unicode picker label,
    // use the container's original internal filename rather than mangling UTF-8.
    if (!compatibleName(name)) {
      name = MrpPackageStore.readMetadata(packageFile).internalName;
      if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".mrp")) name += ".mrp";
    }
    return compatibleName(name) ? name : "game.mrp";
  }
  private static boolean compatibleName(String name) {
    return name != null && name.length() <= 120 && !name.startsWith(".")
        && name.matches("[A-Za-z0-9_][A-Za-z0-9_. -]*\\.[mM][rR][pP]");
  }
  private static void copyAssets(AssetManager assets, String path, File destination) throws IOException {
    if (!destination.getAbsoluteFile().equals(destination.getCanonicalFile()))
      throw new IOException("运行时路径包含符号链接");
    String[] children = assets.list(path);
    if (children != null && children.length > 0) {
      if (!destination.isDirectory() && !destination.mkdirs()) throw new IOException("无法创建运行时目录");
      for (String child : children) copyAssets(assets, path + "/" + child, new File(destination, child));
    } else {
      // Keep guest-created configuration/save files; runtime executable is versioned by marker.
      if (!destination.exists() || path.endsWith("/cfunction.ext"))
        try (InputStream in = assets.open(path)) { copy(in, destination); }
    }
  }
  private static void copy(InputStream in, File destination) throws IOException {
    if (!destination.getAbsoluteFile().equals(destination.getCanonicalFile()))
      throw new IOException("运行时文件路径包含符号链接");
    File parent = destination.getParentFile();
    if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) throw new IOException("无法创建目录");
    File temporary = File.createTempFile("mrp-copy-", ".tmp", parent);
    try {
      try (FileOutputStream out = new FileOutputStream(temporary)) {
        byte[] buffer = new byte[65536]; int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        out.getFD().sync();
      }
      if (!temporary.renameTo(destination)) throw new IOException("无法提交运行时文件 " + destination.getName());
    } finally { if (temporary.exists()) temporary.delete(); }
  }
  static int guestKey(int key) { return MrpRuntimeKeys.map(key); }
  synchronized boolean key(int androidKey, boolean down) {
    int guest = guestKey(androidKey);
    if (guest < 0 || closed) return false;
    if (down) {
      if (!started || paused) return false;
      if (!held.add(guest)) return true;
    } else if (!held.remove(guest)) return true;
    if (active == this) nativeKey(down ? 0 : 1, guest);
    return true;
  }
  synchronized void releaseAllKeys() {
    if (active == this) for (int key : held) nativeKey(1, key);
    held.clear();
  }
  void mouse(int action, int x, int y) {
    if (!closed && active == this && started && (!paused || action == 3)) nativeMouse(action, x, y);
  }
  boolean copyFrame(Bitmap bitmap) { return !closed && active == this && started && nativeCopyFrame(bitmap); }
  void pause() {
    paused = true; releaseAllKeys();
    if (active == this) nativePause();
    AUDIO.execute(() -> { if (player != null) { resumeSound = player.isPlaying(); if (resumeSound) player.pause(); } });
  }
  void resume() {
    paused = false;
    if (active == this) nativeResume();
    AUDIO.execute(() -> { if (!closed && !paused && resumeSound && player != null) { player.start(); resumeSound = false; } });
  }
  void setMuted(boolean value) {
    muted = value;
    AUDIO.execute(() -> { if (player != null) player.setVolume(muted ? 0 : 1, muted ? 0 : 1); });
  }
  void replyDialog(boolean accepted, String text) {
    if (!closed && active == this) nativeDialogResult(accepted ? 0 : 1, text);
  }
  private void stopSound() {
    MediaPlayer retiring = player; player = null;
    File temporary = soundFile; soundFile = null;
    resumeSound = false;
    try { if (retiring != null) retiring.release(); }
    finally { if (temporary != null) temporary.delete(); }
  }
  private void playSound(byte[] bytes, int loop) {
    stopSound();
    if (closed || paused) return;
    try {
      soundFile = File.createTempFile("mrp-audio-", ".dat", context.getCacheDir());
      try (FileOutputStream out = new FileOutputStream(soundFile)) { out.write(bytes); }
      player = new MediaPlayer();
      player.setDataSource(soundFile.getAbsolutePath()); player.setLooping(loop != 0);
      player.setVolume(muted ? 0 : 1, muted ? 0 : 1); player.prepare();
      player.setOnCompletionListener(value -> AUDIO.execute(() -> { if (player == value) stopSound(); }));
      if (closed || paused) stopSound();
      else player.start();
    } catch (IOException | RuntimeException failure) { stopSound(); }
  }
  @Override public synchronized void close() {
    if (closed) return;
    closed = true; started = false;
    releaseAllKeys();
    AUDIO.execute(this::stopSound);
    ENGINE.execute(() -> {
      if (active == this) {
        try { nativeStop(); }
        finally { if (active == this) active = null; }
      }
    });
  }
  private static void startedFromNative() {
    MrpRuntime owner = active;
    if (owner != null) { owner.started = true; owner.deliver(owner.listener::onStarted); }
  }
  private static void errorFromNative(String message) {
    MrpRuntime owner = active;
    if (owner != null) owner.deliver(() -> owner.listener.onError(message));
  }
  private static void showDialogFromNative(String title, String message, int type) {
    MrpRuntime owner = active;
    if (owner != null) owner.deliver(() -> owner.listener.onDialog(title, message, type));
  }
  private static void showEditFromNative(String title, String text, int type, int maxLength) {
    MrpRuntime owner = active;
    if (owner != null) owner.deliver(() -> owner.listener.onTextInput(title, text, type, maxLength));
  }
  private static void hideDialogFromNative() {
    MrpRuntime owner = active;
    if (owner != null) owner.deliver(owner.listener::onHideDialog);
  }
  private static void exitFromNative() {
    MrpRuntime owner = active;
    if (owner == null) return;
    synchronized (owner) {
      if (owner.closed) return;
      owner.close();
    }
    owner.ui.post(owner.listener::onExit);
  }
  private static int playSoundFromNative(int type, byte[] bytes, int loop) {
    MrpRuntime owner = active;
    if (owner == null || owner.closed || bytes == null) return -1;
    AUDIO.execute(() -> { if (active == owner && !owner.closed) owner.playSound(bytes, loop); }); return 0;
  }
  private static int stopSoundFromNative(int type) {
    MrpRuntime owner = active;
    if (owner == null) return -1;
    AUDIO.execute(owner::stopSound); return 0;
  }
  private static native void nativeConfigure(int memoryMb, int speed, int width, int height);
  private static native void nativeStart(String filesDir, String mrpPath);
  private static native void nativeStop();
  private static native void nativeKey(int action, int key);
  private static native void nativeMouse(int action, int x, int y);
  private static native void nativeDialogResult(int key, String text);
  private static native void nativePause();
  private static native void nativeResume();
  private static native boolean nativeCopyFrame(Bitmap bitmap);
}
