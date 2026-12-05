package com.nokia.ultra;

import java.util.List;

/** Android-free geometry shared by the LCD preview and JPEG writer. */
final class CameraCapturePolicy {
  private CameraCapturePolicy() {}

  static final int MAX_OUTPUT_EDGE = 1600;

  static final class Size {
    final int width, height;
    Size(int width, int height) {
      if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty camera size");
      this.width = width;
      this.height = height;
    }
    long area() { return (long) width * height; }
  }

  static final class Crop {
    final int left, top, width, height;
    Crop(int left, int top, int width, int height) {
      this.left = left;
      this.top = top;
      this.width = width;
      this.height = height;
    }
  }

  static int rotation(int degrees) {
    int value = ((degrees % 360) + 360) % 360;
    if (value % 90 != 0) throw new IllegalArgumentException("Rotation must be a quarter turn");
    return value;
  }

  /** LCD clockwise content rotation; the activity and handset do not rotate. */
  static int pictureRotation(int sensor, boolean front, int display) {
    return rotation(front ? sensor + display : sensor - display);
  }

  static int previewRotation(int sensor, boolean front, int display) {
    int picture = pictureRotation(sensor, front, display);
    return front ? rotation(-picture) : picture;
  }

  static Size oriented(Size size, int degrees) {
    return rotation(degrees) % 180 == 0 ? size : new Size(size.height, size.width);
  }

  /** Scale TextureView's default stretched content to an undistorted, filled viewport. */
  static float[] previewScale(Size raw, int degrees, int width, int height) {
    Size image = oriented(raw, degrees);
    double ratio = image.width * (double) height / (image.height * (double) width);
    return ratio >= 1 ? new float[] {(float) ratio, 1f} : new float[] {1f, (float) (1 / ratio)};
  }

  /** Keep LCD-scale pixel counts while matching the actual, possibly anisotropic shell aperture. */
  static Size viewportSize(int width, int height, double axisScaleX, double axisScaleY) {
    if (width <= 0 || height <= 0 || !(axisScaleX > 0) || !(axisScaleY > 0)
        || Double.isInfinite(axisScaleX) || Double.isInfinite(axisScaleY))
      throw new IllegalArgumentException("Invalid viewport geometry");
    double ratio = width * axisScaleX / (height * axisScaleY);
    int edge = Math.max(width, height);
    return ratio >= 1 ? new Size(edge, Math.max(1, (int) Math.round(edge / ratio)))
        : new Size(Math.max(1, (int) Math.round(edge * ratio)), edge);
  }

  static Size outputSize(int width, int height, int multiplier) {
    if (width <= 0 || height <= 0 || multiplier < 1 || multiplier > 3)
      throw new IllegalArgumentException("Invalid LCD output size");
    double scale = Math.min(multiplier, MAX_OUTPUT_EDGE / (double) Math.max(width, height));
    return new Size(Math.max(1, (int) Math.round(width * scale)),
        Math.max(1, (int) Math.round(height * scale)));
  }

  static Size choosePreview(List<Size> sizes, List<Size> pictures, int degrees, int width, int height) {
    if (sizes == null || sizes.isEmpty()) throw new IllegalArgumentException("No preview sizes");
    Size best = null;
    double bestScore = Double.MAX_VALUE;
    for (Size candidate : sizes) {
      Size shown = oriented(candidate, degrees);
      double ratio = candidate.width / (double) candidate.height;
      boolean matched = false;
      if (pictures != null) for (Size picture : pictures)
        if (Math.abs(Math.log(picture.width / (double) picture.height / ratio)) < .015) matched = true;
      double score = Math.abs(Math.log(shown.width * (double) height / (shown.height * (double) width))) * 10;
      if (!matched) score += 5;
      if (Math.max(candidate.width, candidate.height) > 1920) score += 20;
      if (shown.width < width || shown.height < height) score += 3;
      score += candidate.area() / 10000000.0;
      if (score < bestScore) { best = candidate; bestScore = score; }
    }
    return best;
  }

