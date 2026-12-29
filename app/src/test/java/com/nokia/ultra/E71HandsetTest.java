package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class E71HandsetTest {
  @Test public void onlyE71UsesTheDedicatedStartupVideo() {
    assertEquals("video/nokia-e71-startup.mp4", HandsetModel.E71.startupVideoAsset());
    for (boolean v5 : new boolean[] {false, true}) {
      for (HandsetModel model : HandsetModel.forEdition(v5)) {
        if (!model.isE71()) assertEquals("video/nokia-startup.mp4", model.startupVideoAsset());
      }
    }
  }

  @Test public void e71UsesItsOwnArtAndLandscapeAspectSpace() {
    HandsetModel model = HandsetModel.fromId("E71");
    assertEquals(HandsetModel.E71, model);
    assertEquals("nokia-e71-body.png", model.assetName);
    assertEquals(846, model.width);
    assertEquals(1859, model.height);
    assertTrue(model.prefersLandscapeLcd());
    assertFalse(model.isLandscapeBody());
    assertEquals("rm-530", EkaRuntime.Profile.NOKIA_E72I.firmwareCode);
    assertTrue(EkaRuntime.Profile.NOKIA_E72I.isolatedDrives);
    assertTrue(model.usesEndAsPower());
    assertEquals(4, LcdDisplayPolicy.width(0, false, true));
    assertEquals(3, LcdDisplayPolicy.height(0, false, true));
    assertEquals(3, LcdDisplayPolicy.width(90, false, true));
    assertEquals(4, LcdDisplayPolicy.height(90, false, true));
    assertEquals(4f / 3f,
        LcdDisplayPolicy.width(0, false, true) / (float) LcdDisplayPolicy.height(0, false, true),
        .0001f);
  }

  @Test public void asymmetricSoftCallAndEndKeysHaveIndependentSilhouettes() {
    HandsetModel model = HandsetModel.E71;
    assertEquals("MENU", model.keyAt(260, 1030));
    assertEquals("HOME", model.keyAt(158, 1030));
    assertEquals("CONTACTS", model.keyAt(580, 1030));
    assertEquals("MESSAGES", model.keyAt(683, 1030));
    assertEquals("OK", model.keyAt(420, 1032));
    assertEquals("UP", model.keyAt(420, 950));
    assertEquals("RIGHT", model.keyAt(520, 1032));
    assertEquals("DOWN", model.keyAt(420, 1120));
    assertEquals("LEFT", model.keyAt(320, 1032));
    assertFalse(model.wholePadFeedback("Q"));
    assertFalse(model.wholePadFeedback("FN"));
    assertFalse(model.wholePadFeedback("SHIFT"));
    assertTrue(model.wholePadFeedback("UP"));
    assertTrue(model.feedbackOutline("UP", 420, 950).length >= 8);
    float[] soft = model.feedbackBounds("SOFT_LEFT", 100, 962);
    float[] call = model.feedbackBounds("CALL", 99, 1106);
    float[] end = model.feedbackBounds("END", 748, 1106);
    assertTrue("soft key uses whole physical cap", soft[2] - soft[0] >= 250);
    assertTrue("call key uses whole physical cap", call[2] - call[0] >= 250);
    assertTrue("end key uses whole physical cap", end[2] - end[0] >= 250);
    assertTrue("call cap has a traced multi-point contour",
        model.feedbackOutline("CALL", 99, 1106).length >= 16);
    String[] keys = {"CALL", "END", "SOFT_LEFT", "SOFT_RIGHT"};
    float[][] points = {{99,1106}, {748,1106}, {100,962}, {746,962}};
    for (int i = 0; i < keys.length; i++) {
      assertEquals(keys[i], model.keyAt(points[i][0], points[i][1]));
      float[] outline = model.feedbackOutline(keys[i], points[i][0], points[i][1]);
      assertTrue(keys[i], outline.length >= 8);
      float[] bounds = model.feedbackBounds(keys[i], points[i][0], points[i][1]);
      assertTrue(keys[i], bounds[2] > bounds[0] && bounds[3] > bounds[1]);
      for (int j = 0; j < outline.length; j += 2) {
        assertTrue(outline[j] >= bounds[0] && outline[j] <= bounds[2]);
        assertTrue(outline[j + 1] >= bounds[1] && outline[j + 1] <= bounds[3]);
      }
    }
  }

  @Test public void fourSideButtonsWrapAroundShortcutsAndHonorBlackGaps() {
    HandsetModel model = HandsetModel.E71;
    String[] keys = {"SOFT_LEFT", "SOFT_RIGHT", "CALL", "END"};
    float[][] points = {{101, 962}, {746, 962}, {101, 1107}, {746, 1107}};
    float[][] outlines = new float[keys.length][];
    for (int i = 0; i < keys.length; i++) {
      assertEquals(keys[i], model.keyAt(points[i][0], points[i][1]));
      outlines[i] = model.feedbackOutline(keys[i], points[i][0], points[i][1]);
      float[] bounds = model.feedbackBounds(keys[i], points[i][0], points[i][1]);
      assertTrue(keys[i] + " follows the complete physical key perimeter", bounds[2] - bounds[0] >= 250 && bounds[2] - bounds[0] <= 285);
      assertTrue(keys[i] + " stays within its row", bounds[3] - bounds[1] >= 28 && bounds[3] - bounds[1] <= 210);
      assertTrue(keys[i] + " polygon", outlines[i].length >= 16);
    }
    assertFalse(java.util.Arrays.equals(outlines[0], outlines[2]));
    assertFalse(java.util.Arrays.equals(outlines[1], outlines[3]));
    assertEquals("SOFT_LEFT", model.keyAt(101, 990));
    assertEquals("CALL", model.keyAt(101, 1050));
    assertEquals("SOFT_RIGHT", model.keyAt(746, 990));
    assertEquals("END", model.keyAt(746, 1050));
    assertEquals("HOME", model.keyAt(158, 1030));
    assertEquals("CONTACTS", model.keyAt(580, 1030));
  }

  @Test public void physicalControlFeedbackBoundsStaySeparateFromTheDirectionRocker() {
    HandsetModel model = HandsetModel.E71;
    float[] rocker = model.feedbackBounds("UP", 420, 950);
    for (String key : new String[] {"Q", "W", "1", "2", "HOME", "MENU", "CONTACTS", "MESSAGES", "SOFT_LEFT", "SOFT_RIGHT", "CALL", "END"}) {
      float[] bounds = model.feedbackBounds(key, 0, 0);
      assertTrue(key, bounds[2] > bounds[0] && bounds[3] > bounds[1]);
      boolean overlapsRocker = bounds[0] < rocker[2] && bounds[2] > rocker[0]
          && bounds[1] < rocker[3] && bounds[3] > rocker[1];
      assertFalse(key + " must not overlap the direction rocker", overlapsRocker);
    }
    for (String key : new String[] {"SOFT_LEFT", "SOFT_RIGHT", "CALL", "END"}) {
      float[] bounds = model.feedbackBounds(key, 0, 0);
      assertTrue(key + " follows its visible contour", model.feedbackOutline(key, 0, 0).length >= 16);
    }
    assertTrue(model.usesEndAsPower());
    assertTrue(model.powerHint().contains("挂机键"));
  }

  @Test public void directionRockerFeedbackLeavesCenterSelectCapUntouched() {
    HandsetModel model = HandsetModel.E71;
    float[] hole = model.rockerFeedbackHoleOutline();
    float[] center = model.feedbackOutline("OK", 420, 1030);
    assertArrayEquals(hole, center, 0f);
    float[] rocker = model.rockerFeedbackBounds();
    assertArrayEquals(hole, model.feedbackOutline("OK", 420, 1032), 0f);
    assertTrue(center[0] > rocker[0] && center[2] < rocker[2]);
    assertTrue(center[1] > rocker[1] && center[5] < rocker[3]);
    assertEquals(109f, center[2] - center[0], 0f);
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
    for (int i = 1; i < center.length; i += 2) {
      minY = Math.min(minY, center[i]);
      maxY = Math.max(maxY, center[i]);
    }
    assertEquals(111f, maxY - minY, 0f);
    assertEquals("UP", model.keyAt(420, 960));
    assertEquals("DOWN", model.keyAt(420, 1092));
    assertEquals("LEFT", model.keyAt(332, 1032));
    assertEquals("RIGHT", model.keyAt(512, 1032));
    assertEquals("", model.keyAt(352, 1032));
    float[] upBounds = model.feedbackBounds("UP", 420, 950);
    assertArrayEquals(model.feedbackBounds("DOWN", 420, 1092), upBounds, 0f);
    assertTrue(upBounds[1] < minY && upBounds[3] > maxY);
    assertArrayEquals(center, model.feedbackOutline("OK", 420, 1032), 0f);
  }
  @Test public void digitAndShiftedSymbolFeedbackUsesTheWholeUnderlyingQwertzCap() {
    HandsetModel model = HandsetModel.E71;
    assertEquals("1", model.keyAt(300, 1160));
    assertArrayEquals(model.feedbackBounds("R", 300, 1160),
        model.feedbackBounds("1", 300, 1160), 0f);
    assertArrayEquals(model.feedbackOutline("R", 300, 1160),
        model.feedbackOutline("1", 300, 1160), 0f);
    assertEquals("+", model.keyAt(615, 1160));
    assertArrayEquals(model.feedbackBounds("I", 615, 1160),
        model.feedbackBounds("+", 615, 1160), 0f);
    assertEquals("-", model.keyAt(615, 1280));
    assertArrayEquals(model.feedbackOutline("K", 615, 1280),
        model.feedbackOutline("-", 615, 1280), 0f);
  }

  @Test public void irregularEndButtonIsDeclaredPowerKeyForLongPressBoot() {
    HandsetModel model = HandsetModel.E71;
    assertTrue(model.usesEndAsPower());
    assertTrue(model.powerHint().contains("挂机键"));
    assertEquals("END", model.keyAt(748, 1106));
    assertTrue(model.feedbackOutline("END", 748, 1106).length >= 12);
  }

  @Test public void fourSideKeycapsAreSeparateOutlinesAndStayClearOfDpad() {
    HandsetModel model = HandsetModel.E71;
    String[] keys = {"SOFT_LEFT", "SOFT_RIGHT", "CALL", "END"};
    float[][] centers = {{101, 962}, {746, 962}, {101, 1107}, {746, 1107}};
    float[] rocker = model.feedbackBounds("UP", 420, 950);
    for (int i = 0; i < keys.length; i++) {
      float[] bounds = model.feedbackBounds(keys[i], centers[i][0], centers[i][1]);
      assertTrue(keys[i] + " has drawable perimeter", bounds[2] > bounds[0]
          && bounds[3] > bounds[1]);
      float[] outline = model.feedbackOutline(keys[i], centers[i][0], centers[i][1]);
      assertTrue(keys[i], outline.length >= 16);
    }
    assertEquals("", model.keyAt(110, 990));
    assertEquals("", model.keyAt(110, 1050));
    assertEquals("", model.keyAt(734, 990));
    assertEquals("", model.keyAt(734, 1050));
  }

  @Test public void eachQwertzKeyHasItsOwnCapOutlineAndBlackGapsStayInactive() {
    HandsetModel model = HandsetModel.E71;
    String[] top = "QWERTZUIOP".split("");
    float[] x = {71, 148, 225, 302, 379, 456, 533, 610, 687, 764};
    for (int i = 0; i < top.length; i++) {
      assertEquals(top[i], model.keyAt(x[i], 1190));
      float[] bounds = model.feedbackBounds(top[i], x[i], 1190);
      float[] outline = model.feedbackOutline(top[i], x[i], 1190);
      assertTrue(top[i], bounds[2] - bounds[0] >= 65 && bounds[2] - bounds[0] <= 90);
      assertTrue(top[i], outline.length >= 8);
    }
    assertEquals("", model.keyAt(110, 1190));
    assertEquals("", model.keyAt(400, 500));
  }

  @Test public void everyKeyboardRowAndModifierAnimatesOnePhysicalCap() {
    HandsetModel model = HandsetModel.E71;
    String[][] rows = {
      {"Q","W","E","R","T","Z","U","I","O","P"},
      {"A", "S", "D", "F", "G", "H", "J", "K", "L", "CLEAR"},
      {"Y", "X", "C", "V", "B", "N", "M", ";", ":", "ENTER"},
      {"FN", "SHIFT", "AT", "SPACE", "&", "!", "CTRL"}
    };
    float[][] centers = {
      {71,148,225,302,379,456,533,610,687,764},
      {72,149,226,303,380,457,534,611,688,778},
      {72,149,226,303,380,457,534,611,688,778},
      {76,155,232,425,618,692,778}
    };
    float[] y = {1190, 1310, 1430, 1545};
    for (int row = 0; row < rows.length; row++) {
      for (int col = 0; col < rows[row].length; col++) {
        String key = rows[row][col];
        assertEquals(key, model.keyAt(centers[row][col], y[row]));
        float[] bounds = model.feedbackBounds(key, centers[row][col], y[row]);
        float[] outline = model.feedbackOutline(key, centers[row][col], y[row]);
        assertTrue(key + " at " + centers[row][col] + "," + y[row] + " outline=" + outline.length, outline.length >= 8);
        assertTrue(key, bounds[2] - bounds[0] <= ("SPACE".equals(key) ? 330 : 90));
        assertTrue(key, bounds[3] > bounds[1]);
      }
    }
    for (String key : new String[] {"+", "-", ";", ":", "ENTER", "CLEAR"}) {
      assertTrue(key, model.feedbackOutline(key, 0, 0).length >= 12);
    }
  }

  @Test public void letterAndNumericKeycapsNeverUseAWholeRowFeedbackRegion() {
    HandsetModel model = HandsetModel.E71;
    assertEquals("W", model.keyAt(145, 1190));
    assertEquals("1", model.keyAt(300, 1160));
    assertEquals("2", model.keyAt(377, 1160));
    for (String key : new String[] {"Q", "W", "1", "2", "A", "ENTER"}) {
      float[] outline = model.feedbackOutline(key, 0, 0);
      assertTrue(key, outline.length >= 8);
      assertFalse(model.wholePadFeedback(key));
    }
  }

  @Test public void layeredDigitKeysHitAndAnimateTheirOwnPhysicalCaps() {
    HandsetModel model = HandsetModel.E71;
    String[] overlays = {"1", "2", "3", "*", "4", "5", "6", "#", "7", "8", "9", "0", "+", "-"};
    String[] caps = {"R", "T", "Z", "U", "F", "G", "H", "J", "V", "B", "N", "M", "I", "K"};
    float[][] points = {
      {300,1160},{377,1160},{454,1160},{531,1160},
      {300,1280},{377,1280},{454,1280},{531,1280},
      {300,1395},{377,1395},{454,1395},{531,1395},{615,1160},{615,1280}
    };
    for (int i = 0; i < overlays.length; i++) {
      float x = points[i][0], y = points[i][1];
      assertEquals(overlays[i], model.keyAt(x, y));
      assertArrayEquals(model.feedbackBounds(caps[i], x, y),
          model.feedbackBounds(overlays[i], x, y), 0f);
      assertArrayEquals(model.feedbackOutline(caps[i], x, y),
          model.feedbackOutline(overlays[i], x, y), 0f);
    }
  }

  @Test public void tracedSeamsAndCurvedCornerKeysFollowThePhoto() {
    HandsetModel model = HandsetModel.E71;
    for (int x : new int[] {108, 186, 264, 343, 422, 500, 578, 657, 735}) {
      for (int y : new int[] {1160, 1210, 1300, 1420}) {
        assertEquals(x + "," + y, "", model.keyAt(x, y));
      }
    }
    for (int x : new int[] {75, 771}) assertEquals("", model.keyAt(x, 1035));
    assertEquals("O", model.keyAt(728, 1210));
    assertEquals("P", model.keyAt(741, 1210));
    assertEquals("CLEAR", model.keyAt(741, 1310));
    assertEquals("ENTER", model.keyAt(741, 1420));
    assertEquals("", model.keyAt(50, 1580));
    assertEquals("", model.keyAt(798, 1580));
    assertEquals("FN", model.keyAt(70, 1550));
    assertEquals("CTRL", model.keyAt(775, 1550));
    assertEquals("", model.keyAt(573, 1550));
    assertEquals("", model.keyAt(210, 1032));
    assertEquals("", model.keyAt(633, 1032));
    assertEquals("", model.keyAt(483, 1032));
    assertEquals("RIGHT", model.keyAt(490, 1032));
    assertEquals("UP+LEFT", model.keyAt(340, 960));
    assertEquals("UP+RIGHT", model.keyAt(500, 960));
    assertEquals("DOWN+LEFT", model.keyAt(340, 1100));
    assertEquals("DOWN+RIGHT", model.keyAt(500, 1100));
  }
}
