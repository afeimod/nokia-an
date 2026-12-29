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
    assertArrayEquals(new HandsetModel[] {HandsetModel.ULTRA, HandsetModel.N88, HandsetModel.N79,
        HandsetModel.N5730, HandsetModel.N5320, HandsetModel.N82, HandsetModel.NGAGE_QD,
        HandsetModel.E71, HandsetModel.FRAMELESS}, models);
    for (String id : new String[] {"n88", "N88", "88", "Nokia N88"})
      assertSame(id, HandsetModel.N88, HandsetModel.fromId(id));
    for (String id : new String[] {"e71", "E71", "Nokia E71", "rm530"})
      assertSame(id, HandsetModel.E71, HandsetModel.fromId(id));
    for (String id : new String[] {"n97", "N97", "97", "Nokia N97"})
      assertSame(id, HandsetModel.N97, HandsetModel.fromId(id));
    assertNotSame(models, HandsetModel.all());
    models[0] = null;
    assertSame(HandsetModel.ULTRA, HandsetModel.all()[0]);
    assertEquals("5730", HandsetModel.N5730.id);
    assertEquals("5320", HandsetModel.N5320.id);
  }

  @Test
  public void editionFiltersBothPickerAndRestoredHandset() {
    assertArrayEquals(HandsetModel.all(), HandsetModel.forEdition(false));
    assertArrayEquals(new HandsetModel[] {HandsetModel.N97, HandsetModel.NOKIA_700},
        HandsetModel.forEdition(true));
    for (boolean v5 : new boolean[] {true, false}) {
      for (HandsetModel model : HandsetModel.forEdition(v5))
        assertSame(model, HandsetModel.restore(model.id, v5));
    }
    assertSame(HandsetModel.ULTRA, HandsetModel.restore("Nokia N97", false));
    assertSame(HandsetModel.ULTRA, HandsetModel.restore("nokia-700", false));
    assertSame(HandsetModel.N97, HandsetModel.restore("n88", true));
    assertSame(HandsetModel.N97, HandsetModel.restore(null, true));
    File src = new File("src/main/assets").isDirectory() ? new File("src") : new File("app/src");
    for (String flavor : new String[] {"standard", "v5", "main"}) {
      File images = new File(src, flavor + "/assets/images");
      assertEquals(flavor.equals("standard"), new File(images, HandsetModel.N88.assetName).isFile());
      assertEquals(flavor.equals("v5"), new File(images, HandsetModel.N97.assetName).isFile());
    }
  }

  @Test
  public void n88AliasesMoveOnlyTheTouchedFace() {
    HandsetModel model = HandsetModel.N88;
    int[][] centers = {{660,1276,450,1650}, {772,1279,450,1743},
        {661,1380,180,1836}, {772,1380,700,1836}};
    for (int i = 0; i < centers.length; i++) {
      int[] p = centers[i];
      String key = String.valueOf("58*#".charAt(i));
      assertEquals(key, model.keyAt(p[0], p[1]));
      assertEquals(key, model.keyAt(p[2], p[3]));
      float[] face = model.feedbackBounds(key, p[0], p[1]);
      float[] digit = model.feedbackBounds(key, p[2], p[3]);
      assertArrayEquals(new float[] {p[0]-42,p[1]-42,p[0]+42,p[1]+42}, face, 0f);
      assertFalse(overlap(face, digit));
      assertArrayEquals(digit, model.feedbackBounds(key, 0, 0), 0f);
      assertEquals("", model.keyAt(face[0]+4, face[1]+4));
      assertEquals(key, model.keyAt(face[0]+1, p[1]));
    }
  }

  @Test
  public void n88SidesAndIndependentEightWayRockersLeaveGapsInert() {
    HandsetModel model = HandsetModel.N88;
    String[] keys = {"MENU", "CAMERA", "VOLUME_UP", "VOLUME_DOWN",
        "UP+LEFT", "UP+RIGHT", "DOWN+LEFT", "DOWN+RIGHT"};
    int[][] centers = {{35,770},{35,999},{855,450},{855,770},
        {370,1250},{530,1250},{370,1410},{530,1410}};
    for (int i = 0; i < keys.length; i++) {
      int x = centers[i][0], y = centers[i][1];
      assertEquals(keys[i], model.keyAt(x, y));
      float[] b = model.feedbackBounds(keys[i], x, y);
      assertInsideImage(model, b);
      if (i < 4) {
        assertEquals(keys[i], model.keyAt((b[0]+b[2])/2, (b[1]+b[3])/2));
        assertTrue(b[2]-b[0] < 20);
      } else {
        assertEquals("OK", model.keyAt((b[0]+b[2])/2, (b[1]+b[3])/2));
        int cx = i % 2 == 0 ? 150 : 236, cy = i < 6 ? 1280 : 1362;
        assertEquals(keys[i], model.keyAt(cx, cy));
        assertEquals(keys[i], model.physicalDirection("RIGHT", cx, cy));
        assertArrayEquals(model.feedbackOutline("UP", 192,1250), model.feedbackOutline(keys[i], cx,cy), 0f);
        assertArrayEquals(model.feedbackOutline("UP", 451,1250), model.feedbackOutline(keys[i], x,y), 0f);
      }
    }
    assertFalse(overlap(model.feedbackBounds("UP", 192, 1250),
        model.feedbackBounds("UP", 451, 1250)));
    assertArrayEquals(model.feedbackBounds("UP", 451, 1250),
        model.feedbackBounds("LEFT", 451, 1250), 0f);
    for (int[] p : new int[][] {{128,229}, {771,1085}, {450,500}, {192,1322}, {100,1240},
        {717,1277}, {660,1327}, {450,1470}, {330,1560}, {570,1730}, {180,1605}, {86,1868},
        {0,0}, {10,906}, {890,630}, {899,1977}}) assertEquals("", model.keyAt(p[0],p[1]));
    assertArrayEquals(new float[4], model.keyBounds("UNKNOWN", 0, 0), 0f);
    assertArrayEquals(new float[4], model.keyBounds("POWER", 0, 0), 0f);
    assertEquals(0, model.feedbackOutline("UNKNOWN", 0, 0).length);
  }

  @Test
  public void n88HasCompletePhysicalKeyGeometryAndRequestedAbxyDefaultKeys() {
    HandsetModel model = HandsetModel.N88;
    assertGeometry(model, "nokia-n88-body.png", 900, 1978, 128, 229, 644, 857);
    assertTrue(model.isN88());
    assertTrue(model.usesEndAsPower());
    String[] keypad = "123456789*0#".split("");
    float[] xs = {180, 450, 700};
    float[] ys = {1559, 1652, 1743, 1836};
    for (int i = 0; i < keypad.length; i++)
      assertEquals(keypad[i], model.keyAt(xs[i % 3], ys[i / 3]));

    assertEquals("UP", model.keyAt(193, 1248));
    assertEquals("LEFT", model.keyAt(120, 1330));
    assertEquals("RIGHT", model.keyAt(266, 1330));
    assertEquals("DOWN", model.keyAt(193, 1410));
    assertEquals("OK", model.keyAt(449, 1335));
    assertEquals("UP", model.keyAt(449, 1250));
    assertEquals("LEFT", model.keyAt(350, 1335));
    assertEquals("RIGHT", model.keyAt(550, 1335));
    assertEquals("DOWN", model.keyAt(449, 1410));
    assertEquals("SOFT_LEFT", model.keyAt(180, 1175));
    assertEquals("CLEAR", model.keyAt(450, 1170));
    assertEquals("SOFT_RIGHT", model.keyAt(710, 1175));
    assertEquals("CALL", model.keyAt(180, 1475));
    assertEquals("END", model.keyAt(710, 1475));
    for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT",
        "SOFT_RIGHT", "CLEAR", "CALL", "END", "1", "2", "3", "4", "5", "6",
        "7", "8", "9", "0", "*", "#", "MENU", "CAMERA", "VOLUME_UP", "VOLUME_DOWN"}) {
      assertInsideImage(model, model.keyBounds(key, 0, 0));
      assertTrue(key, model.feedbackOutline(key, 0, 0).length >= 6);
    }
  }

  @Test
  public void handsetsWithoutDedicatedPowerUseEnd() {
    assertTrue(HandsetModel.E71.usesEndAsPower());
    assertFalse(HandsetModel.N79.usesEndAsPower());
    assertFalse(HandsetModel.N5730.usesEndAsPower());
    assertFalse(HandsetModel.N5320.usesEndAsPower());
    assertTrue(HandsetModel.NOKIA_700.usesEndAsPower());
    assertTrue(HandsetModel.N97.usesEndAsPower());
  }

  @Test
  public void exposesIndependentlyCalibratedAssetAndLcdGeometry() {
    assertGeometry(HandsetModel.ULTRA, "nokia-ultra-body.webp", 851, 1847, 119, 220, 612, 808);
    assertGeometry(HandsetModel.N79, "nokia-n79-body.png", 838, 1877, 103, 198, 632, 850);
    assertGeometry(HandsetModel.N5730, "nokia-5730-body.png", 838, 1877, 104, 332, 632, 848);
    assertGeometry(HandsetModel.N5320, "nokia-5320-body.png", 836, 1880, 122, 181, 592, 780);
    assertGeometry(HandsetModel.E71, "nokia-e71-body.png", 846, 1859, 46, 303, 754, 577);
  }

  @Test
  public void nokia700RetainsSixVertuNavigationKeysAndTouchLcd() {
    HandsetModel model = HandsetModel.NOKIA_700;
    assertGeometry(model, "vertu-700-body-source.webp", 845, 1862, 65, 270, 714, 1252);
    for (String id : new String[] {"700", "nokia-700", "Nokia 700"})
      assertSame(model, HandsetModel.fromId(id));
    assertTrue(model.usesEndAsPower());
    assertTrue(model.powerHint().contains("挂机"));
    String[] keys = {"BACK", "HOME", "MENU", "BACK", "HOME", "MENU", "END"};
    float[][] bounds = {{214, 1528, 286, 1572}, {390, 1528, 460, 1572},
        {558, 1528, 630, 1572}, {172, 1580, 317, 1637},
        {348, 1604, 493, 1653}, {526, 1572, 673, 1641},
        {704, 58, 786, 210}};
    for (int i = 0; i < keys.length; i++) {
      float x = (bounds[i][0] + bounds[i][2]) / 2;
      float y = (bounds[i][1] + bounds[i][3]) / 2;
      assertEquals(keys[i], model.keyAt(x, y));
      assertArrayEquals(keys[i], bounds[i], model.keyBounds(keys[i], x, y), 0f);
      assertArrayEquals(keys[i], bounds[i], model.feedbackBounds(keys[i], x, y), 0f);
      assertTrue(keys[i] + " uses the traced artwork outline",
          model.feedbackOutline(keys[i], x, y).length >= 8);
      assertInsideImage(model, bounds[i]);
      assertFalse(overlap(new float[] {65, 270, 779, 1522}, bounds[i]));
    }
    // The navigation rows are distinct from the LCD and from each other.
    assertEquals("", model.keyAt(480, 1990));
    assertEquals("", model.keyAt(680, 1990));
    for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT",
        "SOFT_RIGHT", "POWER", "CLEAR", "1", "5", "#"}) {
      assertArrayEquals(key, new float[4], model.keyBounds(key, 0, 0), 0f);
      assertArrayEquals(key, new float[4], model.feedbackBounds(key, 0, 0), 0f);
      assertEquals(key, 0, model.feedbackOutline(key, 0, 0).length);
    }
    for (int y = model.lcdTop; y <= model.lcdTop + model.lcdHeight; y += 17)
      for (int x = model.lcdLeft; x <= model.lcdLeft + model.lcdWidth; x += 13)
        assertEquals("LCD is reserved for touch at " + x + "," + y, "", model.keyAt(x, y));
    for (float[] point : new float[][] {{40, 1700}, {800, 1700}, {450, 1490},
        {450, 1800}, {-1, 1700}, {846, 1700}, {Float.NaN, 1700}})
      assertEquals("", model.keyAt(point[0], point[1]));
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
  public void n97UsesProvidedPortraitBodyAndAnimatedPhysicalKeys() {
    HandsetModel model = HandsetModel.N97;
    assertGeometry(model, "nokia-n97-body.webp", 900, 1978, 90, 337, 720, 1280);
    assertTrue(model.isNokia700());
    assertTrue(model.usesEndAsPower());
    assertTrue(model.powerHint().contains("挂机"));
    String[] keys = {"MENU", "CALL", "END"};
    float[][] points = {{151,1785}, {350,1786}, {550,1786}};
    float[][] expected = {{94,1735,208,1838}, {340,1737,376,1838}, {527,1736,561,1838}};
    for (int i=0; i<keys.length; i++) {
      assertEquals(keys[i], model.keyAt(points[i][0], points[i][1]));
      assertArrayEquals(expected[i], model.keyBounds(keys[i], points[i][0], points[i][1]), 0f);
      assertArrayEquals(expected[i], model.feedbackBounds(keys[i], points[i][0], points[i][1]), 0f);
      assertTrue(model.feedbackOutline(keys[i], points[i][0], points[i][1]).length >= 8);
      float[] target = model.touchBounds(keys[i]);
      assertTrue(target[2] - target[0] >= 120);
      assertTrue(target[3] - target[1] >= 180);
      assertEquals("expanded target " + keys[i], keys[i],
          model.keyAt((target[0] + target[2]) / 2, target[1] + 10));
      assertArrayEquals(expected[i], model.feedbackBounds(keys[i], (target[0]+target[2])/2, target[1]+10), 0f);
      assertTrue("target remains below LCD", target[1] > model.lcdTop + model.lcdHeight);
    }
    assertEquals("no overlap between N97 menu and call target", "", model.keyAt(265, 1785));
    assertEquals("no overlap between N97 call and end target", "", model.keyAt(452, 1785));
    assertEquals("", model.keyAt(92, 337));
    assertEquals("", model.keyAt(450, 1700));
    for (int y=model.lcdTop; y<model.lcdTop+model.lcdHeight; y+=29)
      for (int x=model.lcdLeft; x<model.lcdLeft+model.lcdWidth; x+=31)
        assertEquals("N97 touchscreen must remain inert in the body-hit layer", "", model.keyAt(x,y));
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
    assertEquals("UP+LEFT", ultra.keyAt(100, 1115));
    assertEquals("UP+RIGHT", ultra.keyAt(248, 1115));
    assertEquals("DOWN+LEFT", ultra.keyAt(100, 1260));
    assertEquals("DOWN+RIGHT", ultra.keyAt(248, 1260));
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
  public void everyPhysicalRockerModelSupportsFourDiagonalInputs() {
    assertEquals("UP+LEFT", HandsetModel.N79.keyAt(352, 1246));
    assertEquals("UP+RIGHT", HandsetModel.N79.keyAt(491, 1246));
    assertEquals("DOWN+LEFT", HandsetModel.N79.keyAt(352, 1385));
    assertEquals("DOWN+RIGHT", HandsetModel.N79.keyAt(491, 1385));

    assertEquals("UP+LEFT", HandsetModel.N5730.keyAt(354, 1301));
    assertEquals("UP+RIGHT", HandsetModel.N5730.keyAt(475, 1301));
    assertEquals("DOWN+LEFT", HandsetModel.N5730.keyAt(354, 1422));
    assertEquals("DOWN+RIGHT", HandsetModel.N5730.keyAt(475, 1422));

    assertEquals("UP+LEFT", HandsetModel.N5320.keyAt(334, 1098));
    assertEquals("UP+RIGHT", HandsetModel.N5320.keyAt(504, 1098));
    assertEquals("DOWN+LEFT", HandsetModel.N5320.keyAt(334, 1268));
    assertEquals("DOWN+RIGHT", HandsetModel.N5320.keyAt(504, 1268));

    assertEquals("UP+LEFT", HandsetModel.NGAGE_QD.keyAt(276, 294));
    assertEquals("UP+RIGHT", HandsetModel.NGAGE_QD.keyAt(367, 294));
    assertEquals("DOWN+LEFT", HandsetModel.NGAGE_QD.keyAt(276, 439));
    assertEquals("DOWN+RIGHT", HandsetModel.NGAGE_QD.keyAt(367, 439));

    assertEquals("UP+LEFT", HandsetModel.N82.keyAt(276, 1082));
    assertEquals("UP+RIGHT", HandsetModel.N82.keyAt(427, 1082));
    assertEquals("DOWN+LEFT", HandsetModel.N82.keyAt(276, 1233));
    assertEquals("DOWN+RIGHT", HandsetModel.N82.keyAt(427, 1233));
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
      assertFalse(model.usesEndAsPower());
      assertTrue(model.powerHint().contains("方向键右侧"));
      assertFalse(model.powerHint().contains("短按待机"));
      float[] ok = model.keyBounds("OK", 0, 0);
      assertCornersHit(model, "OK", ok);
      for (String direction : DIRECTIONS) {
        assertTrue(model.wholePadFeedback(direction));
        assertArrayEquals(pads[i], model.feedbackBounds(direction, -1, -1), 0f);
        assertArrayEquals(pads[i], model.feedbackBounds(direction, model.width, model.height), 0f);
        float[] local = model.keyBounds(direction, 0, 0);
        assertFalse(overlap(local, ok));
        assertEquals(direction, model.keyAt((local[0] + local[2]) / 2,
            (local[1] + local[3]) / 2));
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
