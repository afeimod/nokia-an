package com.nokia.ultra;

import java.util.Arrays;
import java.util.List;

/** Standalone main and JUnit cases; compile directly with the existing JUnit 4 jar. */
public final class CameraCapturePolicyTest {
  private static int checks;
  private static void check(boolean value, String message) {
    checks++;
    if (!value) throw new AssertionError(message);
  }
  private static void equal(int expected, int actual, String message) {
    check(expected == actual, message + ": expected " + expected + ", got " + actual);
  }
  private static void near(double expected, double actual, double tolerance, String message) {
    check(Math.abs(expected - actual) <= tolerance, message + ": " + expected + " / " + actual);
  }
  private static CameraCapturePolicy.Size size(int width, int height) {
    return new CameraCapturePolicy.Size(width, height);
  }

  public static void main(String[] args) {
    CameraCapturePolicyTest tests = new CameraCapturePolicyTest();
    tests.rotations();
    tests.savedOrientationAndReview();
    tests.previewHasNoDistortion();
    tests.stillSizeDoesNotDefaultToSensorMaximum();
    tests.screenDefaultAndBoundedUpscaling();
    tests.dynamicApertureRatio();
    tests.cropMatchesVisiblePreview();
    tests.exifCropRoundTrip();
    tests.boundedRegionSampling();
    tests.invalidInputs();
    System.out.println("CameraCapturePolicyTest: " + checks + " checks passed");
  }

  @org.junit.Test
  public void rotations() {
    for (int sensor : new int[] {0, 90, 180, 270}) {
      for (int display : new int[] {0, 90, 180, 270}) {
        equal((sensor - display + 360) % 360,
            CameraCapturePolicy.previewRotation(sensor, false, display), "rear preview rotation");
        equal((sensor - display + 360) % 360,
            CameraCapturePolicy.pictureRotation(sensor, false, display), "rear JPEG rotation");
        int front = (sensor + display) % 360;
        equal(front, CameraCapturePolicy.pictureRotation(sensor, true, display), "front JPEG rotation");
        int preview = CameraCapturePolicy.previewRotation(sensor, true, display);
        equal((360 - front) % 360, preview, "front mirrored preview rotation");
        for (float[] point : new float[][] {{0, 0}, {.2f, .7f}, {1, 1}}) {
          int jpegExif = front == 90 ? 6 : front == 180 ? 3 : front == 270 ? 8 : 1;
          int previewExif = preview == 90 ? 6 : preview == 180 ? 3 : preview == 270 ? 8 : 1;
          float[] jpeg = CameraCapturePolicy.exifPoint(jpegExif, point[0], point[1]);
          float[] shown = CameraCapturePolicy.exifPoint(previewExif, 1 - point[0], point[1]);
          near(shown[0], 1 - jpeg[0], .00001, "saved front mirror matches preview X");
          near(shown[1], jpeg[1], .00001, "saved front mirror matches preview Y");
        }
      }
    }
    equal(270, CameraCapturePolicy.rotation(-90), "negative quarter turn");
    equal(90, CameraCapturePolicy.rotation(450), "wrapped quarter turn");
  }

  @org.junit.Test
  public void savedOrientationAndReview() {
    for (int lcd : new int[] {0, 90, 180, 270}) {
      CameraCapturePolicy.Size localSize = size(416, 212);
      CameraCapturePolicy.Size saved = CameraCapturePolicy.oriented(localSize, lcd);
      equal(lcd % 180 == 0 ? 416 : 212, saved.width, "saved width follows physical aperture");
      equal(lcd % 180 == 0 ? 212 : 416, saved.height, "saved height follows physical aperture");
      for (int sensor : new int[] {0, 90, 180, 270}) {
        for (int system : new int[] {0, 90, 180, 270}) {
          for (boolean front : new boolean[] {false, true}) {
            int hardware = CameraCapturePolicy.pictureRotation(sensor, front, system + lcd);
            int baseline = CameraCapturePolicy.pictureRotation(sensor, front, system);
            for (float[] point : new float[][] {{0, 0}, {.2f, .7f}, {1, 1}}) {
              float[] local = CameraCapturePolicy.rotatePoint(hardware, point[0], point[1]);
              if (front) local[0] = 1 - local[0];
              float[] actual = CameraCapturePolicy.rotatePoint(lcd, local[0], local[1]);
              float[] expected = CameraCapturePolicy.rotatePoint(baseline, point[0], point[1]);
              if (front) expected[0] = 1 - expected[0];
              near(expected[0], actual[0], .00001, "external JPEG remains upright X");
              near(expected[1], actual[1], .00001, "external JPEG remains upright Y");
              float[] review = CameraCapturePolicy.rotatePoint(-lcd, actual[0], actual[1]);
              near(local[0], review[0], .00001, "LCD review matches finder X");
              near(local[1], review[1], .00001, "LCD review matches finder Y");
            }
          }
        }
      }
    }
  }

