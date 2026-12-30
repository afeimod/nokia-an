package com.nokia.ultra;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import androidx.appcompat.widget.AppCompatTextView;

/** Fits compact one-line labels to their band, including fallback CJK glyphs. */
final class E71Label extends AppCompatTextView {
  private final Paint probe = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Rect glyphs = new Rect();
  private float bandFraction;
  private Drawable leading;

  E71Label(Context context) {
    super(context);
    if (Build.VERSION.SDK_INT >= 28) setFallbackLineSpacing(true);
  }

  void fitBand(float fraction, Drawable icon) {
    bandFraction = fraction;
    leading = icon;
    setSingleLine(true);
    setEllipsize(TextUtils.TruncateAt.END);
  }

  /** Fit with the real fallback glyphs too. A long scrolling caption can omit the width limit. */
  static float fit(Paint paint, Rect bounds, String text, float size, float width, float height) {
    paint.setTextSize(size);
    bounds.setEmpty();
    paint.getTextBounds(text, 0, text.length(), bounds);
    float line = Math.max(paint.descent(), bounds.bottom) - Math.min(paint.ascent(), bounds.top);
    return LcdTextPolicy.fit(size, Math.max(bounds.width(), paint.measureText(text)), line,
        width, Math.max(1, height - 1));
  }

  static float baseline(Paint paint, Rect bounds, String text, float top, float bottom) {
    bounds.setEmpty();
    paint.getTextBounds(text, 0, text.length(), bounds);
    return (top + bottom - Math.min(paint.ascent(), bounds.top)
        - Math.max(paint.descent(), bounds.bottom)) * .5f;
  }

  @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
    super.onTextChanged(text, start, before, count);
    if (bandFraction > 0) requestLayout();
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    if (bandFraction > 0 && MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
      int height = Math.max(1, MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom());
      if (leading != null) {
        int side = Math.max(1, Math.round(height * .85f));
        if (leading.getBounds().width() != side) {
          leading.setBounds(0, 0, side, side);
          setCompoundDrawables(leading, null, null, null);
          setCompoundDrawablePadding(Math.round(height * .12f));
        }
      }
      float width = Math.max(1, MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft()
          - getCompoundPaddingRight() - 2);
      float size = height * bandFraction;
      probe.set(getPaint());
      size = fit(probe, glyphs, getText().toString(), size, width, height);
      if (Math.abs(getTextSize() - size) > .01f) setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    }
    super.onMeasure(widthSpec, heightSpec);
  }
}
