package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Small reusable view helpers for the TTPOD/N-Gage LCD skin. Coordinates and text sizes are
 * logical pixels (not dp); callers should mount these views in the 352x416 LCD surface.
 */
public final class TtpodUi {
  public static final int BLACK = 0xff06090c;
  public static final int MENU_BLACK = 0xe6101419;
  public static final int PANEL = 0xb9171b20;
  public static final int ACCENT = 0xff79d8e9;
  public static final int FG = 0xffe9f1f4;
  public static final int MUTED = 0xffaeb9be;
  public static final int SELECTED_FG = 0xff10242a;
  public static final int OUTLINE = 0xff58666c;

  private TtpodUi() {}

  /** 34px status/title strip, matching the original player's narrow icon rail. */
  public static LinearLayout createStatusBar(Context context, String title) {
    LinearLayout bar = new LinearLayout(context);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setPadding(9, 0, 8, 0);
    bar.setBackground(glass(0xc9161a1f, 1, 0xff4e5d63));
    bar.setSoundEffectsEnabled(false);

    TextView time = text(context, currentTime(), 14, FG, Gravity.CENTER_VERTICAL, true);
    time.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
    bar.addView(time, new LinearLayout.LayoutParams(48, 30));

    TextView logo = text(context, "♪", 18, ACCENT, Gravity.CENTER, true);
    logo.setBackground(circle(0xff26363c, ACCENT));
    LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(25, 25);
    logoParams.rightMargin = 5;
    bar.addView(logo, logoParams);

    TextView appTitle =
        text(
            context,
            title == null || title.trim().isEmpty() ? "天天动听" : title,
            14,
            FG,
            Gravity.CENTER_VERTICAL,
            true);
    appTitle.setSingleLine(true);
    appTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    bar.addView(appTitle, new LinearLayout.LayoutParams(0, 30, 1));

    TextView status = text(context, "♥  ▶  ▰", 12, MUTED, Gravity.CENTER, false);
    status.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
    bar.addView(status, new LinearLayout.LayoutParams(76, 30));
    return bar;
  }

  /** 28px two-soft-key strip; both actions remain ordinary touch targets. */
  public static LinearLayout createSoftKeys(
      Context context,
      String leftLabel,
      String rightLabel,
      Runnable leftAction,
      Runnable rightAction) {
    LinearLayout keys = new LinearLayout(context);
    keys.setGravity(Gravity.CENTER_VERTICAL);
    keys.setOrientation(LinearLayout.HORIZONTAL);
    keys.setPadding(3, 0, 3, 0);
    keys.setBackground(glass(0xd51b2025, 1, 0xff66747a));
    keys.setSoundEffectsEnabled(false);

    TextView left = softKey(context, leftLabel);
    TextView right = softKey(context, rightLabel);
    left.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
    right.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
    left.setPadding(7, 0, 7, 0);
    right.setPadding(7, 0, 7, 0);
    keys.addView(left, new LinearLayout.LayoutParams(0, 28, 1));
    keys.addView(right, new LinearLayout.LayoutParams(0, 28, 1));
    if (leftAction != null) left.setOnClickListener(v -> leftAction.run());
    if (rightAction != null) right.setOnClickListener(v -> rightAction.run());
    return keys;
  }

  /** Applies the persistent cyan row highlight used by lists and nested popup menus. */
  public static void applySelected(View view, boolean selected) {
    if (view == null) return;
    view.setBackground(selected ? glass(ACCENT, 1, ACCENT) : glass(0x9d101418, 1, 0x00404040));
    if (view instanceof TextView) {
      TextView label = (TextView) view;
      label.setTextColor(selected ? SELECTED_FG : FG);
      label.setTypeface(Typeface.MONOSPACE, selected ? Typeface.BOLD : Typeface.NORMAL);
    }
    view.setSelected(selected);
  }

