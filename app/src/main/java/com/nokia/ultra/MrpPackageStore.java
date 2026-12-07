package com.nokia.ultra;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

/**
 * Android-independent, bounded storage of original MRP containers, never extracted executables.
 * The constructor takes an app-private directory; packages and per-app saves remain separate.
 * Methods are synchronized; the host should serialize all access through one store instance.
 * Metadata offsets are independently implemented from the documented reader at:
 * https://github.com/MrsEWE44/mrpbox-android-open/blob/6315fea7cf997ffdef41844656a68f6c50151f7e/
 * app/src/main/java/com/mrpbox/emulator/MrpInfoReader.java (no upstream code copied).
 */
public final class MrpPackageStore {
  public static final long MAX_PACKAGE_BYTES = 64L * 1024 * 1024;
  public static final long MAX_MYTHROAD_FILE_BYTES = 64L * 1024 * 1024;
  public static final long MAX_MYTHROAD_BYTES = 256L * 1024 * 1024;
  public static final int MAX_MYTHROAD_FILES = 8192;
  public static final int HEADER_BYTES = 240;
  public static final int MAX_INDEX_ENTRIES = 30000;
  private static final int MAX_INTERNAL_NAME_BYTES = 512;
  private static final Charset GB18030 = Charset.forName("GB18030");
  private static final Charset UTF8 = Charset.forName("UTF-8");
  private final File root, packages, saves, staging;
  private final long maximumBytes;

  /** Identifies the installed package the host may explicitly offer to replace. */
  public static final class ConflictException extends IOException {
    public final String existingId;
    private ConflictException(String existingId) {
      super("MRP 应用已存在，请明确选择替换");
      this.existingId = existingId;
    }
  }

  public static final class Metadata {
    public final String title, internalName, vendor, description;
    public final long uid, version;
    private Metadata(String title, String internalName, String vendor, String description,
        long uid, long version) {
      this.title = title; this.internalName = internalName; this.vendor = vendor;
      this.description = description; this.uid = uid; this.version = version;
    }
  }

  public static final class Entry {
    public final String id, title, sourceName, source, sha256;
    public final File file;
    public final long size, uid, version, installedAt;
    public final Metadata metadata;
    private Entry(String id, File file, long size, Metadata metadata, Properties record) {
      this.id = id; this.file = file; this.size = size; this.metadata = metadata;
      this.title = metadata.title.isEmpty() ? record.getProperty("sourceName") : metadata.title;
      this.sourceName = record.getProperty("sourceName");
      this.source = record.getProperty("source", sourceName);
      this.sha256 = record.getProperty("sha256");
      this.uid = metadata.uid; this.version = metadata.version;
      this.installedAt = Long.parseLong(record.getProperty("installedAt"));
    }
  }

  public MrpPackageStore(File appPrivateRoot) throws IOException {
    this(appPrivateRoot, MAX_PACKAGE_BYTES);
  }

  // Smaller bounds make overflow behavior testable without allocating a 64 MiB fixture.
  MrpPackageStore(File appPrivateRoot, long maximumBytes) throws IOException {
    if (appPrivateRoot == null || maximumBytes < HEADER_BYTES || maximumBytes > MAX_PACKAGE_BYTES)
      throw new IllegalArgumentException("Invalid private root or MRP size limit");
    root = new File(appPrivateRoot.getCanonicalFile(), "mrp");
    this.maximumBytes = maximumBytes;
    ensureDirectory(root);
    packages = child(root, "packages"); saves = child(root, "saves"); staging = child(root, ".staging");
    ensureDirectory(packages); ensureDirectory(saves); ensureDirectory(staging);
  }

  public synchronized File fileRoot() throws IOException { verifyRoots(); return packages; }
  public synchronized File saveRoot() throws IOException { verifyRoots(); return saves; }

  /** Returns a private save directory only for an installed id, never from a supplied filename. */
  public synchronized File saveRoot(String id) throws IOException {
    find(id);
    File directory = child(saves, checkedId(id));
    ensureDirectory(directory);
    return directory;
  }

  /** The real guest working directory, isolated to this installed application's saves. */
  public synchronized File mythroadRoot(String id) throws IOException {
    File directory = child(saveRoot(id), "mythroad");
    ensureDirectory(directory);
    return directory;
  }

