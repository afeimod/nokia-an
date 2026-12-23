package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class FramelessLayoutTest {
  private static final float EPS = .00001f;
  @Test public void gameControlsOverlayFullScreenAndRotateAsAGroup() {
    FramelessLayout layout = new FramelessLayout(true);
    layout.resetGame(360, 640, 360, 640, true);
    V5ControlLayouts.applyConsoleDefaults(layout, "SFC");
    FramelessLayout.Item lcd = layout.item(FramelessLayout.LCD);
    assertEquals(0, lcd.left, EPS); assertEquals(0, lcd.top, EPS);
    assertEquals(1, lcd.width, EPS); assertEquals(1, lcd.height, EPS);
    FramelessLayout.Item up = layout.item("UP");
    float originalLeft = up.left, originalTop = up.top, originalWidth = up.width;
    layout.rotate(90);
    assertEquals(originalTop, up.left, EPS);
    assertEquals(1 - originalLeft - originalWidth, up.top, EPS);
    assertEquals(0, lcd.left, EPS); assertEquals(0, lcd.top, EPS);
    assertEquals(1, lcd.width, EPS); assertEquals(1, lcd.height, EPS);
  }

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
  @Test public void nokia700GameControlsStayLcdLocalAndDoNotAddVirtualPowerByDefault() {
    FramelessLayout layout = FramelessLayout.decode(null, true);
    assertTrue(layout.item("LCD").visible);
    assertFalse("virtual POWER must not be confused with the handset power key",
        layout.item("POWER").visible);
    assertTrue(layout.item("UP").visible);
    assertFalse(layout.item("OK").visible);
    assertTrue(layout.item("SOFT_LEFT").visible);
    assertFalse(layout.item("1").visible);
    for (String key : FramelessLayout.KEYS) {
      FramelessLayout.Item item = layout.item(key);
      assertTrue(key + " left inside LCD-local bounds", item.left >= 0);
      assertTrue(key + " top inside LCD-local bounds", item.top >= 0);
      assertTrue(key + " right inside LCD-local bounds", item.left + item.width <= 1 + EPS);
      assertTrue(key + " bottom inside LCD-local bounds", item.top + item.height <= 1 + EPS);
    }
    // A game runtime may opt in to only the controls it needs. Enabling a control does not
    // switch on the handset's virtual POWER key or place controls outside the LCD viewport.
    layout.setVisible("UP", true);
    layout.setVisible("OK", true);
    layout.setVisible("SOFT_LEFT", true);
    assertFalse(layout.item("POWER").visible);
    layout.move("OK", .04f, -.02f);
    layout.resize("OK", 2, .02f, .01f);
    layout.setAlpha("OK", .31f);
    FramelessLayout restored = FramelessLayout.decode(layout.encode(), true);
    assertEquals(layout.encode(), restored.encode());
    assertTrue(restored.item("UP").visible);
    assertTrue(restored.item("OK").visible);
    assertTrue(restored.item("SOFT_LEFT").visible);
    assertFalse(restored.item("POWER").visible);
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