  /** Plain pixel-style media/list row. Call applySelected(row, selected) after selection changes. */
  public static TextView row(Context context, String label, int heightPx) {
    TextView row =
        text(
            context,
            label == null ? "" : label,
            15,
            FG,
            Gravity.CENTER_VERTICAL | Gravity.LEFT,
            false);
    row.setSingleLine(true);
    row.setEllipsize(android.text.TextUtils.TruncateAt.END);
    row.setPadding(9, 0, 8, 0);
    row.setBackground(glass(0x9d101418, 1, 0x00404040));
    row.setMinHeight(heightPx);
    row.setFocusable(true);
    row.setSoundEffectsEnabled(false);
    return row;
  }

  /** Menu row with a right-side submenu marker; selected text switches to deep ink on cyan. */
  public static TextView menuRow(Context context, String label, boolean hasSubmenu) {
    TextView row =
        row(
            context,
            label == null ? "" : label + (hasSubmenu ? "   ▶" : ""),
            28);
    row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14);
    row.setPadding(10, 0, 8, 0);
    return row;
  }

  /** Black translucent floating menu surface, intentionally layered above the content. */
  public static LinearLayout createMenuPanel(Context context) {
    LinearLayout menu = new LinearLayout(context);
    menu.setOrientation(LinearLayout.VERTICAL);
    menu.setPadding(2, 2, 2, 2);
    menu.setBackground(glass(MENU_BLACK, 2, 0x555f6d72));
    menu.setElevation(8f);
    menu.setSoundEffectsEnabled(false);
    return menu;
  }

  /** Native dark-glass backdrop with subtle warm/cool bokeh and LCD scan lines. */
  public static Drawable createBackground() {
    return new TtpodBackgroundDrawable();
  }

  /** Thin white folder outline for folder/category rows; song rows should omit it. */
  public static Drawable folderIcon() {
    return new FolderIconDrawable();
  }

  /** Reusable one-line section heading. */
  public static TextView sectionTitle(Context context, String label) {
    TextView titleView =
        text(
            context,
            label == null ? "" : label,
            13,
            ACCENT,
            Gravity.CENTER_VERTICAL | Gravity.LEFT,
            true);
    titleView.setPadding(9, 0, 8, 0);
    titleView.setBackground(glass(0xb9131a1e, 1, 0xff303c41));
    return titleView;
  }

  public static GradientDrawable glass(int color, float radiusPx, int stroke) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(radiusPx);
    if ((stroke >>> 24) != 0) shape.setStroke(1, stroke);
    return shape;
  }

  private static GradientDrawable circle(int color, int stroke) {
    GradientDrawable shape = new GradientDrawable();
    shape.setShape(GradientDrawable.OVAL);
    shape.setColor(color);
    shape.setStroke(1, stroke);
    return shape;
  }

  private static TextView softKey(Context context, String label) {
    TextView view =
        text(
            context,
            label == null ? "" : label,
            14,
            FG,
            Gravity.CENTER_VERTICAL,
            true);
    view.setFocusable(true);
    view.setSoundEffectsEnabled(false);
    return view;
  }

  private static TextView text(
      Context context, String value, float sizePx, int color, int gravity, boolean bold) {
    TextView view = new TextView(context);
    view.setText(value);
    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sizePx);
    view.setTextColor(color);
    view.setGravity(gravity);
    view.setIncludeFontPadding(false);
    view.setSoundEffectsEnabled(false);
    if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    return view;
  }

  private static final class TtpodBackgroundDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Override
    public void draw(Canvas canvas) {
      Rect bounds = getBounds();
      if (bounds.isEmpty()) return;
      float width = bounds.width();
      float height = bounds.height();
      int save = canvas.save();
      canvas.translate(bounds.left, bounds.top);

      paint.setStyle(Paint.Style.FILL);
      paint.setShader(null);
      paint.setColor(0xff050608);
      canvas.drawRect(0, 0, width, height, paint);

      paint.setShader(
          new LinearGradient(
              0,
              0,
              width,
              height,
              new int[] {0xff171619, 0xff050709, 0xff0a0b0b},
              new float[] {0f, 0.48f, 1f},
              Shader.TileMode.CLAMP));
      canvas.drawRect(0, 0, width, height, paint);

      paint.setShader(
          new RadialGradient(
              width * 0.78f,
              height * 0.16f,
              width * 0.86f,
              new int[] {0x4f7e9aa2, 0x22506a73, 0x0010181c},
              null,
              Shader.TileMode.CLAMP));
      canvas.drawRect(0, 0, width, height, paint);

      paint.setShader(
          new RadialGradient(
              width * 0.16f,
              height * 0.24f,
              width * 0.58f,
              new int[] {0x376d3f1f, 0x1d3e2920, 0x00100c09},
              null,
              Shader.TileMode.CLAMP));
      canvas.drawRect(0, 0, width, height, paint);

      paint.setShader(
          new RadialGradient(
              width * 0.79f,
              height * 0.78f,
              width * 0.62f,
              new int[] {0x1b4d7180, 0x0c26343a, 0x000a0b0d},
              null,
              Shader.TileMode.CLAMP));
      canvas.drawRect(0, 0, width, height, paint);
      paint.setShader(null);

      paint.setColor(0x0cffffff);
      paint.setStrokeWidth(1f);
      for (float y = 2f; y < height; y += 4f) canvas.drawLine(0, y, width, y, paint);

      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1f);
      paint.setColor(0x526b787d);
      canvas.drawRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, paint);
      paint.setStyle(Paint.Style.FILL);
      paint.setShader(null);
      canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
      paint.setAlpha(alpha);
      invalidateSelf();
    }

    @Override
    public void setColorFilter(android.graphics.ColorFilter colorFilter) {
      paint.setColorFilter(colorFilter);
      invalidateSelf();
    }

    @Override
    public int getOpacity() {
      return android.graphics.PixelFormat.TRANSLUCENT;
    }
  }

  private static final class FolderIconDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    FolderIconDrawable() {
      paint.setColor(FG);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.4f);
      paint.setStrokeJoin(Paint.Join.ROUND);
      paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    public void draw(Canvas canvas) {
      Rect bounds = getBounds();
      if (bounds.isEmpty()) return;
      float sx = bounds.width() / 18f;
      float sy = bounds.height() / 16f;
      int save = canvas.save();
      canvas.translate(bounds.left, bounds.top);
      canvas.scale(sx, sy);
      Path folder = new Path();
      folder.moveTo(1.2f, 4.4f);
      folder.lineTo(6.4f, 4.4f);
      folder.lineTo(8.3f, 6.1f);
      folder.lineTo(16.7f, 6.1f);
      folder.quadTo(17.3f, 6.1f, 17.1f, 6.8f);
      folder.lineTo(15.6f, 13.8f);
      folder.quadTo(15.5f, 14.6f, 14.8f, 14.6f);
      folder.lineTo(1.5f, 14.6f);
      folder.quadTo(0.8f, 14.6f, 0.9f, 13.8f);
      folder.lineTo(1.2f, 4.4f);
      folder.moveTo(1.4f, 6.4f);
      folder.lineTo(16.9f, 6.4f);
      canvas.drawPath(folder, paint);
      canvas.restoreToCount(save);
    }

    @Override
    public int getIntrinsicWidth() {
      return 18;
    }

    @Override
    public int getIntrinsicHeight() {
      return 16;
    }

    @Override
    public void setAlpha(int alpha) {
      paint.setAlpha(alpha);
      invalidateSelf();
    }

    @Override
    public void setColorFilter(android.graphics.ColorFilter colorFilter) {
      paint.setColorFilter(colorFilter);
      invalidateSelf();
    }

    @Override
    public int getOpacity() {
      return android.graphics.PixelFormat.TRANSLUCENT;
    }
  }

  private static String currentTime() {
    return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
  }
}