  @org.junit.Test
  public void previewHasNoDistortion() {
    for (CameraCapturePolicy.Size raw : Arrays.asList(size(640, 480), size(1280, 720), size(320, 240))) {
      for (int rotation : new int[] {0, 90, 180, 270}) {
        for (CameraCapturePolicy.Size viewport : Arrays.asList(size(352, 276), size(416, 212), size(352, 336), size(1, 1))) {
          float[] scale = CameraCapturePolicy.previewScale(raw, rotation, viewport.width, viewport.height);
          CameraCapturePolicy.Size upright = CameraCapturePolicy.oriented(raw, rotation);
          check(scale[0] >= 1 && scale[1] >= 1, "center crop fills viewport");
          near(upright.width / (double) upright.height,
              viewport.width * scale[0] / (viewport.height * scale[1]), .0001, "preview ratio is preserved");
          float[] second = CameraCapturePolicy.previewScale(raw, rotation, viewport.width, viewport.height);
          near(scale[0], second[0], 0, "resume does not compound X scaling");
          near(scale[1], second[1], 0, "resume does not compound Y scaling");
        }
      }
    }
  }

  @org.junit.Test
  public void stillSizeDoesNotDefaultToSensorMaximum() {
    List<CameraCapturePolicy.Size> pictures = Arrays.asList(size(4000, 3000), size(1600, 1200), size(640, 480), size(1280, 720));
    List<CameraCapturePolicy.Size> previews = Arrays.asList(size(1920, 1080), size(1280, 720), size(640, 480), size(320, 240));
    CameraCapturePolicy.Size selected = CameraCapturePolicy.choosePreview(previews, pictures, 90, 352, 276);
    equal(640, selected.width, "screen preview chooses adequate 4:3 size");
    CameraCapturePolicy.Size still = CameraCapturePolicy.choosePicture(pictures, selected, 90, size(352, 276));
    equal(640, still.width, "screen photo does not capture native 12MP");
    CameraCapturePolicy.Size large = CameraCapturePolicy.choosePicture(pictures, selected, 90, size(1056, 828));
    equal(1600, large.width, "3x screen chooses adequate 4:3 still");
    CameraCapturePolicy.Size fallback = CameraCapturePolicy.choosePicture(Arrays.asList(size(4000, 3000)), selected, 90, size(352, 276));
    equal(4000, fallback.width, "single hardware size remains usable via region sampling");
  }

  @org.junit.Test
  public void screenDefaultAndBoundedUpscaling() {
    CameraCapturePolicy.Size screen = CameraCapturePolicy.outputSize(352, 276, 1);
    equal(352, screen.width, "default uses actual finder width");
    equal(276, screen.height, "default excludes camera and Main toolbars");
    CameraCapturePolicy.Size rotated = CameraCapturePolicy.outputSize(416, 212, 1);
    equal(416, rotated.width, "rotated LCD uses actual landscape finder");
    equal(212, rotated.height, "landscape finder height");
    CameraCapturePolicy.Size bounded = CameraCapturePolicy.outputSize(1920, 1080, 3);
    equal(1600, bounded.width, "output longest edge is bounded");
    CameraCapturePolicy.Size tiny = CameraCapturePolicy.limitToSource(size(352, 276), new CameraCapturePolicy.Crop(0, 0, 176, 138));
    equal(176, tiny.width, "never upscale inadequate hardware output");
    equal(138, tiny.height, "never upscale inadequate hardware output height");
  }

  @org.junit.Test
  public void dynamicApertureRatio() {
    for (int rotation : new int[] {0, 90, 180, 270}) {
      int width = rotation % 180 == 0 ? 352 : 416;
      int height = rotation % 180 == 0 ? 276 : 212;
      double sx = rotation % 180 == 0 ? 1.72 : 1.94;
      double sy = rotation % 180 == 0 ? 1.94 : 1.72;
      CameraCapturePolicy.Size view = CameraCapturePolicy.viewportSize(width, height, sx, sy);
      equal(Math.max(width, height), Math.max(view.width, view.height), "shell compensation keeps LCD-scale resolution");
      near(width * sx / (height * sy), view.width / (double) view.height, .006,
          "actual parent-axis scaling controls saved aspect");
      CameraCapturePolicy.Size resumed = CameraCapturePolicy.viewportSize(width, height, sx * 2, sy * 2);
      equal(view.width, resumed.width, "uniform resize/resume preserves crop width");
      equal(view.height, resumed.height, "uniform resize/resume preserves crop height");
    }
    CameraCapturePolicy.Size portrait = CameraCapturePolicy.viewportSize(352, 416, 1, 1);
    equal(416, Math.max(portrait.width, portrait.height), "longest edge is not hardcoded to 352");
    boolean bad = false;
    try { CameraCapturePolicy.viewportSize(352, 276, 0, 1); }
    catch (IllegalArgumentException expected) { bad = true; }
    check(bad, "zero shell scale rejected");
  }

