package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class CoreTest {
  @Test
  public void powerRequiresAnUninterruptedLongHold() {
    PowerButton power = new PowerButton();
    power.press(1000);
    assertFalse(power.fire(1999));
    assertTrue(power.fire(2000));
    assertFalse(power.fire(9000));
    assertTrue(power.consumed());
    power.cancel();
    power.press(10000);
    assertFalse(power.fire(10500));
    power.cancel();
    assertFalse(power.fire(12000));
    assertEquals(0, power.progress(12000), 0);
    power.press(20000);
    assertEquals(.5f, power.progress(20500), .001);
    assertTrue(power.fire(21001));
  }

  @Test
  public void cancelledHoldDoesNotCarryIntoNextGesture() {
    PowerButton power = new PowerButton();
    power.press(0);
    power.cancel();
    power.press(999);
    assertFalse(power.fire(1000));
    assertFalse(power.fire(1998));
    assertTrue(power.fire(1999));
  }

  @Test
  public void bodyControlsDoNotOverlapPowerOrDisplay() {
    assertEquals("POWER", KeyMap.at(425, 1190));
    assertEquals("OK", KeyMap.at(174, 1188));
    assertEquals("UP", KeyMap.at(174, 1105));
    assertEquals("DOWN", KeyMap.at(174, 1270));
    assertEquals("LEFT", KeyMap.at(85, 1188));
    assertEquals("RIGHT", KeyMap.at(250, 1188));
    assertEquals("", KeyMap.at(425, 500));
    assertEquals("", KeyMap.at(-10, 1400));
    assertEquals("MENU", KeyMap.at(55, 760));
    assertEquals("SOFT_LEFT", KeyMap.at(55, 550));
    assertEquals("SOFT_RIGHT", KeyMap.at(790, 480));
    assertEquals("END", KeyMap.at(790, 640));
    assertEquals("CLEAR", KeyMap.at(790, 820));
    assertEquals("CAMERA", KeyMap.at(675, 1110));
    assertEquals("PROFILE", KeyMap.at(750, 1188));
    assertEquals("MEDIA", KeyMap.at(680, 1260));
  }

  @Test
  public void everyNumericButtonHasItsOwnHotspot() {
    String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"*", "0", "#"}};
    int[] xs = {195, 425, 645};
    int[] ys = {1395, 1495, 1595, 1695};
    for (int row = 0; row < 4; row++)
      for (int col = 0; col < 3; col++) assertEquals(keys[row][col], KeyMap.at(xs[col], ys[row]));
  }

  @Test
  public void calculatorRespectsPrecedenceParenthesesAndSigns() {
    assertEquals(14, AndroidBridge.Expression.evaluate("2+3*4"), 0.000001);
    assertEquals(30, AndroidBridge.Expression.evaluate("(12+3)*4/2"), 0.000001);
    assertEquals(-8, AndroidBridge.Expression.evaluate("-2*(3+1)"), 0.000001);
    assertEquals(2.5, AndroidBridge.Expression.evaluate("1.25+1.25"), 0.000001);
    assertEquals(6, AndroidBridge.Expression.evaluate("12÷2"), 0.000001);
  }

  @Test
  public void calculatorRejectsInvalidExpressionsAndZeroDivisors() {
    for (String value : new String[] {"", "a", "2/0", "(1+2", "1+", "1..2", "2)"}) {
      try {
        AndroidBridge.Expression.evaluate(value);
        fail("Accepted invalid expression: " + value);
      } catch (IllegalArgumentException expected) {
      }
    }
  }
}
