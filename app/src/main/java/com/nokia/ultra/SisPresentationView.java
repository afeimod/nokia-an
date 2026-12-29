package com.nokia.ultra;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;

import androidx.annotation.AnyThread;
import androidx.annotation.UiThread;
import androidx.annotation.WorkerThread;

import javax.microedition.lcdui.graphics.PresentationPolicy;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Host-only SIS presentation. EKA owns rendering into the input Surface but never owns its lifetime.
 * The TextureView's own SurfaceTexture is exclusively the EGL output, NOT the EKA producer.
 * All EGL/GLES operations run on one private thread; guest screen modes are never changed here.
 */
public final class SisPresentationView extends TextureView {
  @UiThread
  public interface Listener {
    void onSurfaceReady(Surface surface);
    void onSurfaceSizeChanged();
    void onSurfaceDestroyed();
    void onRenderError(String message);
    /** Fatal EGL/basic-render failure; default keeps existing listeners source compatible. */
    default void onRenderFatal(String message) { onRenderError(message); }
  }

  private final Listener listener;
  private volatile GraphicsChoice graphicsChoice;
  private volatile String graphicsStatus = "等待首帧滤镜输出";
  private String bufferMode = "等待内核";

  @UiThread
  void setBufferMode(boolean nativeScale, boolean known) {
    bufferMode = !nativeScale ? "兼容模式（按固件默认尺寸）" : known ? "EKA 原生模式" : "等待 EKA 报告屏幕尺寸";
  }

  @UiThread
  public String getGraphicsStatus() {
    Size size = sourceSize;
    if (size.width == 1 && size.height == 1) return "请求 " + graphicsChoice.renderScale + "×，等待首帧。";
    return "请求 " + graphicsChoice.renderScale + "×，" + bufferMode + "。输出缓冲 "
        + size.width + "×" + size.height + "。" + graphicsStatus;
  }
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final HandlerThread renderThread;
  private final Handler renderHandler;
  private final AtomicBoolean releaseRequested = new AtomicBoolean();
  private volatile Session current;
  // Retained through explicit release until TextureView returns ownership of its output texture.
  private Session outputSession;
  private volatile Size sourceSize = new Size(1, 1);
  private volatile Scale displayScale = new Scale(1, 1);
  private volatile boolean stretchToFill;
  private final AtomicLong touchGeometryRevision = new AtomicLong();
  private volatile PresentedTouchViewport presentedTouchViewport;
  private long nextGeneration;

  private final class PresentedTouchViewport {
    final long revision;
    final Session owner;
    final SisPresentationMath.TouchViewport geometry;
    PresentedTouchViewport(long revision, Session owner, SisPresentationMath.TouchViewport geometry) {
      this.revision = revision; this.owner = owner; this.geometry = geometry;
    }
  }

  @AnyThread
  private void invalidateTouchViewport() {
    touchGeometryRevision.incrementAndGet();
    presentedTouchViewport = null;
  }

  SisPresentationMath.TouchViewport getTouchViewport() {
    PresentedTouchViewport snapshot = presentedTouchViewport;
    Session active = current;
    return snapshot != null && snapshot.revision == touchGeometryRevision.get()
        && snapshot.owner == active && active != null && isCurrent(active)
        ? snapshot.geometry : null;
  }
  // Published/cleared only on UI. Never use these to issue GL commands.
  private Surface inputSurface;
  private SurfaceTexture inputTexture;

  @UiThread
  public SisPresentationView(Context context, String filter, int upscale, Listener listener) {
    this(context, filter, upscale, false, listener);
  }

