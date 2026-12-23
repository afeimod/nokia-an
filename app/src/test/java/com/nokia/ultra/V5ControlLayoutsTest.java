package com.nokia.ultra;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;

public class V5ControlLayoutsTest {
  @Test public void directionalPadCellsRemainSquarePixelsInBothOrientations() {
    for (int[] viewport : new int[][] {{360, 640}, {640, 360}}) {
      FramelessLayout layout = FramelessLayout.decode(null, true);
      layout.resetGame(360, 640, 360, 640, true);
      V5ControlLayouts.fitDirectionPad(layout, viewport[0], viewport[1]);
      for (String key : new String[] {"UP", "DOWN", "LEFT", "RIGHT"}) {
        FramelessLayout.Item item = layout.item(key);
        float pixelWidth = item.width * viewport[0];
        float pixelHeight = item.height * viewport[1];
        assertEquals(key, pixelWidth, pixelHeight, .01f);
      }
      String diagonal = V5ControlLayouts.joystickKeyAt(layout,
          (V5ControlLayouts.directionPadBounds(layout)[0]
              + V5ControlLayouts.directionPadBounds(layout)[2]) / 2f - 12f / viewport[0],
          (V5ControlLayouts.directionPadBounds(layout)[1]
              + V5ControlLayouts.directionPadBounds(layout)[3]) / 2f - 12f / viewport[1],
          viewport[0], viewport[1]);
      assertEquals("UP+LEFT", diagonal);
    }
  }

  @Test public void profilesHaveDistinctSemanticControlsAndNoPhoneFiveFaceDuplicate() {
    assertArrayEquals(new String[] {"UP", "DOWN", "LEFT", "RIGHT", "OK", "0", "*", "#"},
        V5ControlLayouts.consoleKeys("FC"));
    assertFalse(Arrays.asList(V5ControlLayouts.consoleKeys("SFC")).contains("5"));
    assertFalse(Arrays.asList(V5ControlLayouts.consoleKeys("GBA")).contains("5"));
    assertEquals("A", V5ControlLayouts.semanticLabel("FC", "OK"));
    assertEquals("A", V5ControlLayouts.semanticLabel("GB", "OK"));
     assertEquals("B", V5ControlLayouts.semanticLabel("GB", "0"));
    assertEquals("X", V5ControlLayouts.semanticLabel("SFC", "3"));
    assertEquals("C", V5ControlLayouts.semanticLabel("MD", "3"));
    assertEquals("VI", V5ControlLayouts.semanticLabel("PCE", "9"));
  }

  @Test public void profileFamiliesUseDifferentShapesAndButtonPalettes() {
    assertEquals("classic-8bit", V5ControlLayouts.visualFamily("FC"));
    assertEquals("snes-six-button", V5ControlLayouts.visualFamily("SFC"));
    assertEquals("gameboy-color", V5ControlLayouts.visualFamily("GBC"));
    assertEquals("gameboy-advance", V5ControlLayouts.visualFamily("GBA"));
    assertEquals("mega-drive-six-button", V5ControlLayouts.visualFamily("MD"));
    assertEquals("pc-engine-six-button", V5ControlLayouts.visualFamily("PCE"));
    assertNotEquals(V5ControlLayouts.buttonColor("FC", "OK"),
        V5ControlLayouts.buttonColor("SFC", "OK"));
    assertNotEquals(V5ControlLayouts.buttonColor("MD", "0"),
        V5ControlLayouts.buttonColor("PCE", "0"));
  }

  @Test public void consoleResetLayoutHasSeparatedActionButtonAndDirectionCluster() {
    for (String profile : new String[] {"FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"}) {
      FramelessLayout layout = FramelessLayout.decode(null, true);
      V5ControlLayouts.applyConsoleDefaults(layout, profile);
      FramelessLayout.Item ok = layout.item("OK");
      FramelessLayout.Item right = layout.item("RIGHT");
      FramelessLayout.Item up = layout.item("UP");
      assertTrue(layout.visible("OK", false));
      assertTrue(ok.left > right.left + right.width);
      assertTrue(ok.top >= up.top);
      assertTrue("no numeric phone five in default pad", !layout.visible("5", false));
      assertFalse(layout.item("POWER").visible);
      for (String key : V5ControlLayouts.consoleKeys(profile)) {
        FramelessLayout.Item item = layout.item(key);
        assertNotNull(key, item);
        assertTrue(key, item.left >= 0 && item.top >= 0);
        assertTrue(key, item.left + item.width <= 1 && item.top + item.height <= 1);
      }
    }
  }

  @Test public void editorKeysAreFilteredToRuntimeBindings() {
    assertArrayEquals(new String[] {"UP", "DOWN", "OK", "0"},
        V5ControlLayouts.editorKeys("FC", new String[] {"UP", "DOWN", "OK", "0", "5", "POWER"}));
    assertArrayEquals(new String[] {"UP", "OK"},
        V5ControlLayouts.editorKeys("Java", new String[] {"UP", "OK"}));
    assertArrayEquals(V5ControlLayouts.consoleKeys("FC"),
        V5ControlLayouts.editorKeys("FC", new String[0]));
  }

