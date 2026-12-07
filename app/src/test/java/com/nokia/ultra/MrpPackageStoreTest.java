package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class MrpPackageStoreTest {
  @Rule public TemporaryFolder temporary = new TemporaryFolder();

  @Test public void importsOriginalBytesAndPersistsHeaderAndProvenance() throws Exception {
    byte[] bytes = mrp("像素游戏", 0xfedcba98L, 37);
    MrpPackageStore store = store();
    MrpPackageStore.Entry entry = store.importPackage(stream(bytes), "原包.MRP", "content://picker/42");
    assertEquals("像素游戏", entry.title);
    assertEquals(0xfedcba98L, entry.uid);
    assertEquals(37, entry.version);
    assertEquals("测试厂商", entry.metadata.vendor);
    assertEquals("原包.MRP", entry.sourceName);
    assertEquals("content://picker/42", entry.source);
    assertArrayEquals(bytes, Files.readAllBytes(entry.file.toPath()));
    assertEquals(bytes.length, entry.size);
    assertTrue(entry.installedAt > 0);
    MrpPackageStore.Entry reopened = store().list().get(0);
    assertEquals(entry.id, reopened.id);
    assertEquals(entry.sha256, reopened.sha256);
    assertEquals(entry.source, reopened.source);
    assertEquals(entry.file, reopened.file);
    assertEquals(2, entry.file.getParentFile().list().length);
  }

  @Test public void validatesRealHeaderRatherThanExtension() throws Exception {
    MrpPackageStore store = store();
    rejected(() -> store.importPackage(stream(new byte[400]), "fake.mrp"));
    MrpPackageStore.Entry valid = store.importPackage(stream(mrp("Valid", 0, 1)), "download.bin");
    assertEquals("Valid", valid.title);
  }

  @Test public void rejectsTruncatedMagicWrongLengthsAndUnsignedOverflow() throws Exception {
    for (int size : new int[] {0, 3, 100, MrpPackageStore.HEADER_BYTES - 1}) {
      rejected(() -> store().importPackage(stream(new byte[size]), "short.mrp"));
    }
    for (int field : new int[] {0, 4, 8, 12}) {
      byte[] bytes = mrp("Bad", 0, 1);
      if (field == 0) bytes[0] = 'X'; else put(bytes, field, 0xffffffffL);
      rejected(() -> store().importPackage(stream(bytes), "bad.mrp"));
    }
    byte[] trailing = Arrays.copyOf(mrp("Trailing", 0, 1), 600);
    rejected(() -> store().importPackage(stream(trailing), "trailing.mrp"));
    assertTrue(store().list().isEmpty());
    assertNoStage();
  }

  @Test public void boundAppliesToCopiedStreamNotOnlyHeaderClaim() throws Exception {
    MrpPackageStore bounded = new MrpPackageStore(temporary.getRoot(), 512);
    byte[] exact = mrp("Exact", 0, 1);
    assertEquals(512, bounded.importPackage(stream(exact), "exact.mrp").size);
    byte[] oversized = Arrays.copyOf(exact, 513);
    put(oversized, 8, oversized.length);
    rejected(() -> bounded.importPackage(stream(oversized), "large.mrp"));
    assertEquals(1, bounded.list().size());
    assertNoStage();
  }

  @Test public void failureBeforeCommitLeavesNoPartialEntryAndCallerOwnsStream() throws Exception {
    MrpPackageStore store = store();
    final boolean[] closed = {false};
    InputStream broken = new InputStream() {
      int count;
      @Override public int read() throws IOException { if (++count == 30) throw new IOException("source disconnected"); return 1; }
      @Override public void close() { closed[0] = true; }
    };
    rejected(() -> store.importPackage(broken, "broken.mrp"));
    assertFalse(closed[0]);
    assertTrue(store.list().isEmpty());
    assertNoStage();
  }

  @Test public void rejectsTraversalSourceNamesAndIds() throws Exception {
    for (String name : new String[] {null, "", "../outside.mrp", "/abs.mrp", "C:\\escape.mrp",
        "a/b.mrp", "a\\b.mrp", "..", ".", "line\n.mrp", "zero\0.mrp"})
      rejected(() -> store().importPackage(stream(mrp("Test", 0, 1)), name));
    MrpPackageStore store = store();
    for (String id : new String[] {null, "", "..", "../saves", "/tmp", "fake", "a/b"}) {
      rejected(() -> store.find(id));
      rejected(() -> store.remove(id));
      rejected(() -> store.saveRoot(id));
      rejected(() -> store.replacePackage(id, stream(mrp("T", 0, 1)), "test.mrp"));
    }
    assertTrue(store.list().isEmpty());
  }

  @Test public void defaultImportNeverOverwritesByNameUidOrContent() throws Exception {
    MrpPackageStore store = store();
    byte[] original = mrp("Original", 12, 1);
    MrpPackageStore.Entry entry = store.importPackage(stream(original), "one.mrp");
    conflict(entry.id, () -> store.importPackage(stream(original), "different.mrp"));
    conflict(entry.id, () -> store.importPackage(stream(mrp("Other", 12, 2)), "other.mrp"));
    conflict(entry.id, () -> store.importPackage(stream(mrp("Different", 13, 1)), "ONE.MRP"));
    assertEquals(1, store.list().size());
    assertArrayEquals(original, Files.readAllBytes(entry.file.toPath()));
    assertNoStage();
  }

  @Test public void uidZeroDoesNotMergeIndependentLegacyPackages() throws Exception {
    MrpPackageStore store = store();
    MrpPackageStore.Entry first = store.importPackage(stream(mrp("First", 0, 1)), "one.mrp");
    MrpPackageStore.Entry second = store.importPackage(stream(mrp("Second", 0, 1)), "two.mrp");
    assertNotEquals(first.id, second.id);
    assertEquals(2, store.list().size());
    MrpPackageStore.Entry sameTitle = store.importPackage(stream(mrp("First", 0, 2)), "three.mrp");
    List<MrpPackageStore.Entry> sorted = store.list();
    assertEquals("First", sorted.get(0).title);
    assertEquals("First", sorted.get(1).title);
    assertEquals(second.id, sorted.get(2).id);
    assertTrue(sorted.get(0).id.compareTo(sorted.get(1).id) < 0);
    assertTrue(sorted.get(0).id.equals(first.id) || sorted.get(0).id.equals(sameTitle.id));
  }

  @Test public void explicitReplaceKeepsIdentityAndSaveAndChangesOriginalBytes() throws Exception {
    MrpPackageStore store = store();
    MrpPackageStore.Entry previous = store.importPackage(stream(mrp("First", 42, 1)), "old.mrp");
    File save = store.saveRoot(previous.id);
    File progress = new File(save, "save.dat");
    Files.write(progress.toPath(), new byte[] {1, 2, 3});
    byte[] updated = mrp("Update", 42, 2);
    MrpPackageStore.Entry replacement = store.replacePackage(previous.id, stream(updated), "new.mrp", "picker:new");
    assertEquals(previous.id, replacement.id);
    assertEquals("Update", replacement.title);
    assertEquals(2, replacement.version);
    assertEquals("picker:new", store().find(previous.id).source);
    assertArrayEquals(updated, Files.readAllBytes(replacement.file.toPath()));
    assertFalse(previous.file.exists());
    assertEquals(save, store.saveRoot(previous.id));
    assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(progress.toPath()));
    assertEquals(1, store.list().size());
    assertNoStage();
  }

  @Test public void failedReplacementAndForeignConflictRetainOldPackageAndSaves() throws Exception {
    MrpPackageStore store = store();
    byte[] original = mrp("Original", 15, 1);
    MrpPackageStore.Entry one = store.importPackage(stream(original), "one.mrp");
    MrpPackageStore.Entry foreign = store.importPackage(stream(mrp("Foreign", 16, 1)), "two.mrp");
    File save = new File(store.saveRoot(one.id), "state");
    Files.write(save.toPath(), new byte[] {9});
    rejected(() -> store.replacePackage(one.id, stream(new byte[300]), "one.mrp"));
    conflict(foreign.id, () -> store.replacePackage(one.id, stream(mrp("Conflict", 16, 2)), "three.mrp"));
    assertArrayEquals(original, Files.readAllBytes(store.find(one.id).file.toPath()));
    assertTrue(save.isFile());
    assertEquals(2, store.list().size());
  }

  @Test public void removesOnlyChosenPackageAndItsIsolatedSave() throws Exception {
    MrpPackageStore store = store();
    MrpPackageStore.Entry one = store.importPackage(stream(mrp("One", 1, 1)), "one.mrp");
    MrpPackageStore.Entry two = store.importPackage(stream(mrp("Two", 2, 1)), "two.mrp");
    File saveOne = store.saveRoot(one.id), saveTwo = store.saveRoot(two.id);
    File nested = new File(saveOne, "nested"); assertTrue(nested.mkdir());
    Files.write(new File(nested, "progress").toPath(), new byte[] {1});
    Files.write(new File(saveTwo, "progress").toPath(), new byte[] {2});
    assertFalse(store.fileRoot().equals(store.saveRoot()));
    assertFalse(one.file.getCanonicalPath().startsWith(saveOne.getCanonicalPath() + File.separator));
    store.remove(one.id);
    assertFalse(one.file.exists()); assertFalse(saveOne.exists());
    assertTrue(two.file.isFile()); assertTrue(saveTwo.isDirectory());
    assertEquals(two.id, store.list().get(0).id);
    rejected(() -> store.remove(one.id));
  }

  @Test public void symlinksInPackageSaveOrMetadataNeverEscapePrivateRoots() throws Exception {
    MrpPackageStore store = store();
    MrpPackageStore.Entry entry = store.importPackage(stream(mrp("One", 1, 1)), "one.mrp");
    File external = temporary.newFolder("external");
    File keep = new File(external, "keep"); Files.write(keep.toPath(), new byte[] {7});
    File link = new File(store.saveRoot(entry.id), "escape");
    Files.createSymbolicLink(link.toPath(), external.toPath());
    rejected(() -> store.remove(entry.id));
    assertTrue(entry.file.isFile()); assertTrue(keep.isFile());
    Files.delete(link.toPath());
    File index = new File(entry.file.getParentFile(), "entry.properties");
    Files.delete(index.toPath()); Files.createSymbolicLink(index.toPath(), keep.toPath());
    rejected(() -> store.list());
    assertTrue(keep.isFile());
  }

  @Test public void maliciousIndexCannotSelectForeignPackageOrSavePath() throws Exception {
    MrpPackageStore store = store();
    MrpPackageStore.Entry one = store.importPackage(stream(mrp("One", 1, 1)), "one.mrp");
    MrpPackageStore.Entry two = store.importPackage(stream(mrp("Two", 2, 1)), "two.mrp");
    File manifest = new File(one.file.getParentFile(), "entry.properties");
    Properties properties = new Properties();
    try (InputStream input = Files.newInputStream(manifest.toPath())) { properties.load(input); }
    properties.setProperty("payload", "../" + two.id + "/" + two.file.getName());
    try (java.io.OutputStream output = Files.newOutputStream(manifest.toPath())) { properties.store(output, "tampered"); }
    rejected(() -> store.find(one.id));
    assertTrue(two.file.isFile());
  }

  @Test public void metadataFallbackAndBoundaryStringsRemainUsable() throws Exception {
    byte[] bytes = mrp("", 0, 0);
    MrpPackageStore.Entry entry = store().importPackage(stream(bytes), "fallback.mrp");
    assertEquals("fallback.mrp", entry.title);
    assertEquals("sample.mrp", entry.metadata.internalName);
    byte[] title = "ABCDEFGHIJKLMNOPQRSTUV".getBytes("US-ASCII");
    System.arraycopy(title, 0, bytes, 28, title.length);
    bytes[50] = 'X'; bytes[51] = 'X';
    File file = temporary.newFile("metadata.bin"); Files.write(file.toPath(), bytes);
    assertEquals("ABCDEFGHIJKLMNOPQRSTUV", MrpPackageStore.readMetadata(file).title);
  }

  @Test public void validatesRealIndexRecordAndOpaqueIndexoffsetWord() throws Exception {
    byte[] bytes = mrp("Index", 0, 1);
    // 4-byte name count + 16-byte name + 12-byte trailer exactly reaches dataStart=272.
    // The third trailer word is indexoffset, not another absolute data pointer.
    put(bytes, 268, 0xffffffffL);
    MrpPackageStore.Entry entry = store().importPackage(stream(bytes), "index.mrp");
    assertArrayEquals(bytes, Files.readAllBytes(entry.file.toPath()));
  }

  @Test public void rejectsInvalidIndexNamesTruncatedRecordsAndPayloadBounds() throws Exception {
    for (long nameLength : new long[] {0, 17, 513, 0xffffffffL}) {
      byte[] bytes = mrp("Index", 0, 1); put(bytes, 240, nameLength);
      rejected(() -> store().importPackage(stream(bytes), "name.mrp"));
    }
    for (long offset : new long[] {0, 240, 271, 513, 0xffffffffL}) {
      byte[] bytes = mrp("Index", 0, 1); put(bytes, 260, offset);
      rejected(() -> store().importPackage(stream(bytes), "offset.mrp"));
    }
    for (long length : new long[] {241, 512, 0xffffffffL}) {
      byte[] bytes = mrp("Index", 0, 1); put(bytes, 264, length);
      rejected(() -> store().importPackage(stream(bytes), "length.mrp"));
    }
    byte[] truncated = mrp("Index", 0, 1); put(truncated, 4, 271 - 8);
    rejected(() -> store().importPackage(stream(truncated), "truncated.mrp"));
    byte[] partial = mrp("Index", 0, 1); put(partial, 4, 273 - 8);
    rejected(() -> store().importPackage(stream(partial), "partial.mrp"));
    assertTrue(store().list().isEmpty()); assertNoStage();
  }

  @Test public void acceptsMaximumNameAndExactEndEmptyPayloadButBoundsEntryCount() throws Exception {
    byte[] named = indexed(1, 512);
    MrpPackageStore.Entry entry = store().importPackage(stream(named), "long-name.mrp");
    assertEquals(named.length, entry.size);
    byte[] exact = indexed(MrpPackageStore.MAX_INDEX_ENTRIES, 1);
    assertEquals(exact.length, store().importPackage(stream(exact), "many.mrp").size);
    byte[] tooMany = indexed(MrpPackageStore.MAX_INDEX_ENTRIES + 1, 1);
    rejected(() -> store().importPackage(stream(tooMany), "too-many.mrp"));
    assertEquals(2, store().list().size()); assertNoStage();
  }

  private static byte[] indexed(int entries, int nameLength) {
    int start = 240 + entries * (nameLength + 16);
    byte[] bytes = new byte[start];
    bytes[0] = 'M'; bytes[1] = 'R'; bytes[2] = 'P'; bytes[3] = 'G';
    put(bytes, 4, start - 8); put(bytes, 8, start); put(bytes, 12, 240);
    int position = 240;
    for (int i = 0; i < entries; i++) {
      put(bytes, position, nameLength);
      Arrays.fill(bytes, position + 4, position + 4 + nameLength, (byte) 'a');
      put(bytes, position + 4 + nameLength, start);
      put(bytes, position + 8 + nameLength, 0);
      position += nameLength + 16;
    }
    return bytes;
  }

  private static void conflict(String expectedId, Action action) throws Exception {
    try { action.run(); fail("Expected ConflictException"); }
    catch (MrpPackageStore.ConflictException expected) {
      assertEquals(expectedId, expected.existingId); assertNotNull(expected.getMessage());
    }
  }
  private MrpPackageStore store() throws IOException { return new MrpPackageStore(temporary.getRoot()); }
  private static ByteArrayInputStream stream(byte[] bytes) { return new ByteArrayInputStream(bytes); }
  private void assertNoStage() { assertEquals(0, new File(temporary.getRoot(), "mrp/.staging").list().length); }
  private static void rejected(Action action) throws Exception {
    try { action.run(); fail("Expected IOException"); } catch (IOException expected) { assertNotNull(expected.getMessage()); }
  }
  private interface Action { void run() throws Exception; }
  private static byte[] mrp(String title, long uid, long version) throws Exception {
    byte[] bytes = new byte[512];
    bytes[0] = 'M'; bytes[1] = 'R'; bytes[2] = 'P'; bytes[3] = 'G';
    put(bytes, 4, 272 - 8); put(bytes, 8, bytes.length); put(bytes, 12, 240);
    text(bytes, 16, "sample.mrp"); text(bytes, 28, title);
    put(bytes, 68, uid); put(bytes, 72, version);
    text(bytes, 88, "测试厂商"); text(bytes, 128, "Description");
    put(bytes, 240, 16); text(bytes, 244, "main-program.ext");
    put(bytes, 260, 272); put(bytes, 264, bytes.length - 272); put(bytes, 268, 0);
    return bytes;
  }
  private static void put(byte[] bytes, int offset, long value) {
    for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (8 * i));
  }
  private static void text(byte[] bytes, int offset, String text) {
    byte[] encoded = text.getBytes(Charset.forName("GB18030"));
    System.arraycopy(encoded, 0, bytes, offset, encoded.length);
  }
}
