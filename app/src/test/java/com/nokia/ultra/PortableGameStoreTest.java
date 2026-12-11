package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class PortableGameStoreTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void importsRawConsoleRomAndMapsSystemsIncludingBinAsMd() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    PortableGameStore.Entry nes = store.importPackage(new ByteArrayInputStream(new byte[] {1,2,3}), "任天堂.NES");
    PortableGameStore.Entry md = store.importPackage(new ByteArrayInputStream(new byte[] {4,5}), "cart.BIN");
    assertEquals("FC", nes.system); assertEquals("任天堂", nes.title);
    assertEquals("MD", md.system); assertTrue(nes.rom.isFile()); assertNull(nes.packageFile);
    assertEquals(2, store.list().size());
    assertEquals(nes.id, store.list().get(1).id);
    assertEquals(nes.id, store.importPackage(new ByteArrayInputStream(new byte[] {1,2,3}), "copy.nes").id);
  }

  @Test public void importsOnlyUniqueSupportedRomFromConsoleZip() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    byte[] rom = {9,8,7,6}; byte[] archive = zip(new String[]{"folder/game.gba", "readme.txt"}, new byte[][]{rom, new byte[]{1}});
    PortableGameStore.Entry entry = store.importPackage(new ByteArrayInputStream(archive), "download.zip");
    assertEquals("GBA", entry.system); assertEquals("game", entry.title);
    assertArrayEquals(rom, Files.readAllBytes(entry.rom.toPath()));
  }

  @Test public void importsFdsDiskImagesRawAndFromZipAsFc() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    byte[] raw = {70, 68, 83, 26, 1};
    PortableGameStore.Entry first = store.importPackage(new ByteArrayInputStream(raw), "disk.fds");
    assertEquals("FC", first.system); assertEquals("rom.fds", first.rom.getName());
    assertArrayEquals(raw, Files.readAllBytes(first.rom.toPath()));
    assertEquals(first.id, store.importPackage(new ByteArrayInputStream(zip(new String[] {"folder/disk.fds"}, new byte[][] {raw})), "disk.zip").id);
    assertEquals("FC", store.list().get(0).system);
  }

  @Test public void explicitlyRejectsMultipleRomCandidatesAndZipTraversal() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    rejected(() -> store.importPackage(new ByteArrayInputStream(zip(
        new String[]{"one.nes", "two.sfc"}, new byte[][]{{1},{2}})), "many.zip"));
    rejected(() -> store.importPackage(new ByteArrayInputStream(zip(
        new String[]{"../outside.nes"}, new byte[][]{{1}})), "escape.zip"));
    assertTrue(store.list().isEmpty());
    assertEquals(0, new File(temporary.getRoot(), "portable-games/console/.staging").list().length);
  }

  @Test public void keepsKoreanWieZipBytesUnpackedAndValidatesStructure() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.KOREAN);
    byte[] archive = zip(new String[]{"META-INF/manifest", "game/main.wie"}, new byte[][]{{1,2}, {3,4,5}});
    PortableGameStore.Entry entry = store.importPackage(new ByteArrayInputStream(archive), "한국게임.zip");
    assertEquals("WIE", entry.system); assertEquals("한국게임", entry.title);
    assertNull(entry.rom); assertArrayEquals(archive, Files.readAllBytes(entry.packageFile.toPath()));
    rejected(() -> store.importPackage(new ByteArrayInputStream(new byte[]{'P','K',3,4,0}), "broken.zip"));
    rejected(() -> store.importPackage(new ByteArrayInputStream(archive), "not-zip.bin"));
    assertEquals(1, store.list().size());
  }

  @Test public void keepsSaveDirectoriesSeparateAndDeletesOnlyOnExplicitRemove() throws Exception {
    PortableGameStore store = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    PortableGameStore.Entry a = store.importPackage(new ByteArrayInputStream(new byte[]{1}), "a.gb");
    PortableGameStore.Entry b = store.importPackage(new ByteArrayInputStream(new byte[]{2}), "b.gb");
    File saveA = store.saveDirectory(a.id), saveB = store.saveDirectory(b.id);
    File state = new File(saveA, "state.sav"); Files.write(state.toPath(), new byte[]{7,8});
    store.list(); assertTrue(state.isFile());
    store.remove(a.id);
    assertFalse(a.rom.exists()); assertFalse(saveA.exists());
    assertTrue(b.rom.exists()); assertTrue(saveB.isDirectory());
    assertEquals(1, store.list().size());
  }

  @Test public void rejectsUnsupportedExtensionsAndInvalidCategory() throws Exception {
    try { new PortableGameStore(temporary.getRoot(), "other"); fail("Expected IllegalArgumentException"); }
    catch (IllegalArgumentException expected) { }
    PortableGameStore console = new PortableGameStore(temporary.getRoot(), PortableGameStore.CONSOLE);
    rejected(() -> console.importPackage(new ByteArrayInputStream(new byte[]{1}), "game.iso"));
    rejected(() -> console.importPackage(new ByteArrayInputStream(new byte[]{1}), "../escape.nes"));
    assertTrue(console.list().isEmpty());
  }

  private static byte[] zip(String[] names, byte[][] payloads) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(bytes)) {
      for (int i=0;i<names.length;i++) { out.putNextEntry(new ZipEntry(names[i])); out.write(payloads[i]); out.closeEntry(); }
    }
    return bytes.toByteArray();
  }
  private static void rejected(Action action) throws Exception {
    try { action.run(); fail("Expected IOException"); } catch (IOException expected) { }
  }
  private interface Action { void run() throws Exception; }
}
