package com.nokia.ultra;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Source-pixel handset artwork feedback. Shell retains ownership of timing, pointer identity,
 * long presses and cancellation; this renderer only draws the supplied instantaneous strength.
 */
public final class HandsetSkinRenderer {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

  public void drawFeedback(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount) {
    if (canvas == null || image == null || model == null || key == null || key.isEmpty()
        || Float.isNaN(amount) || amount <= 0) return;
    amount = Math.min(1, amount);
    float[] bounds = model.feedbackBounds(key, x, y);
    if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) return;
    paint.setShader(null);
    paint.setColor(Color.WHITE);
    if (model.wholePadFeedback(key)) drawRocker(canvas, image, model, key, amount, bounds);
    else if (model.roundFeedbackControl(key, x)) drawRoundButton(canvas, image, model, key, x, y, amount, bounds);
    else drawKey(canvas, image, model, key, x, y, amount, bounds);
  }

  private void drawRocker(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float amount, float[] bounds) {
    RectF rect = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    float radius = model.directionPadRadius();
    if (model.circularDirectionPad()) { drawCircularRocker(canvas, image, model, key, amount, rect); return; }
    Path outline = new Path();
    outline.addRoundRect(rect, radius, radius, Path.Direction.CW);
    int saved = canvas.save();
    canvas.clipPath(outline);
    // Cover the resting rim before tilting so no stationary duplicate edge remains.
    paint.setColor(0xff050609);
    canvas.drawPath(outline, paint);
    Matrix tilt = new Matrix();
    if (tilt.setPolyToPoly(HandsetPressMotion.corners(bounds), 0,
        HandsetPressMotion.rockerCorners(bounds, key, amount), 0, 4)) {
      canvas.concat(tilt);
      canvas.clipPath(outline);
      paint.setColor(Color.WHITE);
      canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);
      int dx = "LEFT".equals(key) ? -1 : "RIGHT".equals(key) ? 1 : 0;
      int dy = "UP".equals(key) ? -1 : "DOWN".equals(key) ? 1 : 0;
      paint.setShader(new LinearGradient(
          rect.centerX() - dx * rect.width() / 2, rect.centerY() - dy * rect.height() / 2,
          rect.centerX() + dx * rect.width() / 2, rect.centerY() + dy * rect.height() / 2,
          Color.argb((int) (10 * amount), 0, 0, 0),
          Color.argb((int) (76 * amount), 0, 0, 0), Shader.TileMode.CLAMP));
      canvas.drawPath(outline, paint);
      paint.setShader(null);
    }
    canvas.restoreToCount(saved);
    paint.setColor(Color.WHITE);
  }

  private void drawCircularRocker(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float amount, RectF rect) {
    Path outline = new Path(); outline.addOval(rect, Path.Direction.CW);
    int saved = canvas.save(); canvas.clipPath(outline);
    paint.setColor(0xff050609); canvas.drawPath(outline, paint);
    Matrix press = new Matrix();
    if (press.setPolyToPoly(HandsetPressMotion.corners(new float[]{rect.left, rect.top, rect.right, rect.bottom}), 0,
        HandsetPressMotion.rockerCorners(new float[]{rect.left, rect.top, rect.right, rect.bottom}, key, amount), 0, 4)) {
      canvas.concat(press); canvas.clipPath(outline); paint.setColor(Color.WHITE);
      canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);
      int dx = "LEFT".equals(key) ? -1 : "RIGHT".equals(key) ? 1 : 0;
      int dy = "UP".equals(key) ? -1 : "DOWN".equals(key) ? 1 : 0;
      paint.setShader(new LinearGradient(rect.centerX() - dx * rect.width() / 2,
          rect.centerY() - dy * rect.height() / 2, rect.centerX() + dx * rect.width() / 2,
          rect.centerY() + dy * rect.height() / 2, Color.argb((int)(8 * amount), 0, 0, 0),
          Color.argb((int)(62 * amount), 0, 0, 0), Shader.TileMode.CLAMP));
      canvas.drawPath(outline, paint); paint.setShader(null);
    }
    canvas.restoreToCount(saved); paint.setColor(Color.WHITE);
  }

  /** Move only the physical round cap; clip both its resting and depressed outlines. */
  private void drawRoundButton(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount, float[] bounds) {
    RectF face = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    Path outline = new Path();
    outline.addOval(face, Path.Direction.CW);
    float depth = Math.min(face.width(), face.height()) * amount;
    RectF pressed = new RectF(face);
    pressed.inset(depth * .035f, depth * .035f);
    pressed.offset(0, depth * .025f);
    Matrix press = new Matrix();
    if (!press.setPolyToPoly(HandsetPressMotion.corners(bounds), 0,
        HandsetPressMotion.corners(new float[] {pressed.left, pressed.top, pressed.right, pressed.bottom}),
        0, 4)) return;
    int saved = canvas.save();
    canvas.clipPath(outline);
    // Erase the raised rim before moving the cap, avoiding a second stationary rim.
    paint.setShader(null);
    paint.setColor(0xff101114);
    canvas.drawPath(outline, paint);
    canvas.concat(press);
    // The transformed source outline excludes the bitmap rectangle's shell-coloured corners.
    canvas.clipPath(outline);
    paint.setColor(Color.WHITE);
    canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);
    paint.setShader(new LinearGradient(face.centerX(), face.top, face.centerX(), face.bottom,
        Color.TRANSPARENT, Color.argb((int) (78 * amount), 0, 4, 14), Shader.TileMode.CLAMP));
    canvas.drawPath(outline, paint);
    paint.setShader(null);
    canvas.restoreToCount(saved);
    paint.setColor(Color.WHITE);
  }

  private void drawKey(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount, float[] bounds) {
    RectF rect = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    Path outline = new Path();
    float[] polygon = model.feedbackOutline(key, x, y);
    if (polygon.length >= 6) {
      outline.moveTo(polygon[0], polygon[1]);
      for (int i = 2; i < polygon.length; i += 2) outline.lineTo(polygon[i], polygon[i + 1]);
      outline.close();
    } else {
      outline.addRoundRect(rect, Math.min(18, rect.width() / 3),
          Math.min(18, rect.height() / 2), Path.Direction.CW);
    }
    int saved = canvas.save();
    canvas.clipPath(outline);
    paint.setColor(0xff070a10);
    canvas.drawPath(outline, paint);
    paint.setColor(Color.WHITE);
    Rect source = new Rect((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
    RectF destination = new RectF(rect);
    destination.inset(3 * amount, 3 * amount);
    destination.offset(0, 3 * amount);
    canvas.drawBitmap(image, source, destination, paint);
    paint.setColor(Color.argb((int) (78 * amount), 0, 5, 18));
    canvas.drawPath(outline, paint);
    canvas.restoreToCount(saved);
    paint.setColor(Color.WHITE);
  }
}
