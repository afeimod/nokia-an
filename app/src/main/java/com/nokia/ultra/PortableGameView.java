package com.nokia.ultra;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.SurfaceTexture;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.opengl.GLES20;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.microedition.lcdui.graphics.PresentationPolicy;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;
import com.nokia.ultra.wie.WieSpeedPolicy;

/** Composited LCD output; emulator and EGL each have one owner thread. */
public final class PortableGameView extends TextureView implements TextureView.SurfaceTextureListener {
  public interface Engine {
    boolean load();
    void step();
    Bitmap frame();
    void input(int bits);
    /** Writes interleaved signed 16-bit stereo PCM; returns frames, NOT shorts. */
    int audio(short[] stereo);
    int sampleRate();
    double refreshRate();
    boolean state(boolean save, int slot, String path);
    void reset();
    void close();
    default int diskCount() { return 0; }
    default int diskSide() { return -1; }
    default boolean diskInserted() { return false; }
    default boolean diskInserted(boolean inserted) { return false; }
    default boolean diskSide(int side) { return false; }
    default boolean referenceScheduler() { return false; }
    default int sleepHintMs() { return -1; }
    default void setSimulationSpeed(float speed) {}
    default void setWorkBudgetMs(int milliseconds) {}
    /** Whether produced guest PCM must be fully queued rather than dropped on a full AudioTrack. */
    default boolean blockingAudioWrites() { return false; }
    default boolean dedicatedNativeAudioPump() { return false; }
    default void pumpMidi() {}
    /** The guest intentionally ended, including a first-run data setup exit. */
    default boolean exitedByTitle() { return false; }
  }
  public interface Listener {
    void error(String message);
    void stateResult(boolean ok);
    default void finished() {}
    default void onFrameSizeChanged(int width, int height) {}
  }
  private static final java.util.concurrent.Semaphore CORE_LEASE = new java.util.concurrent.Semaphore(1, true);
  private boolean ownsCore;
  private final Engine engine;
  private final Listener listener;
  private final HandlerThread thread = new HandlerThread("PortableEmulator");
  private final Handler emulation;
  private final AtomicInteger buttons = new AtomicInteger();
  private final Object mailbox = new Object();
  private final short[] pcm = new short[8192];
  private short[] nativePcm = new short[512]; // Re-sized to the device burst before the pump starts.
  private final int nativeAudioChunkFrames;
  private final HandlerThread nativeAudioThread;
  private final Handler nativeAudioHandler;
  private volatile boolean nativeAudioStopped, nativeAudioPaused = true;
  private AudioTrack nativeAudioTrack;
  private int nativeAudioRate, nativeAudioFramesQueued;
  private boolean nativeAudioMuted;
  private long lastMidiPumpMs;
  private Bitmap picture;
  private Canvas pictureCanvas;
  private long generation;
  private int reportedFrameWidth, reportedFrameHeight;
  private volatile boolean paused = true, stopped, sound = true;
  private volatile int speed = 1;
  private volatile float simulationSpeed = 1.0f;
  private volatile int workBudgetMs = com.nokia.ultra.wie.WieSpeedPolicy.DEFAULT_WORK_BUDGET_MS;
  private final AtomicBoolean inputChanged = new AtomicBoolean();
  private boolean loaded;
  private double hz = 60;
  private AudioTrack audio;
  private int audioRate;
  private double deadline;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final HandlerThread rendererThread = new HandlerThread("PortableTextureEGL");
  private final Handler renderer;
  private final AtomicBoolean stopRequested = new AtomicBoolean();
  private final AtomicBoolean nativeAudioShutdownNotified = new AtomicBoolean();
  private volatile boolean renderPaused;
  private volatile RenderSession current;
  // UI owner only. Retained after stop until TextureView transfers texture ownership.
  private RenderSession outputSession;
  private volatile Graphics graphics = new Graphics("nearest", 2, "native");
  private volatile float lcdScaleRatio = 1;
  private volatile float lcdPixelScaleX = 1, lcdPixelScaleY = 1;
  public int[] guestFrameSize() {
    synchronized (mailbox) {
      return picture == null ? new int[] {0, 0} : new int[] {picture.getWidth(), picture.getHeight()};
    }
  }

  public void setTopAligned(boolean enabled) {
    topAligned = enabled;
    requestRender();
  }

