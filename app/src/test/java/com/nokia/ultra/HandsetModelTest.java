package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import org.junit.Test;

/** Pure JVM coverage of original-image coordinates and physical-feedback contracts. */
public class HandsetModelTest {
  private static final HandsetModel[] S60 = {
    HandsetModel.N79, HandsetModel.N5730, HandsetModel.N5320
  };
  private static final String[] DIRECTIONS = {"UP", "RIGHT", "DOWN", "LEFT"};
  private static final String[] CONTROLS = {
    "SOFT_LEFT", "SOFT_RIGHT", "MENU", "CLEAR", "CALL", "POWER"
  };

  @Test
  public void resolvesPreferenceIdsAndReturnsFreshStableModelList() {
    assertSame(HandsetModel.ULTRA, HandsetModel.fromId("ultra"));
    assertSame(HandsetModel.ULTRA, HandsetModel.fromId(" ULTRA "));
    assertSame(HandsetModel.ULTRA, HandsetModel.fromId(null));
    assertSame(HandsetModel.ULTRA, HandsetModel.fromId("unknown"));
    for (String id : new String[] {"n79", "N79", "79", "nokia-n79", "Nokia N79"}) {
      assertSame(id, HandsetModel.N79, HandsetModel.fromId(id));
    }
    for (String id : new String[] {"5730", "n5730", "N5730", " Nokia 5730 ", "nokia-5730"}) {
      assertSame(id, HandsetModel.N5730, HandsetModel.fromId(id));
    }
    for (String id : new String[] {"5320", "n5320", "N5320", "nokia5320", "nokia_n5320"}) {
      assertSame(id, HandsetModel.N5320, HandsetModel.fromId(id));
    }
    HandsetModel[] models = HandsetModel.all();
    assertArrayEquals(new HandsetModel[] {HandsetModel.ULTRA, HandsetModel.N79,
        HandsetModel.N5730, HandsetModel.N5320, HandsetModel.N82, HandsetModel.NGAGE_QD,
        HandsetModel.FRAMELESS}, models);
    assertSame(HandsetModel.FRAMELESS, HandsetModel.fromId("frameless"));
    assertNotSame(models, HandsetModel.all());
    models[0] = null;
    assertSame(HandsetModel.ULTRA, HandsetModel.all()[0]);
    assertEquals("5730", HandsetModel.N5730.id);
    assertEquals("5320", HandsetModel.N5320.id);
  }

  @Test
  public void exposesIndependentlyCalibratedAssetAndLcdGeometry() {
    assertGeometry(HandsetModel.ULTRA, "nokia-ultra-body.webp", 851, 1847, 119, 220, 612, 808);
    assertGeometry(HandsetModel.N79, "nokia-n79-body.png", 838, 1877, 103, 198, 632, 850);
    assertGeometry(HandsetModel.N5730, "nokia-5730-body.png", 838, 1877, 104, 332, 632, 848);
    assertGeometry(HandsetModel.N5320, "nokia-5320-body.png", 836, 1880, 122, 181, 592, 780);
  }

  @Test
  public void pngAssetHeadersMatchOriginalDimensions() throws Exception {
    // Parse the PNG IHDR with java.io, keeping this test independent of desktop java.awt.
    for (HandsetModel model : S60) {
      File asset = new File("src/main/assets/images", model.assetName);
      if (!asset.isFile()) asset = new File("app/src/main/assets/images", model.assetName);
      assertTrue(model.assetName, asset.isFile());
      try (DataInputStream input = new DataInputStream(new FileInputStream(asset))) {
        assertEquals(0x89504e470d0a1a0aL, input.readLong());
        assertEquals(13, input.readInt());
        assertEquals(0x49484452, input.readInt());
        assertEquals(model.width, input.readInt());
        assertEquals(model.height, input.readInt());
      }
    }
  }

