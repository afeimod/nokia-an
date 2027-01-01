package com.nokia.ultra;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Additive firmware installation. The mixed source archive is never an on-device input. */
public final class EkaFirmwareStore {
  public static final String QD_CODE = "rh-29";
  public static final String QD_METADATA = "RH-29:\n  platver: epoc6\n  manufacturer: (c)NMP\n"
      + "  firmcode: RH-29\n  model: N-Gage QD\n  machine-uid: 270512817\n  isolated-drives: false\n";
  private EkaFirmwareStore() {}

  /** Result of the non-destructive old isolated-QD to upstream shared-drive merge. */
  public static final class MigrationResult {
    public final boolean changed, alreadyComplete;
    public final int copiedFiles, preservedConflicts;
    private MigrationResult(boolean changed, boolean alreadyComplete, int copiedFiles, int preservedConflicts) {
      this.changed = changed; this.alreadyComplete = alreadyComplete;
      this.copiedFiles = copiedFiles; this.preservedConflicts = preservedConflicts;
    }
  }

  private static final String SHARED_QD_MARKER = ".qd-shared-drives-v1";

  /**
   * Restore upstream's shared C:/D:/E: before publishing non-isolated device metadata.
   * Every old isolated C/D/E file is copied and SHA-256 verified, then the complete original
   * rh-29 directory is atomically archived at .qd-isolated-drives-backup-v1 outside guest drives.
   * Neither saves nor games are deleted. Shared destination
   * files always win; differing old bytes are additionally retained outside guest drives at
   * .qd-shared-drive-conflicts/<drive>/<relative>.<sha256>. The old .qd-legacy-apps-v1 receipt
   * is historical only and never moves shared files back into rh-29.
   * A failure leaves source files and verified copies intact, without a completion receipt.
   */
  public static synchronized MigrationResult migrateQdSharedDrives(File root) throws IOException {
    root = root.getCanonicalFile();
    directory(root);
    File marker = new File(root, SHARED_QD_MARKER);
    plainPath(marker);
    if (marker.exists()) {
      if (!marker.isDirectory()) throw new IOException("QD 共享驱动器迁移标记无效：" + marker);
      return new MigrationResult(false, true, 0, 0);
    }
    MigrationState state = new MigrationState(root);
    recoverCopies(state);
    File isolated = existingCaseDirectory(root, "data", "drives", QD_CODE);
    for (String drive : new String[] {"c", "d", "e"}) {
      File target = caseDirectory(root, "data", "drives", drive);
      if (isolated == null) continue;
      File source = existingCaseDirectory(isolated, drive);
      if (source != null) mergeSharedTree(state, source, target, drive, 0);
    }
    archiveIsolated(state, isolated);
    if (!marker.mkdir() && !marker.isDirectory()) throw new IOException("QD 共享驱动器迁移完成标记未写入");
    return new MigrationResult(state.changed, false, state.copied, state.conflicts);
  }