  /**
   * Imports a file relative to mythroad; accepts an optional single mythroad/ prefix.
   * Returns false without reading input when a case-insensitive destination exists.
   * Never overwrites saves. The caller closes input and must stop the guest during import.
   * Rejects absolute/traversal/symlink paths. Limits: 32 levels, 2048 chars, 64 MiB/file,
   * 256 MiB and 8192 files per application's entire mythroad tree (including guest saves).
   */
  public synchronized boolean importMythroadResource(String id, String relativePath,
      InputStream input) throws IOException {
    if (input == null) throw new IllegalArgumentException("input == null");
    if (relativePath == null || relativePath.length() > 2048 || relativePath.isEmpty()
        || relativePath.startsWith("/") || relativePath.startsWith("\\")
        || relativePath.indexOf(':') >= 0 || relativePath.matches("(?s).*[\\p{Cntrl}].*"))
      throw new IOException("mythroad 资源路径无效");
    String normalized = relativePath.replace('\\', '/');
    if (normalized.regionMatches(true, 0, "mythroad/", 0, 9)) normalized = normalized.substring(9);
    String[] parts = normalized.split("/", -1);
    if (parts.length > 32) throw new IOException("mythroad 资源目录过深");
    for (String part : parts) {
      if (part.isEmpty() || part.equals(".") || part.equals("..")
          || part.getBytes(UTF8).length > 255 || part.startsWith(".nokia-mrp-"))
        throw new IOException("mythroad 资源路径无效");
    }
    File directory = mythroadRoot(id);
    long[] usage = new long[2];
    mythroadUsage(directory, 0, usage);
    for (int i = 0; i < parts.length - 1; i++) {
      File next = caseChild(directory, parts[i]);
      ensureDirectory(next); directory = next;
    }
    File destination = caseChild(directory, parts[parts.length - 1]);
    if (destination.exists()) return false;
    if (usage[1] >= MAX_MYTHROAD_FILES) throw new IOException("mythroad 资源文件数超过限制");
    File temporary = File.createTempFile(".nokia-mrp-import-", ".tmp", directory);
    try {
      long size = 0;
      try (FileOutputStream output = new FileOutputStream(temporary)) {
        byte[] buffer = new byte[32768]; int count;
        while ((count = input.read(buffer)) != -1) {
          if (count == 0) {
            int one = input.read(); if (one == -1) break;
            buffer[0] = (byte) one; count = 1;
          }
          size += count;
          if (size > MAX_MYTHROAD_FILE_BYTES || size > MAX_MYTHROAD_BYTES - usage[0])
            throw new IOException("mythroad 资源容量超过限制");
          output.write(buffer, 0, count);
        }
        output.getFD().sync();
      }
      requirePlain(destination);
      if (destination.exists()) return false;
      if (!temporary.renameTo(destination)) throw new IOException("无法保存 mythroad 资源");
      return true;
    } finally { if (temporary.exists() && !temporary.delete()) temporary.deleteOnExit(); }
  }

  private static File caseChild(File directory, String name) throws IOException {
    File[] children = directory.listFiles();
    if (children == null) throw new IOException("无法读取 mythroad 目录");
    for (File existing : children) {
      if (existing.getName().equalsIgnoreCase(name)) { requirePlain(existing); return existing; }
    }
    return child(directory, name);
  }
  private static void mythroadUsage(File file, int depth, long[] usage) throws IOException {
    requirePlain(file);
    if (depth > 32) throw new IOException("mythroad 资源目录过深");
    if (file.isDirectory()) {
      File[] files = file.listFiles();
      if (files == null) throw new IOException("无法读取 mythroad 目录");
      for (File nested : files) mythroadUsage(nested, depth + 1, usage);
    } else {
      if (!file.isFile()) throw new IOException("mythroad 路径不是普通文件");
      usage[0] += file.length(); usage[1]++;
      if (usage[0] > MAX_MYTHROAD_BYTES || usage[1] > MAX_MYTHROAD_FILES)
        throw new IOException("mythroad 资源容量或数量超过限制");
    }
  }

  /** The caller owns and closes input. Import copies its bytes unchanged and refuses conflicts. */
  public synchronized Entry importPackage(InputStream input, String name) throws IOException {
    return install(input, name, name, null);
  }

  /** source is a display-only provenance label (for example a picker URI), never a path to open. */
  public synchronized Entry importPackage(InputStream input, String name, String source)
      throws IOException {
    return install(input, name, source, null);
  }

