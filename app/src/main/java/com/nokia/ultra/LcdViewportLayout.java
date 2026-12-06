package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** The LCD owns logical pixels; window/display pixels belong only to its parent's transform. */
final class LcdViewportLayout extends FrameLayout {
  private int logicalWidth = LcdDisplayPolicy.PORTRAIT_WIDTH;
  private int logicalHeight = LcdDisplayPolicy.PORTRAIT_HEIGHT;
  private final LcdScreenFilterRenderer screenFilter = new LcdScreenFilterRenderer();

  void setScreenFilter(LcdScreenFilter filter) {
    screenFilter.setFilter(filter);
    invalidate();
  }

  @Override
  protected void dispatchDraw(Canvas canvas) {
    super.dispatchDraw(canvas);
    // Draw after all pages, dialogs and surface holes, without adding an input-catching child.
    // No children means the handset is powered off; keep its LCD completely black.
    if (getChildCount() > 0) screenFilter.draw(canvas, getWidth(), getHeight());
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