  /** Whole-directory archival is itself restartable; an unrelated existing backup is never used. */
  private static void archiveIsolated(MigrationState state, File isolated) throws IOException {
    File backup = caseChild(state.root, ".qd-isolated-drives-backup-v1"); plainPath(backup);
    File pending = caseChild(state.root, ".qd-isolated-archive-pending-v1"); plainPath(pending);
    if (pending.exists() && !pending.isDirectory()) throw new IOException("QD 原盘归档事务无效");
    File ready = new File(pending, "ready"); plainPath(ready);
    if (pending.exists() && !ready.exists()) {
      // No reservation can precede ready. Keep unexpected entries rather than guessing ownership.
      if (migrationChildren(pending).length != 0 || !pending.delete())
        throw new IOException("QD 原盘归档事务未提交且包含未知内容");
    }
    if (isolated == null) {
      if ((backup.exists() || pending.exists())
          && !(pending.isDirectory() && ready.isDirectory() && backup.isDirectory()))
        throw new IOException("QD 原盘归档位置已有未确认内容，未发布完成标记");
      return; // A prior atomic rename may have succeeded immediately before interruption.
    }
    if (!pending.exists()) {
      if (backup.exists()) throw new IOException("QD 原盘备份位置已存在，未覆盖任何原文件：" + backup);
      if (!pending.mkdir() || !ready.mkdir()) throw new IOException("无法记录 QD 原盘归档事务");
    }
    if (!ready.isDirectory()) throw new IOException("QD 原盘归档事务提交标记无效");
    if (!backup.exists() && !backup.mkdir()) throw new IOException("无法预留 QD 原盘备份位置");
    plainPath(backup); plainPath(isolated);
    if (!backup.isDirectory() || migrationChildren(backup).length != 0)
      throw new IOException("QD 原盘备份位置已被占用，未覆盖：" + backup);
    // A stale drives/rh-29 directory makes upstream rescan_devices infer isolation again.
    // Rename the complete original outside active drives, including every non-C/D/E extra.
    if (!isolated.renameTo(backup) || isolated.exists() || !backup.isDirectory())
      throw new IOException("QD 原盘已复制但无法归档，原目录仍保留：" + isolated);
    state.changed = true;
  }

  /** Compatibility entry point; the 0.2.5 shared-to-isolated move is permanently retired. */
  @Deprecated
  public static MigrationResult migrateLegacyQdApps(File root) throws IOException {
    return migrateQdSharedDrives(root);
  }

  private static final class MigrationState {
    final File root;
    boolean changed;
    int copied, conflicts, entries;
    MigrationState(File root) { this.root = root; }
  }

  private static File existingCaseDirectory(File root, String... parts) throws IOException {
    File current = root;
    for (String part : parts) {
      current = caseChild(current, part);
      plainPath(current);
      if (!current.exists()) return null;
      if (!current.isDirectory()) throw new IOException("QD 旧驱动器路径不是目录：" + current);
    }
    return current;
  }

  private static void mergeSharedTree(MigrationState state, File source, File destination,
      String relative, int depth) throws IOException {
    if (depth > 128 || ++state.entries > 100000) throw new IOException("QD 旧驱动器目录深度或文件数量超过限制");
    plainPath(source); plainPath(destination);
    if (source.isDirectory()) {
      if (destination.exists() && !destination.isDirectory()) {
        archiveSharedTree(state, source, relative, depth);
      } else {
        directory(destination);
        for (File child : migrationChildren(source))
          mergeSharedTree(state, child, caseChild(destination, child.getName()),
              relative + "/" + child.getName(), depth + 1);
      }
      return;
    }
    if (!source.isFile()) throw new IOException("QD 旧驱动器包含不支持的文件：" + source);
    if (destination.exists() && (!destination.isFile() || !sameBytes(source, destination))) {
      archiveSharedFile(state, source, relative);
      return;
    }
    copyVerified(state, source, destination);
  }

  private static void archiveSharedTree(MigrationState state, File source, String relative, int depth)
      throws IOException {
    if (depth > 128) throw new IOException("QD 冲突目录深度超过限制");
    for (File child : migrationChildren(source)) {
      if (++state.entries > 100000) throw new IOException("QD 冲突文件数量超过限制");
      plainPath(child);
      if (child.isDirectory()) archiveSharedTree(state, child, relative + "/" + child.getName(), depth + 1);
      else if (child.isFile()) archiveSharedFile(state, child, relative + "/" + child.getName());
      else throw new IOException("QD 旧驱动器包含不支持的文件：" + child);
    }
  }

  private static void archiveSharedFile(MigrationState state, File source, String relative) throws IOException {
    File backup = caseDirectory(state.root, ".qd-shared-drive-conflicts");
    String[] parts = relative.split("/");
    for (int i = 0; i < parts.length - 1; i++) backup = caseDirectory(backup, parts[i]);
    File destination = caseChild(backup, parts[parts.length - 1] + "." + sha256(source));
    if (destination.exists() && (!destination.isFile() || !sameBytes(source, destination)))
      throw new IOException("QD 冲突备份已存在且内容不同：" + destination);
    copyVerified(state, source, destination);
    state.conflicts++;
  }

