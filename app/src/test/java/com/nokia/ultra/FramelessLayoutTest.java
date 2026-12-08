package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class FramelessLayoutTest {
  private static final float EPS = .00001f;
  @Test public void everyCornerKeepsOppositeCornerFixedAndClamps() {
    for (int corner = 0; corner < 4; corner++) {
      FramelessLayout l = new FramelessLayout();
      FramelessLayout.Item i = l.item("LCD");
      float x = (corner == 0 || corner == 3) ? i.left + i.width : i.left;
      float y = (corner == 0 || corner == 1) ? i.top + i.height : i.top;
      l.resize("LCD", corner, .11f, .09f);
      assertEquals(x, (corner == 0 || corner == 3) ? i.left + i.width : i.left, EPS);
      assertEquals(y, (corner == 0 || corner == 1) ? i.top + i.height : i.top, EPS);
      l.resize("LCD", corner, 100, -100);
      assertTrue(i.left >= 0 && i.top >= 0);
      assertTrue(i.left + i.width <= 1 + EPS && i.top + i.height <= 1 + EPS);
      assertTrue(i.width >= FramelessLayout.MIN_SIZE - EPS && i.height >= FramelessLayout.MIN_SIZE - EPS);
    }
  }
  @Test public void independentControlsRoundTripAcrossWindowSizesAndHiddenKeysDoNotCapture() {
    FramelessLayout l = new FramelessLayout();
    l.move("5", -.1f, -.2f); l.resize("5", 2, .06f, .04f);
    l.move("LCD", .02f, .01f); l.setAlpha("5", .23f);
    l.setAllVisible(false); l.setVisible("5", true);
    FramelessLayout.Item five = l.item("5"), lcd = l.item("LCD");
    assertEquals("5", l.keyAt(five.left + five.width / 2, five.top + five.height / 2, false));
    FramelessLayout.Item one = l.item("1");
    assertEquals("", l.keyAt(one.left + .01f, one.top + .01f, false));
    FramelessLayout restored = FramelessLayout.decode(l.encode());
    assertEquals(l.encode(), restored.encode());
    assertEquals(.23f, restored.item("5").alpha, EPS);
    assertFalse(restored.item("1").visible); assertTrue(restored.item("LCD").visible);
    for (float[] size : new float[][] {{1080,1920},{1920,1080},{320,240}}) {
      float[] rect = restored.item("LCD").pixels(size[0], size[1]);
      assertEquals(lcd.left, rect[0] / size[0], EPS);
      assertEquals(lcd.top, rect[1] / size[1], EPS);
      assertTrue(rect[2] <= size[0] && rect[3] <= size[1]);
    }
    restored.reset();
    assertEquals(new FramelessLayout().encode(), restored.encode());
  }
  @Test public void corruptedPersistenceCannotLoseAllControlsOrProduceNonFiniteGeometry() {
    FramelessLayout defaults = new FramelessLayout();
    for (String invalid : new String[] {null, "", "v2;LCD,0,0,1,1,1,1", "v1;LCD,NaN,0,1,1,1,1;5,0,Infinity,1,1,1,1"})
      assertEquals(defaults.encode(), FramelessLayout.decode(invalid).encode());
    FramelessLayout l = FramelessLayout.decode("v1;LCD,-9,3,5,-8,7,0;5,0,0,.2,.2,.5,0;bogus,0,0,1,1,1,1");
    assertTrue(l.item("LCD").visible);
    assertEquals(1, l.item("LCD").width, EPS);
    assertEquals(0, l.item("LCD").left, EPS);
    assertFalse(l.item("5").visible);
    l.move("LCD", Float.NaN, 1);
    assertEquals("", l.keyAt(Float.NaN, 0, false));
  }
}