  @Test
  public void ultraRetainsItsOriginalHitTestingBoundsAndPowerBehavior() {
    HandsetModel ultra = HandsetModel.ULTRA;
    for (String key : new String[] {"2", "5", "8"}) {
      for (float[] v : new float[][] {{96, 1349}, {305, 1390}, {311, 1490}, {530, 1590}, {755, 1690}})
        assertEquals("", ultra.keyAt(v[0], v[1]));
    }
    assertEquals("POWER", ultra.keyAt(400, 1180));
    assertEquals("OK", ultra.keyAt(174, 1188));
    assertEquals("UP", ultra.keyAt(174, 1070));
    assertEquals("LEFT", ultra.keyAt(50, 1188));
    assertEquals("RIGHT", ultra.keyAt(290, 1188));
    assertEquals("0", ultra.keyAt(420, 1690));
    assertEquals("", ultra.keyAt(400, 500));
    assertEquals("", ultra.keyAt(-0.1f, 200));
    assertEquals("", ultra.keyAt(851.1f, 1000));
    assertArrayEquals(new float[] {355, 1132, 498, 1246}, ultra.keyBounds("POWER", 0, 0), 0f);
    assertArrayEquals(new float[] {130, 1144, 218, 1232}, ultra.keyBounds("OK", 0, 0), 0f);
    assertArrayEquals(new float[] {28, 418, 94, 660}, ultra.keyBounds("SOFT_LEFT", 0, 0), 0f);
    assertArrayEquals(new float[] {24, 667, 94, 878}, ultra.keyBounds("MENU", 55, 770), 0f);
    assertArrayEquals(new float[] {565, 1142, 640, 1230}, ultra.keyBounds("MENU", 600, 1180), 0f);
    assertArrayEquals(new float[] {98, 1352, 302, 1438}, ultra.keyBounds("1", 0, 0), 0f);
    assertEquals("", ultra.keyAt(300, 1068));
    assertEquals("", ultra.keyAt(52, 1308));
    assertEquals("", ultra.keyAt(110, 1446));
    assertArrayEquals(new float[] {316, 1452, 527, 1538}, ultra.keyBounds("5", 0, 0), 0f);
    assertFalse(ultra.usesEndAsPower());
    assertEquals(126f, ultra.directionPadRadius(), 0f);
    for (String direction : DIRECTIONS) {
      assertTrue(ultra.wholePadFeedback(direction));
      assertArrayEquals(new float[] {48, 1062, 300, 1310}, ultra.feedbackBounds(direction, 0, 0), 0f);
    }
  }

  @Test
  public void ultraRightSideRoundKeysUseCircularPressFeedback() {
    HandsetModel ultra = HandsetModel.ULTRA;
    String[] keys = {"MENU", "CAMERA", "PROFILE", "MEDIA"};
    float[] xs = {600, 675, 752, 678};
    float[] ys = {1180, 1112, 1186, 1260};
    float[][] expected = {
        {561, 1148, 644, 1230}, {638, 1074, 717, 1152},
        {709, 1148, 791, 1230}, {637, 1224, 718, 1300}
    };
    for (int i = 0; i < keys.length; i++) {
      assertTrue(keys[i], ultra.roundFeedbackControl(keys[i], xs[i]));
      float[] bounds = ultra.feedbackBounds(keys[i], xs[i], ys[i]);
      assertArrayEquals(keys[i], expected[i], bounds, 0f);
      float[] outline = ultra.feedbackOutline(keys[i], xs[i], ys[i]);
      assertEquals(keys[i], 32, outline.length);
      float cx = (bounds[0] + bounds[2]) / 2, cy = (bounds[1] + bounds[3]) / 2;
      float rx = (bounds[2] - bounds[0]) / 2, ry = (bounds[3] - bounds[1]) / 2;
      for (int p = 0; p < outline.length; p += 2) {
        float dx = (outline[p] - cx) / rx, dy = (outline[p + 1] - cy) / ry;
        assertEquals(keys[i], 1f, dx * dx + dy * dy, 0.0001f);
      }
    }
    assertEquals(0, ultra.feedbackOutline("MENU", 55, 770).length);
  }

  @Test
  public void photoCoordinatesHitAllTwelveDigitsOnEveryNewImage() {
    assertDigitCenters(HandsetModel.N79, new int[] {174, 420, 665}, new int[] {1497, 1585, 1682, 1783});
    assertDigitCenters(HandsetModel.N5730, new int[] {181, 415, 650}, new int[] {1522, 1608, 1696, 1788});
    assertDigitCenters(HandsetModel.N5320, new int[] {174, 419, 650}, new int[] {1398, 1515, 1627, 1736});
  }

  @Test
  public void photoCoordinatesHitNavigationAndAllControlKeys() {
    assertControlCenters(HandsetModel.N79, new int[][] {
      {180, 1232}, {660, 1232}, {185, 1316}, {660, 1316}, {180, 1399}, {660, 1399}
    });
    assertControlCenters(HandsetModel.N5730, new int[][] {
      {220, 1290}, {607, 1290}, {104, 1360}, {726, 1360}, {220, 1420}, {607, 1420}
    });
    assertControlCenters(HandsetModel.N5320, new int[][] {
      {225, 1099}, {607, 1099}, {138, 1187}, {703, 1187}, {225, 1279}, {607, 1279}
    });
    assertNavigation(HandsetModel.N79, 422, 1316, 1220, 1410, 320, 518);
    assertNavigation(HandsetModel.N5730, 415, 1362, 1270, 1450, 320, 510);
    assertNavigation(HandsetModel.N5320, 419, 1184, 1075, 1286, 309, 524);
    assertEquals("MENU", HandsetModel.N79.keyAt(72, 1310));
    assertArrayEquals(new float[] {48, 1240, 100, 1394},
        HandsetModel.N79.keyBounds("MENU", 72, 1310), 0f);
  }