  /** Explicit replacement keeps the installed id and saves; failure leaves the old package intact. */
  public synchronized Entry replacePackage(String id, InputStream input, String name)
      throws IOException {
    return replacePackage(id, input, name, name);
  }

  public synchronized Entry replacePackage(String id, InputStream input, String name, String source)
      throws IOException {
    find(id);
    return install(input, name, source, checkedId(id));
  }

  public synchronized List<Entry> list() throws IOException {
    verifyRoots();
    File[] directories = packages.listFiles();
    if (directories == null) throw new IOException("无法读取 MRP 安装目录");
    List<Entry> result = new ArrayList<>();
    for (File directory : directories) {
      checkedId(directory.getName());
      requirePlain(directory);
      if (!directory.isDirectory()) throw new IOException("MRP 安装目录损坏");
      result.add(readEntry(directory));
    }
    Collections.sort(result, (left, right) -> {
      int titleOrder = left.title.compareTo(right.title);
      return titleOrder != 0 ? titleOrder : left.id.compareTo(right.id);
    });
    return Collections.unmodifiableList(result);
  }

  public synchronized Entry find(String id) throws IOException {
    verifyRoots();
    File directory = child(packages, checkedId(id));
    if (!directory.isDirectory()) throw new IOException("MRP 应用不存在");
    return readEntry(directory);
  }

  /** Uninstalls exactly this package and its own save directory. Other apps are never traversed. */
  public synchronized void remove(String id) throws IOException {
    find(id);
    File directory = child(packages, checkedId(id));
    File save = child(saves, id);
    validateTree(directory, 0);
    if (save.exists()) validateTree(save, 0);
    File tombstone = child(staging, "remove-" + UUID.randomUUID());
    if (!directory.renameTo(tombstone)) throw new IOException("无法卸载 MRP 应用");
    // The installed entry disappears atomically. A failed cleanup never touches another id.
    deleteTree(tombstone);
    if (save.exists()) deleteTree(save);
  }

  private Entry install(InputStream input, String name, String source, String replaceId)
      throws IOException {
    if (input == null) throw new IllegalArgumentException("input == null");
    verifyRoots();
    String safeName = sourceName(name);
    if (source == null) source = safeName;
    if (source.length() > 4096) throw new IOException("MRP 来源名称过长");
    File temporary = child(staging, "import-" + UUID.randomUUID());
    ensureDirectory(temporary);
    File payload = child(temporary, "payload-" + UUID.randomUUID() + ".mrp");
    File copied = null;
    boolean committed = false;
    try {
      MessageDigest digest = digest();
      long size = 0;
      try (FileOutputStream output = new FileOutputStream(payload)) {
        byte[] buffer = new byte[32768];
        int count;
        while ((count = input.read(buffer)) != -1) {
          if (count == 0) {
            int one = input.read();
            if (one == -1) break;
            if (++size > maximumBytes) throw new IOException("MRP 文件超过大小限制");
            output.write(one); digest.update((byte) one);
          } else {
            size += count;
            if (size > maximumBytes) throw new IOException("MRP 文件超过大小限制");
            output.write(buffer, 0, count); digest.update(buffer, 0, count);
          }
        }
        output.getFD().sync();
      }
      Metadata metadata = readMetadata(payload, maximumBytes);
      String sha = hex(digest.digest());
      for (Entry existing : list()) {
        if (existing.id.equals(replaceId)) continue;
        if (existing.sha256.equals(sha) || existing.sourceName.equalsIgnoreCase(safeName)
            || (metadata.uid != 0 && existing.uid == metadata.uid))
          throw new ConflictException(existing.id);
      }
      String id = replaceId == null ? UUID.randomUUID().toString() : replaceId;
      Properties record = new Properties();
      record.setProperty("format", "1"); record.setProperty("payload", payload.getName());
      record.setProperty("sourceName", safeName); record.setProperty("source", source);
      record.setProperty("sha256", sha); record.setProperty("size", Long.toString(size));
      record.setProperty("installedAt", Long.toString(System.currentTimeMillis()));
      record.setProperty("title", metadata.title); record.setProperty("uid", Long.toString(metadata.uid));
      record.setProperty("version", Long.toString(metadata.version));
      File manifest = child(temporary, "entry.properties");
      try (FileOutputStream output = new FileOutputStream(manifest)) {
        record.store(output, "Nokia Ultra original MRP package"); output.getFD().sync();
      }
      File destination = child(packages, id);
      if (replaceId == null) {
        if (destination.exists() || !temporary.renameTo(destination))
          throw new IOException("无法原子保存 MRP 应用");
      } else {
        Entry previous = readEntry(destination);
        copied = child(destination, payload.getName());
        if (copied.exists() || !payload.renameTo(copied)) throw new IOException("无法保存替换 MRP");
        // Same-filesystem POSIX rename replaces the index in one step on Android/Linux.
        File index = child(destination, "entry.properties");
        if (!manifest.renameTo(index)) throw new IOException("无法原子替换 MRP 索引");
        committed = true;
        // Old generation is unreferenced after commit; failure to remove it cannot roll back commit.
        if (previous.file.exists()) previous.file.delete();
      }
      committed = true;
      return readEntry(destination);
    } finally {
      if (!committed && copied != null && copied.exists()) deleteTree(copied);
      if (temporary.exists()) deleteTree(temporary);
    }
  }

