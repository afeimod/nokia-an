package com.nokia.ultra;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Bounded, Android-independent package staging. No guest drive is modified by recognition. */
public final class InstallPackagePolicy {
  public static final long MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L;
  public static final long MAX_ENTRY_BYTES = 256L * 1024L * 1024L;
  public static final int MAX_ARCHIVE_ENTRIES = 30000;
  public static final int NGAGE_CLIENT_UID = 0x20003b78;

  public enum Kind { SIS, NGAGE_CARD, NGAGE2 }

  public interface Progress {
    void update(String stage, int done, int total);
  }

  /** A plan owns only its temporary extraction directory, never the caller's source. */
  public static final class Plan implements AutoCloseable {
    public final Kind kind;
    public final File payload;
    private final File owned;

    private Plan(Kind kind, File payload, File owned) {
      this.kind = kind;
      this.payload = payload;
      this.owned = owned;
    }

    @Override
    public void close() throws IOException {
      if (owned != null && !deleteTree(owned))
        throw new IOException("无法清理安装暂存目录：" + owned);
    }
  }

  private InstallPackagePolicy() {}

  /** Use a broad MIME picker plus this suffix filter: .n-gage is often octet-stream. */
  public static boolean acceptsFileName(String name) {
    if (name == null) return false;
    String lower = name.toLowerCase(Locale.ROOT);
    return lower.endsWith(".sis") || lower.endsWith(".sisx")
        || lower.endsWith(".n-gage") || lower.endsWith(".zip");
  }

  public static Plan prepare(File source, File stagingParent, Progress progress) throws IOException {
    if (source == null || !source.exists()) throw new IOException("安装文件不存在");
    source = source.getCanonicalFile();
    if (source.isDirectory()) {
      validateDirectory(source, source, new long[] {0, 0}, 0);
      List<File> cards = new ArrayList<>();
      List<File> packages = new ArrayList<>();
      collect(source, source, cards, packages, new int[] {0}, 0);
      return select(cards, packages, null);
    }
    if (!source.isFile() || source.length() == 0) throw new IOException("安装文件为空或不可读取");
    String lower = source.getName().toLowerCase(Locale.ROOT);
    if (!lower.endsWith(".zip")) {
      if (source.length() > MAX_ENTRY_BYTES) throw new IOException("安装文件大小超过 256 MB 限制");
      Kind kind = fileKind(lower);
      if (kind == null) throw new IOException("请选择 .sis、.sisx、.n-gage 或 .zip 安装文件");
      return new Plan(kind, source, null);
    }
    if (source.length() > MAX_ARCHIVE_BYTES) throw new IOException("安装 ZIP 大小超过 1 GB 限制");
    ensureDirectory(stagingParent);
    File owned = new File(stagingParent, ".eka-install-" + UUID.randomUUID());
    if (!owned.mkdir()) throw new IOException("无法创建独立安装暂存目录");
    try {
      extract(source, owned, progress);
      List<File> cards = new ArrayList<>();
      List<File> packages = new ArrayList<>();
      collect(owned, owned, cards, packages, new int[] {0}, 0);
      return select(cards, packages, owned);
    } catch (IOException | RuntimeException error) {
      if (!deleteTree(owned)) error.addSuppressed(new IOException("无法清理安装暂存目录：" + owned));
      throw error;
    }
  }

  private static Plan select(List<File> cards, List<File> packages, File owned) throws IOException {
    if (cards.size() == 1 && packages.isEmpty()) return new Plan(Kind.NGAGE_CARD, cards.get(0), owned);
    if (cards.isEmpty() && packages.size() == 1) {
      File payload = packages.get(0);
      if (payload.length() == 0 || payload.length() > MAX_ENTRY_BYTES)
        throw new IOException("安装包为空或大小超过 256 MB 限制");
      return new Plan(fileKind(payload.getName().toLowerCase(Locale.ROOT)), payload, owned);
    }
    if (cards.isEmpty() && packages.isEmpty())
      throw new IOException("未找到 SIS/SISX、.n-gage 或一代 N-Gage 的 system/apps 目录");
    throw new IOException("包含多个安装包或卡带目录，请每次选择一个游戏，避免部分安装");
  }

  private static Kind fileKind(String lower) {
    if (lower.endsWith(".sis") || lower.endsWith(".sisx")) return Kind.SIS;
    if (lower.endsWith(".n-gage")) return Kind.NGAGE2;
    return null;
  }

