package com.nokia.ultra;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Full-window, native first-use guide. Shell owns this view's lifetime and supplies the same
 * source-image transform that it uses for the handset and LCD. Closing only invokes the supplied
 * callback; preference storage belongs to Main.
 */
public final class HandsetGuideView extends ViewGroup {
  private static final int LCD_WIDTH = 352;
  private static final int LCD_HEIGHT = 416;
  private static final int CARD_WIDTH = 320;
  private static final int CARD_HEIGHT = 350;
  private static final int STEP_COUNT = 6;
  private static final int INK = Color.rgb(233, 243, 250);
  private static final int ACCENT = Color.rgb(154, 218, 255);

  private final Runnable onClose;
  private final LinearLayout card;
  private final TextView heading;
  private final TextView progress;
  private final TextView instructions;
  private final Button previous;
  private final Button next;
  private final Button skip;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF cardBounds = new RectF();
  private HandsetModel model;
  private float scale;
  private float ox;
  private float oy;
  private int step;
  private boolean closed;

  public HandsetGuideView(Context context, HandsetModel model, Runnable onClose) {
    super(context);
    this.model = model;
    this.onClose = onClose;
    setWillNotDraw(false);
    setClickable(true); // Empty space must never reach LCD or physical-key hit tests.
    setFocusable(true);
    setFocusableInTouchMode(true);
    setSoundEffectsEnabled(false);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    setContentDescription("手机首次使用指南");

    card = new LinearLayout(context);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(14, 12, 14, 12);
    card.setBackground(rectangle(Color.rgb(19, 34, 48), Color.rgb(111, 157, 185)));
    card.setElevation(0);
    card.setVisibility(INVISIBLE);
    addView(card, new LayoutParams(CARD_WIDTH, CARD_HEIGHT));

    heading = text(context, 22);
    heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    card.addView(heading, new LinearLayout.LayoutParams(-1, 32));
    progress = text(context, 18);
    progress.setTextColor(ACCENT);
    card.addView(progress, new LinearLayout.LayoutParams(-1, 28));
    instructions = text(context, 20);
    instructions.setGravity(Gravity.TOP | Gravity.START);
    instructions.setLineSpacing(3, 1);
    card.addView(instructions, new LinearLayout.LayoutParams(-1, 0, 1));

    LinearLayout navigation = new LinearLayout(context);
    navigation.setOrientation(LinearLayout.HORIZONTAL);
    previous =
        button(
            context,
            "上一步",
            new OnClickListener() {
              @Override
              public void onClick(View v) {
                move(-1);
              }
            });
    next =
        button(
            context,
            "下一步",
            new OnClickListener() {
              @Override
              public void onClick(View v) {
                move(1);
              }
            });
    LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(0, 46, 1);
    backParams.rightMargin = 8;
    navigation.addView(previous, backParams);
    navigation.addView(next, new LinearLayout.LayoutParams(0, 46, 1));
    card.addView(navigation, new LinearLayout.LayoutParams(-1, 46));
    skip =
        button(
            context,
            "跳过",
            new OnClickListener() {
              @Override
              public void onClick(View v) {
                closeGuide();
              }
            });
    LinearLayout.LayoutParams skipParams = new LinearLayout.LayoutParams(-1, 46);
    skipParams.topMargin = 8;
    card.addView(skip, skipParams);
    showStep();
  }

  /** scale/offset are in full-window pixels; model coordinates are source-image pixels. */
  public void updateGeometry(HandsetModel model, float scale, float ox, float oy) {
    if (this.model == model && this.scale == scale && this.ox == ox && this.oy == oy) return;
    boolean modelChanged = this.model != model;
    this.model = model;
    this.scale = scale;
    this.ox = ox;
    this.oy = oy;
    if (modelChanged) showStep();
    requestLayout();
    invalidate();
  }

  /** All non-volume events are consumed, and navigation occurs only on release. */
  public boolean handleKey(KeyEvent event) {
    if (event == null) return false;
    int key = event.getKeyCode();
    if (key == KeyEvent.KEYCODE_VOLUME_UP
        || key == KeyEvent.KEYCODE_VOLUME_DOWN
        || key == KeyEvent.KEYCODE_VOLUME_MUTE) return false;
    if (closed || event.getAction() != KeyEvent.ACTION_UP || event.isCanceled()) return true;
    switch (key) {
      case KeyEvent.KEYCODE_BACK:
      case KeyEvent.KEYCODE_ESCAPE:
        closeGuide();
        break;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        move(-1);
        break;
      case KeyEvent.KEYCODE_DPAD_RIGHT:
      case KeyEvent.KEYCODE_DPAD_CENTER:
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_NUMPAD_ENTER:
      case KeyEvent.KEYCODE_BUTTON_A:
        move(1);
        break;
      default:
        break;
    }
    return true;
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    return handleKey(event) || super.dispatchKeyEvent(event);
  }

