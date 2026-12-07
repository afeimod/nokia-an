package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public final class EkaRuntimeTest {
  @Test
  public void migratesOldLanguageToChineseOnceAndPreservesOtherConfiguration() throws Exception {
    String oldConfig =
        "device: 2\nlanguage:1 # user language field\naudio-master-volume: 23\nsound: enabled\n";
    byte[] oldBytes = oldConfig.getBytes(StandardCharsets.UTF_8);
    byte[] migrated = EkaRuntime.withChineseSystemLanguage(oldBytes);
    assertEquals(
        "device: 2\nlanguage: 31 # user language field\naudio-master-volume: 23\nsound: enabled\n",
        new String(migrated, StandardCharsets.UTF_8));
    assertSame(
        "repeated migration is a no-op", migrated, EkaRuntime.withChineseSystemLanguage(migrated));

    byte[] alreadyChinese =
        "device: 0\nlanguage: 31\nsound: enabled\n".getBytes(StandardCharsets.UTF_8);
    assertSame(alreadyChinese, EkaRuntime.withChineseSystemLanguage(alreadyChinese));
  }

  @Test
  public void addsChineseLanguageWhenLegacyConfigHasNoTopLevelLanguageKey() throws Exception {
    String oldConfig =
        "device: 0\n"
            + "# language: 1 is only a comment\n"
            + "other:\n"
            + "  language: 158\n"
            + "audio-master-volume: 23";
    byte[] migrated =
        EkaRuntime.withChineseSystemLanguage(oldConfig.getBytes(StandardCharsets.UTF_8));
    assertEquals(oldConfig + "\nlanguage: 31\n", new String(migrated, StandardCharsets.UTF_8));
  }

  @Test
  public void installedJavaIconPathPointsToPersistentIconOnly() throws Exception {
    File temp = java.nio.file.Files.createTempDirectory("eka-midlet-icon").toFile();
    File app = new File(temp, "installed-app");
    assertTrue(app.mkdir());
    assertNull(EkaRuntime.javaMidletIconFile(app));
    File icon = new File(app, "icon.png");
    try (FileOutputStream output = new FileOutputStream(icon)) {
      output.write(new byte[] {1, 2, 3});
    }
    assertEquals(icon.getCanonicalFile(), EkaRuntime.javaMidletIconFile(app));
    assertNull(EkaRuntime.javaMidletIconFile(new File(temp, "missing")));
    assertTrue(icon.delete());
    assertTrue(app.delete());
    assertTrue(temp.delete());
  }

  @Test
  public void registrationUidUsesLittleEndianE32Header() {
    byte[] header = new byte[12];
    header[0] = 0x6b;
    header[1] = 0x4a;
    header[8] = (byte) 0xef;
    header[9] = (byte) 0xbe;
    header[10] = (byte) 0xad;
    header[11] = (byte) 0xde;
    assertEquals(0xdeadbeefL, EkaRuntime.registrationUidFromHeader(header));
  }

  @Test
  public void rejectsNonRscOrTruncatedRegistrationHeader() {
    assertEquals(-1, EkaRuntime.registrationUidFromHeader(new byte[11]));
    byte[] header = new byte[12];
    header[0] = 0x6b;
    header[1] = 0x4a;
    assertEquals(0, EkaRuntime.registrationUidFromHeader(header));
    header[1] = 0;
    assertEquals(-1, EkaRuntime.registrationUidFromHeader(header));
  }

  @Test
  public void hidesRomRegistrationUnlessUserDriveOverridesIt() {
    Set<Long> rom = new HashSet<>();
    rom.add(0x10012345L);
    Set<Long> user = new HashSet<>();
    assertTrue(EkaRuntime.hideRomRegistration(0x10012345L, rom, user));
    user.add(0x10012345L);
    assertFalse(EkaRuntime.hideRomRegistration(0x10012345L, rom, user));
    assertFalse(EkaRuntime.hideRomRegistration(0x10099999L, rom, user));
  }

  @Test
  public void rejectsZipSlipAndAbsoluteArchivePaths() throws Exception {
    assertEquals("data/drives/c", EkaRuntime.validateZipEntry("data/drives/c"));
    assertEquals("data/drives/c/", EkaRuntime.validateZipEntry("data\\drives\\c/"));
    assertZipRejected("../outside");
    assertZipRejected("data/../../outside");
    assertZipRejected("/absolute/path");
    assertZipRejected("C:/outside");
  }

  @Test
  public void qdRegistrationInventoryDetectsCopiesAndIgnoresSaveContent() throws Exception {
    File root = java.nio.file.Files.createTempDirectory("qd-inventory").toFile();
    File apps = new File(root, "sYsTeM/aPpS");
    assertTrue(apps.mkdirs());
    java.util.List<String> initial = EkaRuntime.qdRegistrationSnapshot(root);
    File game = new File(apps, "Game");
    assertTrue(game.mkdir());
    File app = new File(game, "Game.APP");
    java.nio.file.Files.write(app.toPath(), new byte[] {1});
    java.util.List<String> copied = EkaRuntime.qdRegistrationSnapshot(root);
    assertNotEquals(initial, copied);
    File save = new File(game, "save.dat");
    java.nio.file.Files.write(save.toPath(), new byte[] {9});
    assertEquals(copied, EkaRuntime.qdRegistrationSnapshot(root));
    java.nio.file.Files.write(app.toPath(), new byte[] {1, 2});
    assertNotEquals(copied, EkaRuntime.qdRegistrationSnapshot(root));
    File alias = new File(apps, "Linked");
    java.nio.file.Files.createSymbolicLink(alias.toPath(), game.toPath());
    try {
      EkaRuntime.qdRegistrationSnapshot(root);
      fail("Followed linked QD application directory");
    } catch (IOException expected) { }
    assertTrue(alias.delete());
    assertTrue(app.delete());
    assertTrue(save.delete());
    assertTrue(game.delete());
    assertEquals(initial, EkaRuntime.qdRegistrationSnapshot(root));
    assertTrue(apps.delete());
    assertTrue(apps.getParentFile().delete());
    assertTrue(root.delete());
  }

  private static void assertZipRejected(String name) throws Exception {
    try {
      EkaRuntime.validateZipEntry(name);
      fail("Accepted unsafe zip entry: " + name);
    } catch (IOException expected) {
      // Expected: archive paths must stay within the preset data directory.
    }
  }
}