  private static final String COPY_PENDING = ".qd-shared-drive-pending-v1";

  private static void copyVerified(MigrationState state, File source, File destination) throws IOException {
    String expected = sha256(source);
    if (!destination.exists()) {
      File pending = caseDirectory(state.root, COPY_PENDING);
      File transaction = new File(pending, "copy-" + UUID.randomUUID());
      if (!transaction.mkdir()) throw new IOException("无法创建 QD 文件复制事务");
      File staged = new File(transaction, "content");
      try (InputStream input = new FileInputStream(source); FileOutputStream output = new FileOutputStream(staged)) {
        byte[] buffer = new byte[32768]; int n;
        while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
        output.getFD().sync();
      }
      if (!expected.equals(sha256(staged)) || !expected.equals(sha256(source)))
        throw new IOException("QD 旧文件在复制期间改变：" + source);
      String relative = destination.getCanonicalPath().substring(state.root.getCanonicalPath().length() + 1);
      try (FileOutputStream bytes = new FileOutputStream(new File(transaction, "record"));
           DataOutputStream record = new DataOutputStream(bytes)) {
        record.writeUTF(relative); record.writeUTF(expected); record.flush(); bytes.getFD().sync();
      }
      if (!new File(transaction, "ready").mkdir()) throw new IOException("无法提交 QD 文件复制事务");
      if (publishNew(staged, destination)) { state.copied++; state.changed = true; }
      if (destination.isFile() && expected.equals(sha256(destination))) finishCopy(transaction);
    }
    plainPath(destination);
    if (!destination.isFile() || !expected.equals(sha256(destination)) || !expected.equals(sha256(source)))
      throw new IOException("QD 文件合并目标校验失败，源文件仍保留：" + source);
  }

  /**
   * The app serializes storage writes. Exclusively reserve an absent path, then atomically rename
   * a fully synced stage over our empty reservation. Never stream into an active game file.
   * The durable ready transaction lets the next launch recover a kill between these operations.
   */
  private static boolean publishNew(File staged, File destination) throws IOException {
    plainPath(destination); plainPath(staged);
    if (!destination.createNewFile()) return false;
    plainPath(destination);
    if (!destination.isFile() || destination.length() != 0)
      throw new IOException("QD 新文件预留位置已改变，未覆盖：" + destination);
    if (!staged.renameTo(destination)) throw new IOException("无法原子发布 QD 文件，保留事务以便重试：" + destination);
    return true;
  }

