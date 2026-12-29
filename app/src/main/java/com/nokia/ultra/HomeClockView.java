package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.view.View;
import java.util.Calendar;
import java.util.Locale;

/** Compact canvas clock for the 352-wide home screen. */
public final class HomeClockView extends View {
  public static final String STYLE_DIGITAL = "digital";
  public static final String STYLE_ANALOG = "analog";
  public static final String STYLE_HYBRID = "hybrid";
  private static final long MINUTE_MS = 60_000L;

  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final int foreground;
  private final int accent;
  private final String style;
  private Typeface clockTypeface;
  private boolean e71Presentation;
  private final Rect numeralBounds = new Rect();

  public void setE71Presentation(boolean enabled) {
    e71Presentation = enabled;
    invalidate();
  }
  private float presentationScale = 1f;
  private float digitalTextSize = 42f;
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      if (!isAttachedToWindow()) return;
      invalidate();
      long delay = MINUTE_MS - (System.currentTimeMillis() % MINUTE_MS) + 20L;
      postDelayed(this, delay);
    }
  };

  public HomeClockView(Context context, String style, int foreground, int accent) {
    super(context);
    this.style = normalizeStyle(style);
    this.foreground = foreground;
    this.accent = accent;
    setContentDescription("主页时钟");
    setWillNotDraw(false);
  }

  /** Suggested logical height for the selected clock layout. */
  public int suggestedHeight() {
    if (STYLE_ANALOG.equals(style)) return 88;
    if (STYLE_HYBRID.equals(style)) return 88;
    return 57;
  }

  /** Scale all clock styles uniformly for narrow handsets. */
  public void setPresentationScale(float scale) {
    presentationScale = Float.isNaN(scale) || scale <= 0f ? 1f : Math.min(1f, scale);
    invalidate();
  }


  public void setDigitalTextSize(float size) {
    if (!Float.isNaN(size) && !Float.isInfinite(size) && size > 0f) digitalTextSize = size;
    invalidate();
  }

  /** Apply a theme-provided typeface to digital numerals. Null restores the system face. */
  public void setClockTypeface(Typeface typeface) {
    clockTypeface = typeface;
    invalidate();
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    removeCallbacks(tick);
    invalidate();
    long delay = MINUTE_MS - (System.currentTimeMillis() % MINUTE_MS) + 20L;
    postDelayed(tick, delay);
  }

  @Override protected void onDetachedFromWindow() {
    removeCallbacks(tick);
    super.onDetachedFromWindow();
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int width = getWidth();
    int height = getHeight();
    if (width <= 0 || height <= 0) return;
    float left = e71Presentation ? width * .05f : 7f;
    float availableWidth = width - left * 2f;
    float availableHeight = e71Presentation ? height * .8f : height - 8f;
    if (availableWidth <= 0f || availableHeight <= 0f) return;
    int checkpoint = canvas.save();
    canvas.translate(width * (1f - presentationScale) * .5f,
        height * (1f - presentationScale) * .5f);
    canvas.scale(presentationScale, presentationScale);
    if (STYLE_ANALOG.equals(style)) {
      float diameter = Math.min(e71Presentation ? availableHeight : 76f, Math.min(availableHeight, availableWidth));
      drawAnalog(canvas, e71Presentation ? width * .5f : left + diameter * .5f, height * .5f, diameter);
    } else if (STYLE_HYBRID.equals(style)) {
      float gap = Math.min(8f, availableWidth * .05f);
      float diameter = Math.min(e71Presentation ? availableHeight : 60f, Math.min(availableHeight, (availableWidth - gap) * .45f));
      drawAnalog(canvas, left + diameter * .5f, height * .5f, diameter);
      float digitalLeft = left + diameter + gap;
      drawDigital(canvas, digitalLeft, height * .5f, width - left - digitalLeft,
          availableHeight, true);
    } else {
      drawDigital(canvas, left, height * .5f, availableWidth, availableHeight, false);
    }
    canvas.restoreToCount(checkpoint);
  }

  private void drawDigital(Canvas canvas, float left, float centerY, float availableWidth,
      float availableHeight, boolean compact) {
    if (availableWidth <= 0f || availableHeight <= 0f) return;
    Calendar now = Calendar.getInstance();
    int hour = now.get(Calendar.HOUR_OF_DAY);
    int minute = now.get(Calendar.MINUTE);
    String text = String.format(Locale.ROOT, e71Presentation ? "%02d.%02d" : "%02d:%02d", hour, minute);
    float size = compact ? digitalTextSize * .74f : digitalTextSize;
    paint.setColor(foreground);
    paint.setTypeface(clockTypeface != null ? clockTypeface
        : Typeface.create("sans-serif-medium", Typeface.NORMAL));
    paint.setTextAlign(Paint.Align.LEFT);
    if (e71Presentation) {
      // Fit the actual numerals, including the bearings of a custom clock face.
      paint.setTextSize(availableHeight);
      paint.getTextBounds(text, 0, text.length(), numeralBounds);
      if (numeralBounds.isEmpty()) return;
      int save = canvas.save();
      canvas.translate(left, centerY);
      canvas.scale(availableWidth / numeralBounds.width(),
          availableHeight * (compact ? .55f : 1f) / numeralBounds.height());
      canvas.drawText(text, -numeralBounds.left, -numeralBounds.exactCenterY(), paint);
      canvas.restoreToCount(save);
      return;
    }
    paint.setTextSize(size);
    Paint.FontMetrics metrics = paint.getFontMetrics();
    float textWidth = paint.measureText(text);
    float textHeight = metrics.descent - metrics.ascent;
    float scale = Math.min(1f, Math.min(availableWidth / Math.max(1f, textWidth),
        availableHeight / Math.max(1f, textHeight)));
    if (scale < 1f) {
      size *= scale;
      paint.setTextSize(size);
      metrics = paint.getFontMetrics();
    }
    paint.setShadowLayer(1.5f, 0f, 1f, 0x44000000);
    canvas.drawText(text, left, centerY - (metrics.ascent + metrics.descent) * .5f, paint);
    paint.clearShadowLayer();
  }

  private void drawAnalog(Canvas canvas, float centerX, float centerY, float diameter) {
    float radius = diameter * .5f;
    if (radius <= 0f) return;
    Calendar now = Calendar.getInstance();
    int hour = now.get(Calendar.HOUR);
    int minute = now.get(Calendar.MINUTE);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.5f);
    paint.setColor(foreground);
    canvas.drawCircle(centerX, centerY, radius, paint);
    paint.setStrokeWidth(Math.max(1f, radius * .035f));
    for (int i = 0; i < 12; i++) {
      double angle = Math.PI * i / 6d - Math.PI / 2d;
      float outer = radius * .88f;
      float inner = radius * (i % 3 == 0 ? .72f : .80f);
      canvas.drawLine(centerX + (float) Math.cos(angle) * inner,
          centerY + (float) Math.sin(angle) * inner,
          centerX + (float) Math.cos(angle) * outer,
          centerY + (float) Math.sin(angle) * outer, paint);
    }
    paint.setStyle(Paint.Style.FILL);
    double minuteAngle = Math.PI * minute / 30d - Math.PI / 2d;
    double hourAngle = Math.PI * (hour % 12 + minute / 60d) / 6d - Math.PI / 2d;
    paint.setColor(foreground);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(Math.max(2f, radius * .085f));
    canvas.drawLine(centerX, centerY,
        centerX + (float) Math.cos(hourAngle) * radius * .48f,
        centerY + (float) Math.sin(hourAngle) * radius * .48f, paint);
    paint.setStrokeWidth(Math.max(1.5f, radius * .05f));
    canvas.drawLine(centerX, centerY,
        centerX + (float) Math.cos(minuteAngle) * radius * .72f,
        centerY + (float) Math.sin(minuteAngle) * radius * .72f, paint);
    paint.setColor(accent);
    canvas.drawCircle(centerX, centerY, Math.max(2.5f, radius * .075f), paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setStrokeCap(Paint.Cap.BUTT);
  }

  private static String normalizeStyle(String style) {
    if (style == null) return STYLE_DIGITAL;
    String value = style.trim().toLowerCase(Locale.ROOT);
    if ("模拟".equals(value) || "analog".equals(value)) return STYLE_ANALOG;
    if ("混合".equals(value) || "classic".equals(value) || "hybrid".equals(value)) return STYLE_HYBRID;
    return STYLE_DIGITAL;
  }
}
