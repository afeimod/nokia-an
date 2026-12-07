package com.nokia.ultra;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class MrpResourceImporterTest {
  @Test public void rejectsMissingOrNonDirectorySelection() throws Exception {
    RecordingSink sink = new RecordingSink();
    assertIo("请选择 mythroad 资源文件夹。", () -> MrpResourceImporter.copy(null, sink));
    Node file = file("mythroad", "data");
    assertIo("请选择 mythroad 资源文件夹。", () -> MrpResourceImporter.copy(file, sink));
    assertEquals(0, file.opens);
    assertTrue(sink.attempted.isEmpty());
  }

  @Test public void directMythroadSelectionIsCaseInsensitiveAndDoesNotRediscover() throws Exception {
    Node leaf = file("data.bin", "payload");
    Node nested = dir("mythroad", leaf);
    Node selected = dir("MyThRoAd", nested);
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, sink);
    assertEquals("MyThRoAd", result.sourceName);
    assertEquals(Arrays.asList("mythroad/data.bin"), sink.attempted);
    assertEquals(1, selected.childReads);
    assertEquals(2, result.visited);
  }

  @Test public void parentFindsImmediateDirectoryIgnoringCaseAndSkipsSiblings() throws Exception {
    Node sibling = file("outside.bin", "outside");
    Node misleadingFile = file("mythroad", "not a directory");
    Node target = dir("MYTHROAD", file("inside.bin", "inside"));
    Node parent = dir("resources", misleadingFile, sibling, target);
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(parent, sink);
    assertEquals("MYTHROAD", result.sourceName);
    assertEquals(Arrays.asList("inside.bin"), sink.attempted);
    assertEquals(1, result.visited);
    assertEquals(0, sibling.opens);
    assertEquals(0, misleadingFile.opens);
    assertEquals(1, parent.childReads);
  }

  @Test public void noImmediateCandidateCopiesSelectedRootWithoutSearchingDescendants() throws Exception {
    Node selected = dir("resources", dir("wrapper", dir("mythroad", file("a", "A"))));
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, sink);
    assertEquals("resources", result.sourceName);
    assertEquals(Arrays.asList("wrapper/mythroad/a"), sink.attempted);
    assertEquals(2, selected.childReads);
    assertEquals(3, result.visited);
  }

  @Test public void fileNamedMythroadDoesNotBecomeDirectoryCandidate() throws Exception {
    Node selected = dir("resources", file("mythroad", "file"));
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, sink);
    assertEquals("resources", result.sourceName);
    assertEquals(Arrays.asList("mythroad"), sink.attempted);
  }

  @Test public void multipleCandidatesFailBeforeReadingOrOpeningEitherTree() throws Exception {
    Node firstFile = file("a", "A");
    Node secondFile = file("b", "B");
    Node first = dir("mythroad", firstFile);
    Node second = dir("MYTHROAD", secondFile);
    RecordingSink sink = new RecordingSink();
    assertIo("存在多个同名 mythroad 文件夹，请直接选择需要的目录。",
        () -> MrpResourceImporter.copy(dir("parent", first, second), sink));
    assertEquals(0, first.childReads);
    assertEquals(0, second.childReads);
    assertEquals(0, firstFile.opens + secondFile.opens);
    assertTrue(sink.attempted.isEmpty());
  }

  @Test public void recursivePathsBytesCountersAndSummaryPreserveSourceNames() throws Exception {
    Node first = file("Root.BIN", "根文件");
    Node second = file("save.dat", "save");
    Node selected = dir("mythroad", first, dir("Save Data", dir("Empty"), second));
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, sink);
    assertEquals(Arrays.asList("Root.BIN", "Save Data/save.dat"), sink.attempted);
    assertArrayEquals("根文件".getBytes(StandardCharsets.UTF_8), sink.committed.get("Root.BIN"));
    assertArrayEquals("save".getBytes(StandardCharsets.UTF_8), sink.committed.get("Save Data/save.dat"));
    assertEquals(2, result.imported);
    assertEquals(0, result.retained);
    assertEquals(4, result.visited);
    assertEquals("导入 2 个文件，保留已有 0 个文件。", result.summary());
    assertEquals(1, first.stream.closes);
    assertEquals(1, second.stream.closes);
  }

  @Test public void falseSinkResultCountsRetainedAndClosesUnreadStream() throws Exception {
    Node retained = file("save.dat", "keep old save");
    Node imported = file("data.dat", "new data");
    MrpResourceImporter.Result result = MrpResourceImporter.copy(dir("mythroad", retained, imported),
        (path, input) -> {
          if (path.equals("save.dat")) return false;
          input.readAllBytes();
          return true;
        });
    assertEquals(1, result.imported);
    assertEquals(1, result.retained);
    assertEquals(2, result.visited);
    assertEquals(0, retained.stream.reads);
    assertEquals(1, retained.stream.closes);
    assertEquals(1, imported.stream.closes);
    assertEquals("导入 1 个文件，保留已有 1 个文件。", result.summary());
  }

  @Test public void unsafeFileAndDirectoryNamesFailBeforeTheirContentsAreRead() throws Exception {
    String[] unsafe = {null, "", ".", "..", "../escape", "a/b", "a\\b", "C:drive"};
    for (String name : unsafe) {
      for (boolean directory : new boolean[] {false, true}) {
        Node child = directory ? dir(name, file("hidden", "x")) : file(name, "x");
        RecordingSink sink = new RecordingSink();
        assertIo("资源目录包含无效文件名。", () -> MrpResourceImporter.copy(dir("mythroad", child), sink));
        assertEquals("name=" + name, 0, child.opens + child.childReads);
        assertTrue(sink.attempted.isEmpty());
      }
    }
  }

  @Test public void controlCharactersAreRejectedInFilesAndDirectories() throws Exception {
    String[] names = {"a\u0000b", "a\nb", "a\tb", "a\rb", "a\u007fb", "a\u0085b"};
    for (String name : names) {
      for (boolean directory : new boolean[] {false, true}) {
        Node child = directory ? dir(name) : file(name, "x");
        RecordingSink sink = new RecordingSink();
        assertIo("资源文件名包含控制字符。", () -> MrpResourceImporter.copy(dir("mythroad", child), sink));
        assertEquals(0, child.opens + child.childReads);
        assertTrue(sink.attempted.isEmpty());
      }
    }
  }

  @Test public void unicodeSpacesAndNonTraversalDotsAreAccepted() throws Exception {
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.copy(dir("mythroad", dir("中文 resources", file(".save..dat", "x")),
        file(" two words ", "y")), sink);
    assertEquals(Arrays.asList("中文 resources/.save..dat", " two words "), sink.attempted);
  }

  @Test public void depth32AcceptsFileAndDepth33StopsBeforeReadingDirectory() throws Exception {
    Node leaf = file("leaf", "x");
    RecordingSink accepted = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(chain(32, leaf), accepted);
    assertEquals(33, result.visited);
    assertEquals(1, result.imported);
    assertEquals(1, leaf.stream.closes);
    assertEquals(32, accepted.attempted.get(0).chars().filter(c -> c == '/').count());

    Node deepest = dir("deepest", file("unreachable", "x"));
    Node root = chain(32, deepest);
    RecordingSink rejected = new RecordingSink();
    assertIo("资源目录层级超过 32 层。", () -> MrpResourceImporter.copy(root, rejected));
    assertEquals(0, deepest.childReads);
    assertTrue(rejected.attempted.isEmpty());
  }

  @Test public void cyclicDirectoryTerminatesAtDepthLimit() throws Exception {
    Node cycle = dir("loop");
    cycle.children.add(cycle);
    assertIo("资源目录层级超过 32 层。", () -> MrpResourceImporter.copy(dir("mythroad", cycle), new RecordingSink()));
    assertEquals(32, cycle.childReads);
  }

  @Test public void exactly8192ImportedFilesAreAllowedAndNextFileIsNotOpened() throws Exception {
    Node selected = files(8192);
    RecordingSink sink = new RecordingSink();
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, sink);
    assertEquals(8192, result.imported);
    assertEquals(8192, result.visited);
    Node extra = file("extra", "x");
    selected.children.add(extra);
    RecordingSink second = new RecordingSink();
    assertIo("资源文件超过 8192 个。", () -> MrpResourceImporter.copy(selected, second));
    assertEquals(8192, second.committed.size());
    assertEquals(0, extra.opens);
  }

  @Test public void retainedAndImportedFilesShareThe8192FileLimit() throws Exception {
    for (boolean mixed : new boolean[] {false, true}) {
      Node selected = files(8193);
      int[] calls = {0};
      assertIo("资源文件超过 8192 个。", () -> MrpResourceImporter.copy(selected, (path, input) -> {
        calls[0]++;
        return mixed && calls[0] % 2 == 0;
      }));
      assertEquals(8192, calls[0]);
      assertEquals(0, selected.children.get(8192).opens);
      for (int i = 0; i < 8192; i++) assertEquals(1, selected.children.get(i).stream.closes);
    }
  }

  @Test public void exactly8192RetainedFilesReturnAccurateCounts() throws Exception {
    MrpResourceImporter.Result result = MrpResourceImporter.copy(files(8192), (path, input) -> false);
    assertEquals(0, result.imported);
    assertEquals(8192, result.retained);
    assertEquals(8192, result.visited);
  }

  @Test public void directoryEntryLimitAllows32768AndRejects32769BeforeTraversal() throws Exception {
    Node selected = dir("mythroad");
    for (int i = 0; i < 32768; i++) selected.children.add(dir("d" + i));
    MrpResourceImporter.Result result = MrpResourceImporter.copy(selected, new RecordingSink());
    assertEquals(32768, result.visited);
    assertEquals(0, result.imported);
    Node sentinel = file("unopened", "x");
    selected.children.add(sentinel);
    int readsBefore = selected.children.get(0).childReads;
    assertIo("资源目录条目过多，请选择具体的 mythroad 目录。",
        () -> MrpResourceImporter.copy(selected, new RecordingSink()));
    assertEquals(readsBefore, selected.children.get(0).childReads);
    assertEquals(0, sentinel.opens);
  }

  @Test public void aggregateNodeLimitCountsDirectoriesAcrossDifferentParents() throws Exception {
    Node first = dir("first");
    Node second = dir("second");
    for (int i = 0; i < 16383; i++) {
      first.children.add(dir("a" + i));
      second.children.add(dir("b" + i));
    }
    Node selected = dir("mythroad", first, second);
    assertEquals(32768, MrpResourceImporter.copy(selected, new RecordingSink()).visited);
    Node extra = file("extra", "x");
    selected.children.add(extra);
    assertIo("资源目录条目超过上限。", () -> MrpResourceImporter.copy(selected, new RecordingSink()));
    assertEquals(0, extra.opens);
  }

  @Test public void parentDiscoveryAlsoChecksEntryLimitBeforeImporting() throws Exception {
    Node parent = dir("parent");
    Node candidate = dir("mythroad", file("inside", "x"));
    parent.children.add(candidate);
    for (int i = 0; i < 32768; i++) parent.children.add(dir("d" + i));
    assertIo("资源目录条目过多，请选择具体的 mythroad 目录。",
        () -> MrpResourceImporter.copy(parent, new RecordingSink()));
    assertEquals(0, candidate.childReads);
  }

  @Test public void sinkFailureClosesCurrentStreamPreservesCommittedPrefixAndStops() throws Exception {
    Node first = file("first", "A");
    Node failing = file("failing", "B");
    Node later = file("later", "C");
    RecordingSink sink = new RecordingSink();
    sink.failAt = 1;
    assertIo("sink failed", () -> MrpResourceImporter.copy(dir("mythroad", first, failing, later), sink));
    assertEquals(Arrays.asList("first", "failing"), sink.attempted);
    assertEquals(Arrays.asList("first"), new ArrayList<>(sink.committed.keySet()));
    assertEquals(1, first.stream.closes);
    assertEquals(1, failing.stream.closes);
    assertEquals(0, later.opens);
  }

  @Test public void readFailureClosesCurrentStreamAndStopsBeforeLaterFile() throws Exception {
    Node failing = file("bad", "x");
    failing.stream.readFailure = new IOException("read failed");
    Node later = file("later", "y");
    RecordingSink sink = new RecordingSink();
    assertIo("read failed", () -> MrpResourceImporter.copy(dir("mythroad", failing, later), sink));
    assertEquals(1, failing.stream.closes);
    assertEquals(0, later.opens);
    assertTrue(sink.committed.isEmpty());
  }

  @Test public void openFailurePreservesEarlierCommitAndDoesNotCloseUnopenedStream() throws Exception {
    Node first = file("first", "A");
    Node failing = file("bad", "B");
    failing.openFailure = new IOException("open failed");
    Node later = file("later", "C");
    RecordingSink sink = new RecordingSink();
    assertIo("open failed", () -> MrpResourceImporter.copy(dir("mythroad", first, failing, later), sink));
    assertEquals(Arrays.asList("first"), new ArrayList<>(sink.committed.keySet()));
    assertEquals(1, failing.opens);
    assertEquals(0, failing.stream.closes);
    assertEquals(0, later.opens);
  }

  @Test public void nullOpenResultReportsRelativePathWithoutCallingSink() throws Exception {
    Node failing = file("bad", "x");
    failing.nullOpen = true;
    RecordingSink sink = new RecordingSink();
    assertIo("无法打开资源文件：nested/bad",
        () -> MrpResourceImporter.copy(dir("mythroad", dir("nested", failing)), sink));
    assertEquals(1, failing.opens);
    assertTrue(sink.attempted.isEmpty());
  }

  @Test public void closeFailureCanOccurAfterCommitAndPreventsFurtherFiles() throws Exception {
    Node failing = file("committed", "x");
    failing.stream.closeFailure = new IOException("close failed");
    Node later = file("later", "y");
    RecordingSink sink = new RecordingSink();
    assertIo("close failed", () -> MrpResourceImporter.copy(dir("mythroad", failing, later), sink));
    assertTrue(sink.committed.containsKey("committed"));
    assertEquals(1, failing.stream.closes);
    assertEquals(0, later.opens);
  }

  @Test public void closeFailureIsSuppressedBehindPrimarySinkFailure() throws Exception {
    Node failing = file("bad", "x");
    failing.stream.closeFailure = new IOException("close failed");
    IOException failure = assertIo("sink failed", () -> MrpResourceImporter.copy(dir("mythroad", failing),
        (path, input) -> { throw new IOException("sink failed"); }));
    assertEquals(1, failure.getSuppressed().length);
    assertEquals("close failed", failure.getSuppressed()[0].getMessage());
    assertEquals(1, failing.stream.closes);
  }

  @Test public void unreadableDirectoryStopsAfterEarlierCommitWithoutRollback() throws Exception {
    for (boolean returnNull : new boolean[] {false, true}) {
      Node failing = dir("bad");
      if (returnNull) failing.children = null;
      else failing.childrenFailure = new IOException("children failed");
      Node later = file("later", "y");
      RecordingSink sink = new RecordingSink();
      assertIo(returnNull ? "无法读取资源目录。" : "children failed",
          () -> MrpResourceImporter.copy(dir("mythroad", file("first", "x"), failing, later), sink));
      assertEquals(Arrays.asList("first"), new ArrayList<>(sink.committed.keySet()));
      assertEquals(0, later.opens);
    }
  }

  @Test public void unreadableDiscoveryDirectoryFailsBeforeSinkSideEffects() throws Exception {
    Node parent = dir("parent");
    parent.children = null;
    RecordingSink sink = new RecordingSink();
    assertIo("无法读取资源目录。", () -> MrpResourceImporter.copy(parent, sink));
    assertTrue(sink.attempted.isEmpty());
  }

  private static Node chain(int directories, Node leaf) {
    Node current = leaf;
    for (int i = directories - 1; i >= 0; i--) current = dir("d" + i, current);
    return dir("mythroad", current);
  }

  private static Node files(int count) {
    Node root = dir("mythroad");
    for (int i = 0; i < count; i++) root.children.add(file("f" + i, "x"));
    return root;
  }

  private static Node dir(String name, Node... children) {
    Node node = new Node(name, true);
    node.children.addAll(Arrays.asList(children));
    return node;
  }

  private static Node file(String name, String content) {
    Node node = new Node(name, false);
    node.stream = new TrackingInput(content.getBytes(StandardCharsets.UTF_8));
    return node;
  }

  private interface IoAction { void run() throws IOException; }

  private static IOException assertIo(String message, IoAction action) throws Exception {
    try {
      action.run();
      fail("Expected IOException: " + message);
      return null;
    } catch (IOException failure) {
      assertEquals(message, failure.getMessage());
      return failure;
    }
  }

  private static final class Node implements MrpResourceImporter.Node {
    final String name;
    final boolean directory;
    List<Node> children = new ArrayList<>();
    TrackingInput stream;
    IOException childrenFailure;
    IOException openFailure;
    boolean nullOpen;
    int childReads;
    int opens;

    Node(String name, boolean directory) { this.name = name; this.directory = directory; }
    @Override public String name() { return name; }
    @Override public boolean directory() { return directory; }
    @Override public List<MrpResourceImporter.Node> children() throws IOException {
      childReads++;
      if (childrenFailure != null) throw childrenFailure;
      return children == null ? null : new ArrayList<MrpResourceImporter.Node>(children);
    }
    @Override public InputStream open() throws IOException {
      opens++;
      if (openFailure != null) throw openFailure;
      return nullOpen ? null : stream;
    }
  }

  private static final class TrackingInput extends InputStream {
    final ByteArrayInputStream source;
    IOException readFailure;
    IOException closeFailure;
    int reads;
    int closes;

    TrackingInput(byte[] bytes) { source = new ByteArrayInputStream(bytes); }
    @Override public int read() throws IOException {
      reads++;
      if (readFailure != null) throw readFailure;
      return source.read();
    }
    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
      reads++;
      if (readFailure != null) throw readFailure;
      return source.read(bytes, offset, length);
    }
    @Override public void close() throws IOException {
      closes++;
      source.close();
      if (closeFailure != null) throw closeFailure;
    }
  }

  private static final class RecordingSink implements MrpResourceImporter.Sink {
    final List<String> attempted = new ArrayList<>();
    final Map<String, byte[]> committed = new LinkedHashMap<>();
    int failAt = -1;

    @Override public boolean copy(String path, InputStream input) throws IOException {
      int index = attempted.size();
      attempted.add(path);
      if (index == failAt) throw new IOException("sink failed");
      committed.put(path, input.readAllBytes());
      return true;
    }
  }
}