  private static void recoverCopies(MigrationState state) throws IOException {
    File pending = caseChild(state.root, COPY_PENDING); plainPath(pending);
    if (!pending.exists()) return;
    if (!pending.isDirectory()) throw new IOException("QD 文件复制事务目录无效");
    for (File transaction : migrationChildren(pending)) {
      plainPath(transaction);
      if (!transaction.isDirectory() || !transaction.getName().matches("copy-[0-9a-f-]{36}"))
        throw new IOException("QD 文件复制事务无效：" + transaction);
      File ready = new File(transaction, "ready"); plainPath(ready);
      if (!ready.exists()) { finishCopy(transaction); continue; }
      if (!ready.isDirectory()) throw new IOException("QD 文件复制事务提交标记无效");
      File record = new File(transaction, "record"), staged = new File(transaction, "content");
      plainPath(record); plainPath(staged);
      String relative, expected;
      try (DataInputStream input = new DataInputStream(new FileInputStream(record))) {
        relative = input.readUTF(); expected = input.readUTF();
        if (input.read() != -1) throw new IOException("QD 文件复制事务包含额外数据");
      }
      if (!expected.matches("[0-9a-f]{64}") || relative.isEmpty() || relative.startsWith("/")
          || relative.contains("\\") || relative.indexOf(0) >= 0) throw new IOException("QD 文件复制事务路径无效");
      String[] parts = relative.split("/", -1);
      for (String part : parts) if (part.isEmpty() || part.equals(".") || part.equals(".."))
        throw new IOException("QD 文件复制事务路径越界");
      if (!(parts[0].equalsIgnoreCase(".qd-shared-drive-conflicts")
          || (parts.length >= 4 && parts[0].equalsIgnoreCase("data")
              && parts[1].equalsIgnoreCase("drives") && parts[2].matches("(?i)[cde]"))))
        throw new IOException("QD 文件复制事务目标不属于共享盘");
      File destination = state.root;
      for (int i = 0; i < parts.length; i++) {
        destination = caseChild(destination, parts[i]); plainPath(destination);
        if (i < parts.length - 1 && !destination.isDirectory())
          throw new IOException("QD 文件复制事务目标父目录已改变");
      }
      if (destination.isFile() && expected.equals(sha256(destination))) { finishCopy(transaction); continue; }
      if (!staged.isFile() || !expected.equals(sha256(staged)))
        throw new IOException("QD 未完成事务缺少完整暂存文件，原盘仍保留");
      if (destination.exists()) {
        if (!destination.isFile() || destination.length() != 0) {
          // A nonempty existing user file always wins; normal merge archives the original source.
          finishCopy(transaction); continue;
        }
        // An interruption may leave our empty reservation. Preserve even an ambiguous empty
        // user version outside guest drives before recovering the complete verified content.
        File empties = caseDirectory(state.root, ".qd-shared-drive-empty-recovery-v1");
        File savedEmpty = new File(empties, transaction.getName()); plainPath(savedEmpty);
        if (!savedEmpty.createNewFile() && (!savedEmpty.isFile() || savedEmpty.length() != 0))
          throw new IOException("QD 空文件恢复备份位置已存在且不同，未覆盖");
        try (FileOutputStream saved = new FileOutputStream(savedEmpty, true)) { saved.getFD().sync(); }
        if (!savedEmpty.isFile() || savedEmpty.length() != 0
            || !sha256(savedEmpty).equals(sha256(destination)) || !expected.equals(sha256(staged)))
          throw new IOException("QD 空文件恢复备份或暂存内容校验失败");
        plainPath(destination);
        if (!destination.isFile() || destination.length() != 0 || !staged.renameTo(destination))
          throw new IOException("QD 空预留文件恢复失败，保留事务以便重试");
      } else if (!publishNew(staged, destination)) {
        throw new IOException("QD 文件恢复目标已出现，保留事务以便重试");
      }
      if (!destination.isFile() || !expected.equals(sha256(destination)))
        throw new IOException("QD 文件恢复目标校验失败");
      state.changed = true; state.copied++;
      finishCopy(transaction);
    }
  }

  /** Delete only our known temporary entries, never recursively remove unknown files. */
  private static void finishCopy(File transaction) throws IOException {
    for (File child : migrationChildren(transaction)) {
      plainPath(child);
      if (!(child.getName().equals("content") || child.getName().equals("record") || child.getName().equals("ready")))
        throw new IOException("QD 事务包含未知文件，未清理：" + child);
      if (child.getName().equals("ready") ? !child.isDirectory() : !child.isFile())
        throw new IOException("QD 事务文件类型已改变，未清理：" + child);
    }
    // Retire the committed state first. A kill during cleanup must never leave ready without stage.
    for (String name : new String[] {"ready", "content", "record"}) {
      File child = new File(transaction, name); plainPath(child);
      if (child.exists() && !child.delete()) throw new IOException("无法清理 QD 已完成文件事务：" + child);
    }
    if (!transaction.delete()) throw new IOException("无法清理 QD 已完成事务目录");
  }

  private static boolean sameBytes(File a, File b) throws IOException {
    return a.length() == b.length() && sha256(a).equals(sha256(b));
  }