  private static void collect(File base, File directory, List<File> cards, List<File> packages,
      int[] count, int depth) throws IOException {
    if (depth > 64) throw new IOException("安装目录层级超过限制");
    File[] children = directory.listFiles();
    if (children == null) throw new IOException("无法读取安装目录：" + directory);
    for (File child : children) {
      if (++count[0] > MAX_ARCHIVE_ENTRIES) throw new IOException("安装目录文件数量超过限制");
      requireContained(base, child);
      if (!child.getAbsoluteFile().equals(child.getCanonicalFile()))
        throw new IOException("安装目录包含符号链接：" + child.getName());
      if (child.isDirectory()) {
        if (child.getName().equalsIgnoreCase("system") && hasAppsDirectory(child)) {
          cards.add(directory);
          // The card's internal resources/SIS files belong to this card, not extra installers.
          continue;
        }
        collect(base, child, cards, packages, count, depth + 1);
      } else if (child.isFile() && fileKind(child.getName().toLowerCase(Locale.ROOT)) != null) {
        packages.add(child);
      }
    }
  }

  private static void validateDirectory(File base, File directory, long[] counts, int depth)
      throws IOException {
    if (depth > 64) throw new IOException("安装目录层级超过限制");
    File[] children = directory.listFiles();
    if (children == null) throw new IOException("无法读取安装目录：" + directory);
    for (File child : children) {
      if (++counts[0] > MAX_ARCHIVE_ENTRIES) throw new IOException("安装目录文件数量超过限制");
      requireContained(base, child);
      if (!child.getAbsoluteFile().equals(child.getCanonicalFile()))
        throw new IOException("安装目录包含符号链接：" + child.getName());
      if (child.isDirectory()) validateDirectory(base, child, counts, depth + 1);
      else if (child.isFile()) {
        counts[1] += child.length();
        if (child.length() > MAX_ENTRY_BYTES || counts[1] > MAX_ARCHIVE_BYTES)
          throw new IOException("安装目录大小超过限制");
      } else throw new IOException("安装目录包含非常规文件");
    }
  }

  private static boolean hasAppsDirectory(File system) throws IOException {
    File[] children = system.listFiles();
    if (children == null) throw new IOException("无法读取 N-Gage system 目录");
    for (File child : children)
      if (child.isDirectory() && child.getName().equalsIgnoreCase("apps")) return true;
    return false;
  }

  private static void extract(File archive, File destination, Progress progress) throws IOException {
    // ZipFile validates the central directory, unlike a stream that may accept a truncated ZIP.
    try (ZipFile zip = new ZipFile(archive)) {
      if (zip.size() > MAX_ARCHIVE_ENTRIES) throw new IOException("安装 ZIP 文件数量超过限制");
      Enumeration<? extends ZipEntry> entries = zip.entries();
      Map<String, String> paths = new HashMap<>();
      byte[] buffer = new byte[32768];
      long expanded = 0;
      int count = 0;
      while (entries.hasMoreElements()) {
        ZipEntry entry = entries.nextElement();
        String name = normalizeEntry(entry.getName());
        String[] pieces = name.split("/");
        String current = "";
        for (int i = 0; i < pieces.length; i++) {
          current += (i == 0 ? "" : "/") + pieces[i];
          String key = current.toLowerCase(Locale.ROOT);
          String previous = paths.get(key);
          if (previous == null) paths.put(key, current);
          if (previous != null && !previous.equals(current))
            throw new IOException("ZIP 含大小写冲突路径：" + name);
        }
        String key = name.toLowerCase(Locale.ROOT) + "/";
        if (paths.put(key, name) != null) throw new IOException("ZIP 含重复路径：" + name);
        File target = new File(destination, name);
        requireContained(destination, target);
        if (entry.isDirectory() || entry.getName().endsWith("\\")) {
          ensureDirectory(target);
        } else {
          if (entry.getSize() > MAX_ENTRY_BYTES) throw new IOException("ZIP 单文件大小超过 256 MB 限制");
          ensureDirectory(target.getParentFile());
          long bytes = 0;
          CRC32 crc = new CRC32();
          try (InputStream input = new BufferedInputStream(zip.getInputStream(entry));
              FileOutputStream output = new FileOutputStream(target)) {
            int n;
            while ((n = input.read(buffer)) != -1) {
              bytes += n;
              expanded += n;
              if (bytes > MAX_ENTRY_BYTES || expanded > MAX_ARCHIVE_BYTES)
                throw new IOException("安装 ZIP 解压大小超过限制");
              crc.update(buffer, 0, n);
              output.write(buffer, 0, n);
            }
            if (bytes != entry.getSize() || crc.getValue() != entry.getCrc())
              throw new IOException("ZIP 安装文件校验失败：" + name);
            output.getFD().sync();
          }
        }
        if (progress != null) progress.update("识别并解压安装包", ++count, zip.size());
      }
    }
  }

