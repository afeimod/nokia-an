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
  public void hardwareDirectionsFollowTheVisibleContentAxes() {
    assertEquals("LEFT", LcdDisplayPolicy.direction("UP", 90));
    assertEquals("RIGHT", LcdDisplayPolicy.direction("UP", 270));
    assertEquals("DOWN", LcdDisplayPolicy.direction("UP", 180));
    assertEquals("OK", LcdDisplayPolicy.direction("OK", 90));
  }
}
