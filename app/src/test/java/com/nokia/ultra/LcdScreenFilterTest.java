package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

/** Host JVM coverage: no Android, screenshots, device state or SurfaceView assumptions. */
public class LcdScreenFilterTest {
  @Test public void resetIsStrictlyDisabledAndDeterministic() {
    LcdScreenFilter reset = LcdScreenFilter.defaults();
    assertFalse(reset.enabled);
    assertFalse(reset.isVisible());
    assertEquals(LcdScreenFilter.OFF, reset.preset);
    assertEquals(reset, LcdScreenFilter.preset("off"));
    assertEquals(reset.hashCode(), LcdScreenFilter.defaults().hashCode());
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      assertEquals(0, reset.alpha(control));
  }

  @Test public void presetKeysAreSafeAndCaseNormalized() {
    assertEquals("tft", LcdScreenFilter.normalizePreset(" TFT "));
    assertEquals("stn", LcdScreenFilter.normalizePreset(" STN "));
    assertEquals("custom", LcdScreenFilter.normalizePreset("CUSTOM"));
    for (String invalid : new String[] {null, "", "bad", "tft+ips", "warm"}) {
      assertEquals(LcdScreenFilter.OFF, LcdScreenFilter.normalizePreset(invalid));
      assertEquals(LcdScreenFilter.defaults(), LcdScreenFilter.preset(invalid));
    }
    String[] choices = LcdScreenFilter.presetIds();
    assertArrayEquals(new String[] {"off", "tft", "ips", "stn", "glass", "green-lcd", "amber-lcd", "nokia-lcd"}, choices);
    choices[0] = "mutated";
    assertEquals("off", LcdScreenFilter.presetIds()[0]);
    for (String id : LcdScreenFilter.presetIds())
      assertFalse(LcdScreenFilter.presetLabel(id).isEmpty());
  }

  @Test public void visiblePresetsHaveDistinctOpticalBalance() {
    LcdScreenFilter tft = LcdScreenFilter.preset("tft");
    LcdScreenFilter ips = LcdScreenFilter.preset("ips");
    LcdScreenFilter stn = LcdScreenFilter.preset("stn");
    for (LcdScreenFilter config : new LcdScreenFilter[] {tft, ips, stn}) {
      assertTrue(config.enabled);
      assertTrue(config.isVisible());
    }
    assertTrue(tft.pixelGrid > ips.pixelGrid);
    assertTrue(stn.scanlines > tft.scanlines);
    assertTrue(stn.warmth > tft.warmth);
    assertTrue(stn.vignette > ips.vignette);
    assertNotEquals(tft, ips);
    assertNotEquals(stn, tft);
  }

