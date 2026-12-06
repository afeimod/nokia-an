package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** The LCD owns logical pixels; window/display pixels belong only to its parent's transform. */
final class LcdViewportLayout extends FrameLayout {
  private int logicalWidth = LcdDisplayPolicy.PORTRAIT_WIDTH;
  private int logicalHeight = LcdDisplayPolicy.PORTRAIT_HEIGHT;
  private final LcdScreenFilterRenderer screenFilter = new LcdScreenFilterRenderer();
  private boolean filterChildrenIndividually;

  void setScreenFilter(LcdScreenFilter filter) {
    screenFilter.setFilter(filter);
    invalidate();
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

  LcdViewportLayout(Context context) {
    super(context);
  }

  void setContentRotation(int rotation) {
    int width = LcdDisplayPolicy.width(rotation);
    int height = LcdDisplayPolicy.height(rotation);
    if (logicalWidth == width && logicalHeight == height) return;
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
    super.onMeasure(
        MeasureSpec.makeMeasureSpec(logicalWidth, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(logicalHeight, MeasureSpec.EXACTLY));
  }
}