  /** Prefer the same sensor aspect as preview, then the smallest sufficient still size. */
  static Size choosePicture(List<Size> sizes, Size preview, int degrees, Size target) {
    if (sizes == null || sizes.isEmpty()) throw new IllegalArgumentException("No picture sizes");
    Size shownPreview = oriented(preview, degrees);
    Size best = null;
    double bestScore = Double.MAX_VALUE;
    for (Size candidate : sizes) {
      Size upright = oriented(candidate, degrees);
      Crop crop = visibleCrop(upright.width, upright.height, shownPreview, target);
      double coverage = Math.min(crop.width / (double) target.width, crop.height / (double) target.height);
      double difference = Math.abs(Math.log(candidate.width * (double) preview.height /
          (candidate.height * (double) preview.width)));
      double score = (difference < .015 ? 0 : 100 + difference * 20);
      score += coverage >= 1 ? Math.log(Math.max(1, candidate.area())) : 40 - coverage * 10;
      if (score < bestScore) { best = candidate; bestScore = score; }
    }
    return best;
  }

  /** First match the preview's FoV, then the portion visible through the LCD crop. */
  static Crop visibleCrop(int width, int height, Size shownPreview, Size viewport) {
    Crop first = centerCrop(new Crop(0, 0, width, height), shownPreview.width / (double) shownPreview.height);
    return centerCrop(first, viewport.width / (double) viewport.height);
  }

  private static Crop centerCrop(Crop source, double ratio) {
    int width = source.width, height = source.height;
    if (width / (double) height > ratio) width = Math.max(1, (int) Math.round(height * ratio));
    else height = Math.max(1, (int) Math.round(width / ratio));
    width = Math.min(width, source.width);
    height = Math.min(height, source.height);
    return new Crop(source.left + (source.width - width) / 2,
        source.top + (source.height - height) / 2, width, height);
  }

  static Size limitToSource(Size target, Crop uprightCrop) {
    double scale = Math.min(1, Math.min(uprightCrop.width / (double) target.width,
        uprightCrop.height / (double) target.height));
    return new Size(Math.max(1, (int) Math.floor(target.width * scale)),
        Math.max(1, (int) Math.floor(target.height * scale)));
  }

  static float[] rotatePoint(int degrees, float x, float y) {
    int angle = rotation(degrees);
    return exifPoint(angle == 90 ? 6 : angle == 180 ? 3 : angle == 270 ? 8 : 1, x, y);
  }

  static boolean swapsAxes(int exif) { return exif >= 5 && exif <= 8; }

  /** Normalized EXIF mapping from encoded JPEG pixels to their upright coordinates. */
  static float[] exifPoint(int exif, float x, float y) {
    switch (exif) {
      case 2: return new float[] {1 - x, y};
      case 3: return new float[] {1 - x, 1 - y};
      case 4: return new float[] {x, 1 - y};
      case 5: return new float[] {y, x};
      case 6: return new float[] {1 - y, x};
      case 7: return new float[] {1 - y, 1 - x};
      case 8: return new float[] {y, 1 - x};
      default: return new float[] {x, y};
    }
  }

  static Crop encodedCrop(Crop upright, int encodedWidth, int encodedHeight, int exif) {
    int uw = swapsAxes(exif) ? encodedHeight : encodedWidth;
    int uh = swapsAxes(exif) ? encodedWidth : encodedHeight;
    int inverse = exif == 6 ? 8 : exif == 8 ? 6 : exif;
    float minX = 1, minY = 1, maxX = 0, maxY = 0;
    for (int i = 0; i < 4; i++) {
      float[] p = exifPoint(inverse, (upright.left + (i % 2) * upright.width) / (float) uw,
          (upright.top + (i / 2) * upright.height) / (float) uh);
      minX = Math.min(minX, p[0]); minY = Math.min(minY, p[1]);
      maxX = Math.max(maxX, p[0]); maxY = Math.max(maxY, p[1]);
    }
    int left = Math.max(0, Math.round(minX * encodedWidth));
    int top = Math.max(0, Math.round(minY * encodedHeight));
    int right = Math.min(encodedWidth, Math.round(maxX * encodedWidth));
    int bottom = Math.min(encodedHeight, Math.round(maxY * encodedHeight));
    return new Crop(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
  }

  static int sampleSize(int width, int height, int targetWidth, int targetHeight) {
    int sample = 1;
    while (sample <= 1024 && width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight)
      sample *= 2;
    return sample;
  }
}
