package com.nokia.ultra;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * Logical-pixel viewport around the browser renderer. Native WebView touches and scale gestures pass
 * through until a restrictive page demonstrably fails to respond to an intentional pinch; only then
 * does this wrapper cancel the child stream and take over through the page-zoom script.
 */
public final class BrowserZoomLayout extends FrameLayout {
  private static final long APPLY_INTERVAL_MS = 120L;
  private static final float APPLY_DELTA = 0.02f;

  private final View renderer;
  private float rendererDensity;
  private float zoom = 1f;
  private float pageScale = 1f;
  private boolean hasReportedPageScale;

  private boolean observingPinch;
  private boolean capturedPinch;
  private boolean discardUntilNextDown;
  private boolean multiTouchStream;
  private boolean panningRemainder;
  private int panPointer = -1;
  private float panX;
  private float panY;
  private float panRemainderX;
  private float panRemainderY;
  private int stableViewportWidth;
  private int pointerA = -1;
  private int pointerB = -1;
  private float baselineDistance;
  private float gestureStartZoom = 1f;
  private float lastSampledPageScale = 1f;
  private int stableScaleFrames;
  private float lastFocusX = 0.5f;
  private float lastFocusY = 0.5f;
  private long lastApplyTime;
  private float lastAppliedZoom = Float.NaN;
  private MotionEvent lastForwardedEvent;

  /** Creates a logical viewport; renderer density is kept separate from page zoom. */
  public BrowserZoomLayout(Context context, View renderer, float rendererDensity) {
    super(context);
    if (renderer == null) throw new IllegalArgumentException("renderer must not be null");
    this.renderer = renderer;
    this.rendererDensity = BrowserZoomPolicy.normalizeRendererDensity(rendererDensity);
    setClipChildren(true);
    setClipToPadding(true);
    if (renderer.getParent() instanceof ViewGroup) {
      ((ViewGroup) renderer.getParent()).removeView(renderer);
    }
    renderer.setPivotX(0f);
    renderer.setPivotY(0f);
    addView(renderer, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    applyRendererDensity();
  }

  /** Resets the viewport to the page's exact pre-zoom metadata. */
  public void resetZoom() {
    if (observingPinch || capturedPinch || panningRemainder || multiTouchStream || lastForwardedEvent != null) releaseGesture();
    zoom = 1f;
    hasReportedPageScale = false;
    lastAppliedZoom = Float.NaN;
    if (renderer instanceof WebView) {
      ((WebView) renderer).evaluateJavascript(
          "window.NokiaPageZoom&&window.NokiaPageZoom.reset()", null);
    }
  }

  /** Applies a bounded viewport zoom around the viewport center. */
  public void zoomBy(float factor) {
    if (!BrowserZoomPolicy.isFinite(factor) || factor <= 0f) return;
    double candidate = (double) zoom * factor;
    float target = candidate > BrowserZoomPolicy.MAX_ZOOM
        ? BrowserZoomPolicy.MAX_ZOOM
        : candidate < BrowserZoomPolicy.MIN_ZOOM
            ? BrowserZoomPolicy.MIN_ZOOM
            : BrowserZoomPolicy.clampZoom((float) candidate);
    float x = getWidth() > 0 ? (getWidth() * 0.5f) / getWidth() : 0.5f;
    float y = getHeight() > 0 ? (getHeight() * 0.5f) / getHeight() : 0.5f;
    applyPageZoom(target, x, y, true);
  }

  /** Returns the currently requested page zoom, relative to its original viewport. */
  public float getZoom() {
    return zoom;
  }

  /** Lets the WebView client report native scale changes so native pinch can take priority. */
  public void onPageScaleChanged(float scale) {
    if (!BrowserZoomPolicy.isFinite(scale) || scale <= 0f) return;
    pageScale = scale;
    hasReportedPageScale = true;
  }

  /** Updates the renderer's density-only compensation without changing page zoom. */
  public void setRendererDensity(float density) {
    float normalized = BrowserZoomPolicy.normalizeRendererDensity(density);
    if (Math.abs(normalized - rendererDensity) < 0.001f) return;
    rendererDensity = normalized;
    renderer.requestLayout();
    applyRendererDensity();
  }

  /** Drops local gesture state after renderer death without sending events or JS to it. */
  public void abandonRenderer() {
    clearPinchState();
    multiTouchStream = false;
    panningRemainder = false;
    discardUntilNextDown = true;
    recycleLastEvent();
  }

  /** Cancels or drains an interrupted touch stream before browser suspension. */
  public void releaseGesture() {
    boolean active = observingPinch || capturedPinch || panningRemainder || lastForwardedEvent != null;
    if (!capturedPinch && lastForwardedEvent != null) {
      dispatchChildCancel(lastForwardedEvent);
    }
    if (capturedPinch) applyPageZoom(zoom, lastFocusX, lastFocusY, true);
    clearPinchState();
    if (multiTouchStream) suppressPageTap(false);
    multiTouchStream = false;
    panningRemainder = false;
    if (active) discardUntilNextDown = true;
    recycleLastEvent();
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN && discardUntilNextDown) discardUntilNextDown = false;
    else if (discardUntilNextDown) {
      if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) discardUntilNextDown = false;
      return true;
    }