  @Test public void connectedPadMovesAndResizesAsOneGroup() {
    FramelessLayout layout = FramelessLayout.decode(null, true);
    V5ControlLayouts.applyConsoleDefaults(layout, "FC");
    float[] before = V5ControlLayouts.directionPadBounds(layout);
    float beforeGap = layout.item("RIGHT").left - layout.item("UP").left;
    V5ControlLayouts.moveDirectionPad(layout, .08f, -.04f);
    float[] moved = V5ControlLayouts.directionPadBounds(layout);
    assertEquals(.08f, moved[0] - before[0], .0001f);
    assertEquals(-.04f, moved[1] - before[1], .0001f);
    assertEquals(beforeGap, layout.item("RIGHT").left - layout.item("UP").left, .0001f);
    V5ControlLayouts.resizeDirectionPad(layout, 2, .04f, .03f);
    float[] resized = V5ControlLayouts.directionPadBounds(layout);
    assertTrue(resized[2] > moved[2]);
    assertTrue(resized[3] > moved[3]);
    assertTrue(resized[2] <= 1 && resized[3] <= 1);
  }

  @Test public void joystickHitUsesCircularWellAndCenterDeadzone() {
    FramelessLayout layout = FramelessLayout.decode(null, true);
    V5ControlLayouts.applyConsoleDefaults(layout, "FC");
    float[] b = V5ControlLayouts.directionPadBounds(layout);
    float cx = (b[0] + b[2]) / 2f, cy = (b[1] + b[3]) / 2f;
    assertEquals("", V5ControlLayouts.joystickKeyAt(layout, cx, cy, 1000, 1000));
    assertEquals("RIGHT", V5ControlLayouts.joystickKeyAt(layout, cx + .05f, cy, 1000, 1000));
    float radius = Math.min(b[2] - b[0], b[3] - b[1]) * 500f;
    assertEquals("", V5ControlLayouts.joystickKeyAt(layout,
        cx + radius * .03f / 1000f, cy, 1000, 1000));
    assertEquals("RIGHT", V5ControlLayouts.joystickKeyAt(layout,
        cx + radius * .07f / 1000f, cy, 1000, 1000));
    assertEquals("UP+LEFT", V5ControlLayouts.joystickKeyAt(layout, cx - .06f, cy - .06f, 1000, 1000));
    assertTrue(V5ControlLayouts.directionPadContains(layout, cx * 1000, cy * 1000, 1000, 1000, true));
    assertFalse(V5ControlLayouts.directionPadContains(layout, b[0] * 1000, b[1] * 1000, 1000, 1000, true));
  }

  @Test public void joystickRespondsToSmallDeflectionsAndKeepsDirectionNearOuterRim() {
    for (String profile : new String[] {"FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"}) {
      FramelessLayout layout = FramelessLayout.decode(null, true);
      V5ControlLayouts.applyConsoleDefaults(layout, profile);
      float[] b = V5ControlLayouts.directionPadBounds(layout);
      float cx = (b[0] + b[2]) / 2f, cy = (b[1] + b[3]) / 2f;
      float radiusX = (b[2] - b[0]) * 500f;
      float radiusY = (b[3] - b[1]) * 500f;
      float radius = Math.min(radiusX, radiusY);
      assertEquals(profile, "RIGHT", V5ControlLayouts.joystickKeyAt(layout,
          cx + radius * .12f / 1000f, cy, 1000, 1000));
      assertEquals(profile, "UP+LEFT", V5ControlLayouts.joystickKeyAt(layout,
          cx - radius * .35f / 1000f, cy - radius * .35f / 1000f, 1000, 1000));
      float edgeX = (cx * 1000f) + radius * 1.1f;
      assertEquals(profile, "RIGHT", V5ControlLayouts.joystickKeyAt(layout,
          edgeX / 1000f, cy, 1000, 1000));
      assertEquals(profile, "RIGHT", V5ControlLayouts.joystickKeyAt(layout,
          cx + radius * 1.25f / 1000f, cy, 1000, 1000));
      assertEquals(profile, "", V5ControlLayouts.joystickKeyAt(layout,
          cx + radius * 1.4f / 1000f, cy, 1000, 1000));
      assertTrue(profile, V5ControlLayouts.directionPadContains(layout, edgeX, cy * 1000f,
          1000, 1000, true));
    }
  }

  @Test public void profileNormalizationRecognizesCommonConsoleAliases() {
    assertEquals("FC", V5ControlLayouts.normalize("nes"));
    assertEquals("MD", V5ControlLayouts.normalize("genesis"));
    assertEquals("PCE", V5ControlLayouts.normalize("PC Engine"));
    assertTrue(V5ControlLayouts.isConsole("GBA"));
    assertFalse(V5ControlLayouts.isConsole("BRICK"));
  }
}
