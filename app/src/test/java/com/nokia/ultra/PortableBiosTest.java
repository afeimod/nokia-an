package com.nokia.ultra;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class PortableBiosTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void preparesExactProvidedFdsAssetAndPreservesCustomBios() throws Exception {
    byte[] original = Files.readAllBytes(new File("src/main/assets/portable-bios/disksys.rom").toPath());
    File directory = PortableBios.prepare(temporary.getRoot(), name -> {
      assertEquals("portable-bios/disksys.rom", name); return new ByteArrayInputStream(original);
    });
    File target = new File(directory, "disksys.rom");
    assertArrayEquals(original, Files.readAllBytes(target.toPath()));
    byte[] custom = new byte[8192]; custom[0] = 1; Files.write(target.toPath(), custom);
    PortableBios.prepare(temporary.getRoot(), name -> { throw new AssertionError("Must preserve user BIOS"); });
    assertArrayEquals(custom, Files.readAllBytes(target.toPath()));
  }
  @Test public void rejectsWrongBundledBytesAndCleansPartialFile() throws Exception {
    try { PortableBios.prepare(temporary.getRoot(), name -> new ByteArrayInputStream(new byte[8192])); fail(); }
    catch (IOException expected) { assertTrue(expected.getMessage().contains("校验")); }
    assertEquals(0, new File(temporary.getRoot(), "console-system").list().length);
  }
  @Test public void rejectsDamagedUserBiosWithoutOverwritingIt() throws Exception {
    File directory = temporary.newFolder("console-system"); File target = new File(directory, "disksys.rom");
    Files.write(target.toPath(), new byte[] {3});
    try { PortableBios.prepare(temporary.getRoot(), name -> { throw new AssertionError(); }); fail(); }
    catch (IOException expected) { assertTrue(expected.getMessage().contains("8192")); }
    assertArrayEquals(new byte[] {3}, Files.readAllBytes(target.toPath()));
  }
}
