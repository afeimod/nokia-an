package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class EightWayDirectionPolicyTest {
  @Test public void selectsCardinalsAndAllFourDiagonals() {
    assertEquals("UP", EightWayDirectionPolicy.key(0, -1, 0.1f, .58f));
    assertEquals("RIGHT", EightWayDirectionPolicy.key(1, 0, 0.1f, .58f));
    assertEquals("UP+RIGHT", EightWayDirectionPolicy.key(.7f, -.7f, 0.1f, .58f));
    assertEquals("UP+LEFT", EightWayDirectionPolicy.key(-.7f, -.7f, 0.1f, .58f));
    assertEquals("DOWN+RIGHT", EightWayDirectionPolicy.key(.7f, .7f, 0.1f, .58f));
    assertEquals("DOWN+LEFT", EightWayDirectionPolicy.key(-.7f, .7f, 0.1f, .58f));
  }

  @Test public void deadzoneAndSectorBoundariesRemainStable() {
    assertEquals("", EightWayDirectionPolicy.key(.05f, .05f, .1f, .58f));
    assertEquals("RIGHT", EightWayDirectionPolicy.key(1f, -.1f, .1f, .58f));
    assertEquals("UP", EightWayDirectionPolicy.key(.1f, -1f, .1f, .58f));
    assertEquals("DOWN+LEFT", EightWayDirectionPolicy.key(-1f, 1f, .1f, .58f));
    assertEquals(false, EightWayDirectionPolicy.isChord("UP"));
    assertEquals(true, EightWayDirectionPolicy.isChord("UP+LEFT"));
  }
}
