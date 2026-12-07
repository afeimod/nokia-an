package com.nokia.ultra;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Uploads completed native MRP frames to the shared OES composite-filter presenter.
 * The native RGB565 bitmap belongs exclusively to the upload thread. UI never copies a
 * native frame or waits for a Surface buffer. The retained bitmap survives pause, host
 * editors and producer recreation; only explicit release ends this presenter.
 */
final class MrpPresentationView extends FrameLayout {
  private final MrpRuntime runtime;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final HandlerThread uploadThread = new HandlerThread("MRP-frame-upload");
  private final Handler upload;
  private final Object scheduleLock = new Object();
  private final SisPresentationView graphics;
  private final Paint pixels = new Paint();
  private final Rect destination = new Rect();
  private final View fallback;
  private volatile MrpPresentationPolicy policy;
  private volatile Surface input;
  private volatile boolean released;
  private volatile boolean running;
  private volatile boolean attached;
  private volatile boolean plainFallback;
  private boolean stretchToFill;
  private volatile String fallbackReason = "";
  private volatile long redrawRevision;
  private volatile float displayScaleX = 1f, displayScaleY = 1f;
  // UI-only immutable snapshot, allocated only on the exceptional Canvas fallback path.
  private Bitmap fallbackFrame;
  // Upload-thread-only state. Never recycle while Surface/Canvas may retain a reference.
  private Bitmap framebuffer;
  private boolean hasFrame;
  private long submittedRevision = -1;
  private Surface submittedSurface;
  private int submittedScale;
  private long lastFallbackRevision = -1;
  private long retryRevision = -1;
  private int uploadRetries;

