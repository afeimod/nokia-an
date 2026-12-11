package com.nokia.ultra;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class PortableCoreOptionsTest {
  @Test public void exposesOnlySupportedSystemsWithBoundedParallelChoices() {
    for (String system : new String[] {"FC", "SFC", "GB", "GBC", "GBA", "MD", "PCE"}) {
      List<PortableCoreOptions.Option> options = PortableCoreOptions.forSystem(system);
      if (system.equals("GB") || system.equals("GBC") || system.equals("GBA")) assertTrue(system, options.isEmpty());
      else assertFalse(system, options.isEmpty());
      assertTrue(system, options.size() <= 8);
      for (PortableCoreOptions.Option option : options) {
        assertNotNull(option.key);
        assertFalse(option.title.isEmpty());
        assertEquals(option.key, option.labels.length, option.values.length);
        for (int i = 0; i < option.values.length; i++) {
          assertNotNull(option.labels[i]);
          assertNotNull(option.values[i]);
          assertFalse(option.labels[i].isEmpty());
          assertFalse(option.values[i].isEmpty());
        }
      }
    }
    assertTrue(PortableCoreOptions.forSystem("WIE").isEmpty());
    assertTrue(PortableCoreOptions.forSystem(null).isEmpty());
  }

  @Test public void fceuxRegionUsesTheSpecialNativeRegionInterface() {
    PortableCoreOptions.Option region = PortableCoreOptions.forSystem("FC").get(0);
    assertEquals("@region", region.key);
    assertArrayEquals(new String[] {"0", "1"}, region.values);
  }

  @Test public void libretroKeysAndCaseSensitiveValuesMatchSupportedCores() {
    assertOption("SFC", "snes9x_region", new String[] {"auto", "ntsc", "pal"});
    assertOption("SFC", "snes9x_audio_interpolation", new String[] {"gaussian", "cubic", "sinc", "none", "linear"});
    assertOption("SFC", "snes9x_reduce_sprite_flicker", new String[] {"disabled", "enabled"});
    for (String system : new String[] {"GB", "GBC", "GBA"}) assertFalse(hasOption(system, "mgba_gb_model"));
    assertFalse(hasOption("GBA", "mgba_color_correction"));
    assertFalse(hasOption("GB", "mgba_interframe_blending"));
    assertOption("MD", "genesis_plus_gx_region_detect", new String[] {"auto", "ntsc-u", "pal", "ntsc-j"});
    assertFalse(hasOption("MD", "genesis_plus_gx_region"));
    assertFalse(hasOption("MD", "genesis_plus_gx_input"));
    assertOption("PCE", "geargrafx_console_type", new String[] {"Auto", "PC Engine (JAP)", "SuperGrafx (JAP)", "TurboGrafx-16 (USA)"});
    assertOption("PCE", "geargrafx_no_sprite_limit", new String[] {"Disabled", "Enabled"});
  }

  @Test public void overclockValuesMatchTheNativeEnginesAndDefaultToOriginalTiming() {
    assertOption("FC", "fceumm_overclocking", new String[] {"disabled", "2x-Postrender", "2x-VBlank"});
    assertOption("SFC", "snes9x_overclock_cycles", new String[] {"disabled", "light", "compatible", "max"});
    assertOption("SFC", "snes9x_overclock_superfx", new String[] {"100%", "50%", "60%", "70%", "80%", "90%", "150%", "200%", "250%", "300%", "350%", "400%", "450%", "500%"});
    assertFalse(hasOption("SFC", "snes9x_overclock"));
  }

  private static boolean hasOption(String system, String key) {
    for (PortableCoreOptions.Option option : PortableCoreOptions.forSystem(system))
      if (key.equals(option.key)) return true;
    return false;
  }

  private static void assertOption(String system, String key, String[] values) {
    PortableCoreOptions.Option found = null;
    for (PortableCoreOptions.Option option : PortableCoreOptions.forSystem(system))
      if (key.equals(option.key)) found = option;
    assertNotNull(system + ": " + key, found);
    assertArrayEquals(key, values, found.values);
  }
}