  private static String sha256(File file) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (InputStream input = new FileInputStream(file)) {
        byte[] buffer = new byte[32768]; int n;
        while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
      }
      StringBuilder result = new StringBuilder();
      for (byte value : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", value & 255));
      return result.toString();
    } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
  }

  private static File[] migrationChildren(File parent) throws IOException {
    plainPath(parent);
    File[] files = parent.listFiles();
    if (files == null) throw new IOException("无法读取 QD 迁移目录：" + parent);
    Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
    return files;
  }

  private static List<File> caseMatches(File parent, String name) throws IOException {
    List<File> result = new ArrayList<>();
    for (File child : migrationChildren(parent)) if (name.equalsIgnoreCase(child.getName())) {
      plainPath(child); result.add(child);
    }
    return result;
  }

  private static File caseChild(File parent, String name) throws IOException {
    List<File> matches = caseMatches(parent, name);
    if (matches.size() > 1) throw new IOException("QD 目标存在大小写冲突，保留原文件以便重试：" + parent + "/" + name);
    return matches.isEmpty() ? new File(parent, name) : matches.get(0);
  }

  private static File caseDirectory(File root, String... parts) throws IOException {
    File current = root;
    for (String part : parts) {
      current = caseChild(current, part); plainPath(current); directory(current);
    }
    return current;
  }

  private static void plainPath(File file) throws IOException {
    if (!file.getAbsoluteFile().equals(file.getCanonicalFile()))
      throw new IOException("QD 迁移拒绝符号链接或路径别名：" + file);
  }

  /** Install only absent files; publish device metadata last, before native initialization. */
  public static void installQd(File root, InputStream preset) throws IOException {
    File data = new File(root, "data");
    File metadata = new File(data, "devices.yml");
    String existing = metadata.exists() ? new String(read(metadata), StandardCharsets.UTF_8) : "";
    // Reject incompatible existing QD metadata before publishing any firmware files.
    String merged = withQdDevice(existing);
    File rom = new File(data, "roms/rh-29/SYM.ROM");
    File menu = new File(data, "drives/z/rh-29/system/apps/menu/menu.app");
    File marker = new File(root, ".qd-firmware-v1");
    if (marker.isFile() && rom.isFile() && rom.length() == 19464192L && menu.isFile()) {
      preset.close();
    } else {
      extractMissing(root, preset, true);
    }
    if (!rom.isFile() || rom.length() != 19464192L || !menu.isFile())
      throw new IOException("N-Gage QD 固件缺少 RH-29 ROM 或系统应用");
    migrateQdSharedDrives(root);
    if (!merged.equals(existing)) atomic(metadata, merged.getBytes(StandardCharsets.UTF_8));
    if (!marker.exists()) atomic(marker, "RH-29 04.24 shared\n".getBytes(StandardCharsets.UTF_8));
  }

  /** The asset is the inspected installer/client package closure, without user games or licenses. */
  public static void repairNgage2Client(File root, InputStream preset) throws IOException {
    File marker = new File(root, ".ngage2-client-v1");
    if (marker.isFile()
        && new File(root, "data/drives/c/sys/bin/ngiinstaller.exe").isFile()
        && new File(root, "data/drives/e/sys/bin/ngiplay0x20003b78.exe").isFile()) {
      preset.close();
      return;
    }
    extractMissing(root, preset, false);
    atomic(marker, "Games 20003B78 / Installer 20007B38\n".getBytes(StandardCharsets.UTF_8));
  }

  private static final String E72I_MARKER = ".e72i-defaults-v1";
  private static final String E72I_NGAGE_REMOVED = ".e72i-ngage-removed-v1";

  public static void removeE72iNgage(File root, InputStream inventory) throws IOException {
    root = SafeStoragePaths.normalize(root);
    directory(root);
    File marker = new File(root, E72I_NGAGE_REMOVED);
    plainPath(marker);
    if (marker.isFile()) {
      inventory.close();
      return;
    }
    Set<String> paths = new HashSet<>();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(inventory, StandardCharsets.UTF_8))) {
      String path;
      while ((path = reader.readLine()) != null) {
        String normalized = InstallPackagePolicy.normalizeEntry(path);
        if (!normalized.equals(path) || !path.startsWith("data/drives/rm-530/")
            || !path.substring("data/drives/rm-530/".length()).matches("[cde]/.+")
            || path.endsWith("/") || path.toLowerCase(Locale.ROOT).contains("/resource/fonts/")
            || !paths.add(path.toLowerCase(Locale.ROOT)) || paths.size() > 30000)
          throw new IOException("E72i N-Gage 清理清单无效：" + path);
      }
    }
    if (paths.isEmpty()) throw new IOException("E72i N-Gage 清理清单为空");
    List<File> targets = new ArrayList<>();
    for (String path : paths) {
      String[] parts = path.split("/");
      File parent = existingCaseDirectory(root, Arrays.copyOf(parts, parts.length - 1));
      if (parent != null) targets.addAll(caseMatches(parent, parts[parts.length - 1]));
    }
    for (String name : new String[] {".e72i-ngage-full-v2", ".eka-installed-uids-rm-530"}) {
      File file = new File(root, name);
      plainPath(file);
      if (file.exists()) targets.add(file);
    }
    int[] entries = {0};
    for (File target : targets) validateE72iNgageRemoval(target, 0, entries);
    for (File target : targets) deleteE72iNgageTree(target);
    atomic(marker, "E72i N-Gage platform, games and dependencies removed\n".getBytes(StandardCharsets.UTF_8));
  }

  private static void validateE72iNgageRemoval(File file, int depth, int[] entries) throws IOException {
    if (depth > 128 || ++entries[0] > 100000) throw new IOException("E72i N-Gage 清理目录超过限制");
    plainPath(file);
    if (file.isDirectory())
      for (File child : migrationChildren(file)) validateE72iNgageRemoval(child, depth + 1, entries);
  }

  private static void deleteE72iNgageTree(File file) throws IOException {
    plainPath(file);
    if (file.isDirectory())
      for (File child : migrationChildren(file)) deleteE72iNgageTree(child);
    if (file.exists() && !file.delete()) throw new IOException("无法删除 E72i N-Gage 文件：" + file);
  }

  public static void installE72iDefaults(File root, InputStream preset, InputStream inventory) throws IOException {
    root = SafeStoragePaths.normalize(root);
    List<String> paths = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(inventory, StandardCharsets.UTF_8))) {
      String path;
      while ((path = reader.readLine()) != null) {
        String normalized = InstallPackagePolicy.normalizeEntry(path);
        if (!normalized.equals(path) || !e72iFont(path) || path.endsWith("/")
            || !seen.add(path.toLowerCase(Locale.ROOT)) || paths.size() >= 30000)
          throw new IOException("E72i 字体清单路径无效：" + path);
        paths.add(path);
      }
    }
    if (paths.size() != 9) throw new IOException("E72i 字体清单不完整");
    File marker = new File(root, E72I_MARKER);
    if (marker.isFile() && e72iDefaultsPresent(root, paths)) {
      preset.close();
      return;
    }
    extractMissing(root, preset, false, true, paths);
    if (!e72iDefaultsPresent(root, paths)) throw new IOException("E72i 中文字体预置不完整");
    if (!marker.isFile()) atomic(marker, "5320 Chinese fonts\n".getBytes(StandardCharsets.UTF_8));
  }

  private static boolean e72iDefaultsPresent(File root, List<String> paths) throws IOException {
    for (String path : paths) {
      String[] parts = path.split("/");
      File parent = existingCaseDirectory(root, Arrays.copyOf(parts, parts.length - 1));
      if (parent == null) return false;
      String name = parts[parts.length - 1];
      if (e72iFont(path)) {
        if (e72iFontFiles(parent, name).isEmpty()) return false;
      } else if (!caseChild(parent, name).isFile()) return false;
    }
    return true;
  }

  // Some E72i installations contain both the ROM and lowercase spelling of the same font.
  // Preserve both. Directory, symlink and executable checks remain strict.
  private static List<File> e72iFontFiles(File parent, String name) throws IOException {
    List<File> matches = caseMatches(parent, name);
    for (File file : matches)
      if (!file.isFile()) throw new IOException("E72i 字体目标不是普通文件：" + file);
    return matches;
  }

  private static boolean e72iFont(String name) {
    return name.startsWith("data/drives/z/rm-530/resource/fonts/")
        || name.startsWith("data/drives/rm-530/c/resource/fonts/");
  }

  static String withQdDevice(String existing) throws IOException {
    String[] lines = existing.split("\n", -1);
    int start = -1, end = lines.length, isolationLine = -1;
    boolean epoc6 = false, machine = false;
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];
      if (line.isEmpty() || line.trim().isEmpty() || line.trim().startsWith("#")) continue;
      if (!Character.isWhitespace(line.charAt(0))) {
        boolean header = line.trim().matches("(?i)(?:RH-29|\"RH-29\"|'RH-29'):\\s*(?:#.*)?");
        if (header) {
          if (start >= 0) throw new IOException("已有多个 RH-29 设备元数据，未改写配置");
          start = i;
        } else if (start >= 0 && end == lines.length) end = i;
      }
    }
    if (start < 0)
      return existing + (existing.isEmpty() || existing.endsWith("\n") ? "" : "\n") + QD_METADATA;
    for (int i = start + 1; i < end; i++) {
      String value = lines[i].trim().split("#", 2)[0].trim();
      if (value.startsWith("platver:")) {
        if (epoc6 || !value.matches("platver:\\s*epoc6"))
          throw new IOException("已有 RH-29 Symbian 版本不匹配，未改写固件配置");
        epoc6 = true;
      } else if (value.startsWith("machine-uid:")) {
        if (machine || !value.matches("machine-uid:\\s*270512817"))
          throw new IOException("已有 RH-29 机器 UID 不匹配，未改写固件配置");
        machine = true;
      } else if (value.startsWith("isolated-drives:")) {
        if (isolationLine >= 0 || !value.matches("isolated-drives:\\s*(?:true|false)"))
          throw new IOException("已有 RH-29 驱动器元数据无效，未改写配置");
        isolationLine = i;
      }
    }
    if (!epoc6 || !machine)
      throw new IOException("已有 RH-29 固件身份不完整，未改写其用户驱动器或设备配置");
    if (isolationLine >= 0) {
      lines[isolationLine] = lines[isolationLine].replaceFirst("(isolated-drives:\\s*)true(?=\\s|$)", "$1false");
      return String.join("\n", lines);
    }
    String newline = lines[start].endsWith("\r") ? "\r\n" : "\n";
    String prefix = String.join("\n", Arrays.copyOfRange(lines, 0, end));
    String suffix = String.join("\n", Arrays.copyOfRange(lines, end, lines.length));
    return prefix + (prefix.endsWith("\n") ? "" : newline) + "  isolated-drives: false" + newline + suffix;
  }

  private static void extractMissing(File root, InputStream preset, boolean qd) throws IOException {
    extractMissing(root, preset, qd, false, null);
  }

  private static void extractMissing(File root, InputStream preset, boolean qd, boolean e72i,
      List<String> inventory) throws IOException {
    directory(root);
    File stage = new File(root, ".firmware-" + UUID.randomUUID());
    directory(stage);
    try {
      Set<String> seen = new HashSet<>();
      int entries = 0;
      long total = 0;
      try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(preset))) {
        ZipEntry entry;
        byte[] buffer = new byte[32768];
        while ((entry = zip.getNextEntry()) != null) {
          if (++entries > 30000) throw new IOException("固件资源文件数量超过限制");
          String name = InstallPackagePolicy.normalizeEntry(entry.getName());
          if (!seen.add(name.toLowerCase(Locale.ROOT))) throw new IOException("固件资源存在重复路径：" + name);
          boolean allowed = e72i
              ? e72iFont(name)
              : qd
              ? name.equals("data/devices.yml") || name.startsWith("data/roms/rh-29/")
                  || name.startsWith("data/drives/z/rh-29/")
              : name.startsWith("data/drives/c/") || name.startsWith("data/drives/e/");
          if (!allowed) throw new IOException("固件资源包含不允许的设备路径：" + name);
          File staged = contained(stage, name);
          if (entry.isDirectory()) { directory(staged); continue; }
          directory(staged.getParentFile());
          long bytes = 0;
          try (FileOutputStream output = new FileOutputStream(staged)) {
            int n;
            while ((n = zip.read(buffer)) != -1) {
              total += n;
              bytes += n;
              if (bytes > 256L * 1024 * 1024 || total > 512L * 1024 * 1024)
                throw new IOException("固件资源解压大小超过限制");
              output.write(buffer, 0, n);
            }
            output.getFD().sync();
          }
          zip.closeEntry(); // Includes CRC verification before publication.
        }
      }
      if (entries == 0) throw new IOException("固件资源为空");
      if (e72i && (seen.size() != inventory.size() || !e72iDefaultsPresent(stage, inventory)))
        throw new IOException("E72i 字体资源与文件清单不符");
      publishMissing(stage, stage, root, qd, e72i);
    } finally {
      if (!deleteTree(stage)) throw new IOException("无法清理固件暂存目录：" + stage);
    }
  }

  private static void publishMissing(File base, File directory, File root, boolean qd, boolean e72i) throws IOException {
    File[] files = directory.listFiles();
    if (files == null) throw new IOException("无法读取固件暂存目录");
    for (File file : files) {
      if (file.isDirectory()) { publishMissing(base, file, root, qd, e72i); continue; }
      String relative = base.toURI().relativize(file.toURI()).getPath();
      if (qd && relative.equals("data/devices.yml")) continue;
      File destination = contained(root, relative);
      if (e72i) {
        String[] parts = relative.split("/");
        File parent = root;
        for (int i = 0; i < parts.length - 1; i++) parent = caseDirectory(parent, parts[i]);
        String name = parts[parts.length - 1];
        if (e72iFont(relative)) {
          List<File> fonts = e72iFontFiles(parent, name);
          if (fonts.size() > 1 || (!fonts.isEmpty() && new File(root, E72I_MARKER).isFile())) continue;
          destination = fonts.isEmpty() ? new File(parent, name) : fonts.get(0);
        } else {
          destination = caseChild(parent, name);
        }
      }
      if (destination.exists()) {
        if (!destination.isFile()) throw new IOException("固件文件目标不是普通文件：" + relative);
        if (!e72i || !e72iFont(relative)) continue;
      }
      directory(destination.getParentFile());
      if (e72i) {
        if (!file.renameTo(destination)) throw new IOException("无法发布 E72i 字体文件：" + relative);
        continue;
      }
      if (!file.renameTo(destination) && !destination.isFile())
        throw new IOException("无法发布固件文件：" + relative);
    }
  }

  private static File contained(File root, String name) throws IOException {
    File target = new File(root, name);
    if (!target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator))
      throw new IOException("固件路径越界：" + name);
    return target;
  }
  private static void directory(File directory) throws IOException {
    if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory())
      throw new IOException("无法创建固件目录：" + directory);
  }
  private static byte[] read(File file) throws IOException {
    if (file.length() > 1024 * 1024) throw new IOException("设备元数据大小超过限制");
    try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      byte[] bytes = new byte[8192]; int n;
      while ((n = input.read(bytes)) >= 0) output.write(bytes, 0, n);
      return output.toByteArray();
    }
  }
  private static void atomic(File target, byte[] bytes) throws IOException {
    File temp = new File(target.getParentFile(), ".device-" + UUID.randomUUID());
    try {
      try (FileOutputStream output = new FileOutputStream(temp)) { output.write(bytes); output.getFD().sync(); }
      if (!temp.renameTo(target)) throw new IOException("无法发布 QD 设备元数据");
    } finally { if (temp.exists()) temp.delete(); }
  }
  private static boolean deleteTree(File file) {
    if (file.isDirectory()) {
      File[] children = file.listFiles();
      if (children == null) return false;
      for (File child : children) if (!deleteTree(child)) return false;
    }
    return !file.exists() || file.delete();
  }
}
