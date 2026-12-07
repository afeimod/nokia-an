package com.nokia.ultra;

import java.io.File;
import java.io.IOException;

/** Resolves OS-owned Android root aliases, while rejecting links below those roots. */
final class SafeStoragePaths {
  private SafeStoragePaths() {}

  static File normalize(File path) throws IOException {
    if (path == null) throw new IOException("存储路径缺失");
    File absolute = path.getAbsoluteFile();
    rejectTraversal(absolute);
    File anchor = systemAnchor(absolute);
    return anchor == null ? requirePlain(absolute) : normalizeUnder(anchor, absolute);
  }

  /** The anchor must be supplied by the OS, never taken from an archive or selected child. */
  static File normalizeUnder(File trustedAnchor, File path) throws IOException {
    File absolute = path.getAbsoluteFile();
    File anchor = trustedAnchor.getAbsoluteFile();
    rejectTraversal(absolute);
    String prefix = anchor.getPath() + File.separator;
    if (absolute.equals(anchor)) return anchor.getCanonicalFile();
    if (!absolute.getPath().startsWith(prefix)) throw new IOException("存储路径越界");
    File current = anchor.getCanonicalFile();
    for (String part : absolute.getPath().substring(prefix.length()).split("/")) {
      current = requirePlain(new File(current, part));
    }
    return current;
  }

  /** Both lexical containment and canonical spelling matter, including links back inside the root. */
  static File child(File normalizedRoot, File path) throws IOException {
    File root = requirePlain(normalizedRoot.getAbsoluteFile());
    File absolute = path.getAbsoluteFile();
    rejectTraversal(absolute);
    if (!absolute.getPath().startsWith(root.getPath() + File.separator))
      throw new IOException("存储子路径越界：" + path.getName());
    return normalizeUnder(root, absolute);
  }

  private static File requirePlain(File path) throws IOException {
    if (!path.equals(path.getCanonicalFile()))
      throw new IOException("存储路径包含符号链接：" + path.getName());
    return path;
  }

  private static void rejectTraversal(File path) throws IOException {
    for (String part : path.getPath().split("/"))
      if (part.equals(".") || part.equals("..")) throw new IOException("存储路径包含目录穿越");
  }

  private static File systemAnchor(File path) {
    String value = path.getPath();
    for (String fixed : new String[] {"/data/data", "/sdcard", "/storage/self/primary"})
      if (within(value, fixed)) return new File(fixed);
    // Android supports secondary users. Only the OS-owned user root may be an alias;
    // package directories, Download, guest drives, and every lower component remain checked.
    for (String prefix : new String[] {"/data/user/", "/data/user_de/", "/storage/emulated/"}) {
      if (!value.startsWith(prefix)) continue;
      int slash = value.indexOf('/', prefix.length());
      String user = value.substring(prefix.length(), slash < 0 ? value.length() : slash);
      if (user.matches("[0-9]+")) return new File(prefix + user);
    }
    return null;
  }

  private static boolean within(String path, String root) {
    return path.equals(root) || path.startsWith(root + File.separator);
  }
}
