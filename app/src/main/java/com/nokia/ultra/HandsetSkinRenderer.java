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
    paint.setStyle(Paint.Style.FILL);
    if (model.wholePadFeedback(key)) {
      drawRocker(canvas, image, model, key, x, y, amount, bounds);
    } else {
      drawKey(canvas, image, model, key, x, y, amount, bounds);
    }
  }

  private static Path shape(HandsetModel model, String key, float x, float y, float[] bounds) {
    RectF rect = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    Path outline = new Path();
    float[] polygon = model.feedbackOutline(key, x, y);
    if (model.roundFeedbackControl(key, x) || (model.circularDirectionPad()
        && (model.wholePadFeedback(key) || "OK".equals(key)))) {
      outline.addOval(rect, Path.Direction.CW);
    } else if (polygon.length >= 6) {
      outline.moveTo(polygon[0], polygon[1]);
      for (int i = 2; i < polygon.length; i += 2) outline.lineTo(polygon[i], polygon[i + 1]);
      outline.close();
    } else {
      float radius = model.wholePadFeedback(key) ? model.directionPadRadius()
          : Math.min(Math.min(rect.width(), rect.height()) * .24f, 18f);
      outline.addRoundRect(rect, radius, radius, Path.Direction.CW);
    }
    return outline;
  }

  private void drawRocker(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount, float[] bounds) {
    String direction = model.physicalDirection(key, x, y);
    Path outline = shape(model, key, x, y, bounds);
    if (model.hasRockerCenter(x, y)) {
      // Cut the same hole out of both the resting mask and the moving source texture.
      // A simultaneous OK press can then be drawn in either order.
      outline.setFillType(Path.FillType.EVEN_ODD);
      outline.addPath(shape(model, "OK", x, y, model.feedbackBounds("OK", x, y)));
    }
    Matrix tilt = new Matrix();
    if (!tilt.setPolyToPoly(HandsetPressMotion.corners(bounds), 0,
        HandsetPressMotion.rockerCorners(bounds, direction, amount), 0, 4)) return;
    int saved = canvas.save();
    canvas.clipPath(outline);
    paint.setColor(0xff080a0e);
    canvas.drawPath(outline, paint);
    canvas.concat(tilt);
    canvas.clipPath(outline);
    paint.setColor(Color.WHITE);
    canvas.drawBitmap(image, null, new Rect(0, 0, model.width, model.height), paint);

    // The pivot is neutral. Shade the receding face and light the opposite bevel.
    float dx = HandsetPressMotion.axisX(direction), dy = HandsetPressMotion.axisY(direction);
    float cx = (bounds[0] + bounds[2]) / 2, cy = (bounds[1] + bounds[3]) / 2;
    float factor = .5f / (float) Math.hypot(dx, dy);
    float vx = dx * (bounds[2] - bounds[0]) * factor;
    float vy = dy * (bounds[3] - bounds[1]) * factor;
    paint.setShader(new LinearGradient(cx, cy, cx + vx, cy + vy, Color.TRANSPARENT,
        Color.argb((int) (108 * amount), 0, 0, 0), Shader.TileMode.CLAMP));
    canvas.drawPath(outline, paint);
    paint.setShader(new LinearGradient(cx, cy, cx - vx, cy - vy, Color.argb(0, 255, 255, 255),
        Color.argb((int) (64 * amount), 255, 255, 255), Shader.TileMode.CLAMP));
    canvas.drawPath(outline, paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(Math.max(1, Math.min(bounds[2] - bounds[0], bounds[3] - bounds[1]) * .035f * amount));
    canvas.drawPath(outline, paint);
    canvas.restoreToCount(saved);
    paint.setShader(null);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Color.WHITE);
  }

  private void drawKey(Canvas canvas, Bitmap image, HandsetModel model, String key,
      float x, float y, float amount, float[] bounds) {
    RectF rect = new RectF(bounds[0], bounds[1], bounds[2], bounds[3]);
    Path outline = shape(model, key, x, y, bounds);
    // The 700's upper navigation row is printed on glass, with real keys below it.
    if (model == HandsetModel.NOKIA_700 && rect.top == 1528) {
      paint.setColor(Color.argb((int) (84 * amount), 135, 203, 255));
      canvas.drawPath(outline, paint);
      paint.setColor(Color.WHITE);
      return;
    }
    int saved = canvas.save();
    canvas.clipPath(outline);
    paint.setShader(null);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0xff05070a);
    canvas.drawPath(outline, paint);
    float[] faceBounds = HandsetPressMotion.faceBounds(bounds, amount);
    if (model.isN88() && rect.width() < 20) {
      // Edge-mounted keys travel into the phone, never down the length of the rail.
      float shift = rect.width() * .24f * amount;
      faceBounds[1] = rect.top;
      faceBounds[3] = rect.bottom;
      if (rect.left < model.width / 2f) faceBounds[0] += shift;
      else faceBounds[2] -= shift;
    }
    RectF face = new RectF(faceBounds[0], faceBounds[1], faceBounds[2], faceBounds[3]);
    Matrix faceMatrix = new Matrix();
    faceMatrix.setRectToRect(rect, face, Matrix.ScaleToFit.FILL);
    Path faceOutline = new Path(outline);
    faceOutline.transform(faceMatrix);
    // The original outline protects the resting bezel, but the moved bitmap must be clipped
    // again to this key's transformed face; otherwise it paints across the black key gaps.
    canvas.clipPath(faceOutline);
    float sourceScaleX = image.getWidth() / (float) model.width;
    float sourceScaleY = image.getHeight() / (float) model.height;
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