  MrpPresentationView(Context context, MrpRuntime runtime, String filter, int scale) {
    super(context);
    this.runtime = runtime;
    policy = new MrpPresentationPolicy(filter, scale);
    setBackgroundColor(Color.BLACK);
    pixels.setFilterBitmap(false);
    pixels.setAntiAlias(false);
    pixels.setDither(false);
    uploadThread.start();
    upload = new Handler(uploadThread.getLooper());
    fallback = new View(context) {
      @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Bitmap image = fallbackFrame;
        if (image == null) return;
        int[] fit = viewport();
        Rect rect = new Rect(fit[0], fit[1], fit[0] + fit[2], fit[1] + fit[3]);
        canvas.drawBitmap(image, null, rect, pixels);
      }
    };
    fallback.setVisibility(GONE);
    graphics = new SisPresentationView(context, policy.filter, policy.scale,
        new SisPresentationView.Listener() {
          @Override public void onSurfaceReady(Surface surface) {
            if (released || plainFallback) return;
            applyProducerSize();
            input = surface;
            requestRetainedFrame();
          }
          @Override public void onSurfaceSizeChanged() {
            applyProducerSize();
            requestRetainedFrame();
          }
          @Override public void onSurfaceDestroyed() {
            input = null;
            // Do not clear framebuffer: the next producer needs the same completed frame.
            requestRetainedFrame();
          }
          @Override public void onRenderError(String message) {
            fallbackReason = message == null ? "复合滤镜暂不可用" : message.replace("SIS", "MRP");
          }
          @Override public void onRenderFatal(String message) {
            if (released || plainFallback) return;
            onRenderError(message);
            plainFallback = true;
            input = null;
            graphics.setVisibility(GONE);
            fallback.setVisibility(VISIBLE);
            requestRetainedFrame();
          }
        });
    // Keep filter-neighbour texels in guest coordinates even when producer storage is enlarged.
    graphics.setSourceSize(MrpPresentationPolicy.WIDTH, MrpPresentationPolicy.HEIGHT);
    // TextureView intentionally keeps an identity color matrix. The LCD parent colors
    // this normal child once, just as it does the existing SIS presenter.
    addView(graphics, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    addView(fallback, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
  }

  void updateGraphics(String filter, int scale) {
    if (released) return;
    MrpPresentationPolicy choice = new MrpPresentationPolicy(filter, scale);
    MrpPresentationPolicy previous = policy;
    if (previous.filter.equals(choice.filter) && previous.scale == choice.scale) return;
    policy = choice;
    graphics.updateGraphics(choice.filter, choice.scale);
    if (previous.scale != choice.scale) {
      applyProducerSize();
      requestRetainedFrame();
    }
    fallback.invalidate();
  }

  private void applyProducerSize() {
    android.graphics.SurfaceTexture texture = graphics.getInputSurfaceTexture();
    MrpPresentationPolicy choice = policy;
    if (texture != null) texture.setDefaultBufferSize(choice.width, choice.height);
  }

  String getGraphicsStatus() {
    if (plainFallback) return "游戏逻辑240×320；请求呈现缓冲" + policy.width + "×"
        + policy.height + "；实际兼容画面240×320，nearest；不增加游戏原生细节；" + fallbackReason;
    return policy.description() + "；" + graphics.getGraphicsStatus();
  }

  void setDisplayPixelScale(float x, float y) {
    displayScaleX = SisPresentationMath.validScale(x);
    displayScaleY = SisPresentationMath.validScale(y);
    graphics.setDisplayPixelScale(displayScaleX, displayScaleY);
    fallback.invalidate();
  }

  void setStretchToFill(boolean stretch) {
    if (released || stretchToFill == stretch) return;
    stretchToFill = stretch;
    graphics.setStretchToFill(stretch);
    fallback.invalidate();
  }

  int[] viewport() {
    return SisPresentationMath.presentationViewport(getWidth(), getHeight(),
        MrpPresentationPolicy.WIDTH, MrpPresentationPolicy.HEIGHT, displayScaleX, displayScaleY, stretchToFill);
  }

  void setRunning(boolean value) {
    if (released) return;
    running = value;
    requestRetainedFrame();
    if (value) {
      applyProducerSize();
      graphics.requestPresentationRedraw();
    }
  }

  void requestRetainedFrame() {
    if (released) return;
    synchronized (scheduleLock) {
      redrawRevision++;
      scheduleTick(0);
    }
  }

  private void scheduleTick(long delay) {
    synchronized (scheduleLock) {
      upload.removeCallbacks(frameTick);
      if (!released && attached) upload.postDelayed(frameTick, delay);
    }
  }

  private final Runnable frameTick = new Runnable() {
    @Override public void run() {
      if (released || !attached) return;
      if (framebuffer == null) framebuffer = Bitmap.createBitmap(MrpPresentationPolicy.WIDTH,
          MrpPresentationPolicy.HEIGHT, Bitmap.Config.RGB_565);
      if (running && runtime.copyFrame(framebuffer)) {
        hasFrame = true;
        // A fresh completed frame must upload even when all presentation state is unchanged.
        submittedRevision = -1;
        lastFallbackRevision = -1;
      }
      long revision = redrawRevision;
      if (retryRevision != revision) {
        retryRevision = revision;
        uploadRetries = 0;
      }
      MrpPresentationPolicy choice = policy;
      Surface surface = input;
      if (hasFrame && plainFallback) {
        if (lastFallbackRevision != revision) {
          Bitmap snapshot = framebuffer.copy(Bitmap.Config.RGB_565, false);
          lastFallbackRevision = revision;
          ui.post(() -> {
            if (released || !plainFallback) return;
            fallbackFrame = snapshot;
            fallback.invalidate();
          });
        }
      } else if (hasFrame && surface != null && (submittedRevision != revision
          || submittedSurface != surface || submittedScale != choice.scale)) {
        Canvas canvas = null;
        boolean posted = false;
        boolean correctlySized = false;
        try {
          if (surface.isValid()) {
            canvas = surface.lockCanvas(null);
            // A resize may race one producer buffer; fit the entire latest frame into the
            // actual Canvas, then upload again on the next configuration revision.
            canvas.drawColor(Color.BLACK);
            destination.set(0, 0, canvas.getWidth(), canvas.getHeight());
            correctlySized = canvas.getWidth() == choice.width && canvas.getHeight() == choice.height;
            canvas.drawBitmap(framebuffer, null, destination, pixels);
          }
        } catch (RuntimeException unavailable) {
          // Producer destruction/recreation is normal. Keep the last valid native frame.
        } finally {
          if (canvas != null) {
            try { surface.unlockCanvasAndPost(canvas); posted = true; }
            catch (RuntimeException unavailable) { /* Retain and retry on the next tick. */ }
          }
        }
        if (posted && correctlySized) {
          submittedRevision = revision;
          submittedSurface = surface;
          submittedScale = choice.scale;
        }
      }
      // A paused static frame still gets bounded retries if a resize/recreation races Canvas.
      boolean retry = hasFrame && !plainFallback && surface != null
          && (submittedRevision != revision || submittedSurface != surface || submittedScale != choice.scale)
          && uploadRetries++ < 8;
      synchronized (scheduleLock) {
        if (!released && attached && (running || retry)) scheduleTick(16);
      }
    }
  };

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    attached = true;
    requestRetainedFrame();
  }

  @Override protected void onDetachedFromWindow() {
    attached = false;
    upload.removeCallbacks(frameTick);
    super.onDetachedFromWindow();
  }

  @Override public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused && graphics != null) {
      applyProducerSize();
      graphics.requestPresentationRedraw();
      requestRetainedFrame();
    }
  }

  void release() {
    if (released) return;
    released = true;
    running = false;
    input = null;
    upload.removeCallbacks(frameTick);
    graphics.release();
    // No UI join: a BufferQueue lock can wait while a window is being torn down.
    upload.post(() -> { framebuffer = null; uploadThread.quitSafely(); });
    fallbackFrame = null;
  }
}
