package com.nokia.ultra;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Copies validated first-generation card trees into the QD E: drive without replacing user data. */
final class NgageCardInstaller {
  private NgageCardInstaller() {}

  /** System wins over standalone apps folders, including through download/package wrappers. */
  static File recognize(File source) throws IOException {
    List<File> roots = roots(source, "system");
    if (roots.isEmpty()) roots = roots(source, "apps");
    if (roots.isEmpty()) return null;
    return roots.size() == 1 && !roots.get(0).equals(source)
        ? roots.get(0).getParentFile() : source;
  }

  /** The guest filesystem is case-insensitive even when the Android filesystem is not. */
  static File appsDirectory(File drive) throws IOException {
    return resolve(drive, "system/apps");
  }

  /**
   * Enumerates only the fixed legacy application directory, matching UID headers rather than a
   * caption or folder name. AIF-only remnants remain identifiable after an old native uninstall
   * removed the executable and package registry. APP-only entries require an E32 signature/CRC.
   */
  static List<File> applicationDirectories(File drives, Set<Long> appUids) throws IOException {
    List<File> result = new ArrayList<>();
    Set<Long> found = new LinkedHashSet<>();
    int count = 0;
    for (char letter : new char[] {'c', 'd', 'e'}) {
      File apps = appsDirectory(SafeStoragePaths.child(drives, new File(drives, String.valueOf(letter))));
      if (!apps.exists()) continue;
      if (!apps.isDirectory()) throw new IOException("旧版应用注册路径不是目录");
      File[] directories = apps.listFiles();
      if (directories == null) throw new IOException("无法读取旧版应用注册目录");
      for (File directory : directories) {
        if (++count > InstallPackagePolicy.MAX_ARCHIVE_ENTRIES) throw new IOException("旧版应用数量超过限制");
        SafeStoragePaths.child(apps, directory);
        if (!directory.isDirectory()) continue;
        Set<Long> uids = applicationUids(directory);
        boolean selected = false;
        for (Long uid : uids) if (appUids.contains(uid)) selected = true;
        if (!selected) continue;
        if (!appUids.containsAll(uids)) throw new IOException("应用目录包含其他应用，不能整体卸载");
        for (Long uid : uids) if (!found.add(uid)) throw new IOException("同一应用 UID 对应多个目录，无法安全卸载");
        result.add(directory);
      }
    }
    return result;
  }

  private static Set<Long> applicationUids(File directory) throws IOException {
    Set<Long> result = new LinkedHashSet<>();
    File[] files = directory.listFiles();
    if (files == null || files.length > InstallPackagePolicy.MAX_ARCHIVE_ENTRIES)
      throw new IOException("无法读取旧版应用目录或文件数量超过限制");
    for (File file : files) {
      String name = file.getName().toLowerCase(Locale.ROOT);
      if (!(name.endsWith(".aif") || name.endsWith(".app"))) continue;
      SafeStoragePaths.child(directory, file);
      if (!file.isFile()) continue;
      long uid = applicationUid(file, name.endsWith(".aif"));
      if (uid > 0) result.add(uid);
    }
    return result;
  }

  static long applicationUid(File file, boolean aif) throws IOException {
    int length = aif ? 12 : 20;
    if (file.length() < length) return -1;
    byte[] header = new byte[length];
    try (InputStream input = new FileInputStream(file)) {
      int at = 0, n;
      while (at < length && (n = input.read(header, at, length - at)) > 0) at += n;
      if (at < length) return -1;
    }
    if (aif) return legacyUid(header);
    return SisPackageRegistry.executableUidFromHeader(header);
  }

  static long legacyUid(byte[] header) {
    if (header == null || header.length < 12 || word(header, 0) != 0x10000037
        || word(header, 4) != 0x10003a38) return -1;
    return word(header, 8) & 0xffffffffL;
  }

