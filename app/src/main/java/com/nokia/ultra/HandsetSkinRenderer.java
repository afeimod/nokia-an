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
    if (model.isE71() && model.roundFeedbackControl(key, x)) {
      drawKey(canvas, image, model, key, x, y, amount, bounds);
    } else if (model.isE71() && isDirectionKey(key)) {
      drawE71Direction(canvas, image, model, key, amount, bounds);
    } else if (model.isE71()) {
      drawE71Key(canvas, image, model, key, x, y, amount, bounds);
    } else if (model.wholePadFeedback(key)) drawRocker(canvas, image, model, key, amount, bounds);
    else if (model.roundFeedbackControl(key, x)) drawRoundButton(canvas, image, model, key, x, y, amount, bounds);
    else drawKey(canvas, image, model, key, x, y, amount, bounds);
  }

  private void drawE71Key(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount, float[] bounds) {
    float[] points = model.feedbackOutline(key, x, y);
    Path outline = new Path();
    if (points.length >= 6) {
      outline.moveTo(points[0], points[1]);
      for (int i = 2; i + 1 < points.length; i += 2) outline.lineTo(points[i], points[i + 1]);
      outline.close();
    } else {
      outline.addRect(bounds[0], bounds[1], bounds[2], bounds[3], Path.Direction.CW);
    }
    RectF sourceFace = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    int saved = canvas.save();
    // First restore the exact artwork inside the black contour, then overlay only its pressed
    // transform. This leaves the neighboring black gaps untouched at every animation frame.
    canvas.clipPath(outline);
    paint.setAlpha(255);
    paint.setShader(null);
    paint.setStyle(Paint.Style.FILL);
    canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);
    float[] faceBounds = HandsetPressMotion.faceBounds(bounds, amount);
    RectF pressedFace = new RectF(faceBounds[0], faceBounds[1], faceBounds[2], faceBounds[3]);
    Matrix move = new Matrix();
    move.setRectToRect(sourceFace, pressedFace, Matrix.ScaleToFit.FILL);
    Path pressedOutline = new Path(outline);
    pressedOutline.transform(move);
    canvas.clipPath(pressedOutline);
    canvas.drawBitmap(image,
        new Rect(Math.max(0, Math.round(sourceFace.left)), Math.max(0, Math.round(sourceFace.top)),
            Math.min(image.getWidth(), Math.round(sourceFace.right)),
            Math.min(image.getHeight(), Math.round(sourceFace.bottom))),
        pressedFace, paint);
    canvas.restoreToCount(saved);
    paint.setAlpha(255);
  }

  private static boolean isDirectionKey(String key) {
    return "UP".equals(key) || "DOWN".equals(key) || "LEFT".equals(key) || "RIGHT".equals(key);
  }

  private void drawE71Direction(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float amount, float[] bounds) {
    float[] outlinePoints = model.feedbackOutline(key, 0, 0);
    Path outline = new Path();
    outline.moveTo(outlinePoints[0], outlinePoints[1]);
    for (int i = 2; i + 1 < outlinePoints.length; i += 2) outline.lineTo(outlinePoints[i], outlinePoints[i + 1]);
    outline.close();
    int saved = canvas.save();
    canvas.clipPath(outline);
    float[] pressed = HandsetPressMotion.rockerCorners(bounds, key, amount);
    Matrix matrix = new Matrix();
    matrix.setPolyToPoly(HandsetPressMotion.corners(bounds), 0, pressed, 0, 4);
    canvas.concat(matrix);
    canvas.clipPath(outline);
    paint.setAlpha(255);
    paint.setShader(null);
    canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);
    canvas.restoreToCount(saved);
  }

  private void drawRocker(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float amount, float[] bounds) {
    RectF rect = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    float radius = model.directionPadRadius();
    if (model.circularDirectionPad()) { drawCircularRocker(canvas, image, model, key, amount, rect); return; }
    Path outline = new Path();
    float[] traced = model.isE71() ? model.rockerFeedbackOutline() : new float[0];
    if (traced.length >= 6) {
      outline.moveTo(traced[0], traced[1]);
      for (int i = 2; i < traced.length; i += 2) outline.lineTo(traced[i], traced[i + 1]);
      outline.close();
      if (model.isE71()) {
        float[] hole = model.rockerFeedbackHoleOutline();
        Path centerCap = new Path();
        centerCap.moveTo(hole[0], hole[1]);
        for (int i = 2; i < hole.length; i += 2) centerCap.lineTo(hole[i], hole[i + 1]);
        centerCap.close();
        outline.setFillType(Path.FillType.EVEN_ODD);
        outline.addPath(centerCap);
      }
    } else outline.addRoundRect(rect, radius, radius, Path.Direction.CW);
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
      int dx = "LEFT".equals(key) ? 1 : "RIGHT".equals(key) ? -1 : 0;
      int dy = "UP".equals(key) ? 1 : "DOWN".equals(key) ? -1 : 0;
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
      int dx = "LEFT".equals(key) ? 1 : "RIGHT".equals(key) ? -1 : 0;
      int dy = "UP".equals(key) ? 1 : "DOWN".equals(key) ? -1 : 0;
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
    paint.setShader(null);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xff05070a);
    canvas.drawPath(outline, paint);
    float[] faceBounds = HandsetPressMotion.faceBounds(bounds, amount);
    RectF face = new RectF(faceBounds[0], faceBounds[1], faceBounds[2], faceBounds[3]);
    Matrix faceMatrix = new Matrix();
    faceMatrix.setRectToRect(rect, face, Matrix.ScaleToFit.FILL);
    Path faceOutline = new Path(outline);
    faceOutline.transform(faceMatrix);
    // The original outline protects the resting bezel, but the moved bitmap must be clipped
    // again to this key's transformed face; otherwise it paints across the black key gaps.
    canvas.clipPath(faceOutline);
    float sourceScaleX = model.isNokia700() ? image.getWidth() / (float) model.width : 1f;
    float sourceScaleY = model.isNokia700() ? image.getHeight() / (float) model.height : 1f;
    Rect source = new Rect(Math.max(0, Math.round(rect.left * sourceScaleX)),
        Math.max(0, Math.round(rect.top * sourceScaleY)),
        Math.min(image.getWidth(), Math.round(rect.right * sourceScaleX)),
        Math.min(image.getHeight(), Math.round(rect.bottom * sourceScaleY)));
    paint.setColor(Color.WHITE);
    canvas.drawBitmap(image, source, face, paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(Math.max(1f, 2f * amount));
    paint.setShader(new LinearGradient(face.left, face.top, face.left, face.bottom,
        Color.argb((int) (110 * amount), 255, 255, 255),
        Color.argb((int) (105 * amount), 0, 0, 0), Shader.TileMode.CLAMP));
    canvas.drawPath(faceOutline, paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(null);
    paint.setColor(Color.argb((int) (54 * amount), 0, 5, 18));
    canvas.drawPath(faceOutline, paint);
    canvas.restoreToCount(saved);
    paint.setShader(null);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Color.WHITE);
  }
}