  @org.junit.Test
  public void cropMatchesVisiblePreview() {
    for (CameraCapturePolicy.Size source : Arrays.asList(size(4000, 3000), size(4032, 3024), size(1920, 1080), size(480, 640))) {
      for (CameraCapturePolicy.Size preview : Arrays.asList(size(640, 480), size(480, 640), size(1280, 720))) {
        for (CameraCapturePolicy.Size view : Arrays.asList(size(352, 276), size(416, 212), size(352, 336))) {
          CameraCapturePolicy.Crop crop = CameraCapturePolicy.visibleCrop(source.width, source.height, preview, view);
          check(crop.left >= 0 && crop.top >= 0, "crop starts within source");
          check(crop.left + crop.width <= source.width && crop.top + crop.height <= source.height, "crop ends within source");
          near(source.width / 2.0, crop.left + crop.width / 2.0, 1, "crop centered X");
          near(source.height / 2.0, crop.top + crop.height / 2.0, 1, "crop centered Y");
          near(view.width / (double) view.height, crop.width / (double) crop.height, .007, "saved photo uses finder ratio");
        }
      }
    }
    CameraCapturePolicy.Crop crop = CameraCapturePolicy.visibleCrop(1920, 1080, size(640, 480), size(416, 212));
    check(crop.width <= 1440 && crop.height < 1080, "different preview/still aspects crop through preview FoV first");
  }

  @org.junit.Test
  public void exifCropRoundTrip() {
    for (int exif = 1; exif <= 8; exif++) {
      int ew = 4000, eh = 3000;
      int uw = CameraCapturePolicy.swapsAxes(exif) ? eh : ew;
      int uh = CameraCapturePolicy.swapsAxes(exif) ? ew : eh;
      CameraCapturePolicy.Crop original = new CameraCapturePolicy.Crop(uw / 10, uh / 5, uw / 2, uh / 2);
      CameraCapturePolicy.Crop encoded = CameraCapturePolicy.encodedCrop(original, ew, eh, exif);
      check(encoded.left >= 0 && encoded.top >= 0 && encoded.left + encoded.width <= ew && encoded.top + encoded.height <= eh, "EXIF crop remains within encoded JPEG");
      float minX = 1, minY = 1, maxX = 0, maxY = 0;
      for (int corner = 0; corner < 4; corner++) {
        float[] point = CameraCapturePolicy.exifPoint(exif,
            (encoded.left + (corner % 2) * encoded.width) / (float) ew,
            (encoded.top + (corner / 2) * encoded.height) / (float) eh);
        minX = Math.min(minX, point[0]); minY = Math.min(minY, point[1]);
        maxX = Math.max(maxX, point[0]); maxY = Math.max(maxY, point[1]);
      }
      near(original.left, minX * uw, .01, "EXIF inverse crop left");
      near(original.top, minY * uh, .01, "EXIF inverse crop top");
      near(original.width, (maxX - minX) * uw, .01, "EXIF inverse crop width");
      near(original.height, (maxY - minY) * uh, .01, "EXIF inverse crop height");
    }
  }

  @org.junit.Test
  public void boundedRegionSampling() {
    for (int width : new int[] {640, 4000, 12000, 48000}) {
      int height = width * 3 / 4;
      int sample = CameraCapturePolicy.sampleSize(width, height, 352, 276);
      check(sample >= 1 && (sample & (sample - 1)) == 0, "sample is positive power of two");
      if (width >= 704 && height >= 552) {
        check(width / sample >= 352 && height / sample >= 276, "sample retains requested detail");
        check(width / sample < 704 || height / sample < 552, "sample avoids full-resolution bitmap");
      }
    }
  }

  @org.junit.Test
  public void invalidInputs() {
    boolean bad = false;
    try { CameraCapturePolicy.rotation(12); } catch (IllegalArgumentException expected) { bad = true; }
    check(bad, "arbitrary angle rejected");
    bad = false;
    try { CameraCapturePolicy.outputSize(0, 276, 1); } catch (IllegalArgumentException expected) { bad = true; }
    check(bad, "empty viewport rejected");
    bad = false;
    try { CameraCapturePolicy.choosePreview(Arrays.asList(), Arrays.asList(), 0, 1, 1); }
    catch (IllegalArgumentException expected) { bad = true; }
    check(bad, "empty camera capabilities rejected");
  }
}
