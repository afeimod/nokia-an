package com.nokia.ultra.consolecore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

public class ConsoleCoreDependencyTest {
  @Test public void onlyDlopenBackedSystemsPinExternalLibretroCore() {
    assertEquals("genesis_plus_gx_libretro_android", ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.MD));
    assertEquals("geargrafx_libretro_android", ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.PCE));
    assertNull(ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.FC));
    assertNull(ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.SFC));
    assertNull(ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.GB));
    assertNull(ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.GBC));
    assertNull(ConsoleCore.dynamicCoreLibrary(ConsoleCore.System.GBA));
  }
}
