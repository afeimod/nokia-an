package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Host checks for the fixed guest, independent producer storage and matching touch fit. */
public class MrpPresentationPolicyTest {
  @Test public void allHdFactorsEnlargeStorageWithoutChangingGuestGeometry() {
    for (int scale = 1; scale <= 4; scale++) {
      MrpPresentationPolicy choice = new MrpPresentationPolicy("nearest", scale);
      assertEquals(240, MrpPresentationPolicy.WIDTH);
      assertEquals(320, MrpPresentationPolicy.HEIGHT);
      assertEquals(scale, choice.scale);
      assertEquals(240 * scale, choice.width);
      assertEquals(320 * scale, choice.height);
      assertTrue((long) choice.width * choice.height <= 1_228_800L);
      assertTrue(choice.description().contains("不增加游戏原生细节"));
      assertTrue(choice.description().contains(choice.width + "×" + choice.height));
    }
  }

  @Test public void invalidFactorsRecoverToTwoTimesStorage() {
    for (int value : new int[] {Integer.MIN_VALUE, -1, 0, 5, Integer.MAX_VALUE}) {
      MrpPresentationPolicy choice = new MrpPresentationPolicy("linear", value);
      assertEquals(2, choice.scale);
      assertEquals(480, choice.width);
      assertEquals(640, choice.height);
    }
  }

  @Test public void compositeFiltersPreserveOrderAndShareExistingValidation() {
    for (String filter : GameGraphicsPolicy.filters())
      assertEquals(filter, new MrpPresentationPolicy(filter, 3).filter);
    for (String filter : GameGraphicsPolicy.compositePresets())
      assertEquals(filter, new MrpPresentationPolicy(filter, 4).filter);
    assertEquals("xbr3x+sharp+crt", new MrpPresentationPolicy("xbr3x+sharp+crt", 2).filter);
    assertEquals("nearest", new MrpPresentationPolicy("unrecognized", 2).filter);
    assertEquals("nearest", new MrpPresentationPolicy("hq2x+sharp+dot+crt", 2).filter);
  }

  @Test public void letterboxedTouchUsesTheSameVisibleGuestRectangle() {
    int[] fit = SisPresentationMath.fitViewport(800, 320, 240, 320, 1, 1);
    assertArrayEquals(new int[] {280, 0, 240, 320}, fit);
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(280, fit[0], fit[2], 240));
    assertEquals(120, MrpPresentationPolicy.guestCoordinate(400, fit[0], fit[2], 240));
    assertEquals(239, MrpPresentationPolicy.guestCoordinate(519, fit[0], fit[2], 240));
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(0, fit[0], fit[2], 240));
    assertEquals(239, MrpPresentationPolicy.guestCoordinate(799, fit[0], fit[2], 240));
  }

  @Test public void nonuniformLcdScalingKeepsTouchAndGraphicsAlignedAtEveryHdFactor() {
    float pixelX = 720f / 352, pixelY = 960f / 416;
    for (int scale = 1; scale <= 4; scale++) {
      MrpPresentationPolicy choice = new MrpPresentationPolicy("hq2x+dot", scale);
      int[] fit = SisPresentationMath.fitViewport(352, 416,
          choice.width, choice.height, pixelX, pixelY);
      assertArrayEquals(new int[] {0, 0, 352, 416}, fit);
      assertEquals(120, MrpPresentationPolicy.guestCoordinate(176, fit[0], fit[2], 240));
      assertEquals(160, MrpPresentationPolicy.guestCoordinate(208, fit[1], fit[3], 320));
      assertEquals(239, MrpPresentationPolicy.guestCoordinate(352, fit[0], fit[2], 240));
      assertEquals(319, MrpPresentationPolicy.guestCoordinate(416, fit[1], fit[3], 320));
    }
  }

  @Test public void stretchTouchesInvertEachAxisWithoutChangingTheGuestAtAnyScale() {
    for (int scale = 1; scale <= 4; scale++) {
      MrpPresentationPolicy choice = new MrpPresentationPolicy("nearest", scale);
      int[] viewport = SisPresentationMath.presentationViewport(800, 400,
          choice.width, choice.height, .5f, 2f, true);
      assertArrayEquals(new int[] {0, 0, 800, 400}, viewport);
      assertEquals(120, MrpPresentationPolicy.guestCoordinate(400, viewport[0], viewport[2], 240));
      assertEquals(160, MrpPresentationPolicy.guestCoordinate(200, viewport[1], viewport[3], 320));
      assertEquals(239, MrpPresentationPolicy.guestCoordinate(800, viewport[0], viewport[2], 240));
      assertEquals(319, MrpPresentationPolicy.guestCoordinate(400, viewport[1], viewport[3], 320));
    }
  }

  @Test public void missingLayoutCannotDivideByZeroOrGenerateInvalidNativeCoordinates() {
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(100, 0, 0, 240));
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(100, 0, -1, 320));
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(Float.NaN, 0, 240, 240));
    assertEquals(239, MrpPresentationPolicy.guestCoordinate(Float.POSITIVE_INFINITY, 0, 240, 240));
    assertEquals(0, MrpPresentationPolicy.guestCoordinate(Float.NEGATIVE_INFINITY, 0, 240, 240));
  }
}
