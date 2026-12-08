package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import org.junit.Test;

/** Source-photo calibration, independent of Android and display density. */
public class PhotoHandsetModelTest {
  private static final HandsetModel[] MODELS = {HandsetModel.N82, HandsetModel.NGAGE_QD};
  private static final String[] KEYS = {"UP", "RIGHT", "DOWN", "LEFT", "OK",
      "SOFT_LEFT", "SOFT_RIGHT", "MENU", "CLEAR", "CALL", "POWER",
      "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};

  @Test public void profilesAndAliasesPreserveExistingModels() {
    for (String id : new String[] {"n82", "N82", "82", "Nokia N82", "nokia_n82"})
      assertSame(id, HandsetModel.N82, HandsetModel.fromId(id));
    for (String id : new String[] {"ngage-qd", "NGAGE_QD", "N-Gage QD", "Nokia N-Gage QD", "qd"})
      assertSame(id, HandsetModel.NGAGE_QD, HandsetModel.fromId(id));
    assertFalse(HandsetModel.N82.isQd());
    assertFalse(HandsetModel.N82.isLandscapeBody());
    assertTrue(HandsetModel.NGAGE_QD.isQd());
    assertTrue(HandsetModel.NGAGE_QD.isLandscapeBody());
    for (HandsetModel model : HandsetModel.all()) {
      if (model == HandsetModel.NGAGE_QD) continue;
      assertFalse(model.isQd());
      assertFalse(model.isLandscapeBody());
    }
  }

  @Test public void originalPngHeadersAndPortraitLcdCoordinatesAreExact() throws Exception {
    assertLcd(HandsetModel.N82, 705, 1579, 72, 173, 561, 748);
    assertEquals("New N82 inner LCD retains the source 3:4 aspect", 3f / 4,
        HandsetModel.N82.lcdWidth / (float) HandsetModel.N82.lcdHeight, .001f);
    assertLcd(HandsetModel.NGAGE_QD, 1648, 954, 563, 164, 525, 593);
    for (HandsetModel model : MODELS) {
      File file = new File("app/src/main/assets/images", model.assetName);
      if (!file.isFile()) file = new File("src/main/assets/images", model.assetName);
      try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
        assertEquals(0x89504e470d0a1a0aL, input.readLong());
        assertEquals(13, input.readInt());
        assertEquals(0x49484452, input.readInt());
        assertEquals(model.width, input.readInt());
        assertEquals(model.height, input.readInt());
      }
      assertTrue("LCD stays portrait even on the horizontal QD", model.lcdHeight > model.lcdWidth);
    }
  }

  @Test public void n82PhysicalKeyCentersAndNarrowKeyGapsMatchPhoto() {
    HandsetModel model = HandsetModel.N82;
    // These are measured on the new attachment, not derived from model bounds.
    int[] xs = {162, 351, 542};
    int[] ys = {1321, 1390, 1460, 1527};
    for (int row = 0; row < 4; row++) for (int col = 0; col < 3; col++)
      assertEquals(String.valueOf("123456789*0#".charAt(row * 3 + col)), model.keyAt(xs[col], ys[row]));
    check(model, "SOFT_LEFT", 162, 1097); check(model, "SOFT_RIGHT", 540, 1099);
    check(model, "MENU", 162, 1208); check(model, "CLEAR", 540, 1215);
    check(model, "MEDIA", 541, 1159); check(model, "CALL", 55, 1154);
    check(model, "POWER", 647, 1160); check(model, "OK", 351, 1156);
    check(model, "UP", 351, 1074); check(model, "DOWN", 351, 1244);
    check(model, "LEFT", 260, 1156); check(model, "RIGHT", 442, 1156);
    for (int[] gap : new int[][] {{255,1321}, {450,1321}, {162,1350}, {351,1425},
        {162,1288}, {351,1500}, {540,1180}, {88,1157}, {80,1020}, {625,1020}, {350,1000}})
      assertEquals("Key labels, metal seams and outside paddle corners are not buttons: "
          + gap[0] + "," + gap[1], "", model.keyAt(gap[0], gap[1]));
    // Every photographed key keeps its own feedback region, including the tiny media key.
    assertArrayEquals(new float[]{494,1140,589,1178}, model.feedbackBounds("MEDIA",541,1159), 0);
    assertArrayEquals(new float[]{239,1054,464,1263}, model.feedbackBounds("UP",351,1074), 0);
    assertTrue("N82 call/end paddles use their slanted physical outline",
        model.feedbackOutline("CALL",55,1154).length >= 8);
  }