    // A missing terminal event must not strand the wrapper in a captured/observing state.
    if (action == MotionEvent.ACTION_DOWN && (observingPinch || capturedPinch)) {
      if (observingPinch && !capturedPinch && lastForwardedEvent != null) {
        dispatchChildCancel(lastForwardedEvent);
      }
      clearPinchState();
      recycleLastEvent();
    }

    if (action == MotionEvent.ACTION_DOWN) {
      multiTouchStream = false;
      panningRemainder = false;
      suppressPageTap(null); // A genuinely new finger down may click normally.
    }
    if (panningRemainder) {
      handleRemainder(event, action);
      return true;
    }
    if (capturedPinch) {
      handleCapturedEvent(event, action);
      return true;
    }

    if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() >= 2) {
      multiTouchStream = true;
      suppressPageTap(true);
      startObserving(event, -1);
      boolean delivered = super.dispatchTouchEvent(event);
      rememberForwardedEvent(event);
      return delivered;
    }

    if (observingPinch) {
      if (action == MotionEvent.ACTION_MOVE && maybeCapture(event)) return true;
      if (action == MotionEvent.ACTION_POINTER_DOWN) startObserving(event, -1);
      if (action == MotionEvent.ACTION_POINTER_UP) {
        int lifted = event.getActionIndex();
        if (event.getPointerCount() > 2) startObserving(event, lifted);
      }
      if (action == MotionEvent.ACTION_POINTER_UP && event.getPointerCount() <= 2) {
        // End Chromium's entire multi-touch stream before the surviving finger can tap.
        dispatchChildCancel(event);
        beginRemainder(event, event.getActionIndex());
        return true;
      }
      if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
        dispatchChildCancel(event);
        finishMultiTouch();
        return true;
      }
      boolean delivered = super.dispatchTouchEvent(event);
      rememberForwardedEvent(event);
      return delivered;
    }

    boolean delivered = super.dispatchTouchEvent(event);
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) recycleLastEvent();
    else rememberForwardedEvent(event);
    return delivered;
  }

  @Override
  protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    super.onSizeChanged(width, height, oldWidth, oldHeight);
    // IME/insets and background reattachment can change height or report a temporary zero.
    // Neither changes the authored layout canvas. Only a real non-zero width change does.
    if (BrowserZoomPolicy.shouldResetForWidth(stableViewportWidth, width)) resetZoom();
    if (width > 0) stableViewportWidth = width;
  }

  private void startObserving(MotionEvent event, int excludedIndex) {
    int first = -1;
    int second = -1;
    for (int i = 0; i < event.getPointerCount(); i++) {
      if (i == excludedIndex) continue;
      if (first < 0) first = i;
      else {
        second = i;
        break;
      }
    }
    if (second < 0) {
      clearPinchState();
      return;
    }
    observingPinch = true;
    pointerA = event.getPointerId(first);
    pointerB = event.getPointerId(second);
    baselineDistance = distance(event, first, second);
    gestureStartZoom = zoom;
    stableScaleFrames = 0;
    lastSampledPageScale = samplePageScale();
    pageScale = lastSampledPageScale;
    lastFocusX = normalizedX((event.getX(first) + event.getX(second)) * 0.5f);
    lastFocusY = normalizedY((event.getY(first) + event.getY(second)) * 0.5f);
  }

  private boolean maybeCapture(MotionEvent event) {
    int first = event.findPointerIndex(pointerA);
    int second = event.findPointerIndex(pointerB);
    if (first < 0 || second < 0) return false;
    float distance = distance(event, first, second);
    if (!BrowserZoomPolicy.isFinite(distance) || distance <= 0f || baselineDistance <= 0f) return false;

    float sampledScale = samplePageScale();
    boolean changedThisFrame = BrowserZoomPolicy.scaleChanged(lastSampledPageScale, sampledScale);
    if (changedThisFrame) stableScaleFrames = 0;
    else stableScaleFrames++;
    pageScale = sampledScale;
    lastSampledPageScale = sampledScale;

    float focusX = (event.getX(first) + event.getX(second)) * 0.5f;
    float focusY = (event.getY(first) + event.getY(second)) * 0.5f;
    lastFocusX = normalizedX(focusX);
    lastFocusY = normalizedY(focusY);
    boolean intent = BrowserZoomPolicy.hasPinchIntent(baselineDistance, distance);

    boolean alreadyForced = Math.abs(zoom - 1f) > 0.001f;
    if (alreadyForced && intent) {
      captureAndApply(event, distance, focusX, focusY);
      return true;
    }
    if (BrowserZoomPolicy.shouldForceViewport(
        zoom,
        baselineDistance,
        distance,
        stableScaleFrames,
        changedThisFrame)) {
      captureAndApply(event, distance, focusX, focusY);
      return true;
    }
    return false;
  }

  private void captureAndApply(
      MotionEvent event, float distance, float focusX, float focusY) {
    float target = BrowserZoomPolicy.zoomForPinch(gestureStartZoom, baselineDistance, distance);
    dispatchChildCancel(event);
    capturedPinch = true;
    observingPinch = false;
    zoom = target;
    gestureStartZoom = target;
    baselineDistance = distance;
    lastFocusX = normalizedX(focusX);
    lastFocusY = normalizedY(focusY);
    applyPageZoom(target, lastFocusX, lastFocusY, true);
  }

  private void handleCapturedEvent(MotionEvent event, int action) {
    if (action == MotionEvent.ACTION_MOVE) {
      updateForcedZoom(event, false);
    } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
      startCapturedBaseline(event, -1);
    } else if (action == MotionEvent.ACTION_POINTER_UP) {
      int lifted = event.getActionIndex();
      if (event.getPointerCount() > 2) startCapturedBaseline(event, lifted);
      else if (event.getPointerCount() == 2) {
        applyPageZoom(zoom, lastFocusX, lastFocusY, true);
        beginRemainder(event, lifted);
      }
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      updateForcedZoom(event, true);
      applyPageZoom(zoom, lastFocusX, lastFocusY, true);
      finishMultiTouch();
    }
  }

  private void beginRemainder(MotionEvent event, int lifted) {
    clearPinchState();
    recycleLastEvent();
    int remaining = lifted == 0 ? 1 : 0;
    panPointer = event.getPointerId(remaining);
    panX = event.getX(remaining);
    panY = event.getY(remaining);
    panRemainderX = panRemainderY = 0f;
    panningRemainder = true;
  }

  private void handleRemainder(MotionEvent event, int action) {
    if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() >= 2) {
      panningRemainder = false;
      capturedPinch = true; // Child was cancelled: never invent a replacement DOWN stream.
      startCapturedBaseline(event, -1);
    } else if (action == MotionEvent.ACTION_MOVE) {
      int index = event.findPointerIndex(panPointer);
      if (index < 0) return;
      float x = event.getX(index), y = event.getY(index);
      panRemainderX += (panX - x) * rendererDensity;
      panRemainderY += (panY - y) * rendererDensity;
      int dx = Math.round(panRemainderX), dy = Math.round(panRemainderY);
      renderer.scrollBy(dx, dy);
      panRemainderX -= dx;
      panRemainderY -= dy;
      panX = x;
      panY = y;
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      finishMultiTouch();
    }
  }

  private void finishMultiTouch() {
    clearPinchState();
    panningRemainder = false;
    panPointer = -1;
    multiTouchStream = false;
    suppressPageTap(false);
    recycleLastEvent();
  }

  private void suppressPageTap(Boolean active) {
    if (renderer instanceof WebView) ((WebView) renderer).evaluateJavascript(
        "window.NokiaPageZoom&&window.NokiaPageZoom.suppressTap("
            + (active == null ? "null" : active.toString()) + ")", null);
  }

  @Override
  protected void onDetachedFromWindow() {
    releaseGesture();
    super.onDetachedFromWindow();
  }

  private void startCapturedBaseline(MotionEvent event, int excludedIndex) {
    int first = -1;
    int second = -1;
    for (int i = 0; i < event.getPointerCount(); i++) {
      if (i == excludedIndex) continue;
      if (first < 0) first = i;
      else { second = i; break; }
    }
    if (second < 0) return;
    pointerA = event.getPointerId(first);
    pointerB = event.getPointerId(second);
    baselineDistance = distance(event, first, second);
    gestureStartZoom = zoom;
    lastFocusX = normalizedX((event.getX(first) + event.getX(second)) * 0.5f);
    lastFocusY = normalizedY((event.getY(first) + event.getY(second)) * 0.5f);
    lastAppliedZoom = Float.NaN;
  }

  private void updateForcedZoom(MotionEvent event, boolean force) {
    int first = event.findPointerIndex(pointerA);
    int second = event.findPointerIndex(pointerB);
    if (first < 0 || second < 0) return;
    float distance = distance(event, first, second);
    if (!BrowserZoomPolicy.isFinite(distance) || distance <= 0f || baselineDistance <= 0f) return;
    zoom = BrowserZoomPolicy.zoomForPinch(gestureStartZoom, baselineDistance, distance);
    float focusX = (event.getX(first) + event.getX(second)) * 0.5f;
    float focusY = (event.getY(first) + event.getY(second)) * 0.5f;
    lastFocusX = normalizedX(focusX);
    lastFocusY = normalizedY(focusY);
    applyPageZoom(zoom, lastFocusX, lastFocusY, force);
  }

  private void applyPageZoom(float value, float xFraction, float yFraction, boolean force) {
    float bounded = BrowserZoomPolicy.clampZoom(value);
    zoom = bounded;
    if (renderer instanceof WebView) {
      WebView webView = (WebView) renderer;
      if (Math.abs(bounded - 1f) <= 0.001f) {
        webView.evaluateJavascript("window.NokiaPageZoom&&window.NokiaPageZoom.reset()", null);
        lastAppliedZoom = 1f;
        lastApplyTime = SystemClock.uptimeMillis();
        return;
      }
      long now = SystemClock.uptimeMillis();
      boolean enoughDelta = !BrowserZoomPolicy.isFinite(lastAppliedZoom)
          || Math.abs(bounded - lastAppliedZoom) >= APPLY_DELTA;
      if (!force && (!enoughDelta || now - lastApplyTime < APPLY_INTERVAL_MS)) return;
      String script = "window.NokiaPageZoom&&window.NokiaPageZoom.apply(" + bounded + ","
          + xFraction + "," + yFraction + ")";
      webView.evaluateJavascript(script, null);
      lastAppliedZoom = bounded;
      lastApplyTime = now;
    }
  }

  @SuppressWarnings("deprecation")
  private float samplePageScale() {
    if (hasReportedPageScale) return pageScale;
    if (renderer instanceof WebView) {
      float current = ((WebView) renderer).getScale();
      if (BrowserZoomPolicy.isFinite(current) && current > 0f) return current;
    }
    return BrowserZoomPolicy.isFinite(pageScale) && pageScale > 0f ? pageScale : 1f;
  }

  private void applyRendererDensity() {
    renderer.setPivotX(0f);
    renderer.setPivotY(0f);
    renderer.setScaleX(BrowserZoomPolicy.rendererScale(rendererDensity));
    renderer.setScaleY(BrowserZoomPolicy.rendererScale(rendererDensity));
    renderer.setTranslationX(0f);
    renderer.setTranslationY(0f);
  }

  private void dispatchChildCancel(MotionEvent source) {
    MotionEvent cancel = MotionEvent.obtain(source);
    cancel.setAction(MotionEvent.ACTION_CANCEL);
    super.dispatchTouchEvent(cancel);
    cancel.recycle();
  }

  private void rememberForwardedEvent(MotionEvent event) {
    recycleLastEvent();
    int action = event.getActionMasked();
    if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
      lastForwardedEvent = MotionEvent.obtain(event);
    }
  }

  private void recycleLastEvent() {
    if (lastForwardedEvent != null) {
      lastForwardedEvent.recycle();
      lastForwardedEvent = null;
    }
  }

  // Native gestures never change viewport metadata. Only captured fallback zoom and an
  // explicit reset may touch it, so a successful native pinch cannot be undone on ACTION_UP.
  private void clearPinchState() {
    observingPinch = false;
    capturedPinch = false;
    stableScaleFrames = 0;
    pointerA = -1;
    pointerB = -1;
    baselineDistance = 0f;
    gestureStartZoom = zoom;
  }

  private float normalizedX(float x) {
    return getWidth() > 0 ? Math.max(0f, Math.min(1f, x / getWidth())) : 0.5f;
  }

  private float normalizedY(float y) {
    return getHeight() > 0 ? Math.max(0f, Math.min(1f, y / getHeight())) : 0.5f;
  }

  private static float distance(MotionEvent event, int first, int second) {
    float dx = event.getX(first) - event.getX(second);
    float dy = event.getY(first) - event.getY(second);
    return (float) Math.sqrt(dx * dx + dy * dy);
  }
}
