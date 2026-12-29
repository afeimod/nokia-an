package com.nokia.ultra;

import android.content.Context;
import android.widget.LinearLayout;

/** Sizes the title and softkey bars before LinearLayout allocates the remaining body. */
final class E71PageLayout extends LinearLayout {
  E71PageLayout(Context context) {
    super(context);
    setOrientation(VERTICAL);
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    int height = MeasureSpec.getSize(heightSpec);
    getChildAt(0).getLayoutParams().height = E71Layout.edge(height, E71Layout.HEADER, E71Layout.HEIGHT);
    getChildAt(2).getLayoutParams().height = E71Layout.edge(height, E71Layout.FOOTER, E71Layout.HEIGHT);
    super.onMeasure(widthSpec, heightSpec);
  }
}