  @UiThread
  SisPresentationView(Context context, String filter, int upscale, boolean autoBitmap, Listener listener) {
    super(context);
    this.listener = listener;
    graphicsChoice = new GraphicsChoice(filter, upscale, autoBitmap);
    setOpaque(false);
    renderThread = new HandlerThread("SisPresentation-EGL");
    renderThread.start();
    renderHandler = new Handler(renderThread.getLooper());
    super.setSurfaceTextureListener(new SurfaceTextureListener() {
      @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        createSession(texture, Math.max(1, getWidth()), Math.max(1, getHeight()));
      }

      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        Session session = current;
        if (session == null || session.outputTexture != texture || releaseRequested.get()) return;
        // TextureView may report a buffer resize after setDefaultBufferSize. Only View bounds
        // describe layout; feeding a physical buffer back here applies the LCD scale twice.
        int localWidth = Math.max(1, getWidth());
        int localHeight = Math.max(1, getHeight());
        invalidateTouchViewport();
        renderHandler.post(() -> session.resizeOutput(localWidth, localHeight));
        if (listener != null) listener.onSurfaceSizeChanged();
      }

      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        Session session = outputSession;
        if (session == null || session.outputTexture != texture) return true;
        outputSession = null;
        invalidateTouchViewport();
        boolean notify = current == session;
        // Invalidate queued UI callbacks BEFORE synchronously letting EKA detach its producer.
        current = null;
        inputSurface = null;
        inputTexture = null;
        try {
          if (notify && listener != null) listener.onSurfaceDestroyed();
        } finally {
          // Also works after explicit release has already terminated the render thread.
          session.releaseOutputWhenDisposed();
          renderHandler.post(() -> session.dispose(false));
        }
        return false;
      }