  @Test public void everyControlClampsAtItsDeclaredEndpoints() {
    LcdScreenFilter initial = LcdScreenFilter.preset("tft");
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values()) {
      assertFalse(control.label.isEmpty());
      assertEquals(control.min, control.normalize(Integer.MIN_VALUE));
      assertEquals(control.max, control.normalize(Integer.MAX_VALUE));
      assertEquals(control.min, initial.withControl(control, Integer.MIN_VALUE).value(control));
      assertEquals(control.max, initial.withControl(control, Integer.MAX_VALUE).value(control));
      assertEquals(control.min, initial.withControl(control, control.min).value(control));
      assertEquals(control.max, initial.withControl(control, control.max).value(control));
    }
  }

  @Test public void malformedPersistenceNormalizesBeforeArithmetic() {
    LcdScreenFilter config = LcdScreenFilter.normalize(true, "unsupported", Integer.MAX_VALUE,
        Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE,
        Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
    assertEquals("custom", config.preset);
    assertEquals(100, config.strength);
    assertEquals(0, config.pixelGrid);
    assertEquals(100, config.scanlines);
    assertEquals(100, config.backlight);
    assertEquals(-100, config.warmth);
    assertEquals(100, config.vignette);
    assertEquals(0, config.glare);
    assertEquals(4, config.pitch);
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      assertTrue(config.alpha(control) >= 0 && config.alpha(control) <= 65);
  }

  @Test public void editingIsImmutableAndPreservesUneditedFields() {
    LcdScreenFilter initial = LcdScreenFilter.preset("tft");
    for (LcdScreenFilter.Control edited : LcdScreenFilter.Control.values()) {
      LcdScreenFilter changed = initial.withControl(edited, edited.max);
      assertNotSame(initial, changed);
      assertEquals("tft", initial.preset);
      assertEquals("custom", changed.preset);
      assertEquals(initial.enabled, changed.enabled);
      for (LcdScreenFilter.Control other : LcdScreenFilter.Control.values())
        assertEquals(other == edited ? other.max : initial.value(other), changed.value(other));
    }
    assertSame(initial, initial.withControl(null, 12));
  }

  @Test public void toggleRetainsAllAdjustmentValues() {
    LcdScreenFilter initial = LcdScreenFilter.preset("stn");
    LcdScreenFilter off = initial.withEnabled(false);
    assertFalse(off.isVisible());
    assertEquals(initial.preset, off.preset);
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values()) {
      assertEquals(initial.value(control), off.value(control));
      assertEquals(0, off.alpha(control));
    }
    assertEquals(initial, off.withEnabled(true));
    assertFalse(LcdScreenFilter.defaults().withControl(LcdScreenFilter.Control.PIXEL_GRID, 100).enabled);
  }

  @Test public void zeroStrengthProducesNoLayerEvenAtMaximumControls() {
    LcdScreenFilter zero = LcdScreenFilter.normalize(true, "custom", 0, 100, 100, 100, -100, 100, 100, 4);
    assertTrue(zero.enabled);
    assertFalse(zero.isVisible());
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      assertEquals(0, zero.alpha(control));
  }

  @Test public void allZeroLayersAreInvisibleEvenAtFullStrength() {
    LcdScreenFilter zero = LcdScreenFilter.normalize(true, "custom", 100, 0, 0, 0, 0, 0, 0, 4);
    assertFalse(zero.isVisible());
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      assertEquals(0, zero.alpha(control));
  }

  @Test public void eachLayerCanBeUsedAloneWithNoHiddenContributions() {
    LcdScreenFilter zero = LcdScreenFilter.normalize(true, "custom", 100, 0, 0, 0, 0, 0, 0, 1);
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values()) {
      if (control == LcdScreenFilter.Control.STRENGTH || control == LcdScreenFilter.Control.PITCH) continue;
      LcdScreenFilter single = zero.withControl(control, 100);
      assertTrue(single.isVisible());
      assertTrue(single.alpha(control) > 0);
      for (LcdScreenFilter.Control other : LcdScreenFilter.Control.values())
        if (control != other) assertEquals(0, single.alpha(other));
    }
  }

  @Test public void strengthAndLayerOpacitiesAreBoundedAndMonotone() {
    LcdScreenFilter all = LcdScreenFilter.normalize(true, "custom", 100, 100, 100, 100, 100, 100, 100, 1);
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values()) {
      int previous = 0;
      for (int strength = 0; strength <= 100; strength++) {
        int alpha = all.withControl(LcdScreenFilter.Control.STRENGTH, strength).alpha(control);
        assertTrue(alpha >= previous);
        assertTrue(alpha <= 65);
        previous = alpha;
      }
      previous = 0;
      for (int value = 0; value <= 100; value++) {
        int alpha = all.withControl(control, value).alpha(control);
        assertTrue(alpha >= previous);
        assertTrue(alpha <= 65);
        previous = alpha;
      }
    }
  }

  @Test public void warmAndCoolHaveEqualIntensityNotNegativeAlpha() {
    LcdScreenFilter all = LcdScreenFilter.preset("tft");
    for (int warmth = 0; warmth <= 100; warmth++) {
      assertEquals(all.withControl(LcdScreenFilter.Control.WARMTH, warmth).alpha(LcdScreenFilter.Control.WARMTH),
          all.withControl(LcdScreenFilter.Control.WARMTH, -warmth).alpha(LcdScreenFilter.Control.WARMTH));
    }
  }

  @Test public void texturePeriodIsTinyLogicalPixelCountNotDensityScaled() {
    LcdScreenFilter config = LcdScreenFilter.preset("tft");
    for (int pitch = 1; pitch <= 4; pitch++) {
      LcdScreenFilter adjusted = config.withControl(LcdScreenFilter.Control.PITCH, pitch);
      assertEquals(pitch * 3, adjusted.texturePeriod());
      assertTrue(adjusted.texturePeriod() * adjusted.texturePeriod() <= 144);
    }
  }

  @Test public void gridTileHasBalancedVisibleRgbColumnsAtEveryPitchAndStrength() {
    LcdScreenFilter all = LcdScreenFilter.normalize(true, "custom", 100, 100, 0, 0, 0, 0, 0, 1);
    for (int pitch = 1; pitch <= 4; pitch++) {
      for (int strength = 0; strength <= 100; strength++) {
        LcdScreenFilter tile = all.withControl(LcdScreenFilter.Control.PITCH, pitch)
            .withControl(LcdScreenFilter.Control.STRENGTH, strength);
        long red = 0, green = 0, blue = 0;
        int period = tile.texturePeriod();
        for (int y = 0; y < period; y++) {
          for (int x = 0; x < period; x++) {
            int color = tile.gridArgb(x, y), alpha = color >>> 24;
            red += ((color >>> 16) & 255) * alpha;
            green += ((color >>> 8) & 255) * alpha;
            blue += (color & 255) * alpha;
            assertEquals(color, tile.gridArgb(x + period, y + period));
            assertEquals(color, tile.gridArgb(x - period, y - period));
          }
        }
        assertEquals(red, green);
        assertEquals(green, blue);
        if (tile.alpha(LcdScreenFilter.Control.PIXEL_GRID) != 0) {
          assertEquals(0x00ff7070, tile.gridArgb(0, 0) & 0x00ffffff);
          assertEquals(0x0070ff70, tile.gridArgb(pitch, 0) & 0x00ffffff);
          assertEquals(0x007070ff, tile.gridArgb(pitch * 2, 0) & 0x00ffffff);
        }
      }
    }
    assertEquals(0, all.withEnabled(false).gridArgb(0, 0));
  }

  @Test public void enablingDefaultsNeverLabelsVisibleConfigurationAsOff() {
    LcdScreenFilter enabled = LcdScreenFilter.defaults().withEnabled(true);
    assertEquals("custom", enabled.preset);
    assertTrue(enabled.isVisible());
    assertEquals("custom", LcdScreenFilter.normalize(true, null, 50, 50, 0, 0, 0, 0, 0, 1).preset);
  }

  @Test public void equalityAndHashCoverEveryPersistedSetting() {
    LcdScreenFilter initial = LcdScreenFilter.preset("tft");
    LcdScreenFilter copied = LcdScreenFilter.normalize(initial.enabled, initial.preset, initial.strength,
        initial.pixelGrid, initial.scanlines, initial.backlight, initial.warmth, initial.vignette,
        initial.glare, initial.pitch);
    assertEquals(initial, copied);
    assertEquals(initial.hashCode(), copied.hashCode());
    assertNotEquals(initial, initial.withEnabled(false));
    for (LcdScreenFilter.Control control : LcdScreenFilter.Control.values())
      assertNotEquals(initial, initial.withControl(control, control.max));
    assertNotEquals(initial, null);
    assertNotEquals(initial, "tft");
  }
}
