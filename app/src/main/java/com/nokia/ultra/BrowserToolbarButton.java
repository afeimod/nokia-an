package com.nokia.ultra;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import androidx.appcompat.widget.AppCompatButton;

/** Resolution-independent browser controls, including on firmware fonts without symbol glyphs. */
final class BrowserToolbarButton extends AppCompatButton {
  enum Icon { BACK, FORWARD, RELOAD, HOME, BOOKMARKS, FULLSCREEN }

  private final Icon icon;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();

  BrowserToolbarButton(Context context, Icon icon) {
    super(context);
    this.icon = icon;
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.7f);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int save = canvas.save();
    canvas.translate((getWidth() - 20f) / 2f, (getHeight() - 20f) / 2f);
    paint.setColor(getCurrentTextColor());
    path.reset();
    switch (icon) {
      case BACK:
      case FORWARD:
        if (icon == Icon.FORWARD) {
          canvas.translate(20, 0);
          canvas.scale(-1, 1);
        }
        path.moveTo(11, 4); path.lineTo(5, 10); path.lineTo(11, 16);
        canvas.drawPath(path, paint);
        canvas.drawLine(5, 10, 17, 10, paint);
        break;
      case RELOAD:
        canvas.drawArc(3, 3, 17, 17, 35, 285, false, paint);
        path.moveTo(17, 3); path.lineTo(17, 8); path.lineTo(12, 8);
        canvas.drawPath(path, paint);
        break;
      case HOME:
        path.moveTo(2, 9); path.lineTo(10, 2); path.lineTo(18, 9);
        path.moveTo(5, 8); path.lineTo(5, 18); path.lineTo(8, 18);
        path.lineTo(8, 12); path.lineTo(12, 12); path.lineTo(12, 18);
        path.lineTo(15, 18); path.lineTo(15, 8);
        canvas.drawPath(path, paint);
        break;
      case BOOKMARKS:
        for (int i = 0; i < 10; i++) {
          double angle = -Math.PI / 2 + i * Math.PI / 5;
          float radius = (i & 1) == 0 ? 8f : 3.6f;
          float x = 10 + radius * (float) Math.cos(angle);
          float y = 10 + radius * (float) Math.sin(angle);
          if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        canvas.drawPath(path, paint);
        break;
      case FULLSCREEN:
        path.moveTo(3, 8); path.lineTo(3, 3); path.lineTo(8, 3);
        path.moveTo(12, 3); path.lineTo(17, 3); path.lineTo(17, 8);
        path.moveTo(17, 12); path.lineTo(17, 17); path.lineTo(12, 17);
        path.moveTo(8, 17); path.lineTo(3, 17); path.lineTo(3, 12);
        canvas.drawPath(path, paint);
        break;
    }
    canvas.restoreToCount(save);
  }
}