  @Test
  public void red5730MediaButtonsHaveDistinctCompleteMappingsAndLcdSeparation() {
    HandsetModel model = HandsetModel.N5730;
    String[] keys = {"MEDIA_PREVIOUS", "MEDIA", "MEDIA_NEXT"};
    int[] centers = {449, 764, 1080};
    for (int i = 0; i < keys.length; i++) {
      assertEquals(keys[i], model.keyAt(40, centers[i]));
      float[] rect = model.keyBounds(keys[i], 40, centers[i]);
      assertCornersHit(model, keys[i], rect);
      assertTrue(rect[2] < model.lcdLeft);
      assertArrayEquals(rect, model.feedbackBounds(keys[i], 40, centers[i]), 0f);
      assertFalse(model.wholePadFeedback(keys[i]));
    }
    assertEquals("", model.keyAt(40, 607));
    assertEquals("", model.keyAt(40, 922));
    assertEquals("", HandsetModel.N5320.keyAt(40, 764));
  }

  @Test
  public void fourDirectionsAnimateTheSameWholePhysicalPadButOkStaysIndependent() {
    float[][] pads = {{278, 1174, 560, 1457}, {291, 1246, 538, 1474}, {286, 1049, 548, 1314}};
    float[] radii = {78, 62, 67};
    for (int i = 0; i < S60.length; i++) {
      HandsetModel model = S60[i];
      assertEquals(radii[i], model.directionPadRadius(), 0f);
      assertTrue(model.usesEndAsPower());
      assertTrue(model.powerHint().contains("1 秒"));
      assertTrue(model.powerHint().contains("短按"));
      float[] ok = model.keyBounds("OK", 0, 0);
      assertCornersHit(model, "OK", ok);
      for (String direction : DIRECTIONS) {
        assertTrue(model.wholePadFeedback(direction));
        assertArrayEquals(pads[i], model.feedbackBounds(direction, -1, -1), 0f);
        assertArrayEquals(pads[i], model.feedbackBounds(direction, model.width, model.height), 0f);
        float[] local = model.keyBounds(direction, 0, 0);
        assertFalse(overlap(local, ok));
        assertCornersHit(model, direction, local);
        assertTrue(local[0] >= pads[i][0] && local[1] >= pads[i][1]);
        assertTrue(local[2] <= pads[i][2] && local[3] <= pads[i][3]);
        assertInsideImage(model, local);
      }
      assertFalse(model.wholePadFeedback("OK"));
      assertArrayEquals(ok, model.feedbackBounds("OK", 0, 0), 0f);
      assertNotSame(model.feedbackBounds("UP", 0, 0), model.feedbackBounds("DOWN", 0, 0));
    }
  }

  @Test
  public void keypadBoundaryOwnershipIsUnambiguousAndAllFeedbackStaysWithinImage() {
    int[][] columns = {{48, 296, 543, 791}, {70, 296, 534, 767}, {94, 280, 561, 744}};
    int[][] rows = {{1459, 1537, 1636, 1732, 1825}, {1480, 1564, 1653, 1741, 1827},
        {1341, 1457, 1572, 1685, 1788}};
    for (int i = 0; i < S60.length; i++) {
      HandsetModel model = S60[i];
      for (int row = 0; row < 4; row++) {
        for (int col = 0; col < 3; col++) {
          String key = String.valueOf("123456789*0#".charAt(row * 3 + col));
          assertEquals(key, model.keyAt(columns[i][col], rows[i][row]));
          assertEquals(key, model.keyAt(columns[i][col + 1] - .01f, rows[i][row + 1] - .01f));
          float[] bounds = model.keyBounds(key, 0, 0);
          assertCornersHit(model, key, bounds);
          assertInsideImage(model, bounds);
          assertArrayEquals(bounds, model.feedbackBounds(key, 0, 0), 0f);
        }
      }
      assertEquals("", model.keyAt(columns[i][0] - .01f, rows[i][0]));
      assertEquals("", model.keyAt(columns[i][3], rows[i][0]));
      assertEquals("", model.keyAt(columns[i][0], rows[i][4]));
      for (String key : CONTROLS) {
        float[] bounds = model.keyBounds(key, 0, 0);
        assertInsideImage(model, bounds);
        assertCornersHit(model, key, bounds);
      }
    }
  }