  private Entry readEntry(File directory) throws IOException {
    requirePlain(directory);
    File manifest = child(directory, "entry.properties");
    if (!manifest.isFile() || manifest.length() > 32768) throw new IOException("MRP 索引缺失或损坏");
    Properties record = new Properties();
    try (InputStream input = new BufferedInputStream(new FileInputStream(manifest))) {
      record.load(input);
    } catch (IllegalArgumentException error) { throw new IOException("MRP 索引损坏", error); }
    String payloadName = record.getProperty("payload", "");
    if (!"1".equals(record.getProperty("format"))
        || !payloadName.matches("payload-[a-f0-9-]{36}\\.mrp")
        || !record.getProperty("sha256", "").matches("[a-f0-9]{64}"))
      throw new IOException("MRP 索引格式无效");
    sourceName(record.getProperty("sourceName"));
    File payload = child(directory, payloadName);
    Metadata metadata = readMetadata(payload, maximumBytes);
    try {
      if (Long.parseLong(record.getProperty("size")) != payload.length())
        throw new IOException("MRP 文件大小已改变");
      Long.parseLong(record.getProperty("installedAt"));
      return new Entry(directory.getName(), payload, payload.length(), metadata, record);
    } catch (NumberFormatException | NullPointerException error) {
      throw new IOException("MRP 索引数字无效", error);
    }
  }

  /** Reads the container header and bounds, irrespective of filename extension. */
  public static Metadata readMetadata(File file) throws IOException {
    return readMetadata(file, MAX_PACKAGE_BYTES);
  }