  private static int word(byte[] bytes, int at) {
    return (bytes[at] & 255) | ((bytes[at + 1] & 255) << 8)
        | ((bytes[at + 2] & 255) << 16) | ((bytes[at + 3] & 255) << 24);
  }

  static void install(File source, File driveE) throws IOException {
    source = SafeStoragePaths.normalize(source);
    driveE = SafeStoragePaths.normalize(driveE);
    List<File> roots = roots(source, "system");
    boolean system = !roots.isEmpty();
    if (!system) roots = roots(source, "apps");
    if (roots.isEmpty()) throw new IOException("卡带没有 System 或 apps 目录");
    if (!driveE.isDirectory()) throw new IOException("QD E: 驱动器不可用");
    requirePlainPath(driveE);

    // Preflight the complete merged mapping before creating anything on E:. Distinct wrappers
    // may contain multiple apps/System trees; identical files coalesce, conflicting bytes fail.
    Map<String, Node> nodes = new LinkedHashMap<>();
    String prefix = system ? "System" : "system/apps";
    addDirectory(nodes, system ? "System" : "system");
    if (!system) addDirectory(nodes, prefix);
    long[] counts = {0, 0};
    for (File root : roots) collect(root, prefix, nodes, counts, 0);
    for (Node node : nodes.values()) {
      File target = resolve(driveE, node.path);
      if (target.exists()) {
        if (node.source == null ? !target.isDirectory()
            : !target.isFile() || !same(node.source, target))
          throw new IOException("卡带目标已存在且内容不同，未覆盖用户数据：" + node.path);
      }
    }

    List<File> created = new ArrayList<>();
    try {
      for (Node node : nodes.values()) {
        // Re-resolve after each created directory so casing is inherited at every path segment.
        File target = resolve(driveE, node.path);
        if (node.source == null) {
          if (!target.exists()) {
            if (!target.mkdir()) throw new IOException("无法创建卡带目录：" + node.path);
            created.add(target);
          } else if (!target.isDirectory()) throw new IOException("卡带目标不再是目录：" + node.path);
          continue;
        }
        if (target.exists()) {
          if (!target.isFile() || !same(node.source, target))
            throw new IOException("卡带目标已变化，未覆盖：" + node.path);
          continue;
        }
        // All writes are new files. createNewFile prevents accidental truncation; on failure only
        // files/directories created by this attempt are rolled back, never existing saves/resources.
        if (!target.createNewFile()) throw new IOException("卡带目标已出现，未覆盖：" + node.path);
        created.add(target);
        copy(node.source, target);
      }
    } catch (IOException | RuntimeException error) {
      for (int i = created.size() - 1; i >= 0; i--)
        if (!created.get(i).delete())
          error.addSuppressed(new IOException("无法回滚本次新增卡带路径：" + created.get(i)));
      throw error;
    }
  }

  private static List<File> roots(File source, String name) throws IOException {
    List<File> result = new ArrayList<>();
    find(SafeStoragePaths.normalize(source), name, result, new int[] {0}, 0);
    return result;
  }

  private static void find(File directory, String name, List<File> result, int[] count, int depth)
      throws IOException {
    if (++count[0] > InstallPackagePolicy.MAX_ARCHIVE_ENTRIES || depth > 64)
      throw new IOException("卡带目录数量或层级超过限制");
    requirePlainPath(directory);
    if (!directory.isDirectory()) return;
    if (directory.getName().equalsIgnoreCase(name)) {
      result.add(directory);
      return;
    }
    File[] children = directory.listFiles();
    if (children == null) throw new IOException("无法读取卡带目录");
    for (File child : children) if (child.isDirectory()) find(child, name, result, count, depth + 1);
  }

  private static void addDirectory(Map<String, Node> nodes, String path) throws IOException {
    add(nodes, new Node(path, null));
  }

