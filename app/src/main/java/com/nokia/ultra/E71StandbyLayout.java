package com.nokia.ultra;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Positions ordinary, focusable controls in the standby's reference LCD coordinates. */
final class E71StandbyLayout extends ViewGroup {
  private static final class Slot extends LayoutParams {
    final int left, top, right, bottom;

    Slot(int left, int top, int right, int bottom) {
      super(0, 0);
      this.left = left;
      this.top = top;
      this.right = right;
      this.bottom = bottom;
    }
  }

  E71StandbyLayout(Context context) { super(context); }

  void place(View child, int left, int top, int right, int bottom) {
    addView(child, new Slot(left, top, right, bottom));
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
    setMeasuredDimension(width, height);
    layoutChildren(width, height, true);
  }

  @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    layoutChildren(right - left, bottom - top, false);
  }

  private void layoutChildren(int width, int height, boolean measuring) {
    for (int i = 0; i < getChildCount(); i++) {
      View view = getChildAt(i);
      if (view.getVisibility() == GONE) continue;
      Slot slot = (Slot) view.getLayoutParams();
      int l = E71Layout.edge(width, slot.left, E71Layout.WIDTH);
      int r = E71Layout.edge(width, slot.right, E71Layout.WIDTH);
      int t = E71Layout.edge(height, slot.top, E71Layout.BODY);
      int b = E71Layout.edge(height, slot.bottom, E71Layout.BODY);
      if (measuring) view.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(b - t, MeasureSpec.EXACTLY));
      else view.layout(l, t, r, b);
    }
  }
}
