package com.nokia.ultra;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.ScrollView;

/** A folder may contain more rows than the three visible between the two soft bars. */
final class E71GridScroll extends ScrollView {
  E71GridScroll(Context context) {
    super(context);
    setVerticalFadingEdgeEnabled(false);
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    int height = MeasureSpec.getSize(heightSpec);
    ViewGroup rows = (ViewGroup) getChildAt(0);
    if (rows != null && height > 0) {
      for (int i = 0; i < rows.getChildCount(); i++) {
        rows.getChildAt(i).getLayoutParams().height = E71Layout.rowHeight(height, i);
      }
    }
    super.onMeasure(widthSpec, heightSpec);
  }
}