  private static void add(Map<String, Node> nodes, Node node) throws IOException {
    String key = node.path.toLowerCase(Locale.ROOT);
    Node previous = nodes.get(key);
    if (previous == null) nodes.put(key, node);
    else if ((previous.source == null) != (node.source == null)
        || (node.source != null && !same(previous.source, node.source)))
      throw new IOException("卡带多个目录映射到不同内容：" + node.path);
  }

  private static void collect(File source, String path, Map<String, Node> nodes, long[] counts,
      int depth) throws IOException {
    if (++counts[0] > InstallPackagePolicy.MAX_ARCHIVE_ENTRIES || depth > 64)
      throw new IOException("卡带目录数量或层级超过限制");
    requirePlainPath(source);
    if (source.isDirectory()) {
      addDirectory(nodes, path);
      File[] children = source.listFiles();
      if (children == null) throw new IOException("无法读取卡带目录");
      for (File child : children) {
        String name = InstallPackagePolicy.normalizeEntry(child.getName());
        if (name.indexOf('/') >= 0) throw new IOException("卡带文件名含路径分隔符");
        collect(child, path + "/" + name, nodes, counts, depth + 1);
      }
    } else if (source.isFile()) {
      counts[1] += source.length();
      if (source.length() > InstallPackagePolicy.MAX_ENTRY_BYTES
          || counts[1] > InstallPackagePolicy.MAX_ARCHIVE_BYTES)
        throw new IOException("卡带大小超过限制");
      add(nodes, new Node(path, source));
    } else throw new IOException("卡带含非常规文件");
  }

  /** Use a unique existing case-insensitive spelling; ambiguity and symlinks always fail. */
  static File resolve(File base, String path) throws IOException {
    base = SafeStoragePaths.normalize(base);
    File current = base;
    for (String part : path.split("/")) {
      File next = new File(current, part);
      if (current.exists()) {
        if (!current.isDirectory()) throw new IOException("卡带目标父路径不是目录");
        File[] children = current.listFiles();
        if (children == null) throw new IOException("无法读取卡带目标目录");
        boolean found = false;
        for (File child : children) if (child.getName().equalsIgnoreCase(part)) {
          if (found) throw new IOException("卡带目标目录存在大小写冲突：" + path);
          next = child;
          found = true;
        }
      }
      requirePlainPath(next);
      if (!next.getCanonicalPath().startsWith(base.getCanonicalPath() + File.separator))
        throw new IOException("卡带目标路径越界");
      current = next;
    }
    return current;
  }

  private static void requirePlainPath(File path) throws IOException {
    if (!path.getAbsoluteFile().equals(path.getCanonicalFile()))
      throw new IOException("卡带路径包含符号链接或非规范路径：" + path.getName());
  }

  private static boolean same(File first, File second) throws IOException {
    if (first.length() != second.length()) return false;
    try (InputStream a = new BufferedInputStream(new FileInputStream(first));
        InputStream b = new BufferedInputStream(new FileInputStream(second))) {
      byte[] left = new byte[32768], right = new byte[32768];
      int size;
      while ((size = a.read(left)) != -1) {
        int at = 0, read;
        while (at < size && (read = b.read(right, at, size - at)) > 0) at += read;
        if (at != size) return false;
        for (int i = 0; i < size; i++) if (left[i] != right[i]) return false;
      }
      return b.read() == -1;
    }
  }

  private static void copy(File source, File target) throws IOException {
    long copied = 0;
    try (InputStream input = new BufferedInputStream(new FileInputStream(source));
        FileOutputStream output = new FileOutputStream(target)) {
      byte[] buffer = new byte[32768];
      int n;
      while ((n = input.read(buffer)) != -1) {
        copied += n;
        if (copied > InstallPackagePolicy.MAX_ENTRY_BYTES) throw new IOException("卡带文件超限");
        output.write(buffer, 0, n);
      }
      if (copied != source.length()) throw new IOException("卡带文件复制不完整");
      output.getFD().sync();
    }
  }

  private static final class Node {
    final String path;
    final File source;
    Node(String path, File source) { this.path = path; this.source = source; }
  }
}
