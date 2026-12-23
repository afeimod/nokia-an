package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class InstallPackagePolicyTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void pickerAcceptsOnlySupportedContainerSuffixes() {
    for (String name : new String[] {"g.sis", "g.SISX", "g.n-gage", "g.N-GAGE", "g.ZIP"})
      assertTrue(name, InstallPackagePolicy.acceptsFileName(name));
    for (String name : new String[] {"g.exe", "g.rar", "g.7z", "g.zip.exe", "game", ""})
      assertFalse(name, InstallPackagePolicy.acceptsFileName(name));
    assertFalse(InstallPackagePolicy.acceptsFileName(null));
  }

  @Test public void recognizesRawSisAndNgage2WithoutOwningSource() throws Exception {
    for (String name : new String[] {"game.SISX", "game.N-GAGE"}) {
      File source = raw(name, new byte[] {1, 2, 3});
      try (InstallPackagePolicy.Plan plan = prepare(source)) {
        assertEquals(name.endsWith("SISX") ? InstallPackagePolicy.Kind.SIS
            : InstallPackagePolicy.Kind.NGAGE2, plan.kind);
        assertEquals(source.getCanonicalFile(), plan.payload);
      }
      assertTrue(source.isFile());
    }
  }

  @Test public void unwrapsSingleNgageContainerAndKeepsImportedFileAfterCleanup() throws Exception {
    byte[] bytes = {9, 8, 7, 6};
    File source = zip("game.zip", new String[] {"Download\\", "Download\\title\\",
        "Download\\title\\Game.n-gage", "readme.txt"},
        new byte[][] {{}, {}, bytes, {1}});
    File payload;
    File imported;
    File drive = temporary.newFolder("e");
    final int[] progress = {0};
    try (InstallPackagePolicy.Plan plan = InstallPackagePolicy.prepare(source,
        temporary.getRoot(), (stage, done, total) -> progress[0] = done)) {
      assertEquals(InstallPackagePolicy.Kind.NGAGE2, plan.kind);
      payload = plan.payload;
      assertArrayEquals(bytes, Files.readAllBytes(payload.toPath()));
      imported = InstallPackagePolicy.importNgage2(payload, drive);
      assertArrayEquals(bytes, Files.readAllBytes(imported.toPath()));
    }
    assertEquals(4, progress[0]);
    assertFalse(payload.exists());
    assertTrue(imported.isFile());
    assertTrue(source.isFile());
    assertArrayEquals(bytes, Files.readAllBytes(imported.toPath()));
    assertNoStage();
  }

  @Test public void recognizesWrappedSis() throws Exception {
    File source = zip("sis.zip", new String[] {"Game/package.sis"}, new byte[][] {{1}});
    try (InstallPackagePolicy.Plan plan = prepare(source)) {
      assertEquals(InstallPackagePolicy.Kind.SIS, plan.kind);
      assertEquals("package.sis", plan.payload.getName());
    }
    assertNoStage();
  }

  @Test public void recognizesFirstGenerationCardSeparatelyFromNgage2() throws Exception {
    File source = zip("card.zip", new String[] {"Title/SYSTEM/APPS/6R48/6R48.AIF",
        "Title/SYSTEM/APPS/6R48/6R48.APP", "Title/SYSTEM/APPS/6R48/support.sis"},
        new byte[][] {{1}, {2}, {3}});
    try (InstallPackagePolicy.Plan plan = prepare(source)) {
      assertEquals(InstallPackagePolicy.Kind.NGAGE_CARD, plan.kind);
      assertEquals("Title", plan.payload.getName());
    }
    assertNoStage();
  }

  @Test public void recognizesCardDirectoryWithoutDeletingCallerTree() throws Exception {
    File card = temporary.newFolder("card");
    File apps = new File(card, "system/apps/game");
    assertTrue(apps.mkdirs());
    File original = new File(apps, "game.aif");
    Files.write(original.toPath(), new byte[] {1});
    try (InstallPackagePolicy.Plan plan = prepare(card)) {
      assertEquals(InstallPackagePolicy.Kind.NGAGE_CARD, plan.kind);
      assertEquals(card.getCanonicalFile(), plan.payload);
    }
    assertTrue(original.isFile());
  }

  @Test public void refusesAmbiguousAndEmptyArchivesAndCleansStaging() throws Exception {
    for (String[] names : new String[][] {{"one.sis", "two.n-gage"}, {"readme.txt"}, {}}) {
      byte[][] data = new byte[names.length][];
      Arrays.fill(data, new byte[] {1});
      expectRejected(zip("case-" + temporary.getRoot().list().length + ".zip", names, data));
      assertNoStage();
    }
  }

  @Test public void refusesTraversalAbsoluteCaseCollisionAndDuplicateNormalizedPaths() throws Exception {
    for (String[] names : new String[][] {{"../escape.n-gage"}, {"C:/escape.sis"},
        {"/escape.sis"}, {"a//game.sis"}, {"a/./game.sis"}, {"a/../game.sis"},
        {"Case/one.txt", "case/game.sis"}, {"game.sis", "game.sis/"},
        {"a\\game.sis", "a/game.sis"}}) {
      byte[][] data = new byte[names.length][];
      Arrays.fill(data, new byte[] {1});
      expectRejected(zip("bad-" + temporary.getRoot().list().length + ".zip", names, data));
      assertNoStage();
    }
    assertFalse(new File(temporary.getRoot().getParentFile(), "escape.n-gage").exists());
  }

  @Test public void refusesTruncatedAndCrcCorruptedArchives() throws Exception {
    File original = zip("valid.zip", new String[] {"game.n-gage"}, new byte[][] {{4, 5, 6}});
    byte[] bytes = Files.readAllBytes(original.toPath());
    expectRejected(raw("truncated.zip", Arrays.copyOf(bytes, bytes.length - 25)));
    // Stored entry payload begins after the local header + name. Keep its recorded CRC unchanged.
    int nameLength = (bytes[26] & 255) | ((bytes[27] & 255) << 8);
    int extraLength = (bytes[28] & 255) | ((bytes[29] & 255) << 8);
    bytes[30 + nameLength + extraLength] ^= 1;
    expectRejected(raw("corrupt.zip", bytes));
    assertNoStage();
  }

  @Test public void acceptsSisLargerThanFormer256MiBLimit() throws Exception {
    File source = temporary.newFile("large.sis");
    try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(source, "rw")) {
      file.setLength(1024L * 1024L * 1024L + 1);
    }
    try (InstallPackagePolicy.Plan plan = prepare(source)) {
      assertEquals(InstallPackagePolicy.Kind.SIS, plan.kind);
      assertEquals(source.length(), plan.payload.length());
    }
  }

  @Test public void acceptsLargeRawNgagePackagesWithoutAByteCap() throws Exception {
    expectRejected(raw("empty.n-gage", new byte[0]));
    File oversized = temporary.newFile("large.n-gage");
    try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(oversized, "rw")) {
      file.setLength(InstallPackagePolicy.MAX_ENTRY_BYTES + 1);
    }
    try (InstallPackagePolicy.Plan plan = prepare(oversized)) {
      assertEquals(InstallPackagePolicy.Kind.NGAGE2, plan.kind);
      assertEquals(oversized.length(), plan.payload.length());
    }
  }

  @Test public void refusesOversizedZipMetadataWithoutExpandingIt() throws Exception {
    File original = zip("small.zip", new String[] {"game.n-gage"}, new byte[][] {{1}});
    byte[] bytes = Files.readAllBytes(original.toPath());
    for (int i = 0; i + 46 < bytes.length; i++) {
      if (bytes[i] != 'P' || bytes[i + 1] != 'K' || bytes[i + 2] != 1 || bytes[i + 3] != 2)
        continue;
      long size = InstallPackagePolicy.MAX_ENTRY_BYTES + 1;
      for (int j = 0; j < 4; j++) bytes[i + 24 + j] = (byte) (size >>> (j * 8));
      break;
    }
    expectRejected(raw("oversized.zip", bytes));
    assertNoStage();
  }

  @Test public void refusesDeepAndControlCharacterPaths() throws Exception {
    StringBuilder deep = new StringBuilder();
    for (int i = 0; i < 66; i++) deep.append("a/");
    for (String name : new String[] {deep + "game.sis", "a/evil\nname.n-gage"}) {
      expectRejected(zip("path-" + temporary.getRoot().list().length + ".zip",
          new String[] {name}, new byte[][] {{1}}));
      assertNoStage();
    }
  }

  @Test public void refusesExcessiveEntryCountBeforeExtraction() throws Exception {
    File archive = temporary.newFile("entries.zip");
    try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
      for (int i = 0; i <= InstallPackagePolicy.MAX_ARCHIVE_ENTRIES; i++) {
        output.putNextEntry(new ZipEntry("empty-" + i));
        output.closeEntry();
      }
    }
    expectRejected(archive);
    assertNoStage();
  }

  @Test public void preservesExistingImportIncludingDifferentCase() throws Exception {
    File drive = temporary.newFolder("drive");
    File existingDirectory = new File(drive, "N-Gage");
    assertTrue(existingDirectory.mkdir());
    File existing = new File(existingDirectory, "GAME.N-GAGE");
    Files.write(existing.toPath(), new byte[] {7});
    File source = raw("game.n-gage", new byte[] {8});
    try {
      InstallPackagePolicy.importNgage2(source, drive);
      fail("Replaced an existing pending import");
    } catch (IOException expected) { }
    assertArrayEquals(new byte[] {7}, Files.readAllBytes(existing.toPath()));
    assertEquals(1, existingDirectory.list().length);
    assertFalse(new File(drive, "n-gage").exists());
  }

  @Test public void refusesDirectorySymlinkAndImportEscapingDrive() throws Exception {
    Path outside = temporary.newFolder("outside").toPath();
    File root = temporary.newFolder("card-with-link");
    Files.createSymbolicLink(new File(root, "system").toPath(), outside);
    expectRejected(root);
    File drive = temporary.newFolder("unsafe-drive");
    Files.createSymbolicLink(new File(drive, "n-gage").toPath(), outside);
    try {
      InstallPackagePolicy.importNgage2(raw("test.n-gage", new byte[] {1}), drive);
      fail("Published outside drive");
    } catch (IOException expected) { }
    assertEquals(0, outside.toFile().list().length);
  }

  @Test public void pendingImportsAreAtomicAndCarryNoTemporaryFilename() throws Exception {
    File drive = temporary.newFolder("drive-ok");
    File result = InstallPackagePolicy.importNgage2(raw("title.n-gage", new byte[] {1, 3}), drive);
    assertEquals("title.n-gage", result.getName());
    assertEquals(1, result.getParentFile().list().length);
    assertArrayEquals(new byte[] {1, 3}, Files.readAllBytes(result.toPath()));
  }

  private InstallPackagePolicy.Plan prepare(File source) throws IOException {
    return InstallPackagePolicy.prepare(source, temporary.getRoot(), null);
  }

  private void expectRejected(File source) throws Exception {
    try (InstallPackagePolicy.Plan ignored = prepare(source)) {
      fail("Accepted invalid source: " + source);
    } catch (IOException expected) { }
  }

  private void assertNoStage() {
    for (String name : temporary.getRoot().list())
      assertFalse("Leaked temporary extraction: " + name, name.startsWith(".eka-install-"));
  }

  private File raw(String name, byte[] bytes) throws IOException {
    File file = new File(temporary.getRoot(), name);
    Files.write(file.toPath(), bytes);
    return file;
  }

  private File zip(String name, String[] names, byte[][] contents) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream output = new ZipOutputStream(bytes)) {
      for (int i = 0; i < names.length; i++) {
        ZipEntry entry = new ZipEntry(names[i]);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(contents[i].length);
        CRC32 crc = new CRC32();
        crc.update(contents[i]);
        entry.setCrc(crc.getValue());
        output.putNextEntry(entry);
        output.write(contents[i]);
        output.closeEntry();
      }
    }
    return raw(name, bytes.toByteArray());
  }
}