  /** Idempotent; Main removes the view and decides whether to persist completion. */
  public void closeGuide() {
    if (closed) return;
    closed = true;
    if (onClose != null) onClose.run();
  }

  private void move(int direction) {
    if (closed) return;
    if (direction > 0 && step == STEP_COUNT - 1) {
      closeGuide();
      return;
    }
    int target = Math.max(0, Math.min(STEP_COUNT - 1, step + direction));
    if (target == step) return;
    step = target;
    showStep();
    invalidate();
  }

  private void showStep() {
    String title;
    String body;
    switch (step) {
      case 0:
        title = "长按电源开机";
        String hint = model == null ? "长按箭头所指的电源键开机。" : model.powerHint();
        String location =
            model != null && model.isFrameless() ? "使用可拖动和缩放的虚拟按键。"
                : model != null && model.usesEndAsPower() ? "箭头指向红色挂机键。" : "电源键是方向键右侧的方形大键。";
        body = location + "\n" + hint;
        break;
      case 1:
        title = "方向与中心确认";
        body = model != null && model.isN88()
            ? "左侧十字键和中间方向环都能移动，按方向环中心确认。\n右侧 A、B、X、Y 分别对应 5、8、*、#。"
            : "按四向键移动选择。\n按中心键确认或打开项目。\n请点屏幕上的“下一步”继续指南，完成后即可操作机身。";
        break;
      case 2:
        title = "左右软键";
        body = "左右软键对应屏幕底部的提示。\n左软键常用于选项，右软键常用于返回；具体功能以当前屏幕文字为准。";
        break;
      case 3:
        title = "菜单和返回";
        body = model != null && model.isN88()
            ? "左侧上键打开菜单，下键启动相机。右侧两键调整音量。\nC 键清除输入，右软键返回。"
            : "菜单键打开主菜单。\n返回／清除键用于退回或删除输入；右软键也可按屏幕提示返回。\n指南中按返回或 ESC 可关闭。";
        break;
      case 4:
        title = "更换机身外观";
        body = "开机后进入主菜单 → 工具 → 设置 → 机身外观\n"
            + (model != null && model.isNokia700() ? "V5 可选 N97 和 700。选择后自动保存。"
                : "选择 Ultra、N88、N79、5730、5320、N82、N-Gage QD、E71 或无机身模式。选择后自动保存。QD 自动横屏，E71 使用 E72i 固件并以 320×240 横向内屏运行。无机身模式可用布局工具栏拖动屏幕、四角缩放并调整虚拟键。");
        break;
      default:
        title = "设置与帮助";
        body = "主菜单 → 工具 → 设置\n可调整按键震动及其他选项。\n待机时连续向下可选中日程与使用说明，确认进入帮助，可随时重看指南。";
        break;
    }
    heading.setText(title);
    String label = model == null ? "" : model.label + " · ";
    progress.setText(label + (step + 1) + " / " + STEP_COUNT);
    instructions.setText(body);
    previous.setEnabled(step > 0);
    // Keep both completion routes explicit on the final page.
    next.setText(step == STEP_COUNT - 1 ? "完成" : "下一步");
    skip.setText(step == STEP_COUNT - 1 ? "完成" : "跳过");
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
    card.measure(
        MeasureSpec.makeMeasureSpec(CARD_WIDTH, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(CARD_HEIGHT, MeasureSpec.EXACTLY));
  }

  @Override
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    card.layout(0, 0, CARD_WIDTH, CARD_HEIGHT);
    if (!hasGeometry()) {
      card.setVisibility(INVISIBLE);
      cardBounds.setEmpty();
      return;
    }
    // Exactly the LCD transform used by Shell, with a centered logical 320x350 card.
    float sx = model.lcdWidth * scale / LCD_WIDTH;
    float sy = model.lcdHeight * scale / LCD_HEIGHT;
    float x = ox + model.lcdLeft * scale + (LCD_WIDTH - CARD_WIDTH) * .5f * sx;
    float y = oy + model.lcdTop * scale + (LCD_HEIGHT - CARD_HEIGHT) * .5f * sy;
    if (model.isFrameless()) {
      sx = sy = Math.max(.01f, Math.min((right - left) * .9f / CARD_WIDTH,
          (bottom - top) * .9f / CARD_HEIGHT));
      x = ((right - left) - CARD_WIDTH * sx) * .5f;
      y = ((bottom - top) - CARD_HEIGHT * sy) * .5f;
    }
    card.setPivotX(0);
    card.setPivotY(0);
    card.setScaleX(sx);
    card.setScaleY(sy);
    card.setTranslationX(x);
    card.setTranslationY(y);
    card.setVisibility(VISIBLE);
    cardBounds.set(x, y, x + CARD_WIDTH * sx, y + CARD_HEIGHT * sy);
  }