  private static Metadata readMetadata(File file, long maximumBytes) throws IOException {
    requirePlain(file);
    long size = file.length();
    if (!file.isFile() || size < HEADER_BYTES || size > maximumBytes)
      throw new IOException("MRP 文件为空、截断或超过大小限制");
    byte[] header = new byte[HEADER_BYTES];
    try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
      input.readFully(header);
      if (header[0] != 'M' || header[1] != 'R' || header[2] != 'P' || header[3] != 'G')
        throw new IOException("不是有效的 MRPG 文件");
      long dataStart = unsigned(header, 4) + 8;
      long declaredSize = unsigned(header, 8), listStart = unsigned(header, 12);
      if (declaredSize != size || listStart < HEADER_BYTES || dataStart <= listStart
          || dataStart > size) throw new IOException("MRPG 头部长度或偏移无效");
      validateIndex(input, listStart, dataStart, size);
    }
    return new Metadata(text(header, 28, 22), text(header, 16, 12), text(header, 88, 38),
        text(header, 128, 60), unsigned(header, 68), unsigned(header, 72));
  }

  /**
   * MRPG index records: LE32 name byte count, name bytes, absolute data offset,
   * byte count, and an opaque LE32 indexoffset word. The last word is part of
   * every record, not another payload offset. Layout cross-checked against the
   * pinned upstream GameIconStore.extractEmbeddedIcon reader (same revision above).
   * Nothing is extracted: internal names and the opaque word are never used as paths.
   */
  private static void validateIndex(RandomAccessFile input, long listStart, long dataStart,
      long size) throws IOException {
    byte[] word = new byte[4];
    long position = listStart;
    int entries = 0;
    while (position < dataStart) {
      if (++entries > MAX_INDEX_ENTRIES || dataStart - position < 4)
        throw new IOException("MRPG 文件索引过多或截断");
      input.seek(position);
      input.readFully(word);
      long nameLength = unsigned(word, 0);
      position += 4;
      if (nameLength == 0 || nameLength > MAX_INTERNAL_NAME_BYTES
          || dataStart - position < nameLength + 12)
        throw new IOException("MRPG 文件索引名称或记录长度无效");
      position += nameLength;
      input.seek(position);
      input.readFully(word);
      long dataOffset = unsigned(word, 0);
      input.readFully(word);
      long dataLength = unsigned(word, 0);
      // Subtraction avoids overflow even if a future container allows larger bounds.
      if (dataOffset < dataStart || dataOffset > size || dataLength > size - dataOffset)
        throw new IOException("MRPG 文件索引数据越界");
      position += 12;
    }
    if (entries == 0 || position != dataStart)
      throw new IOException("MRPG 文件索引为空或长度无效");
  }

  private static long unsigned(byte[] bytes, int offset) {
    return (bytes[offset] & 255L) | ((bytes[offset + 1] & 255L) << 8)
        | ((bytes[offset + 2] & 255L) << 16) | ((bytes[offset + 3] & 255L) << 24);
  }
  private static String text(byte[] bytes, int offset, int length) {
    int end = offset;
    while (end < offset + length && bytes[end] != 0) end++;
    String decoded = new String(bytes, offset, end - offset, GB18030);
    if (decoded.indexOf('\uFFFD') >= 0) {
      String utf8 = new String(bytes, offset, end - offset, UTF8);
      if (utf8.indexOf('\uFFFD') < 0) decoded = utf8;
    }
    return decoded.replaceAll("[\\p{Cntrl}]", " ").trim();
  }
  private static String sourceName(String name) throws IOException {
    if (name == null || name.trim().isEmpty() || name.length() > 255 || name.equals(".")
        || name.equals("..") || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
        || name.indexOf(':') >= 0 || name.matches(".*[\\p{Cntrl}].*"))
      throw new IOException("MRP 来源文件名无效");
    return name;
  }
  private static String checkedId(String id) throws IOException {
    if (id == null || !id.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))
      throw new IOException("MRP 应用标识无效");
    return id;
  }
  private void verifyRoots() throws IOException {
    requirePlain(root); requirePlain(packages); requirePlain(saves); requirePlain(staging);
    if (!root.isDirectory() || !packages.isDirectory() || !saves.isDirectory() || !staging.isDirectory())
      throw new IOException("MRP 私有目录不可用");
  }
  private static File child(File parent, String name) throws IOException {
    File file = new File(parent, name).getAbsoluteFile();
    if (!parent.getCanonicalFile().equals(file.getCanonicalFile().getParentFile()))
      throw new IOException("MRP 路径越界");
    requirePlain(file);
    return file;
  }
  private static void requirePlain(File file) throws IOException {
    if (!file.getAbsoluteFile().equals(file.getCanonicalFile()))
      throw new IOException("MRP 路径包含符号链接");
  }
  private static void ensureDirectory(File directory) throws IOException {
    requirePlain(directory);
    if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建 MRP 私有目录");
  }
  private static void validateTree(File file, int depth) throws IOException {
    requirePlain(file);
    if (depth > 64) throw new IOException("MRP 保存目录过深");
    if (file.isDirectory()) {
      File[] children = file.listFiles();
      if (children == null) throw new IOException("无法读取 MRP 私有目录");
      for (File child : children) validateTree(child, depth + 1);
    } else if (!file.isFile()) throw new IOException("MRP 路径不是普通文件");
  }
  private static void deleteTree(File file) throws IOException {
    requirePlain(file);
    if (file.isDirectory()) {
      File[] children = file.listFiles();
      if (children == null) throw new IOException("无法读取 MRP 私有目录");
      for (File child : children) deleteTree(child);
    }
    if (file.exists() && !file.delete()) throw new IOException("无法删除 MRP 私有文件");
  }
  private static MessageDigest digest() {
    try { return MessageDigest.getInstance("SHA-256"); }
    catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
  }
  private static String hex(byte[] bytes) {
    StringBuilder result = new StringBuilder(bytes.length * 2);
    for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 255));
    return result.toString();
  }
}
