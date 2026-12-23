package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public final class JavaResolutionPolicyTest {
  @Test public void acceptsInclusiveBoundsAndCustomSizes() {
    assertEquals(64, JavaResolutionPolicy.parseDimension("64"));
    assertEquals(1280, JavaResolutionPolicy.parseDimension("1280"));
    assertEquals(321, JavaResolutionPolicy.parseDimension(" 321 "));
    assertEquals(480, JavaResolutionPolicy.parseDimension("0480"));
    JavaResolutionPolicy.validateSize(64, 1280);
    JavaResolutionPolicy.validateSize(1234, 567);
  }

  @Test public void rejectsMissingMalformedAndOverflowingInput() {
    for (String input : new String[] {null, "", " ", "+240", "-240", "240.0", "2 40",
        "240x320", "abc", "１２８", "2147483648", "999999999999999999999999"}) {
      assertInvalid(input);
    }
  }

  @Test public void rejectsOutOfRangeDimensionsWithoutNormalizingThem() {
    for (String input : new String[] {"0", "1", "63", "1281", "4096", "2147483647"}) {
      assertInvalid(input);
    }
    for (int[] size : new int[][] {{63, 320}, {240, 63}, {1281, 320}, {240, 1281}}) {
      try {
        JavaResolutionPolicy.validateSize(size[0], size[1]);
        fail("Accepted " + size[0] + "x" + size[1]);
      } catch (IllegalArgumentException expected) {
        assertTrue(expected.getMessage().contains("64..1280"));
      }
    }
  }

  @Test public void selectsEveryPresetByBothDimensionsAndOtherSizesAsCustom() {
    int[][] presets = JavaResolutionPolicy.presets();
    assertEquals(9, presets.length);
    for (int n = 0; n < presets.length; n++) {
      assertEquals(n, JavaResolutionPolicy.selectionIndex(presets[n][0], presets[n][1]));
      JavaResolutionPolicy.validateSize(presets[n][0], presets[n][1]);
    }
    for (int[] custom : new int[][] {{64, 1280}, {1280, 64}, {321, 567}, {240, 208}, {320, 320}}) {
      assertEquals(presets.length, JavaResolutionPolicy.selectionIndex(custom[0], custom[1]));
    }
  }

  @Test public void callersCannotChangeThePresetCatalog() {
    int[][] presets = JavaResolutionPolicy.presets();
    presets[0][0] = 999;
    presets[1] = new int[] {999, 999};
    assertEquals(128, JavaResolutionPolicy.presets()[0][0]);
    assertEquals(0, JavaResolutionPolicy.selectionIndex(128, 128));
    assertEquals(1, JavaResolutionPolicy.selectionIndex(128, 160));
  }

  @Test public void automaticJavaOrientationFollowsDetectedCanvasAspect() {
    for (String mode : new String[] {"auto", null, "unknown"}) {
      for (String lcd : new String[] {"portrait", "landscape", "landscape-reverse"}) {
        assertEquals("landscape MIDlet must rotate host LCD regardless of LCD default", 90,
            JavaResolutionPolicy.hostRotation(mode, lcd, 0, 320, 240));
        assertEquals("portrait MIDlet must use portrait host orientation", 0,
            JavaResolutionPolicy.hostRotation(mode, lcd, 90, 240, 320));
      }
      assertEquals("square size has no orientation evidence", 270,
          JavaResolutionPolicy.hostRotation(mode, "landscape-reverse", 90, 320, 320));
      assertEquals("unknown resolution falls back to LCD policy", 90,
          JavaResolutionPolicy.hostRotation(mode, "landscape", 0, 0, 0));
    }
  }

  @Test public void explicitMidletOrientationWinsInAutoButNotOverUserMode() {
    assertEquals(90, JavaResolutionPolicy.hostRotation("auto", "portrait", 0,
        "landscape", 240, 320));
    assertEquals(0, JavaResolutionPolicy.hostRotation("auto", "landscape", 0,
        "portrait", 320, 240));
    assertEquals(270, JavaResolutionPolicy.hostRotation("landscape-reverse", "portrait", 0,
        "landscape", 240, 320));
    assertEquals(90, JavaResolutionPolicy.hostRotation("auto", "portrait", 0,
        "unknown", 320, 240));
    assertEquals(270, JavaResolutionPolicy.hostRotation("auto", "landscape-reverse", 90,
        "", 320, 320));
  }
  @Test public void explicitJavaOrientationOverridesDetectedAspect() {
    for (String lcd : new String[] {"auto", "portrait", "landscape", "landscape-reverse"}) {
      for (int sensor : new int[] {0, 90, 180, 270}) {
        assertEquals(0, JavaResolutionPolicy.hostRotation("portrait", lcd, sensor, 320, 240));
        assertEquals(90, JavaResolutionPolicy.hostRotation("landscape", lcd, sensor, 240, 320));
        assertEquals(270, JavaResolutionPolicy.hostRotation("landscape-reverse", lcd, sensor, 240, 320));
        assertEquals((360 - sensor) % 360,
            JavaResolutionPolicy.hostRotation("sensor", lcd, sensor, 320, 240));
      }
    }
    assertEquals(4, JavaResolutionPolicy.selectionIndex(240, 320));
    assertEquals(5, JavaResolutionPolicy.selectionIndex(320, 240));
  }

  @Test public void gameDimensionsNeverTransposeWhenChoosingHostRotation() {
    int[][] sizes = {{240, 320}, {320, 240}, {352, 416}, {640, 360}};
    for (int[] size : sizes) {
      int width = size[0], height = size[1];
      JavaResolutionPolicy.hostRotation("auto", "portrait", 0, width, height);
      assertEquals(width, size[0]);
      assertEquals(height, size[1]);
    }
  }

  @Test public void legacyHostOnlyPolicyStillFollowsLcdWhenNoCanvasSizeIsProvided() {
    for (String mode : new String[] {"auto", null, "unknown"}) {
      for (int sensor : new int[] {0, 90, 180, 270}) {
        assertEquals(0, JavaResolutionPolicy.hostRotation(mode, "portrait", sensor));
        assertEquals(90, JavaResolutionPolicy.hostRotation(mode, "landscape", sensor));
        assertEquals(270, JavaResolutionPolicy.hostRotation(mode, "landscape-reverse", sensor));
        assertEquals((360 - sensor) % 360,
            JavaResolutionPolicy.hostRotation(mode, "auto", sensor));
        assertTrue(JavaResolutionPolicy.usesSensor(mode, "auto"));
        assertFalse(JavaResolutionPolicy.usesSensor(mode, "portrait"));
      }
    }
  }

  private static void assertInvalid(String input) {
    try {
      JavaResolutionPolicy.parseDimension(input);
      fail("Accepted " + input);
    } catch (IllegalArgumentException expected) {
      assertTrue(expected.getMessage().contains("64..1280"));
    }
  }
}