  static String normalizeEntry(String entry) throws IOException {
    if (entry == null || entry.isEmpty() || entry.length() > 4096 || entry.indexOf('\0') >= 0)
      throw new IOException("ZIP 路径为空或过长");
    String value = entry.replace('\\', '/');
    if (value.startsWith("/") || value.indexOf(':') >= 0)
      throw new IOException("ZIP 包含绝对路径：" + entry);
    String[] parts = value.split("/", -1);
    if (parts.length > 65) throw new IOException("ZIP 目录层级超过限制");
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < parts.length; i++) {
      String part = parts[i];
      if (part.equals(".") || part.equals("..") || (part.isEmpty() && i != parts.length - 1))
        throw new IOException("ZIP 包含无效或穿越路径：" + entry);
      if (part.isEmpty()) continue;
      for (int j = 0; j < part.length(); j++)
        if (Character.isISOControl(part.charAt(j))) throw new IOException("ZIP 路径包含控制字符");
      if (result.length() > 0) result.append('/');
      result.append(part);
    }
    if (result.length() == 0) throw new IOException("ZIP 路径为空");
    return result.toString();
  }

  /** Atomically publishes a pending N-Gage2 container, preserving an existing same-named import. */
  public static File importNgage2(File source, File driveE) throws IOException {
    if (!source.isFile() || source.length() == 0 || source.length() > MAX_ENTRY_BYTES)
      throw new IOException("N-Gage2 安装包为空、不可读取或超过大小限制");
    if (!source.getName().toLowerCase(Locale.ROOT).endsWith(".n-gage"))
      throw new IOException("N-Gage2 安装包必须为 .n-gage 文件");
    ensureDirectory(driveE);
    File destination = new File(driveE, "n-gage");
    File[] driveChildren = driveE.listFiles();
    if (driveChildren == null) throw new IOException("无法读取 E: 驱动器");
    boolean foundDirectory = false;
    for (File child : driveChildren) {
      if (!child.getName().equalsIgnoreCase("n-gage")) continue;
      if (foundDirectory) throw new IOException("E: 存在大小写冲突的 N-Gage 目录");
      destination = child;
      foundDirectory = true;
    }
    requireContained(driveE, destination);
    ensureDirectory(destination);
    File target = new File(destination, source.getName());
    requireContained(destination, target);
    File[] pending = destination.listFiles();
    if (pending == null) throw new IOException("无法读取 N-Gage2 安装目录");
    for (File file : pending)
      if (file.getName().equalsIgnoreCase(source.getName()))
        throw new IOException("同名 N-Gage2 安装包已在 E:\\n-gage，请先在客户端处理或删除它");
    File temp = new File(destination, ".ngage-import-" + UUID.randomUUID());
    try {
      long bytes = 0;
      try (InputStream input = new BufferedInputStream(new FileInputStream(source));
          FileOutputStream output = new FileOutputStream(temp)) {
        byte[] buffer = new byte[32768];
        int n;
        while ((n = input.read(buffer)) != -1) {
          bytes += n;
          if (bytes > MAX_ENTRY_BYTES) throw new IOException("N-Gage2 安装包大小超过限制");
          output.write(buffer, 0, n);
        }
        if (bytes == 0 || bytes != source.length()) throw new IOException("N-Gage2 安装包复制不完整");
        output.getFD().sync();
      }
      if (target.exists() || !temp.renameTo(target)) throw new IOException("无法原子导入 N-Gage2 安装包");
      return target;
    } finally {
      if (temp.exists() && !temp.delete()) throw new IOException("无法清理 N-Gage2 导入临时文件");
    }
  }

  private static void ensureDirectory(File directory) throws IOException {
    if (directory == null || (!directory.isDirectory() && !directory.mkdirs()))
      throw new IOException("无法创建安装目录：" + directory);
  }

  private static void requireContained(File base, File target) throws IOException {
    if (!target.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator))
      throw new IOException("安装路径越界：" + target.getName());
  }

  private static boolean deleteTree(File file) {
    if (!file.exists()) return true;
    if (file.isDirectory()) {
      File[] children = file.listFiles();
      if (children == null) return false;
      for (File child : children) if (!deleteTree(child)) return false;
    }
    return file.delete();
  }
}
