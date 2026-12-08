package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class ExternalGamepadTest {
  @Test public void keyboardCodesPassThroughAndGamepadButtonsReuseHandsetCodes() {
    for (int code : new int[] {0,1,2,7,8,17,18,19,20,21,22,23,28,66,67,82})
      assertEquals(code, ExternalGamepad.keyCode(code));
    int[][] cases = {{96,23},{97,2},{99,1},{100,17},{108,82},{109,7},{102,11},{103,13},{104,9},{105,15},{106,12},{107,18}};
    for (int[] c : cases) assertEquals(c[1], ExternalGamepad.keyCode(c[0]));
  }
  @Test public void axesSupportDiagonalDeadzoneHysteresisHatAndReset() {
    ExternalGamepad p = new ExternalGamepad();
    p.update(.54f, -.54f, 0, 0); assertEquals(0,p.horizontal()); assertEquals(0,p.vertical());
    p.update(.8f,-.8f,0,0); assertEquals(1,p.horizontal()); assertEquals(-1,p.vertical());
    p.update(.45f,-.45f,0,0); assertEquals(1,p.horizontal()); assertEquals(-1,p.vertical());
    p.update(.3f,-.3f,0,0); assertEquals(0,p.horizontal()); assertEquals(0,p.vertical());
    p.update(-.9f,.9f,1,-1); assertEquals(1,p.horizontal()); assertEquals(-1,p.vertical());
    p.reset(); assertEquals(0,p.horizontal()); assertEquals(0,p.vertical());
    p.update(Float.NaN,Float.POSITIVE_INFINITY,0,0); assertEquals(0,p.horizontal()); assertEquals(0,p.vertical());
  }
}