  @Test public void qdSlantedDigitsControlsAndTwoConfirmTargetsMatchPhoto() {
    HandsetModel model = HandsetModel.NGAGE_QD;
    String keys = "123456789*0#";
    int[][] points = {{1245,308}, {1350,300}, {1450,282},
        {1260,420}, {1380,417}, {1510,410},
        {1250,525}, {1385,530}, {1515,530},
        {1240,630}, {1355,650}, {1470,650}};
    for (int i = 0; i < keys.length(); i++) check(model, String.valueOf(keys.charAt(i)), points[i][0], points[i][1]);
    check(model, "UP", 321, 290); check(model, "DOWN", 321, 438);
    check(model, "LEFT", 242, 365); check(model, "RIGHT", 401, 365);
    assertEquals("The QD rocker recess has no center key", "", model.keyAt(321,365));
    check(model, "OK", 451, 523);
    assertArrayEquals(new float[4], model.keyBounds("OK",321,365),0);
    assertArrayEquals(new float[] {407,477,499,570}, model.keyBounds("OK",451,523),0);
    check(model, "SOFT_LEFT", 435,735); check(model, "SOFT_LEFT", 310,535);
    check(model, "SOFT_RIGHT",1260,731); check(model,"MENU",355,641);
    check(model,"CALL",351,756); check(model,"POWER",1405,760);
    check(model,"CLEAR",1340,184); check(model,"EDIT",1255,214);
    for (int[] gap : new int[][] {{1180,420}, {1319,370}, {1450,346}, {1202,250}, {1569,588}, {193,240}})
      assertEquals("Curved keypad gaps and outside rocker corners stay inert", "", model.keyAt(gap[0],gap[1]));
  }

  @Test public void allLcdPixelsAreInertAndFeedbackNeverOverlapsLcd() {
    for (HandsetModel model : MODELS) {
      for (int y = model.lcdTop; y <= model.lcdTop + model.lcdHeight; y++)
        for (int x = model.lcdLeft; x <= model.lcdLeft + model.lcdWidth; x++)
          assertEquals(model.id + " LCD " + x + "," + y, "", model.keyAt(x,y));
      for (String key : KEYS) {
        float[] rect = model.feedbackBounds(key,0,0);
        if (model.isQd() && key.equals("OK")) {
          assertArrayEquals(new float[4], rect, 0);
          continue;
        }
        assertTrue(key, rect[2]>rect[0] && rect[3]>rect[1]);
        assertTrue(rect[0]>=0 && rect[1]>=0 && rect[2]<model.width && rect[3]<model.height);
        assertFalse(key, rect[0] < model.lcdLeft+model.lcdWidth && rect[2] > model.lcdLeft
            && rect[1]<model.lcdTop+model.lcdHeight && rect[3]>model.lcdTop);
      }
      for (float[] point : new float[][] {{Float.NaN,0},{0,Float.POSITIVE_INFINITY}, {-1,0},
          {0,-1}, {model.width,0}, {0,model.height}}) assertEquals("",model.keyAt(point[0],point[1]));
    }
  }

  @Test public void physicalOutlinesAreDefensiveAndShareActualHitGeometry() {
    HandsetModel model = HandsetModel.NGAGE_QD;
    for (String key : new String[] {"1","2","3","4","5","6","7","8","9","*","0","#",
        "CALL","POWER","EDIT","CLEAR","MENU","SOFT_LEFT","SOFT_RIGHT"}) {
      float[] outline=model.feedbackOutline(key,0,0);
      assertTrue(key,outline.length>=6);
      for(int i=0;i<outline.length;i+=2) assertEquals(key,model.keyAt(outline[i],outline[i+1]));
      float first=outline[0]; outline[0]=-999;
      assertEquals(first,model.feedbackOutline(key,0,0)[0],0);
    }
    for(HandsetModel handset:MODELS) {
      for(String direction:new String[]{"UP","DOWN","LEFT","RIGHT"}) {
        assertTrue(handset.wholePadFeedback(direction));
        float[] b=handset.keyBounds(direction,0,0);
        check(handset,direction,Math.round((b[0]+b[2])/2),Math.round((b[1]+b[3])/2));
      }
      assertFalse(handset.wholePadFeedback("OK"));
      assertArrayEquals(new float[0],handset.feedbackOutline("unknown",0,0),0);
      assertArrayEquals(new float[4],handset.feedbackBounds("unknown",0,0),0);
    }
  }

  private static void check(HandsetModel model,String key,int x,int y) {
    assertEquals(model.id+" "+x+","+y,key,model.keyAt(x,y));
  }
  private static void assertLcd(HandsetModel model,int w,int h,int x,int y,int lw,int lh) {
    assertEquals(w,model.width);assertEquals(h,model.height);assertEquals(x,model.lcdLeft);
    assertEquals(y,model.lcdTop);assertEquals(lw,model.lcdWidth);assertEquals(lh,model.lcdHeight);
  }
}
