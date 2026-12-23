package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** The LCD owns logical pixels; window/display pixels belong only to its parent's transform. */
final class LcdViewportLayout extends FrameLayout {
  interface GestureListener {
    boolean enabled();
    void onGesture(LcdGesturePolicy.Gesture gesture);
  }
  private GestureListener gestureListener;
  private final LcdGesturePolicy.Sequence gestureSequence = new LcdGesturePolicy.Sequence();
  private boolean gestureClaimed;
  private int gestureGeneration;
  private LcdGesturePolicy.Gesture pendingGesture = LcdGesturePolicy.Gesture.NONE;

  void setGestureListener(GestureListener listener) {
    cancelGesture();
    gestureListener = listener;
  }

  @Override public boolean dispatchTouchEvent(MotionEvent event) {
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      cancelGesture();
      gestureClaimed = false;
      GestureListener listener = gestureListener;
      if (listener != null && listener.enabled()) {
        gestureSequence.begin(event.getX(), event.getY(), getWidth(), getHeight(), event.getPointerCount());
      }
    } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP
        || action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
      // Remains cancelled after a second pointer lifts; the first pointer cannot take over.
      cancelGesture();
    }
    GestureListener listener = gestureListener;
    if (listener == null || !listener.enabled()) cancelGesture();
    boolean handled = super.dispatchTouchEvent(event);
    if (pendingGesture != LcdGesturePolicy.Gesture.NONE) {
      final LcdGesturePolicy.Gesture gesture = pendingGesture;
      final GestureListener target = gestureListener;
      final int generation = gestureGeneration;
      pendingGesture = LcdGesturePolicy.Gesture.NONE;
      // super has now delivered CANCEL to the previous child target. Change pages only
      // after dispatch unwinds, including when this MOVE was not routed to onTouchEvent.
      post(() -> {
        if (generation == gestureGeneration && target != null
            && target == gestureListener && target.enabled()) target.onGesture(gesture);
      });
    }
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
      gestureSequence.cancel();
      gestureClaimed = false;
    }
    return handled;
  }

  @Override public boolean onInterceptTouchEvent(MotionEvent event) {
    if (gestureClaimed) return true;
    if (event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
    LcdGesturePolicy.Gesture gesture = gestureSequence.move(
        event.getX(), event.getY(), getWidth(), getHeight(), event.getPointerCount());
    if (gesture == LcdGesturePolicy.Gesture.NONE) return false;
    pendingGesture = gesture;
    gestureClaimed = true;
    return true;
  }

  private void cancelGesture() {
    gestureSequence.cancel();
    pendingGesture = LcdGesturePolicy.Gesture.NONE;
    gestureGeneration++;
  }

  @Override protected void onDetachedFromWindow() {
    cancelGesture();
    super.onDetachedFromWindow();
  }

  LcdViewportLayout(Context context) {
    super(context);
    setClipChildren(true);
    setClipToPadding(true);
  }
  private int logicalWidth = LcdDisplayPolicy.PORTRAIT_WIDTH;
  private int logicalHeight = LcdDisplayPolicy.PORTRAIT_HEIGHT;
  private final LcdScreenFilterRenderer screenFilter = new LcdScreenFilterRenderer();
  private boolean fitE71Aspect;
  private boolean filterChildrenIndividually;

  void setScreenFilter(LcdScreenFilter filter) {
    screenFilter.setFilter(filter);
    invalidate();
  }

  @Override public boolean onTouchEvent(MotionEvent event) {
    // Once the child is cancelled, consume the remainder without sending it a stray UP.
    return gestureClaimed || super.onTouchEvent(event);
  }

  @Override
  protected void dispatchDraw(Canvas canvas) {
    // SurfaceView punches a CLEAR hole through this Canvas on older Android versions.
    // Enclosing that hole in saveLayer can leave the black LCD background above its Surface.
    // Its pixels already receive the matrix in the runtime's final presentation pass.
    boolean previousChildFiltering = filterChildrenIndividually;
    filterChildrenIndividually = containsSurfaceView(this);
    int checkpoint = getChildCount() > 0 && !filterChildrenIndividually
        ? screenFilter.beginContent(canvas, getWidth(), getHeight())
        : LcdScreenFilterRenderer.NO_CONTENT_LAYER;
    try {
      super.dispatchDraw(canvas);
    } finally {
      filterChildrenIndividually = previousChildFiltering;
      screenFilter.endContent(canvas, checkpoint);
    }
    // Draw after pages and dialogs, without adding an input-catching child.
    // No children means the handset is powered off; keep its LCD completely black.
    if (getChildCount() > 0) screenFilter.draw(canvas, getWidth(), getHeight());
  }

  @Override
  protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
    // Keep Surface-containing branches entirely outside layers, including nested GLSurfaceView.
    // Separate ordinary siblings (dialogs, controls, TextureView) still receive the matrix once.
    int checkpoint = filterChildrenIndividually && !containsSurfaceView(child)
        ? screenFilter.beginContent(canvas, getWidth(), getHeight())
        : LcdScreenFilterRenderer.NO_CONTENT_LAYER;
    try {
      return super.drawChild(canvas, child, drawingTime);
    } finally {
      screenFilter.endContent(canvas, checkpoint);
    }
  }

  private static boolean containsSurfaceView(View view) {
    if (view instanceof SurfaceView) return true;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++)
        if (containsSurfaceView(group.getChildAt(i))) return true;
    }
    return false;
  }

  void setContentRotation(int rotation) {
    setContentRotation(rotation, false);
  }

  void setContentRotation(int rotation, boolean nokia700) {
    setContentRotation(rotation, nokia700, false);
  }

  void setContentRotation(int rotation, boolean nokia700, boolean e71) {
    int width = LcdDisplayPolicy.width(rotation, nokia700, e71);
    int height = LcdDisplayPolicy.height(rotation, nokia700, e71);
    if (fitE71Aspect == e71 && logicalWidth == width && logicalHeight == height) return;
    fitE71Aspect = e71;
    logicalWidth = width;
    logicalHeight = height;
    requestContentLayout();
  }

  /** Revalidate retained children even if the resumed window has the same outer bounds. */
  void requestContentLayout() {
    forceLayoutTree(this);
    requestLayout();
  }

  private static void forceLayoutTree(View view) {
    view.forceLayout();
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) forceLayoutTree(group.getChildAt(i));
    }
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    if (fitE71Aspect) {
      // Fit a 4:3 page into the actual measured aperture. These pixel dimensions come from
      // the handset's display scale, not a synthetic guest resolution or EKA screen mode.
      int availableWidth = MeasureSpec.getSize(widthSpec);
      int availableHeight = MeasureSpec.getSize(heightSpec);
      if (MeasureSpec.getMode(widthSpec) != MeasureSpec.EXACTLY)
        availableWidth = resolveSize(availableWidth, widthSpec);
      if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY)
        availableHeight = resolveSize(availableHeight, heightSpec);
      int[] fitted = LcdDisplayPolicy.fitE71Aspect(availableWidth, availableHeight);
      // Measure the children as well as the aperture. Merely setting this viewport's size
      // leaves newly attached standby/menu pages at 0x0, so power-on appears permanently black.
      super.onMeasure(
          MeasureSpec.makeMeasureSpec(fitted[0], MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(fitted[1], MeasureSpec.EXACTLY));
      return;
    }
    super.onMeasure(
        MeasureSpec.makeMeasureSpec(logicalWidth, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(logicalHeight, MeasureSpec.EXACTLY));
  }
}
