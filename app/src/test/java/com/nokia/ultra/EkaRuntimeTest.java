package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class EkaRuntimeTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void e71UsesTheDedicatedE72iFirmwareProfile() {
    assertEquals("rm-530", EkaRuntime.Profile.NOKIA_E72I.firmwareCode);
    assertEquals("Nokia E72i · 用户固件", EkaRuntime.Profile.NOKIA_E72I.title);
    assertTrue(EkaRuntime.Profile.NOKIA_E72I.isolatedDrives);
  }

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

  @Test
  public void registrationPathsResolveUppercaseRomAndRejectLinks() throws Exception {
    File root = java.nio.file.Files.createTempDirectory("rm670-registration").toFile();
    File apps = new File(root, "PRIVATE/10003A3F/IMPORT/APPS");
    assertTrue(apps.mkdirs());
    assertEquals(apps, EkaRuntime.registrationPath(root, "private", "10003a3f", "import", "apps"));
    File alias = new File(root, "alias");
    java.nio.file.Files.createSymbolicLink(alias.toPath(), apps.toPath());
    try {
      EkaRuntime.registrationPath(root, "alias");
      fail("Followed a linked registration directory");
    } catch (IOException expected) { }
    assertTrue(alias.delete());
    assertTrue(apps.delete());
    assertTrue(apps.getParentFile().delete());
    assertTrue(apps.getParentFile().getParentFile().delete());
    assertTrue(apps.getParentFile().getParentFile().getParentFile().delete());
    assertTrue(root.delete());
  }

  @Test
  public void nokia700NamesPreserveChineseAndTranslateActualRomUids() {
    assertEquals("日历", Nokia700AppNames.title(0x10005901L, "Calendar"));
    assertEquals("固件中文名称", Nokia700AppNames.title(0x10005901L, "固件中文名称"));
    assertEquals("系统应用 DEADBEEF", Nokia700AppNames.title(0xdeadbeef, "InternalApp"));
    assertEquals("割绳子（Cut the Rope）", Nokia700AppNames.title(0x2005e857L, "Cut the rope"));
    assertFalse(InstalledGameFiles.isInstalledGame("system:268458241"));
  }

  @Test
  public void registrationPathsRejectAliasesAtEveryGuestComponent() throws Exception {
    File root = temporary.newFolder("registration-links");
    File apps = new File(root, "PRIVATE/10003A3F/IMPORT/APPS");
    assertTrue(apps.mkdirs());
    File target = temporary.newFolder("registration-target");
    File linkedImport = new File(apps.getParentFile().getParentFile(), "linked-import");
    java.nio.file.Files.createSymbolicLink(linkedImport.toPath(), target.toPath());
    assertRegistrationPathRejected(root, "private", "10003a3f", "linked-import", "apps");
    // A link back inside the root remains a link and must not silently become trusted.
    File insideAlias = new File(apps.getParentFile().getParentFile(), "inside");
    java.nio.file.Files.createSymbolicLink(insideAlias.toPath(), apps.getParentFile().toPath());
    assertRegistrationPathRejected(root, "private", "10003a3f", "inside", "apps");
    File rootAlias = new File(temporary.getRoot(), "selected-registration-root");
    java.nio.file.Files.createSymbolicLink(rootAlias.toPath(), root.toPath());
    assertRegistrationPathRejected(rootAlias, "private");
  }

  @Test
  public void registrationPathsRejectAmbiguousCaseEvenWithAnExactMatch() throws Exception {
    File root = temporary.newFolder("registration-case");
    assertTrue(new File(root, "PRIVATE").mkdir());
    assertTrue(new File(root, "private").mkdir());
    assertRegistrationPathRejected(root, "private");
    assertRegistrationPathRejected(root, "PRIVATE");
    assertRegistrationPathRejected(root, "pRiVaTe");
  }

  @Test
  public void missingRegistrationDirectoriesRemainSafeAbsentPaths() throws Exception {
    File root = temporary.newFolder("registration-absent");
    File expected = new File(root, "private/10003a3f/apps");
    assertEquals(expected, EkaRuntime.registrationPath(root, "private", "10003a3f", "apps"));
    assertFalse(expected.exists());
  }

  private static void assertRegistrationPathRejected(File root, String... segments) throws Exception {
    try {
      EkaRuntime.registrationPath(root, segments);
      fail("Accepted unsafe or ambiguous registration path: " + root);
    } catch (IOException expected) { }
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