  private volatile boolean topAligned;

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow(); getViewTreeObserver().addOnPreDrawListener(lcdGeometry);
  }
  @Override protected void onDetachedFromWindow() {
    getViewTreeObserver().removeOnPreDrawListener(lcdGeometry); super.onDetachedFromWindow();
  }
  private final android.view.ViewTreeObserver.OnPreDrawListener lcdGeometry = () -> {
    float sx = 1, sy = 1;
    android.view.View view = this;
    while (view != null) {
      sx *= Math.abs(view.getScaleX()); sy *= Math.abs(view.getScaleY());
      android.view.ViewParent parent = view.getParent();
      view = parent instanceof android.view.View ? (android.view.View) parent : null;
    }
    float ratio = sy > 0 ? sx / sy : 1;
    if (Float.isFinite(ratio) && ratio > 0 && Float.isFinite(sx) && Float.isFinite(sy) && sx > 0 && sy > 0
        && (Math.abs(ratio - lcdScaleRatio) > .0001f
            || Math.abs(sx - lcdPixelScaleX) > .0001f || Math.abs(sy - lcdPixelScaleY) > .0001f)) {
      lcdScaleRatio = ratio; lcdPixelScaleX = sx; lcdPixelScaleY = sy; requestRender();
    }
    return true;
  };

  private static final class Graphics {
    final String filter, aspect;
    final int upscale;
    Graphics(String filter, int upscale, String aspect) {
      this.filter = filter; this.upscale = upscale; this.aspect = aspect;
    }
  }

  private static final class OutputSize {
    final int width, height;
    OutputSize(int width, int height) {
      this.width = Math.max(1, width); this.height = Math.max(1, height);
    }
  }

  public PortableGameView(Context context, Engine engine, Listener listener) {
    super(context);
    this.engine = engine;
    this.listener = listener;
    if (engine.dedicatedNativeAudioPump()) {
      android.media.AudioManager manager = (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
      int deviceBurst = parsePositiveProperty(manager, "android.media.property.OUTPUT_FRAMES_PER_BUFFER");
      int deviceRate = parsePositiveProperty(manager, "android.media.property.OUTPUT_SAMPLE_RATE");
      nativeAudioChunkFrames = PortableAudioPumpPolicy.chunkFrames(deviceBurst, deviceRate);
      nativePcm = new short[nativeAudioChunkFrames * 2];
    } else {
      nativeAudioChunkFrames = 0;
    }
    setOpaque(true);
    setContentDescription("掌机游戏画面；使用机身方向键、确认键和游戏按键操作");
    setSurfaceTextureListener(this);
    rendererThread.start();
    renderer = new Handler(rendererThread.getLooper());
    thread.start();
    emulation = new Handler(thread.getLooper());
    if (engine.dedicatedNativeAudioPump()) {
      nativeAudioThread = new HandlerThread("PortableNativeAudio");
      nativeAudioThread.start();
      nativeAudioHandler = new Handler(nativeAudioThread.getLooper());
    } else {
      nativeAudioThread = null;
      nativeAudioHandler = null;
    }
    emulation.post(() -> {
      try {
        CORE_LEASE.acquire(); ownsCore = true;
        if (stopped) { cleanup(); return; }
        if (!engine.load()) throw new IllegalStateException("核心拒绝加载此游戏；请检查格式与所需 BIOS");
        loaded = true;
        engine.setSimulationSpeed(simulationSpeed);
        hz = engine.refreshRate();
        if (!Double.isFinite(hz) || hz < 20 || hz > 120) hz = 60;
        // The reference APK owns a separate native PCM pump; never block the guest scheduler on AudioTrack.
        if (nativeAudioHandler != null) nativeAudioHandler.post(nativeAudioPump);
        emulation.post(tick);
      } catch (Throwable failure) { fail(failure); }
    });
  }

  private static int parsePositiveProperty(android.media.AudioManager manager, String name) {
    if (manager == null) return 0;
    try {
      String value = manager.getProperty(name);
      int parsed = value == null ? 0 : Integer.parseInt(value.trim());
      return parsed > 0 ? parsed : 0;
    } catch (RuntimeException ignored) {
      return 0;
    }
  }

  private final Runnable nativeAudioPump = new Runnable() {
    @Override public void run() {
      if (nativeAudioStopped || stopped) {
        releaseNativeAudioTrack();
        if (!nativeAudioShutdownNotified.compareAndSet(false, true)) return;
        if (nativeAudioThread != null) nativeAudioThread.quitSafely();
        emulation.post(() -> { cleanup(); thread.quitSafely(); });
        return;
      }
      if (nativeAudioPaused) {
        if (nativeAudioTrack != null && nativeAudioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
          try { nativeAudioTrack.pause(); } catch (IllegalStateException ignored) { }
        }
        nativeAudioHandler.postDelayed(this, 20);
        return;
      }
      try {
        long now = SystemClock.uptimeMillis();
        if (now - lastMidiPumpMs >= 20) {
          engine.pumpMidi();
          lastMidiPumpMs = now;
        }
        int frames = Math.max(0, engine.audio(nativePcm));
        int rate = engine.sampleRate();
        if (rate < 8_000 || rate > 192_000) rate = 44_100;
        if (nativeAudioTrack == null || rate != nativeAudioRate) openNativeAudioTrack(rate);
        if (nativeAudioTrack == null) {
          nativeAudioHandler.postDelayed(this, 20);
          return;
        }
        boolean mute = !sound;
        if (nativeAudioMuted != mute) {
          nativeAudioMuted = mute;
          nativeAudioTrack.setStereoVolume(mute ? 0f : 1f, mute ? 0f : 1f);
        }
        int shorts = PortableAudioWritePolicy.requestedShorts(nativePcm.length, frames);
        if (shorts == 0) {
          nativeAudioHandler.postDelayed(this, 2);
          return;
        }
        // A paused streaming track may still hold a full buffer. Restart its
        // consumer before a blocking write, or neither write nor play can finish.
        if (nativeAudioTrack.getPlayState() == AudioTrack.PLAYSTATE_PAUSED)
          nativeAudioTrack.play();
        int offset = 0;
        while (offset < shorts && !nativeAudioStopped && !stopped && !nativeAudioPaused) {
          int written = nativeAudioTrack.write(nativePcm, offset, shorts - offset, AudioTrack.WRITE_BLOCKING);
          if (written <= 0) throw new IllegalStateException("WIE audio track stopped during PCM write");
          offset = PortableAudioWritePolicy.nextOffset(offset, written, shorts);
          nativeAudioFramesQueued += written / 2;
        }
        if (!nativeAudioPaused && nativeAudioTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING
            && PortableAudioPumpPolicy.shouldStartPlayback(nativeAudioFramesQueued)) {
          nativeAudioTrack.play();
        }
        nativeAudioHandler.post(this);
      } catch (Throwable failure) {
        android.util.Log.e("PortableNativeAudio", "Dedicated WIE audio pump failed; retrying", failure);
        releaseNativeAudioTrack();
        if (!nativeAudioStopped && !stopped) nativeAudioHandler.postDelayed(this, 100);
      }
    }
  };

  private void openNativeAudioTrack(int rate) {
    releaseNativeAudioTrack();
    int minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO,
        AudioFormat.ENCODING_PCM_16BIT);
    if (minimum <= 0) throw new IllegalStateException("WIE 输出采样率不受支持: " + rate);
    int bufferBytes = PortableAudioPumpPolicy.trackBufferBytes(minimum);
    if (android.os.Build.VERSION.SDK_INT >= 26) {
      android.media.AudioAttributes attributes = new android.media.AudioAttributes.Builder()
          .setUsage(android.media.AudioAttributes.USAGE_GAME)
          .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build();
      android.media.AudioFormat format = new android.media.AudioFormat.Builder()
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
          .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
      nativeAudioTrack = new AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
          .setBufferSizeInBytes(bufferBytes).setTransferMode(AudioTrack.MODE_STREAM)
          .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build();
    } else {
      nativeAudioTrack = new AudioTrack(AudioManager.STREAM_MUSIC, rate,
          AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
          bufferBytes, AudioTrack.MODE_STREAM);
    }
    if (nativeAudioTrack.getState() != AudioTrack.STATE_INITIALIZED) {
      releaseNativeAudioTrack();
      throw new IllegalStateException("WIE 专用音频轨初始化失败");
    }
    nativeAudioRate = rate;
    nativeAudioFramesQueued = 0;
    nativeAudioMuted = !sound;
    nativeAudioTrack.setStereoVolume(sound ? 1f : 0f, sound ? 1f : 0f);
  }

  /** AudioTrack creation and release belong exclusively to the native-audio owner thread. */
  private void releaseNativeAudioTrack() {
    if (nativeAudioTrack != null) {
      try { if (nativeAudioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) nativeAudioTrack.stop(); }
      catch (IllegalStateException ignored) { }
      nativeAudioTrack.release();
      nativeAudioTrack = null;
    }
    nativeAudioRate = nativeAudioFramesQueued = 0;
  }

  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (stopped || !loaded) return;
      if (paused) { deadline = 0; emulation.postDelayed(this, 30); return; }
      try {
        long tickStarted = SystemClock.uptimeMillis();
        boolean inputPending = inputChanged.getAndSet(false);
        engine.input(buttons.get());
        for (int i = 0; i < speed; i++) {
          engine.step();
          if (engine.exitedByTitle()) {
            stop();
            main.post(listener::finished);
            return;
          }
          int frames = 0;
          if (nativeAudioHandler == null) {
            frames = engine.audio(pcm); // Non-WIE cores retain the existing owner-thread audio route.
            updateAudio(engine.sampleRate());
            if (!paused && !stopped && sound && audio != null && speed == 1 && frames > 0)
              writeAudio(frames);
          }
        }
        double reportedHz = engine.refreshRate();
        if (Double.isFinite(reportedHz) && reportedHz >= 20 && reportedHz <= 120) hz = reportedHz;
        Bitmap source = engine.frame();
        if (source != null) {
          int sourceWidth = source.getWidth(), sourceHeight = source.getHeight();
          boolean sizeChanged = sourceWidth > 0 && sourceHeight > 0
              && (sourceWidth != reportedFrameWidth || sourceHeight != reportedFrameHeight);
          if (sizeChanged) { reportedFrameWidth = sourceWidth; reportedFrameHeight = sourceHeight; }
          synchronized (mailbox) {
          if (picture == null || picture.getWidth() != source.getWidth() || picture.getHeight() != source.getHeight()) {
            if (picture != null) picture.recycle();
            picture = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
            pictureCanvas = new Canvas(picture);
          }
          pictureCanvas.drawBitmap(source, 0, 0, null);
          generation++;
         }
          if (sizeChanged) {
            final int changedWidth = sourceWidth, changedHeight = sourceHeight;
            main.post(() -> { if (!stopped) listener.onFrameSizeChanged(changedWidth, changedHeight); });
          }
        }
        requestRender();
        long tickDuration = SystemClock.uptimeMillis() - tickStarted;
        long now = SystemClock.uptimeMillis();
        if (engine.referenceScheduler()) {
          int delay = com.nokia.ultra.wie.WieTickPolicy.nextDelayMs(
              tickDuration, inputPending || inputChanged.get(), engine.sleepHintMs());
          if (delay < 0) emulation.post(this);
          else emulation.postDelayed(this, delay);
        } else {
          if (deadline == 0 || deadline < now - 100) deadline = now;
          deadline += 1000.0 / hz;
          emulation.postAtTime(this, Math.max(now + 1, Math.round(deadline)));
        }
      } catch (Throwable failure) { fail(failure); }
    }
  };

  /** Only Korean native PCM requests lossless back-pressure; console cores keep their old policy. */
  private void writeAudio(int frames) {
    if (audio == null || frames <= 0) return;
    int requested = PortableAudioWritePolicy.requestedShorts(pcm.length, frames);
    if (!engine.blockingAudioWrites()) {
      audio.write(pcm, 0, requested, AudioTrack.WRITE_NON_BLOCKING);
      return;
    }
    int offset = 0;
    while (offset < requested && !paused && !stopped && sound && speed == 1) {
      int written = audio.write(pcm, offset, requested - offset, AudioTrack.WRITE_BLOCKING);
      if (written <= 0) {
        android.util.Log.w("PortableGame", "Blocking PCM write stopped at " + offset + "/" + requested);
        break;
      }
      offset = PortableAudioWritePolicy.nextOffset(offset, written, requested);
    }
  }

  /** Owner thread only. A new WIE wave may change the output sample rate at any tick. */
  private void updateAudio(int reportedRate) {
    int rate = reportedRate >= 8000 && reportedRate <= 192000 ? reportedRate : 0;
    if (rate == audioRate) return;
    if (audio != null) { audio.pause(); audio.flush(); audio.release(); audio = null; }
    audioRate = rate;
    if (rate == 0 || stopped) return;
    try {
      int minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
      if (minimum <= 0) throw new IllegalStateException("不支持的音频采样率 " + rate);
      audio = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO,
          AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum * 2, rate / 20 * 4), AudioTrack.MODE_STREAM);
      if (audio.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("音频输出初始化失败");
      if (!paused && sound && speed == 1) audio.play();
    } catch (RuntimeException failure) {
      if (audio != null) { audio.release(); audio = null; }
      android.util.Log.w("PortableGame", "音频输出不可用；游戏继续运行", failure);
    }
  }

  private void fail(Throwable failure) {
    stop();
    main.post(() -> listener.error(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
  }
  public void setButton(int bit, boolean down) {
    inputChanged.set(true);
    int old, next;
    do { old = buttons.get(); next = down ? old | bit : old & ~bit; } while (!buttons.compareAndSet(old, next));
    if (next == 0) releaseInputOnOwner();
  }
  /** Replace the complete body-key state atomically, including overlapping key releases. */
  public void setButtons(int mask) {
    inputChanged.set(true);
    buttons.set(mask);
    if (mask == 0) releaseInputOnOwner();
  }
  public void releaseButtons() { setButtons(0); }
  private void releaseInputOnOwner() {
    emulation.post(() -> {
      try { if (loaded && ownsCore && buttons.get() == 0) engine.input(0); }
      catch (Throwable failure) { if (!stopped) fail(failure); }
    });
  }
  public void setSimulationSpeed(float value) {
    simulationSpeed = WieSpeedPolicy.toSpeed(WieSpeedPolicy.fromSpeed(value));
    emulation.post(() -> {
      try { if (loaded && !stopped) engine.setSimulationSpeed(simulationSpeed); }
      catch (Throwable failure) { fail(failure); }
    });
  }
  public void setWorkBudgetMs(int value) {
    workBudgetMs = WieSpeedPolicy.normalizeWorkBudgetMs(value);
    emulation.post(() -> {
      try { if (loaded && !stopped) engine.setWorkBudgetMs(workBudgetMs); }
      catch (Throwable failure) { fail(failure); }
    });
  }
  public void setPaused(boolean value) {
    paused = value;
    if (nativeAudioHandler != null) nativeAudioPaused = value;
    if (value) releaseButtons();
    emulation.post(() -> {
      if (audio != null) {
        if (value || !sound || speed != 1) { audio.pause(); audio.flush(); }
        else audio.play();
      }
    });
  }
  public void configure(String value, int scale, String ratio, boolean audible, int fastForward,
      float nextSimulationSpeed) {
    int nextSpeed = Math.max(1, Math.min(4, fastForward));
    float nextClock = com.nokia.ultra.wie.WieSpeedPolicy.toSpeed(
        com.nokia.ultra.wie.WieSpeedPolicy.fromSpeed(nextSimulationSpeed));
    boolean audioChanged = sound != audible || speed != nextSpeed;
    sound = audible; speed = nextSpeed; simulationSpeed = nextClock;
    if (loaded) emulation.post(() -> {
      try {
        if (!stopped) {
          engine.setSimulationSpeed(simulationSpeed);
          engine.setWorkBudgetMs(workBudgetMs);
        }
      } catch (Throwable failure) { fail(failure); }
    });
    if (audioChanged) emulation.post(() -> {
      if (audio != null) {
        audio.pause(); audio.flush();
        if (!paused && !stopped && sound && speed == 1) audio.play();
      }
    });
    graphics = new Graphics(GameGraphicsPolicy.normalizeFilter(value),
        GameGraphicsPolicy.normalizeUpscale(scale), ratio);
    requestRender();
  }
  public void state(boolean save, int slot, String path) {
    emulation.post(() -> {
      boolean ok = false;
      try { if (loaded && !stopped) ok = engine.state(save, slot, path); }
      catch (Throwable failure) { android.util.Log.w("PortableGame", "存档操作失败", failure); }
      final boolean result = ok; main.post(() -> listener.stateResult(result));
    });
  }
  public static final int DISK_QUERY = 0, DISK_INSERT = 1, DISK_SIDE = 2;
  public interface DiskResult { void result(boolean ok, int count, int side, boolean inserted); }
  public void disk(int action, int value, DiskResult callback) {
    emulation.post(() -> {
      boolean ok = false, inserted = false; int count = 0, side = -1;
      try {
        if (loaded && !stopped) {
          ok = action == DISK_QUERY || (action == DISK_INSERT ? engine.diskInserted(value != 0) : action == DISK_SIDE && engine.diskSide(value));
          count = engine.diskCount(); side = engine.diskSide(); inserted = engine.diskInserted();
        }
      } catch (Throwable failure) { android.util.Log.w("PortableGame", "磁碟机操作失败", failure); }
      final boolean done = ok, present = inserted; final int sides = count, selected = side;
      main.post(() -> callback.result(done, sides, selected, present));
    });
  }

  public void resetGame() {
    emulation.post(() -> {
      try { if (loaded && !stopped) { engine.reset(); deadline = 0; if (audio != null) { audio.pause(); audio.flush(); if (!paused && sound && speed == 1) audio.play(); } } }
      catch (Throwable failure) { fail(failure); }
    });
  }
  public void stop() {
    if (!stopRequested.compareAndSet(false, true)) return;
    stopped = true; releaseButtons();
    main.post(() -> {
      RenderSession session = current;
      current = null;
      renderer.post(() -> {
        if (session != null) session.dispose();
        rendererThread.quitSafely();
      });
    });
    emulation.removeCallbacks(tick);
    if (nativeAudioHandler != null) {
      nativeAudioStopped = true;
      nativeAudioHandler.removeCallbacks(nativeAudioPump);
      nativeAudioHandler.post(nativeAudioPump); // Release nativeRenderAudio before closing its core.
    } else {
      emulation.post(() -> { cleanup(); thread.quitSafely(); });
    }
  }
  private void cleanup() {
    try { if (ownsCore) { try { if (loaded) engine.input(0); } finally { engine.close(); } } }
    catch (Throwable failure) { android.util.Log.w("PortableGame", "关闭核心失败", failure); }
    finally {
      loaded = false;
      try { if (audio != null) audio.release(); }
      catch (RuntimeException failure) { android.util.Log.w("PortableGame", "释放音频失败", failure); }
      audio = null; audioRate = 0;
      synchronized (mailbox) {
        if (picture != null && !picture.isRecycled()) picture.recycle();
        picture = null; pictureCanvas = null;
      }
      if (ownsCore) { ownsCore = false; CORE_LEASE.release(); }
    }
  }

  /** Activity lifecycle pauses only presentation; game pause remains setPaused's policy. */
  public void onPause() { renderPaused = true; }
  public void onResume() { renderPaused = false; requestRender(); }

  private void requestRender() {
    RenderSession session = current;
    if (session != null && !stopped && !renderPaused) session.requestDraw();
  }

  @Override public void onSurfaceTextureAvailable(SurfaceTexture output, int width, int height) {
    if (stopped) return; // TextureView retains ownership when no session is created.
    RenderSession previous = outputSession;
    if (previous != null && previous.output == output) {
      current = previous; previous.resize(getWidth(), getHeight()); return;
    }
    if (previous != null) renderer.post(previous::dispose);
    RenderSession session = new RenderSession(output, getWidth(), getHeight());
    outputSession = session;
    current = session;
    session.requestDraw();
  }

  @Override public void onSurfaceTextureSizeChanged(SurfaceTexture output, int width, int height) {
    RenderSession session = current;
    if (session != null && session.output == output) session.resize(getWidth(), getHeight());
  }

  @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    RenderSession session = current;
    if (session != null) session.resize(w, h);
  }

  @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture output) {
    RenderSession session = outputSession;
    if (session == null || session.output != output) return true;
    if (current == session) current = null;
    outputSession = null;
    session.releaseOutputWhenDisposed();
    renderer.post(session::dispose);
    // EGL owns the texture until asynchronous disposal completes. Never wait on the UI.
    return false;
  }

  @Override public void onSurfaceTextureUpdated(SurfaceTexture output) { }

  private final class RenderSession {
    final SurfaceTexture output;
    final AtomicBoolean drawQueued = new AtomicBoolean();
    volatile OutputSize outputSize;
    OutputSize appliedSize;
    OutputSize appliedBufferSize;
    boolean initialized, disposed, failed;
    EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    EGLContext context = EGL14.EGL_NO_CONTEXT;
    EGLSurface window = EGL14.EGL_NO_SURFACE;
    Surface surface;
    // Also handles TextureView destruction after the render owner has quit.
    final PortableTextureLifetime lifetime;
    private final float[] vertices = new float[16];
    private long uploaded = -1;

    RenderSession(SurfaceTexture output, int width, int height) {
      this.output = output;
      lifetime = new PortableTextureLifetime(output::release);
      outputSize = new OutputSize(width, height);
    }

    void resize(int w, int h) {
      outputSize = new OutputSize(w, h);
      requestDraw();
    }

    void requestDraw() {
      if (stopped || renderPaused || !drawQueued.compareAndSet(false, true)) return;
      if (!renderer.post(() -> {
        drawQueued.set(false);
        if (disposed || failed || stopped || renderPaused || current != this) return;
        try {
          if (!initialized) initialize();
          if (!EGL14.eglMakeCurrent(display, window, window, context)) throw eglFailure("make current");
          OutputSize size = outputSize;
          Graphics currentGraphics = graphics;
          int[] buffer = PortablePresentation.outputSize(size.width, size.height,
              currentGraphics.upscale, maxTextureSize);
          OutputSize bufferSize = new OutputSize(buffer[0], buffer[1]);
          boolean resized = appliedSize != size || appliedBufferSize == null
              || appliedBufferSize.width != bufferSize.width || appliedBufferSize.height != bufferSize.height;
          output.setDefaultBufferSize(bufferSize.width, bufferSize.height);
          viewportWidth = bufferSize.width; viewportHeight = bufferSize.height;
          drawFrame();
          if (!EGL14.eglSwapBuffers(display, window)) throw eglFailure("swap buffers");
          appliedSize = size; appliedBufferSize = bufferSize;
          if (resized) requestDraw();
        } catch (Throwable failure) {
          failed = true;
          dispose();
          if (!stopped && current == this) fail(failure);
        }
      })) drawQueued.set(false);
    }

    private void initialize() {
      display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
      if (display == EGL14.EGL_NO_DISPLAY) throw eglFailure("get display");
      int[] versions = new int[2];
      if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) throw eglFailure("initialize");
      int[] attributes = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
          EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
          EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
          EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
      EGLConfig[] configs = new EGLConfig[1];
      int[] count = new int[1];
      if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] < 1)
        throw eglFailure("choose config");
      context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
          new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
      if (context == EGL14.EGL_NO_CONTEXT) throw eglFailure("create context");
      OutputSize size = outputSize;
      int[] initialBuffer = PortablePresentation.outputSize(size.width, size.height,
          graphics.upscale, 2048);
      appliedSize = size;
      appliedBufferSize = new OutputSize(initialBuffer[0], initialBuffer[1]);
      output.setDefaultBufferSize(appliedBufferSize.width, appliedBufferSize.height);
      surface = new Surface(output);
      window = EGL14.eglCreateWindowSurface(display, configs[0], surface,
          new int[] {EGL14.EGL_NONE}, 0);
      if (window == EGL14.EGL_NO_SURFACE) throw eglFailure("create window");
      if (!EGL14.eglMakeCurrent(display, window, window, context)) throw eglFailure("make current");
      EGL14.eglSwapInterval(display, 1);
      initializeRenderer();
      int[] backing = PortablePresentation.outputSize(size.width, size.height,
          graphics.upscale, maxTextureSize);
      appliedBufferSize = new OutputSize(backing[0], backing[1]);
      output.setDefaultBufferSize(appliedBufferSize.width, appliedBufferSize.height);
      viewportWidth = appliedBufferSize.width; viewportHeight = appliedBufferSize.height;
      initialized = true;
    }

    private IllegalStateException eglFailure(String operation) {
      return new IllegalStateException("游戏画面 EGL " + operation + " failed: 0x"
          + Integer.toHexString(EGL14.eglGetError()));
    }

    void dispose() {
      if (disposed) return;
      disposed = true;
      try {
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT
            && window != EGL14.EGL_NO_SURFACE
            && EGL14.eglMakeCurrent(display, window, window, context)) releaseRenderer();
      } catch (Throwable failure) {
        android.util.Log.w("PortableGame", "释放游戏 GL 资源失败", failure);
      } finally {
        if (display != EGL14.EGL_NO_DISPLAY) {
          EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
          if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
          if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
          EGL14.eglTerminate(display);
        }
        EGL14.eglReleaseThread();
        window = EGL14.EGL_NO_SURFACE; context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY;
        if (surface != null) { surface.release(); surface = null; }
        lifetime.eglDisposed();
      }
    }

    void releaseOutputWhenDisposed() { lifetime.requestRelease(); }

    private int texture, textureWidth, textureHeight, viewportWidth, viewportHeight;
    private String applied = "", filter = "nearest", aspect = "native";
    private int upscale = 2;
    private PresentationPostProcessor processor, presenter, fallbackProcessor;
    private int presentationTexture, presentationFramebuffer, presentationWidth, presentationHeight;
    private int maxTextureSize = 1;
    private String presentationKey = "", loggedFallback = "", stageKey = "", lcdKey = "", directKey = "";
    private final int[] glId = new int[1];
    private final FloatBuffer quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final FloatBuffer stagingQuad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

    private void initializeRenderer() {
      // A lost context owns none of the old object IDs.
      processor = presenter = fallbackProcessor = null; applied = ""; textureWidth = textureHeight = 0; uploaded = -1;
      presentationTexture = presentationFramebuffer = presentationWidth = presentationHeight = 0;
      presentationKey = loggedFallback = stageKey = lcdKey = directKey = "";
      GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, glId, 0); maxTextureSize = Math.max(1, glId[0]);
      stagingQuad.clear(); stagingQuad.put(PortablePresentation.stagingVertices()).flip();
      int[] id = new int[1]; GLES20.glGenTextures(1, id, 0); texture = id[0];
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
    }
    private void drawFrame() {
      Graphics options = graphics;
      filter = options.filter; upscale = options.upscale; aspect = options.aspect;
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
      GLES20.glViewport(0, 0, viewportWidth, viewportHeight);
      GLES20.glClearColor(0, 0, 0, 1); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
      if (stopped || viewportWidth < 1 || viewportHeight < 1) return;
      synchronized (mailbox) {
        if (picture == null) return;
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        if (textureWidth != picture.getWidth() || textureHeight != picture.getHeight()) {
          textureWidth = picture.getWidth(); textureHeight = picture.getHeight();
          GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0); uploaded = generation;
        } else if (uploaded != generation) {
          GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, picture); uploaded = generation;
        }
      }
      String requested = GameGraphicsPolicy.normalizeFilter(filter);
      String bufferFilter = GameGraphicsPolicy.lcdBufferFilter(requested);
      String outputFilter = GameGraphicsPolicy.lcdOutputFilter(requested);
      String key = bufferFilter + ":" + upscale;
      if (!key.equals(stageKey)) {
        if (processor != null) processor.release();
        processor = new PresentationPostProcessor(new PresentationPolicy(bufferFilter, upscale));
        stageKey = key;
      }
      String presenterKey = outputFilter + ":" + upscale;
      if (!presenterKey.equals(lcdKey)) {
        if (presenter != null) presenter.release();
        presenter = new PresentationPostProcessor(new PresentationPolicy(outputFilter, 1));
        lcdKey = presenterKey;
      }
      OutputSize logical = outputSize;
      float samplingX = lcdPixelScaleX * logical.width / Math.max(1f, viewportWidth);
      float samplingY = lcdPixelScaleY * logical.height / Math.max(1f, viewportHeight);
      processor.setDisplayPixelScale(samplingX, samplingY);
      presenter.setDisplayPixelScale(samplingX, samplingY);
      presenter.setFinalLinearSampling(upscale > 1);
      float desired = (float) textureWidth / textureHeight;
      if ("4:3".equals(aspect)) desired = 4f / 3;
      else if ("16:9".equals(aspect)) desired = 16f / 9;
      else if ("1:1".equals(aspect)) desired = 1;
      float x = 1, y = 1;
      if (!"stretch".equals(aspect)) {
        float[] fitted = PortablePresentation.fit(viewportWidth, viewportHeight, desired, lcdScaleRatio);
        x = fitted[0]; y = fitted[1];
      }
      quad.clear();
             float yOffset = PortableFramePlacement.verticalOffset(y, topAligned);
       vertices[0] = -x;
       vertices[1] = y + yOffset; vertices[2] = 0; vertices[3] = 0;
      vertices[4] = -x; vertices[5] = -y + yOffset; vertices[6] = 0; vertices[7] = 1;
      vertices[8] = x; vertices[9] = y + yOffset; vertices[10] = 1; vertices[11] = 0;
      vertices[12] = x; vertices[13] = -y + yOffset; vertices[14] = 1; vertices[15] = 1;
      quad.put(vertices).flip();
      // Only the destination raster changes: all filter taps continue to use native input pixels.
      if (ensurePresentation()) {
        processor.drawToFramebuffer(texture, textureWidth, textureHeight, textureWidth, textureHeight,
            stagingQuad, presentationWidth, presentationHeight, presentationFramebuffer);
        int error = GLES20.glGetError();
        if (error == GLES20.GL_NO_ERROR) {
          presenter.draw(presentationTexture, presentationWidth, presentationHeight,
              presentationWidth, presentationHeight, quad, viewportWidth, viewportHeight);
          logFallback(processor.getFallbackReason());
          return;
        }
        android.util.Log.w("PortableGame", "高清呈现 GL 错误 0x" + Integer.toHexString(error) + "；改用原生画面直接呈现");
        deletePresentation(); // Keep the attempt key: do not retry a failing allocation every frame.
      }
      if (!requested.equals(directKey)) {
        if (fallbackProcessor != null) fallbackProcessor.release();
        fallbackProcessor = new PresentationPostProcessor(new PresentationPolicy(requested, upscale));
        directKey = requested;
      }
      fallbackProcessor.setDisplayPixelScale(samplingX, samplingY);
      fallbackProcessor.draw(texture, textureWidth, textureHeight, textureWidth, textureHeight, quad,
          viewportWidth, viewportHeight);
      logFallback(fallbackProcessor.getFallbackReason());
    }

    private boolean ensurePresentation() {
      // The selected multiplier controls the SurfaceTexture backing raster as well as
      // this framebuffer; never enlarge only an intermediate and immediately shrink it.
      int[] size = {viewportWidth, viewportHeight};
      String key = textureWidth + ":" + textureHeight + ":" + size[0] + ":" + size[1]
          + ":" + maxTextureSize;
      if (key.equals(presentationKey)) return presentationFramebuffer != 0;
      presentationKey = key;
      if ((long) textureWidth * upscale != size[0] || (long) textureHeight * upscale != size[1])
        android.util.Log.w("PortableGame", "高清呈现 " + upscale + "× 超过 GPU/8MP 限制；实际 " + size[0] + "×" + size[1]);
      if (presentationFramebuffer != 0 && presentationWidth == size[0] && presentationHeight == size[1]) return true;
      deletePresentation();
      // Isolate allocation errors from previous upload/filter calls.
      for (int i = 0; i < 16 && GLES20.glGetError() != GLES20.GL_NO_ERROR; i++) { }
      GLES20.glGenTextures(1, glId, 0); presentationTexture = glId[0];
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, presentationTexture);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
      GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size[0], size[1], 0,
          GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
      GLES20.glGenFramebuffers(1, glId, 0); presentationFramebuffer = glId[0];
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, presentationFramebuffer);
      GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
          GLES20.GL_TEXTURE_2D, presentationTexture, 0);
      boolean ok = presentationTexture != 0 && presentationFramebuffer != 0
          && GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
          && GLES20.glGetError() == GLES20.GL_NO_ERROR;
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
      if (!ok) {
        deletePresentation();
        android.util.Log.w("PortableGame", "高清呈现缓冲分配失败；改用原生画面直接呈现");
        return false;
      }
      presentationWidth = size[0]; presentationHeight = size[1];
      android.util.Log.i("PortableGame", "高清呈现 " + upscale + "×：原生 " + textureWidth + "×" + textureHeight
          + " → SurfaceTexture " + presentationWidth + "×" + presentationHeight);
      return true;
    }

    private void logFallback(String reason) {
      if (!reason.equals(loggedFallback)) {
        loggedFallback = reason;
        if (!reason.isEmpty()) android.util.Log.w("PortableGame", "滤镜降级：" + reason);
      }
    }

    private void releaseRenderer() {
      deletePresentation();
      if (processor != null) { processor.release(); processor = null; }
      if (presenter != null) { presenter.release(); presenter = null; }
      if (fallbackProcessor != null) { fallbackProcessor.release(); fallbackProcessor = null; }
      if (texture != 0) { glId[0] = texture; GLES20.glDeleteTextures(1, glId, 0); texture = 0; }
      applied = presentationKey = stageKey = lcdKey = directKey = "";
    }

    private void deletePresentation() {
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
      if (presentationFramebuffer != 0) {
        glId[0] = presentationFramebuffer; GLES20.glDeleteFramebuffers(1, glId, 0);
      }
      if (presentationTexture != 0) {
        glId[0] = presentationTexture; GLES20.glDeleteTextures(1, glId, 0);
      }
      presentationTexture = presentationFramebuffer = presentationWidth = presentationHeight = 0;
    }
  }
}
