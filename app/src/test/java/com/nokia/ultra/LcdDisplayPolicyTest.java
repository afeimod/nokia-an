package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class LcdDisplayPolicyTest {
  @Test
  public void newAndMalformedModesStayPortraitUntilAutomaticIsSelected() {
    assertEquals("portrait", LcdDisplayPolicy.DEFAULT_MODE);
    assertEquals("portrait", LcdDisplayPolicy.normalizeMode(null));
    assertEquals("portrait", LcdDisplayPolicy.normalizeMode("invalid"));
    assertEquals("auto", LcdDisplayPolicy.normalizeMode("auto"));
    for (int sensor : new int[] {0, 90, 180, 270}) {
      assertEquals(0, LcdDisplayPolicy.rotation(null, sensor));
      assertEquals(0, LcdDisplayPolicy.rotation("invalid", sensor));
      assertEquals(0, LcdDisplayPolicy.rotation(LcdDisplayPolicy.DEFAULT_MODE, sensor));
    }
    assertEquals(90, LcdDisplayPolicy.rotation("auto", 270));
    assertEquals(270, LcdDisplayPolicy.rotation("auto", 90));
    assertEquals(180, LcdDisplayPolicy.rotation("auto", 180));
    assertEquals(0, LcdDisplayPolicy.rotation("portrait", 270));
    assertEquals(90, LcdDisplayPolicy.rotation("landscape", 0));
    assertEquals(270, LcdDisplayPolicy.rotation("landscape-reverse", 0));
  }

  @Test
  public void e71UsesLandscapeAspectSpaceInsidePortraitBody() {
    assertEquals(4, LcdDisplayPolicy.width(0, false, true));
    assertEquals(3, LcdDisplayPolicy.height(0, false, true));
    assertEquals(3, LcdDisplayPolicy.width(90, false, true));
    assertEquals(4, LcdDisplayPolicy.height(90, false, true));
    assertEquals(4f / 3f, LcdDisplayPolicy.width(0, false, true)
        / (float) LcdDisplayPolicy.height(0, false, true), .0001f);
    float[] frame = LcdDisplayPolicy.frame(0, 46, 303, 754, 577, false, true);
    assertEquals(46f, frame[0], .01f);
    assertEquals(303f + (577f - 754f / (4f / 3f)) / 2f, frame[1], .02f);
    float[] transform = LcdDisplayPolicy.transform(0, frame[0], frame[1], frame[2], frame[3], false, true);
    assertEquals(transform[0], transform[1], .001f);
  }

  @Test
  public void e71AspectFitUsesAvailablePixelsRatherThanAnInventedFixedResolution() {
    assertArrayEquals(new int[] {754, 566}, LcdDisplayPolicy.fitE71Aspect(754, 577));
    assertArrayEquals(new int[] {1080, 810}, LcdDisplayPolicy.fitE71Aspect(1080, 2400));
    assertArrayEquals(new int[] {320, 240}, LcdDisplayPolicy.fitE71Aspect(320, 240));
    assertEquals(4f / 3f, LcdDisplayPolicy.fitE71Aspect(754, 577)[0]
        / (float) LcdDisplayPolicy.fitE71Aspect(754, 577)[1], .002f);
  }

  @Test
  public void sensorDeadBandPreventsDiagonalJitterAndPreservesUnknownReading() {
    assertEquals(0, LcdDisplayPolicy.sensorRotation(71, 0));
    assertEquals(90, LcdDisplayPolicy.sensorRotation(72, 0));
    assertEquals(90, LcdDisplayPolicy.sensorRotation(40, 90));
    assertEquals(90, LcdDisplayPolicy.sensorRotation(19, 90));
    assertEquals(0, LcdDisplayPolicy.sensorRotation(18, 90));
    assertEquals(270, LcdDisplayPolicy.sensorRotation(-1, 270));
    assertEquals(0, LcdDisplayPolicy.sensorRotation(359, 0));
  }

  @Test
  public void rotatedContentCornersStayExactlyInTheUnrotatedLcd() {
    for (int angle : new int[] {0, 90, 180, 270}) {
      float left = 31.5f, top = 82.5f, width = 273, height = 319;
      float[] m = LcdDisplayPolicy.transform(angle, left, top, width, height);
      double minX = Double.POSITIVE_INFINITY,
          minY = minX,
          maxX = Double.NEGATIVE_INFINITY,
          maxY = maxX;
      for (int x : new int[] {0, LcdDisplayPolicy.width(angle)})
        for (int y : new int[] {0, LcdDisplayPolicy.height(angle)}) {
          double radians = Math.toRadians(angle);
          double outX = m[2] + x * m[0] * Math.cos(radians) - y * m[1] * Math.sin(radians);
          double outY = m[3] + x * m[0] * Math.sin(radians) + y * m[1] * Math.cos(radians);
          minX = Math.min(minX, outX);
          maxX = Math.max(maxX, outX);
          minY = Math.min(minY, outY);
          maxY = Math.max(maxY, outY);
        }
      float[] frame = LcdDisplayPolicy.frame(angle, left, top, width, height, false);
      assertEquals(frame[0], minX, .0001);
      assertEquals(frame[1], minY, .0001);
      assertEquals(frame[0] + frame[2], maxX, .0001);
      assertEquals(frame[1] + frame[3], maxY, .0001);
    }
  }

  @Test
  public void nokia700UsesBelleNineBySixteenPixelsAtEveryRotation() {
    assertEquals(360, LcdDisplayPolicy.width(0, true));
    assertEquals(640, LcdDisplayPolicy.height(0, true));
    assertEquals(640, LcdDisplayPolicy.width(90, true));
    assertEquals(360, LcdDisplayPolicy.height(90, true));
    assertEquals(352, LcdDisplayPolicy.width(0));
    assertEquals(416, LcdDisplayPolicy.height(0));
    for (int angle : new int[] {0, 90, 180, 270}) {
      float left = 31.5f, top = 82.5f, width = 270, height = 480;
      float[] m = LcdDisplayPolicy.transform(angle, left, top, width, height, true);
      double minX = Double.POSITIVE_INFINITY, minY = minX;
      double maxX = Double.NEGATIVE_INFINITY, maxY = maxX;
      for (int x : new int[] {0, LcdDisplayPolicy.width(angle, true)})
        for (int y : new int[] {0, LcdDisplayPolicy.height(angle, true)}) {
          double radians = Math.toRadians(angle);
          double outX = m[2] + x * m[0] * Math.cos(radians) - y * m[1] * Math.sin(radians);
          double outY = m[3] + x * m[0] * Math.sin(radians) + y * m[1] * Math.cos(radians);
          minX = Math.min(minX, outX); maxX = Math.max(maxX, outX);
          minY = Math.min(minY, outY); maxY = Math.max(maxY, outY);
        }
      assertEquals(left, minX, .0001);
      assertEquals(top, minY, .0001);
      assertEquals(left + width, maxX, .0001);
      assertEquals(top + height, maxY, .0001);
    }
  }

  @Test
  public void repeatedResumeGeometryNeverAccumulatesScaleOrTranslation() {
    for (int angle : new int[] {0, 90, 180, 270}) {
      float[] first = LcdDisplayPolicy.transform(angle, 20, 40, 704, 832);
      for (int i = 0; i < 100; i++)
        assertArrayEquals(first, LcdDisplayPolicy.transform(angle, 20, 40, 704, 832), 0);
    }
  }

  @Test
  public void handsetLandscapeFillsTheSameApertureWithoutSqueezingText() {
    for (HandsetModel handset : new HandsetModel[] {HandsetModel.NOKIA_700, HandsetModel.ULTRA,
        HandsetModel.N79, HandsetModel.N5730, HandsetModel.N5320, HandsetModel.N82, HandsetModel.NGAGE_QD}) {
      boolean v5 = handset.isNokia700();
      float[] portrait = LcdDisplayPolicy.frame(0, handset.lcdLeft, handset.lcdTop,
          handset.lcdWidth, handset.lcdHeight, v5);
      float[] landscape = LcdDisplayPolicy.frame(90, handset.lcdLeft, handset.lcdTop,
          handset.lcdWidth, handset.lcdHeight, v5);
      assertArrayEquals(handset.id, portrait, landscape, .0001f);
      for (int angle : new int[] {0, 90, 180, 270}) {
        float[] transform = LcdDisplayPolicy.transform(angle, handset.lcdLeft, handset.lcdTop,
            handset.lcdWidth, handset.lcdHeight, v5);
        if (v5) assertEquals(handset.id, transform[0], transform[1], .0001f);
        int w = LcdDisplayPolicy.width(angle, v5), h = LcdDisplayPolicy.height(angle, v5);
        for (float[] point : new float[][] {{0, 0}, {w, 0}, {w, h}, {0, h}, {w * .23f, h * .81f}}) {
          double radians = Math.toRadians(angle);
          float x = (float) (transform[2] + point[0] * transform[0] * Math.cos(radians)
              - point[1] * transform[1] * Math.sin(radians));
          float y = (float) (transform[3] + point[0] * transform[0] * Math.sin(radians)
              + point[1] * transform[1] * Math.cos(radians));
          assertArrayEquals(point, LcdDisplayPolicy.contentPoint(angle, x, y, transform), .001f);
        }
      }
    }
  }

  @Test
  public void hardwareDirectionsFollowTheVisibleContentAxes() {
    String[] keys = {"UP", "RIGHT", "DOWN", "LEFT"};
    String[][] expected = {
        {"UP", "RIGHT", "DOWN", "LEFT"},
        {"LEFT", "UP", "RIGHT", "DOWN"},
        {"DOWN", "LEFT", "UP", "RIGHT"},
        {"RIGHT", "DOWN", "LEFT", "UP"}
    };
    int[] rotations = {0, 90, 180, 270};
    for (int r = 0; r < rotations.length; r++) {
      for (int k = 0; k < keys.length; k++) {
        assertEquals("rotation=" + rotations[r] + " key=" + keys[k],
            expected[r][k], LcdDisplayPolicy.direction(keys[k], rotations[r]));
      }
    }
    assertEquals("OK", LcdDisplayPolicy.direction("OK", 90));
    assertEquals("UP+LEFT", LcdDisplayPolicy.direction("UP+RIGHT", 90));
    assertEquals("DOWN+LEFT", LcdDisplayPolicy.direction("UP+RIGHT", 180));
    assertEquals("DOWN+RIGHT", LcdDisplayPolicy.direction("UP+RIGHT", 270));
  }
}