  private boolean hasGeometry() {
    return model != null
        && scale > 0
        && !Float.isInfinite(scale)
        && !Float.isNaN(scale)
        && model.lcdWidth > 0
        && model.lcdHeight > 0;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    canvas.drawColor(Color.argb(76, 0, 0, 0));
    if (!hasGeometry() || cardBounds.isEmpty() || model.isFrameless()) return;
    paint.setColor(ACCENT);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.6f);
    paint.setStrokeCap(Paint.Cap.SQUARE);
    switch (step) {
      case 0:
        pointToKey(canvas, model.usesEndAsPower() ? "END" : "POWER");
        break;
      case 1:
        pointToKey(canvas, "UP");
        pointToKey(canvas, "DOWN");
        pointToKey(canvas, "LEFT");
        pointToKey(canvas, "RIGHT");
        pointToKey(canvas, "OK");
        break;
      case 2:
        pointToKey(canvas, "SOFT_LEFT");
        pointToKey(canvas, "SOFT_RIGHT");
        break;
      case 3:
        pointToKey(canvas, "MENU");
        pointToKey(canvas, "CLEAR");
        break;
      default:
        pointToKey(canvas, "MENU");
        pointToKey(canvas, "DOWN");
        break;
    }
  }

  private void pointToKey(Canvas canvas, String key) {
    // MENU has multiple physical regions; choose the symbol block on N79 and
    // the LCD-side key on Ultra.
    float keyX = "N79".equals(model.id) ? model.width * .5f : 0;
    float[] bounds = model.keyBounds(key, keyX, model.height * .5f);
    if (bounds == null || bounds.length < 4 || bounds[2] <= bounds[0] || bounds[3] <= bounds[1])
      return;
    RectF target =
        new RectF(
            ox + bounds[0] * scale,
            oy + bounds[1] * scale,
            ox + bounds[2] * scale,
            oy + bounds[3] * scale);
    canvas.drawRect(target, paint);
    float dx = target.centerX() - cardBounds.centerX();
    float dy = target.centerY() - cardBounds.centerY();
    if (dx == 0 && dy == 0) return;
    // Start at the card boundary, end at the physical-key rectangle boundary.
    float startRatio = edgeRatio(cardBounds.width() * .5f, cardBounds.height() * .5f, dx, dy);
    float startX = cardBounds.centerX() + dx * startRatio;
    float startY = cardBounds.centerY() + dy * startRatio;
    float endRatio = edgeRatio(target.width() * .5f, target.height() * .5f, dx, dy);
    float endX = target.centerX() - dx * endRatio;
    float endY = target.centerY() - dy * endRatio;
    float length = (float) Math.hypot(endX - startX, endY - startY);
    if (length < 2) return;
    canvas.drawLine(startX, startY, endX, endY, paint);
    float ux = (endX - startX) / length;
    float uy = (endY - startY) / length;
    float head = Math.min(9, length * .3f);
    canvas.drawLine(
        endX, endY, endX - ux * head - uy * head * .5f, endY - uy * head + ux * head * .5f, paint);
    canvas.drawLine(
        endX, endY, endX - ux * head + uy * head * .5f, endY - uy * head - ux * head * .5f, paint);
  }

  private static float edgeRatio(float halfWidth, float halfHeight, float dx, float dy) {
    float horizontal = dx == 0 ? Float.POSITIVE_INFINITY : halfWidth / Math.abs(dx);
    float vertical = dy == 0 ? Float.POSITIVE_INFINITY : halfHeight / Math.abs(dy);
    return Math.min(horizontal, vertical);
  }

  private static TextView text(Context context, int size) {
    TextView text = new TextView(context);
    text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    text.setTextColor(INK);
    text.setIncludeFontPadding(false);
    text.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
    return text;
  }

  private static Button button(Context context, String label, OnClickListener listener) {
    Button button = new Button(context);
    button.setText(label);
    button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 18);
    button.setAllCaps(false);
    button.setMinHeight(0);
    button.setMinimumHeight(0);
    button.setMinWidth(0);
    button.setMinimumWidth(0);
    button.setPadding(4, 0, 4, 0);
    button.setGravity(Gravity.CENTER);
    button.setFocusable(true);
    button.setFocusableInTouchMode(false);
    button.setSoundEffectsEnabled(false);
    button.setStateListAnimator(null);
    button.setTextColor(
        new ColorStateList(
            new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
            new int[] {Color.rgb(111, 129, 144), INK}));
    StateListDrawable background = new StateListDrawable();
    background.addState(
        new int[] {android.R.attr.state_focused}, rectangle(Color.rgb(45, 76, 99), ACCENT));
    background.addState(
        new int[] {android.R.attr.state_pressed}, rectangle(Color.rgb(45, 76, 99), ACCENT));
    background.addState(new int[0], rectangle(Color.rgb(30, 48, 63), Color.rgb(97, 128, 149)));
    button.setBackground(background);
    button.setOnClickListener(listener);
    return button;
  }

  private static GradientDrawable rectangle(int fill, int border) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setShape(GradientDrawable.RECTANGLE);
    drawable.setColor(fill);
    drawable.setStroke(1, border);
    return drawable;
  }
}