  @Test
  public void everyLcdPixelAndSurroundingImageBordersAreInert() {
    for (HandsetModel model : S60) {
      for (int y = model.lcdTop; y <= model.lcdTop + model.lcdHeight; y++) {
        for (int x = model.lcdLeft; x <= model.lcdLeft + model.lcdWidth; x++) {
          if (!model.keyAt(x, y).isEmpty()) {
            throw new AssertionError(model.id + " LCD hit at " + x + "," + y);
          }
        }
      }
      for (float[] point : new float[][] {{-1, 100}, {100, -1}, {model.width, 100},
          {100, model.height}, {Float.NaN, 1300}, {400, Float.POSITIVE_INFINITY}, {0, 0}}) {
        assertEquals("", model.keyAt(point[0], point[1]));
      }
      float[] lcd = {model.lcdLeft, model.lcdTop,
          model.lcdLeft + model.lcdWidth, model.lcdTop + model.lcdHeight};
      for (String key : CONTROLS) assertFalse(overlap(lcd, model.feedbackBounds(key, 0, 0)));
      assertFalse(overlap(lcd, model.feedbackBounds("UP", 0, 0)));
    }
  }

  @Test
  public void directionsKeepSeparateLocalGuideAreasAndBoundsCannotMutateModels() {
    for (HandsetModel model : S60) {
      for (int i = 0; i < DIRECTIONS.length; i++) {
        for (int j = i + 1; j < DIRECTIONS.length; j++) {
          assertFalse(overlap(model.keyBounds(DIRECTIONS[i], 0, 0),
              model.keyBounds(DIRECTIONS[j], 0, 0)));
        }
      }
      float original = model.feedbackBounds("UP", 0, 0)[0];
      float[] altered = model.feedbackBounds("UP", 0, 0);
      altered[0] = -999;
      assertEquals(original, model.feedbackBounds("UP", 0, 0)[0], 0f);
      float originalOk = model.keyBounds("OK", 0, 0)[0];
      model.keyBounds("OK", 0, 0)[0] = -999;
      assertEquals(originalOk, model.keyBounds("OK", 0, 0)[0], 0f);
      for (String key : new String[] {null, "", "END", "NOT_A_KEY"}) {
        assertFalse(model.wholePadFeedback(key));
        assertArrayEquals(new float[4], model.keyBounds(key, 0, 0), 0f);
        assertArrayEquals(new float[4], model.feedbackBounds(key, 0, 0), 0f);
      }
    }
  }

  private static void assertGeometry(HandsetModel model, String asset, int width, int height,
      int left, int top, int lcdWidth, int lcdHeight) {
    assertEquals(asset, model.assetName);
    assertEquals(width, model.width);
    assertEquals(height, model.height);
    assertEquals(left, model.lcdLeft);
    assertEquals(top, model.lcdTop);
    assertEquals(lcdWidth, model.lcdWidth);
    assertEquals(lcdHeight, model.lcdHeight);
  }

  private static void assertDigitCenters(HandsetModel model, int[] columns, int[] rows) {
    for (int row = 0; row < 4; row++) {
      for (int col = 0; col < 3; col++) {
        assertEquals(model.id, String.valueOf("123456789*0#".charAt(row * 3 + col)),
            model.keyAt(columns[col], rows[row]));
      }
    }
  }

  private static void assertControlCenters(HandsetModel model, int[][] centers) {
    for (int i = 0; i < CONTROLS.length; i++) {
      assertEquals(model.id, CONTROLS[i], model.keyAt(centers[i][0], centers[i][1]));
    }
  }

  private static void assertNavigation(HandsetModel model, int x, int y,
      int up, int down, int left, int right) {
    assertEquals("OK", model.keyAt(x, y));
    assertEquals("UP", model.keyAt(x, up));
    assertEquals("DOWN", model.keyAt(x, down));
    assertEquals("LEFT", model.keyAt(left, y));
    assertEquals("RIGHT", model.keyAt(right, y));
  }

  private static void assertCornersHit(HandsetModel model, String key, float[] rect) {
    assertEquals(model.id, key, model.keyAt(rect[0], rect[1]));
    assertEquals(model.id, key, model.keyAt(rect[2], rect[1]));
    assertEquals(model.id, key, model.keyAt(rect[0], rect[3]));
    assertEquals(model.id, key, model.keyAt(rect[2], rect[3]));
    assertEquals(model.id, key, model.keyAt((rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2));
  }

  private static void assertInsideImage(HandsetModel model, float[] rect) {
    assertTrue(rect[0] >= 0 && rect[1] >= 0 && rect[2] < model.width && rect[3] < model.height);
    assertTrue(rect[2] > rect[0] && rect[3] > rect[1]);
  }

  private static boolean overlap(float[] a, float[] b) {
    return a[0] < b[2] && a[2] > b[0] && a[1] < b[3] && a[3] > b[1];
  }
}
