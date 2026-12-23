package com.nokia.ultra;

import org.junit.Test;
import static org.junit.Assert.*;

public class GameLayoutPolicyTest {
  @Test public void gameSurfaceFillsLcdAndDefaultControlsOverlayItInBothOrientations() {
    for (int[] lcd : new int[][] {{360, 640}, {640, 360}}) {
      for (int[] source : new int[][] {{128, 160}, {176, 208}, {240, 320}, {320, 240}, {256, 224}}) {
        FramelessLayout layout = new FramelessLayout(true);
        layout.resetGame(lcd[0], lcd[1], source[0], source[1], true);
        FramelessLayout.Item screen = layout.item(FramelessLayout.LCD);
        assertEquals(0, screen.left, 0); assertEquals(0, screen.top, 0);
        assertEquals(1, screen.width, 0); assertEquals(1, screen.height, 0);
        for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT", "SOFT_LEFT", "SOFT_RIGHT", "MENU"}) {
          FramelessLayout.Item control = layout.item(key);
          assertTrue(key + " overlays the LCD", control.left < screen.left + screen.width
              && control.top < screen.top + screen.height
              && control.left + control.width > screen.left
              && control.top + control.height > screen.top);
        }
      }
    }
  }

  @Test public void gameOverridesRemainSeparateAfterSavingAndLoadingLayouts() {
    FramelessLayout first = new FramelessLayout(true);
    first.resetGame(360, 640, 240, 320, true);
    String secondSaved = first.encode();
    first.resize(FramelessLayout.LCD, 2, -.25f, -.25f);
    first.move(FramelessLayout.LCD, .1f, .12f);
    first.resize("OK", 2, .07f, .03f);
    first.setVisible("2", false);
    FramelessLayout firstLoaded = FramelessLayout.decode(first.encode(), true);
    FramelessLayout secondLoaded = FramelessLayout.decode(secondSaved, true);
    assertEquals(.12f, firstLoaded.item(FramelessLayout.LCD).top, .0001f);
    assertEquals(0, secondLoaded.item(FramelessLayout.LCD).top, 0);
    assertFalse(firstLoaded.visible("2", true));
    assertTrue(secondLoaded.visible("2", true));
  }

  @Test public void automaticGameOrientationAndExplicitReverseAreDifferentSettings() {
    assertEquals(90, GameLayoutPolicy.rotation("auto", 640, 360, 0));
    assertEquals(0, GameLayoutPolicy.rotation("auto", 240, 320, 90));
    assertEquals(270, GameLayoutPolicy.rotation("landscape-reverse", 360, 640, 0));
    assertEquals(270, GameLayoutPolicy.rotation("sensor", 360, 640, 90));
    assertEquals(180, GameLayoutPolicy.rotation("sensor", 360, 640, 180));
    assertFalse(GameLayoutPolicy.needsJavaKeys(360, 640));
    assertFalse(GameLayoutPolicy.needsJavaKeys(640, 360));
    assertTrue(GameLayoutPolicy.needsJavaKeys(240, 320));
    assertTrue(GameLayoutPolicy.needsJavaKeys(320, 240));
  }
}