      @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
    });
  }

  /** The internal listener is part of the EGL lifecycle and must not be replaced by a host. */
  @Override public final void setSurfaceTextureListener(SurfaceTextureListener listener) {
    throw new UnsupportedOperationException("Use SisPresentationView.Listener");
  }

  /**
   * Changes ONLY the native producer's host buffer size. Invoke before Emulator.surfaceChanged.
   * setDefaultBufferSize is synchronous and does not require the consumer EGL context to be current.
   */
  @UiThread
  public void setSourceSize(int width, int height) {
    if (releaseRequested.get()) return;
    Size size = new Size(Math.max(1, width), Math.max(1, height));
    if (sourceSize.width != size.width || sourceSize.height != size.height) invalidateTouchViewport();
    sourceSize = size;
    SurfaceTexture texture = inputTexture;
    if (texture != null) texture.setDefaultBufferSize(size.width, size.height);
    Session session = current;
    if (session != null) renderHandler.post(() -> session.resizeSource(size));
  }

  /** Compensates a nonuniform LCD ancestor transform when fitting the physical source image. */
  @UiThread
  public void setDisplayPixelScale(float scaleX, float scaleY) {
    if (releaseRequested.get()) return;
    float x = SisPresentationMath.validScale(scaleX);
    float y = SisPresentationMath.validScale(scaleY);
    Scale previous = displayScale;
    if (previous.x == x && previous.y == y) return;
    displayScale = new Scale(x, y);
    invalidateTouchViewport();
    Session session = current;
    if (session != null) renderHandler.post(session::requestDraw);
  }

  /** Changes host geometry and redraws the retained frame without resizing the producer. */
  @UiThread
  public void setStretchToFill(boolean stretch) {
    if (releaseRequested.get() || stretchToFill == stretch) return;
    stretchToFill = stretch;
    invalidateTouchViewport();
    Session session = current;
    if (session != null) renderHandler.post(session::requestDraw);
  }

  /** Changes display filters on the existing EGL session, including its last static frame. */
  @UiThread
  public void updateGraphics(String filter, int renderScale) {
    updateGraphics(filter, renderScale, false);
  }

  @UiThread
  void updateGraphics(String filter, int renderScale, boolean autoBitmap) {
    if (releaseRequested.get()) return;
    GraphicsChoice next = new GraphicsChoice(filter, renderScale, autoBitmap);
    GraphicsChoice previous = graphicsChoice;
    if (previous.sameAs(next)) return;
    graphicsChoice = next;
    Session session = current;
    if (session != null) renderHandler.post(session::requestDraw);
  }

  /**
   * Repaints the retained guest frame after a host editor/IME or window temporarily covered us.
   * No producer buffer is required: static SIS dialogs may not submit another frame until a key
   * arrives. Keep the existing producer Surface and EGL session instead of forcing guest restart.
   */
  @UiThread
  public void requestPresentationRedraw() {
    if (releaseRequested.get()) return;
    Session session = current;
    if (session == null) return;
    int width = Math.max(1, getWidth());
    int height = Math.max(1, getHeight());
    // TextureView can rewrite its buffer geometry while an IME resizes the window, even if the
    // original layout dimensions are restored. resizeOutput reasserts that geometry before swap.
    renderHandler.post(() -> session.resizeOutput(width, height));
    invalidate();
  }

  @Override
  public void onWindowFocusChanged(boolean hasWindowFocus) {
    super.onWindowFocusChanged(hasWindowFocus);
    if (hasWindowFocus) requestPresentationRedraw();
  }

  @Override
  protected void onWindowVisibilityChanged(int visibility) {
    super.onWindowVisibilityChanged(visibility);
    // View constructors can dispatch this callback before our fields have been initialized.
    if (visibility == VISIBLE && releaseRequested != null) requestPresentationRedraw();
  }

  private static final class GraphicsChoice {
    final String filter;
    final int renderScale;
    final boolean fixedBitmap;
    final boolean adaptiveBitmap;
    GraphicsChoice(String filter, int renderScale, boolean autoBitmap) {
      this.renderScale = GameGraphicsPolicy.normalizeUpscale(renderScale);
      fixedBitmap = GameGraphicsPolicy.SIS_FIXED.equals(filter) && this.renderScale > 1;
      adaptiveBitmap = autoBitmap && !fixedBitmap && this.renderScale >= 2 && this.renderScale <= 4;
      this.filter = fixedBitmap ? "hq" + Math.min(4, this.renderScale) + "x"
          : GameGraphicsPolicy.effectiveFilter(filter, this.renderScale);
    }

    boolean sameAs(GraphicsChoice other) {
      return renderScale == other.renderScale && fixedBitmap == other.fixedBitmap
          && adaptiveBitmap == other.adaptiveBitmap && filter.equals(other.filter);
    }

    int sampleDivisor(int width, int height) {
      return fixedBitmap && width % renderScale == 0 && height % renderScale == 0 ? renderScale : 1;
    }
  }

  /** Borrowed Surface: the host must detach EKA before destruction and must never release it. */
  @UiThread public Surface getInputSurface() { return inputSurface; }

  /** Producer texture for identity/readiness checks; NOT TextureView.getSurfaceTexture(). */
  @UiThread public SurfaceTexture getInputSurfaceTexture() { return inputTexture; }

  /**
   * Idempotent explicit end of life. Detach/re-attach alone does not call this method.
   * UI detach is synchronous when called on UI; GL deletion and thread termination are queued.
   */
  @AnyThread
  @android.annotation.SuppressLint("WrongThread") // The main-Looper guard proves the direct branch is UI.
  public void release() {
    if (!releaseRequested.compareAndSet(false, true)) return;
    if (Looper.myLooper() == Looper.getMainLooper()) releaseOnUi();
    else ui.post(this::releaseOnUi);
  }

  @UiThread
  private void releaseOnUi() {
    invalidateTouchViewport();
    Session session = current;
    current = null;
    inputSurface = null;
    inputTexture = null;
    try {
      if (session != null && listener != null) listener.onSurfaceDestroyed();
    } finally {
      renderHandler.post(() -> {
        // The still-attached TextureView continues to own its output SurfaceTexture.
        if (session != null) session.dispose(false);
      });
      // A listener may re-enter release() from onSurfaceDestroyed/onRenderFatal. Let the current
      // UI callback's finally block enqueue its cleanup before the final render-thread shutdown.
      ui.post(() -> renderHandler.post(renderThread::quitSafely));
    }
  }

  @UiThread
  private void createSession(SurfaceTexture output, int width, int height) {
    if (releaseRequested.get()) return;
    invalidateTouchViewport();
    Session previous = current;
    if (previous != null) {
      current = null;
      inputSurface = null;
      inputTexture = null;
      try {
        if (listener != null) listener.onSurfaceDestroyed();
      } finally {
        renderHandler.post(() -> previous.dispose(previous.outputTexture != output));
      }
    }
    // A detach listener may synchronously end this view while replacing an older session.
    if (releaseRequested.get()) return;
    Session session = new Session(++nextGeneration, output, width, height);
    current = session;
    outputSession = session;
    renderHandler.post(session::initialize);
  }

  @AnyThread
  private boolean isCurrent(Session session) {
    return !releaseRequested.get() && current == session;
  }

  @WorkerThread
  private void report(Session session, String message) {
    ui.post(() -> {
      if (isCurrent(session) && listener != null) listener.onRenderError(message);
    });
  }

  @WorkerThread
  private void failSession(Session session, String message) {
    session.failed = true;
    ui.post(() -> {
      if (!isCurrent(session)) return;
      current = null;
      inputSurface = null;
      inputTexture = null;
      try {
        if (listener != null) {
          // EKA must detach synchronously before the producer is released on the EGL thread.
          listener.onSurfaceDestroyed();
          listener.onRenderFatal(message);
        }
      } finally {
        renderHandler.post(() -> session.dispose(false));
      }
    });
  }

  private static final class Size {
    final int width;
    final int height;
    Size(int width, int height) { this.width = width; this.height = height; }
  }

  private static final class Scale {
    final float x;
    final float y;
    Scale(float x, float y) { this.x = x; this.y = y; }
  }

  /** All mutable members other than identity are confined to renderHandler's looper. */
  private final class Session {
    final long generation;
    final SurfaceTexture outputTexture;
    private Surface outputSurface;
    private SurfaceTexture producerTexture;
    private Surface producerSurface;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private PresentationPostProcessor postProcessor;
    private GraphicsChoice appliedGraphics;
    private String reportedFallback = "";
    private int oesTexture;
    private Size source;
    private final SisPresentationMath.OutputGeometry outputGeometry;
    private boolean outputGeometryDirty = true;
    private boolean disposed;
    private boolean failed;
    // This small ownership handshake is shared with UI; all EGL work remains render-thread only.
    private boolean outputReleaseRequested;
    private boolean eglDisposed;
    private boolean outputReleased;
    private boolean framePending;
    private boolean hasFrame;
    private boolean drawQueued;
    private final float[] transform = new float[16];
    private final int[] actual = new int[2];
    private int[] fittedViewport;
    private boolean fittedStretch;
    private int fittedSourceWidth, fittedSourceHeight, fittedWindowWidth, fittedWindowHeight;
    private int touchLayoutWidth, touchLayoutHeight;

    Session(long generation, SurfaceTexture output, int width, int height) {
      this.generation = generation;
      outputTexture = output;
      outputGeometry = new SisPresentationMath.OutputGeometry(width, height);
      touchLayoutWidth = Math.max(1, width); touchLayoutHeight = Math.max(1, height);
      source = sourceSize;
    }

    @WorkerThread
    void initialize() {
      if (!isCurrent(this)) return;
      try {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        require(display != EGL14.EGL_NO_DISPLAY
            && EGL14.eglInitialize(display, version, 0, version, 1), "EGL initialize");
        int[] attributes = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
            && count[0] > 0, "EGL RGBA config");
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
            new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        require(context != EGL14.EGL_NO_CONTEXT, "EGL context");
        updateOutputBuffer();
        outputSurface = new Surface(outputTexture);
        window = EGL14.eglCreateWindowSurface(display, configs[0], outputSurface,
            new int[] {EGL14.EGL_NONE}, 0);
        require(window != EGL14.EGL_NO_SURFACE, "EGL output surface");
        makeCurrent();
        EGL14.eglSwapInterval(display, 1);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        rebuildGraphics();
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        oesTexture = textures[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        textureParameters(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_NEAREST);
        producerTexture = new SurfaceTexture(oesTexture);
        source = sourceSize;
        producerTexture.setDefaultBufferSize(source.width, source.height);
        producerTexture.setOnFrameAvailableListener(texture -> {
          if (!isCurrent(this) || disposed || failed) return;
          framePending = true;
          requestDraw();
        }, renderHandler);
        producerSurface = new Surface(producerTexture);
        draw(); // Transparent until the first native buffer, with a defined EGL back buffer.
        ui.post(() -> {
          if (!isCurrent(this)) return;
          // A host may have changed dimensions while EGL was starting.
          Size latest = sourceSize;
          producerTexture.setDefaultBufferSize(latest.width, latest.height);
          inputTexture = producerTexture;
          inputSurface = producerSurface;
          if (listener != null) listener.onSurfaceReady(inputSurface);
        });
      } catch (RuntimeException | OutOfMemoryError error) {
        failSession(this, "SIS renderer initialization failed: " + error.getMessage());
      }
    }

    @WorkerThread
    void resizeSource(Size size) {
      if (!isCurrent(this) || disposed || failed || size != sourceSize) return;
      if (source.width == size.width && source.height == size.height) return;
      try {
        source = size;
        hasFrame = false;
        framePending = false;
        fittedViewport = null;
        if (producerTexture != null) producerTexture.setDefaultBufferSize(size.width, size.height);
        if (context == EGL14.EGL_NO_CONTEXT || postProcessor == null) return;
        makeCurrent();
        requestDraw();
      } catch (RuntimeException | OutOfMemoryError error) {
        failSession(this, "SIS source resize failed: " + error.getMessage());
      }
    }

    @WorkerThread
    void resizeOutput(int width, int height) {
      if (!isCurrent(this) || disposed || failed) return;
      int nextWidth = Math.max(1, width), nextHeight = Math.max(1, height);
      if (nextWidth != touchLayoutWidth || nextHeight != touchLayoutHeight) invalidateTouchViewport();
      touchLayoutWidth = nextWidth; touchLayoutHeight = nextHeight;
      outputGeometry.setLayoutSize(width, height);
      outputGeometryDirty = true;
      requestDraw();
    }

    /** A low-resolution fragment cannot represent fine patterns after parent enlargement. */
    @WorkerThread
    private void updateOutputBuffer() {
      Scale pixels = displayScale;
      boolean changed = outputGeometry.requestBacking(pixels.x, pixels.y);
      // TextureView rewrites defaultBufferSize on resize/reattach even when our requested size
      // is unchanged. Reassert it; a cached requested size cannot prove the native window size.
      outputTexture.setDefaultBufferSize(
          outputGeometry.requestedWidth, outputGeometry.requestedHeight);
      if (changed || outputGeometryDirty) {
        outputGeometryDirty = false;
        // Native-window resize may take effect at swap. Repaint static retained frames once.
        renderHandler.post(this::requestDraw);
      }
    }

    @WorkerThread
    void requestDraw() {
      if (!isCurrent(this) || disposed || failed || drawQueued || postProcessor == null) return;
      drawQueued = true;
      renderHandler.post(() -> {
        drawQueued = false;
        if (!isCurrent(this) || disposed || failed) return;
        try {
          draw();
        } catch (RuntimeException | OutOfMemoryError error) {
          failSession(this, "SIS presentation failed: " + error.getMessage());
        }
      });
    }

    @WorkerThread
    private void draw() {
      if (!isCurrent(this) || disposed || failed) return;
      makeCurrent();
      updateOutputBuffer();
      if (appliedGraphics != graphicsChoice) rebuildGraphics();
      boolean sourceChanged = framePending;
      if (framePending) {
        framePending = false;
        producerTexture.updateTexImage();
        producerTexture.getTransformMatrix(transform);
        hasFrame = true;
      }
      require(EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, actual, 0)
          && EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, actual, 1),
          "EGL output geometry");
      if (outputGeometry.windowWidth != actual[0] || outputGeometry.windowHeight != actual[1])
        invalidateTouchViewport();
      outputGeometry.setWindowSize(actual[0], actual[1]);
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
      GLES20.glViewport(0, 0, outputGeometry.windowWidth, outputGeometry.windowHeight);
      GLES20.glClearColor(0, 0, 0, 0);
      GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
      long drawTouchRevision = -1;
      if (hasFrame) {
        boolean stretch = stretchToFill;
        if (fittedViewport == null || fittedStretch != stretch
            || fittedSourceWidth != source.width || fittedSourceHeight != source.height
            || fittedWindowWidth != outputGeometry.windowWidth || fittedWindowHeight != outputGeometry.windowHeight) {
          fittedViewport = outputGeometry.viewport(source.width, source.height, stretch);
          fittedStretch = stretch;
          fittedSourceWidth = source.width; fittedSourceHeight = source.height;
          fittedWindowWidth = outputGeometry.windowWidth; fittedWindowHeight = outputGeometry.windowHeight;
        }
        drawTouchRevision = touchGeometryRevision.get();
        // Fixed framebuffer games repeat the same guest texel across a block in the
        // EKA compositor. Reconstruct once on that logical grid. Input stays in producer pixels.
        int divisor = appliedGraphics.sampleDivisor(source.width, source.height);
        postProcessor.drawExternal(oesTexture, source.width / divisor, source.height / divisor, transform,
            fittedViewport[0], fittedViewport[1], fittedViewport[2], fittedViewport[3], sourceChanged);
        String fallback = postProcessor.getFallbackReason();
        String bitmapStatus = postProcessor.isAdaptiveBitmapApplied()
            ? "位图自动高清 " + appliedGraphics.renderScale + "×，"
            : divisor > 1 ? "固定画面高清 " + source.width / divisor + "×" + source.height / divisor + "，" : "";
        graphicsStatus = bitmapStatus
            + "实际滤镜：" + postProcessor.getAppliedFilterChain()
            + (fallback.isEmpty() ? "" : "；兼容回退：" + fallback);
        if (!fallback.isEmpty() && !fallback.equals(reportedFallback)) {
          reportedFallback = fallback;
          report(this, "SIS " + fallback);
        }
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) throw new IllegalStateException(
            "basic draw GL error 0x" + Integer.toHexString(error));
      }
      require(EGL14.eglSwapBuffers(display, window), "EGL swap buffers");
      if (drawTouchRevision >= 0 && hasFrame && fittedViewport != null && source != null
          && source.width == sourceSize.width && source.height == sourceSize.height
          && isCurrent(this)) {
        SisPresentationMath.TouchViewport geometry = new SisPresentationMath.TouchViewport(
            source.width, source.height, outputGeometry.windowWidth, outputGeometry.windowHeight,
            fittedViewport[0], fittedViewport[1], fittedViewport[2], fittedViewport[3]);
        if (drawTouchRevision == touchGeometryRevision.get())
          presentedTouchViewport = new PresentedTouchViewport(drawTouchRevision, this, geometry);
      }
    }

    @WorkerThread
    private void rebuildGraphics() {
      GraphicsChoice choice = graphicsChoice;
      if (postProcessor != null && appliedGraphics != null && appliedGraphics.sameAs(choice)) {
        appliedGraphics = choice;
        return;
      }
      if (postProcessor != null) { postProcessor.release(); postProcessor = null; }
      postProcessor = new PresentationPostProcessor(
          new PresentationPolicy(choice.filter, choice.renderScale), true, choice.adaptiveBitmap);
      appliedGraphics = choice;
      reportedFallback = "";
      graphicsStatus = "等待滤镜输出：" + choice.filter;
    }

    @WorkerThread
    private void makeCurrent() {
      require(EGL14.eglMakeCurrent(display, window, window, context), "EGL make current");
    }

    @UiThread
    synchronized void releaseOutputWhenDisposed() {
      outputReleaseRequested = true;
      if (eglDisposed && !outputReleased) {
        outputTexture.release();
        outputReleased = true;
      }
    }

    @WorkerThread
    void dispose(boolean releaseOutputTexture) {
      synchronized (this) {
        outputReleaseRequested |= releaseOutputTexture;
      }
      if (!disposed) {
        disposed = true;
        if (producerTexture != null) producerTexture.setOnFrameAvailableListener(null);
        if (producerSurface != null) producerSurface.release();
        if (producerTexture != null) producerTexture.release();
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT
            && window != EGL14.EGL_NO_SURFACE
            && EGL14.eglMakeCurrent(display, window, window, context)) {
          if (postProcessor != null) { postProcessor.release(); postProcessor = null; }
          if (oesTexture != 0) GLES20.glDeleteTextures(1, new int[] {oesTexture}, 0);
        }
        if (display != EGL14.EGL_NO_DISPLAY) {
          EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
              EGL14.EGL_NO_CONTEXT);
          if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
          if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
          EGL14.eglTerminate(display);
        }
        EGL14.eglReleaseThread();
        if (outputSurface != null) outputSurface.release();
        producerSurface = null;
        producerTexture = null;
        outputSurface = null;
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        window = EGL14.EGL_NO_SURFACE;
      }
      synchronized (this) {
        eglDisposed = true;
        if (outputReleaseRequested && !outputReleased) {
          outputTexture.release();
          outputReleased = true;
        }
      }
    }
  }

  @WorkerThread
  private static void textureParameters(int target, int filter) {
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, filter);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, filter);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
  }

  @WorkerThread
  private static void require(boolean condition, String operation) {
    if (!condition) throw new IllegalStateException(operation + " failed (EGL 0x"
        + Integer.toHexString(EGL14.eglGetError()) + ")");
  }

}
