package com.nokia.ultra;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validates native SIS ownership and preflights host-side uninstall completion for pinned EKA JNI.
 *
 * <p>A native package UID is never inferred from an application UID. Package plans must match the
 * complete fresh getPackages() snapshot and on-disk registry. Registry-less legacy applications
 * require a unique UID-verified System/apps directory and must not overlap any SIS package.</p>
 *
 * <p>Layout follows package/src/registry.cpp and utils/des.h in the bundled EKA source. SCSU
 * follows common/src/unicode.cpp, including its nonstandard expansion-window offset.</p>
 */
public final class SisPackageRegistry {
  private static final int MAX_REGISTRY_BYTES = 2 * 1024 * 1024;
  private static final long MAX_TOTAL_REGISTRY_BYTES = 64L * 1024 * 1024;
  private static final int MAX_PACKAGES = 4096;
  private static final int MAX_ITEMS = 65536;
  private static final int MAX_DESCRIPTOR_UNITS = 16383;

  private SisPackageRegistry() {}

  /** An immutable native uninstall key. uid preserves the uint32 bit pattern for JNI. */
  public static final class Package {
    public final int uid;
    public final int index;
    public final String name;

    private Package(int uid, int index, String name) {
      this.uid = uid;
      this.index = index;
      this.name = name;
    }
  }

  /**
   * An immutable, preflighted removal snapshot. Package families remain unsupported; a card or
   * already-unregistered legacy application has no native package key. ownedAppUids uses uint32.
   */
  public static final class Plan {
    public final List<Package> packages;
    public final Set<Long> ownedAppUids;
    private final File drives;
    private final List<File> registryFiles;
    private final InstalledGameFiles.Removal removal;

    private Plan(File drives, Package owner, Set<Long> appUids, List<File> files, List<File> trees,
        List<File> registryFiles) throws IOException {
      packages = owner == null ? Collections.emptyList() : Collections.singletonList(owner);
      ownedAppUids = Collections.unmodifiableSet(new LinkedHashSet<Long>(appUids));
      this.drives = drives;
      this.registryFiles = registryFiles;
      removal = InstalledGameFiles.prepareRemoval(drives, files, trees);
    }

    /** Verifies the listed targets, UID registrations and selected application directories. */
    public void verifyRemoved() throws IOException {
      removal.verifyRemoved();
    }

    /**
     * Completes file removal only after BOTH the fresh native package list and on-disk registry
     * confirm the native uninstall. Old cores may silently leave FILENULL/undefined targets and
     * AIF/RSC registrations. Every Java deletion was scoped and checked before the native call.
     */
    public void completeRemoval(String[] remainingPackages) throws IOException {
      validatePackageList(remainingPackages);
      for (Package installed : packages) {
        if (containsPackage(remainingPackages, installed.uid, installed.index))
          throw failure("SIS 内核未能删除软件包：" + installed.name);
      }
      for (File registry : registryFiles) {
        SafeStoragePaths.child(drives, registry);
        if (registry.exists()) throw failure("SIS 软件包注册文件尚未删除");
      }
      removal.delete();
    }
  }

  /**
   * Inspects {@code ekaRoot/data/drives/c/sys/install/sisregistry} without changing any file.
   * {@code removablePackages} must be the complete, fresh native getPackages() triple array.
   * Null, malformed/stale snapshots, unreadable registries, absent owners and ambiguity throw.
   */
  public static Plan inspect(File ekaRoot, int appUid, String[] removablePackages)
      throws IOException {
    if (ekaRoot == null) throw failure("Missing EKA root");
    return inspectDrives(new File(ekaRoot, "data/drives"), appUid, removablePackages);
  }

  /** Inspects a device's real C:/D:/E: parent, including an isolated RH-29 drive family. */
  public static Plan inspectDrives(File deviceDrives, int appUid, String[] removablePackages)
      throws IOException {
    return inspectDrives(deviceDrives, appUid, removablePackages, false);
  }

  /** Also supports card installs and AIF/APP remnants whose old SIS registry is already gone. */
  public static Plan inspectRemovalDrives(File deviceDrives, int appUid, String[] removablePackages)
      throws IOException {
    return inspectDrives(deviceDrives, appUid, removablePackages, true);
  }

  private static Plan inspectDrives(File deviceDrives, int appUid, String[] removablePackages,
      boolean allowLegacyDirectory) throws IOException {
    if (deviceDrives == null || appUid == 0) throw failure("Missing device drives or app UID");
    List<Package> candidates = parsePackageList(removablePackages);
    if (candidates.isEmpty() && !allowLegacyDirectory) throw failure("No removable SIS packages");
    File drives = SafeStoragePaths.normalize(deviceDrives);
    if (!drives.isDirectory()) throw failure("Device drives are unavailable");
    File registryRoot = resolveGuestFile(drives, "c:/sys/install/sisregistry");
    // Only the registry's fixed two levels are enumerated. Never search drive trees for apps.
    // Non-removable entries must also participate in ambiguity and shared-data checks.
    List<Registry> registries = loadRegistries(registryRoot, candidates);
    List<Registry> owners = new ArrayList<Registry>();
    for (Registry registry : registries) {
      collectLegacyUids(drives, registry);
      // token.sids is not authoritative; use desc.sid and verified SID-less executable UID3.
      if (registry.sids.contains(unsigned(appUid)) || registry.legacyUids.contains(unsigned(appUid))) {
        owners.add(registry);
      }
    }
    if (owners.isEmpty()) {
      if (allowLegacyDirectory) return legacyDirectoryPlan(drives, appUid, registries);
      throw failure("No removable SIS package owns this app UID");
    }
    if (owners.size() != 1) throw failure("More than one SIS package claims this app UID");
    Registry owner = owners.get(0);
    if (owner.inRom || !owner.removable || !containsKey(candidates, owner.key)) {
      throw failure("The owning SIS package cannot be removed");
    }
    if (owner.installType != 0) throw failure("Only a standalone base SIS package is supported");
    for (Package embedded : owner.embedded) {
      if (embedded.uid != owner.key.uid) {
        throw failure("The owning SIS package recursively removes an embedded package");
      }
    }
    rejectSiblingRegistries(registryRoot, owner.key);
    for (Registry other : registries) {
      if (other == owner) continue;
      if (other.key.uid == owner.key.uid) throw failure("SIS augmentation families are unsupported");
      for (Package embedded : other.embedded) {
        if (embedded.uid == owner.key.uid && embedded.index == owner.key.index) {
          throw failure("The owning SIS package is embedded in another package");
        }
      }
      for (String target : owner.deletionTargets) {
        if (other.targets.contains(target)) throw failure("SIS packages share an installed target");
      }
      Set<Long> otherUids = new LinkedHashSet<Long>(other.allInstalledSids);
      otherUids.addAll(other.legacyUids);
      for (Long sid : owner.privateSids) {
        if (otherUids.contains(sid)) throw failure("SIS packages share an executable or private SID");
        String privatePath = "/private/" + String.format(Locale.ROOT, "%08x", sid) + "/";
        for (String target : other.targets) {
          if (target.substring(2).startsWith(privatePath)
              || target.substring(2).equals(privatePath.substring(0, privatePath.length() - 1))) {
            throw failure("Another SIS package owns data inside the app's private directory");
          }
        }
      }
    }
    // Resolve once before uninstall, including absent targets, and reject host symlink escapes.
    List<File> expectedDeletedFiles = new ArrayList<File>();
    for (String target : owner.deletionTargets) {
      expectedDeletedFiles.add(resolveGuestFile(drives, target));
    }
    for (Long sid : owner.privateSids) {
      for (char drive = 'a'; drive < 'z'; drive++) {
        resolveGuestFile(drives, drive + ":/private/" + String.format(Locale.ROOT, "%08x", sid));
      }
    }
    Set<Long> appUids = new LinkedHashSet<Long>(owner.sids);
    appUids.addAll(owner.legacyUids);
    List<File> trees = NgageCardInstaller.applicationDirectories(drives, appUids);
    trees.addAll(privateDirectories(drives, owner));
    List<File> registrations = applicationRegistrations(drives, appUids);
    rejectSharedCleanup(drives, registries, owner, appUids, trees, registrations);
    expectedDeletedFiles.addAll(registrations);
    return new Plan(drives, owner.key, appUids, expectedDeletedFiles, trees,
        Collections.singletonList(registryFile(registryRoot, owner.key)));
  }

  /** Only writable guest data drives; shared ownership was checked before selecting these trees. */
  private static List<File> privateDirectories(File drives, Registry owner) throws IOException {
    List<File> result = new ArrayList<>();
    for (Long sid : owner.privateSids) {
      boolean romTwin = false;
      for (String target : owner.sidTargets.get(sid)) {
        // The shared host contains firmware-specific Z: roots. Preserve private data when ANY
        // installed ROM has a same-name executable; Java must never delete data native retained.
        File z = SafeStoragePaths.child(drives, new File(drives, "z"));
        if (!z.exists()) continue;
        File[] firmwares = z.listFiles();
        if (firmwares == null) throw failure("Cannot inspect ROM executable ownership");
        if (NgageCardInstaller.resolve(z, target.substring(3)).exists()) romTwin = true;
        for (File firmware : firmwares) {
          SafeStoragePaths.child(z, firmware);
          if (firmware.isDirectory()
              && NgageCardInstaller.resolve(firmware, target.substring(3)).exists()) romTwin = true;
        }
      }
      if (romTwin) continue;
      for (char drive : new char[] {'c', 'd', 'e'})
        result.add(resolveGuestFile(drives, drive + ":/private/" + String.format(Locale.ROOT, "%08x", sid)));
    }
    return result;
  }

  private static Plan legacyDirectoryPlan(File drives, int appUid, List<Registry> registries)
      throws IOException {
    Set<Long> uids = Collections.singleton(unsigned(appUid));
    List<File> trees = NgageCardInstaller.applicationDirectories(drives, uids);
    if (trees.size() != 1) throw failure("找不到 UID 对应的唯一旧版应用目录，未删除任何文件");
    List<File> registrations = applicationRegistrations(drives, uids);
    rejectSharedCleanup(drives, registries, null, uids, trees, registrations);
    return new Plan(drives, null, uids, registrations, trees, Collections.emptyList());
  }

  /** Only UID-matching Apparc registration resources in its two fixed writable directories. */
  private static List<File> applicationRegistrations(File drives, Set<Long> uids) throws IOException {
    List<File> result = new ArrayList<>();
    int count = 0;
    for (char drive : new char[] {'c', 'd', 'e'}) {
      for (String relative : new String[] {"private/10003a3f/apps", "private/10003a3f/import/apps"}) {
        File directory = resolveGuestFile(drives, drive + ":/" + relative);
        if (!directory.exists()) continue;
        File[] files = directory.listFiles();
        if (files == null) throw failure("Cannot inspect application registration resources");
        for (File file : files) {
          if (++count > MAX_ITEMS) throw failure("Too many application registration resources");
          String name = file.getName().toLowerCase(Locale.ROOT);
          if (!(name.endsWith(".rsc") || name.matches(".*\\.r[0-9a-z]{2,3}$"))) continue;
          SafeStoragePaths.child(directory, file);
          if (!file.isFile() || file.length() < 12) continue;
          byte[] header = new byte[12];
          try (FileInputStream input = new FileInputStream(file)) { readFully(input, header); }
          long uid = registrationUidFromHeader(header);
          if (uids.contains(uid)) result.add(file);
        }
      }
    }
    return result;
  }

  static long registrationUidFromHeader(byte[] header) {
    if (header == null || header.length < 12 || (header[0] & 255) != 0x6b
        || (header[1] & 255) != 0x4a) return -1;
    return unsigned(littleInt(header, 8));
  }

  private static void rejectSharedCleanup(File drives, List<Registry> registries, Registry owner,
      Set<Long> appUids, List<File> trees, List<File> registrations) throws IOException {
    for (Registry other : registries) {
      if (other == owner) continue;
      for (Long uid : appUids) {
        if (other.allInstalledSids.contains(uid) || other.legacyUids.contains(uid))
          throw failure("Another SIS package uses this application UID");
      }
      // Include FILENULL as well: it is still an explicit claim made by another package.
      for (String guest : other.deletionTargets) {
        File target = resolveGuestFile(drives, guest);
        for (File tree : trees) {
          if (target.equals(tree) || target.getPath().startsWith(tree.getPath() + File.separator)
              || tree.getPath().startsWith(target.getPath() + File.separator))
            throw failure("Another SIS package uses this application directory");
        }
        if (registrations.contains(target)) throw failure("Another SIS package owns this registration resource");
      }
    }
  }

  /** Validates the entire triple array; an invalid snapshot must never mean "package disappeared". */
  public static void validatePackageList(String[] packages) throws IOException {
    parsePackageList(packages);
  }

  /** Checks a native uninstall key only after validating every triple, including trailing entries. */
  public static boolean containsPackage(String[] packages, int uid, int index) throws IOException {
    if (index < 0) throw failure("Negative SIS package index");
    boolean found = false;
    for (Package candidate : parsePackageList(packages)) {
      if (candidate.uid == uid && candidate.index == index) found = true;
    }
    return found;
  }

  private static List<Package> parsePackageList(String[] triples) throws IOException {
    if (triples == null || triples.length % 3 != 0 || triples.length / 3 > MAX_PACKAGES) {
      throw failure("Invalid native SIS package triples");
    }
    List<Package> result = new ArrayList<Package>();
    Set<String> keys = new LinkedHashSet<String>();
    for (int i = 0; i < triples.length; i += 3) {
      long uid = decimal(triples[i], 0xffffffffL);
      long index = decimal(triples[i + 1], Integer.MAX_VALUE);
      String name = triples[i + 2];
      if (name == null || name.length() > MAX_DESCRIPTOR_UNITS || name.indexOf('\0') >= 0) {
        throw failure("Invalid native SIS package name");
      }
      String key = uid + ":" + index;
      if (!keys.add(key)) throw failure("Duplicate native SIS package key");
      result.add(new Package((int) uid, (int) index, name));
    }
    return result;
  }

  private static long decimal(String value, long max) throws IOException {
    if (value == null || value.isEmpty() || value.length() > 10) {
      throw failure("Invalid decimal SIS package key");
    }
    long result = 0;
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch < '0' || ch > '9') throw failure("Invalid decimal SIS package key");
      result = result * 10 + ch - '0';
      if (result > max) throw failure("SIS package key is out of range");
    }
    return result;
  }

  private static List<Registry> loadRegistries(File registryRoot, List<Package> candidates)
      throws IOException {
    Map<String, Package> expected = new LinkedHashMap<String, Package>();
    for (Package candidate : candidates) expected.put(key(candidate), candidate);
    Set<String> seen = new LinkedHashSet<String>();
    List<Registry> result = new ArrayList<Registry>();
    if (!registryRoot.exists() && candidates.isEmpty()) return result;
    File[] folders = registryRoot.listFiles();
    if (folders == null || folders.length > MAX_ITEMS) throw failure("SIS registry is unavailable or oversized");
    long totalBytes = 0;
    for (File folder : folders) {
      if (!folder.isDirectory()) continue;
      folder = inside(registryRoot, folder);
      File[] entries = folder.listFiles();
      if (entries == null || entries.length > MAX_ITEMS) throw failure("Unreadable SIS registry directory");
      for (File entry : entries) {
        if (!entry.getName().toLowerCase(Locale.ROOT).endsWith(".reg")) continue;
        if (result.size() >= MAX_PACKAGES) throw failure("Too many SIS registries");
        int uid = hexWord(folder.getName());
        String filename = entry.getName();
        int index = hexWord(filename.substring(0, filename.length() - 4));
        if (index < 0) throw failure("Negative SIS registry filename index");
        File file = inside(registryRoot, entry);
        totalBytes += file.length();
        if (totalBytes > MAX_TOTAL_REGISTRY_BYTES) throw failure("SIS registry snapshot is too large");
        Package pathKey = new Package(uid, index, null);
        if (!seen.add(key(pathKey))) throw failure("Duplicate SIS registry key");
        Registry registry = parseRegistry(readRegistry(file), pathKey);
        Package nativeKey = expected.get(key(pathKey));
        if (nativeKey != null && !nativeKey.name.equals(registry.key.name)) {
          throw failure("Native SIS package and on-disk package names disagree");
        }
        if (registry.removable && nativeKey == null) {
          throw failure("Native SIS package snapshot is stale");
        }
        result.add(registry);
      }
    }
    if (!seen.containsAll(expected.keySet())) throw failure("Native SIS package registry is missing");
    return result;
  }

  private static String key(Package value) { return unsigned(value.uid) + ":" + value.index; }

  private static boolean containsKey(List<Package> values, Package requested) {
    for (Package value : values) {
      if (value.uid == requested.uid && value.index == requested.index) return true;
    }
    return false;
  }

  private static int hexWord(String value) throws IOException {
    if (value.length() != 8) throw failure("Invalid SIS registry path key");
    long result = 0;
    for (int i = 0; i < value.length(); i++) {
      char ch = Character.toLowerCase(value.charAt(i));
      int digit = ch >= '0' && ch <= '9' ? ch - '0' : ch >= 'a' && ch <= 'f' ? ch - 'a' + 10 : -1;
      if (digit < 0) throw failure("Invalid SIS registry path key");
      result = (result << 4) | digit;
    }
    return (int) result;
  }

  private static File registryFile(File registryRoot, Package key) throws IOException {
    String path = String.format(Locale.ROOT, "%08x/%08x.reg", key.uid, key.index);
    return NgageCardInstaller.resolve(registryRoot, path);
  }

  private static void rejectSiblingRegistries(File registryRoot, Package owner) throws IOException {
    File registryFile = registryFile(registryRoot, owner);
    File[] siblings = registryFile.getParentFile().listFiles();
    if (siblings == null) throw failure("Cannot inspect the SIS package registry directory");
    for (File sibling : siblings) {
      if (sibling.getName().toLowerCase(Locale.ROOT).endsWith(".reg")
          && !sibling.getCanonicalFile().equals(registryFile)) {
        throw failure("SIS augmentation families are unsupported");
      }
    }
  }

  private static byte[] readRegistry(File file) throws IOException {
    long length = file.length();
    if (!file.isFile() || length <= 0 || length > MAX_REGISTRY_BYTES) {
      throw failure("Missing or oversized SIS registry file");
    }
    byte[] data = new byte[(int) length];
    try (FileInputStream input = new FileInputStream(file)) {
      readFully(input, data);
      if (input.read() != -1) throw failure("SIS registry changed during inspection");
    }
    return data;
  }

  private static void readFully(FileInputStream input, byte[] data) throws IOException {
    int position = 0;
    while (position < data.length) {
      int count = input.read(data, position, data.length - position);
      if (count <= 0) throw failure("Truncated SIS registry or executable");
      position += count;
    }
  }

  private static Registry parseRegistry(byte[] bytes, Package key) throws IOException {
    Reader in = new Reader(bytes);
    Package stored = readPackage(in);
    if (stored.uid != key.uid || stored.index != key.index) {
      throw failure("SIS registry path and stored package key disagree");
    }
    Registry result = new Registry(stored);
    in.skip(8); // token.drives, completely_present
    in.skipItems(4); // token.sids is not authoritative and may be empty
    int controllerCount = in.count(21);
    for (int i = 0; i < controllerCount; i++) {
      in.skip(16); // three version uint32 fields, controller offset
      in.skip(4); // hash algorithm
      in.bytesDescriptor();
    }
    in.skip(28); // token version, language, selected_drive, unused1/unused2
    int major = in.u16();
    int minor = in.u16();
    if (major != 5 || (minor != 3 && minor != 4)) {
      throw failure("Unsupported SIS registry format version");
    }
    in.unicodeDescriptor(); // localized vendor
    result.installType = in.i32();
    result.inRom = in.i32() == 1; // native normalizes historical uninitialized values this way
    in.skip(24); // deletable_preinstalled, signed, trust, remove_with_last_dependent, timestamp
    in.skipItems(28); // dependencies: uid, from_version[3], to_version[3]
    int embeddedCount = in.count(10);
    for (int i = 0; i < embeddedCount; i++) result.embedded.add(readPackage(in));
    in.skipItems(8); // properties
    int fileCount = in.count(30);
    for (int i = 0; i < fileCount; i++) {
      String target = in.unicodeDescriptor();
      in.unicodeDescriptor(); // MIME
      int operation = in.i32();
      in.skip(8); // operation_options, hash.algorithm
      in.bytesDescriptor();
      in.skip(12); // uncompressed_length uint64, file index uint32
      int sid = in.i32();
      if (operation == 0 || operation == 1 || operation == 8) {
        if ((operation == 0 || operation == 1) && sid != 0)
          result.allInstalledSids.add(unsigned(sid));
        // Match EKA packages::uninstall_package: ROM is skipped before target-path validation.
        // ROM SIS metadata may legitimately contain wildcard/doubled separators (e.g. resource.r*);
        // it is never a writable deletion target and must not block removal of the user's package.
        if (isRomTarget(target)) continue;
        String normalized = safeGuestPath(target);
        result.deletionTargets.add(normalized); // op8 is FILENULL: deleted on uninstall only
        if (sid != 0) {
          long privateSid = unsigned(sid);
          result.privateSids.add(privateSid);
          Set<String> targets = result.sidTargets.get(privateSid);
          if (targets == null) result.sidTargets.put(privateSid, targets = new LinkedHashSet<String>());
          targets.add(normalized);
        }
        if (operation == 0 || operation == 1) {
          result.targets.add(normalized);
          if (sid != 0) result.sids.add(unsigned(sid));
          else if (normalized.endsWith(".exe") || normalized.endsWith(".app")) {
            result.legacyExecutables.add(target);
          }
        }
      }
    }
    in.skip(36); // trust_status
    in.skipItems(4); // install_chain_indices
    result.removable = in.i32() != 0;
    in.skip(4); // signed_by_sucert
    if (minor >= 4) {
      in.skipItems(4); // supported_language_ids
      int names = in.count(1);
      for (int i = 0; i < names; i++) in.unicodeDescriptor();
      int vendors = in.count(1);
      for (int i = 0; i < vendors; i++) in.unicodeDescriptor();
    }
    if (!in.finished()) throw failure("Unexpected trailing SIS registry data");
    return result;
  }

  private static Package readPackage(Reader in) throws IOException {
    int uid = in.i32();
    String name = in.unicodeDescriptor();
    in.unicodeDescriptor(); // vendor
    int index = in.i32();
    if (index < 0) throw failure("Negative stored SIS package index");
    return new Package(uid, index, name);
  }

  private static void collectLegacyUids(File drives, Registry registry) throws IOException {
    if (registry.legacyRead) return;
    registry.legacyRead = true;
    for (String guest : registry.legacyExecutables) {
      File executable = resolveGuestFile(drives, guest);
      if (executable == null || !executable.isFile()) continue;
      if (executable.length() < 20) continue;
      byte[] header = new byte[20];
      try (FileInputStream input = new FileInputStream(executable)) {
        readFully(input, header);
      }
      long uid = executableUidFromHeader(header);
      if (uid > 0) registry.legacyUids.add(uid);
    }
  }

  static long executableUidFromHeader(byte[] header) {
    if (header == null || header.length < 20) return -1;
    int uid1 = littleInt(header, 0);
    if (uid1 != 0x1000007a && uid1 != 0x10000079) return -1;
    if (header[16] != 'E' || header[17] != 'P' || header[18] != 'O' || header[19] != 'C') return -1;
    if (littleInt(header, 12) != uidChecksum(header)) return -1;
    return unsigned(littleInt(header, 8));
  }

  private static int uidChecksum(byte[] bytes) {
    int[] crc = new int[2];
    for (int parity = 0; parity < 2; parity++) {
      for (int i = parity; i < 12; i += 2) {
        crc[parity] ^= (bytes[i] & 255) << 8;
        for (int bit = 0; bit < 8; bit++) {
          crc[parity] = ((crc[parity] << 1) ^ ((crc[parity] & 0x8000) != 0 ? 0x1021 : 0)) & 0xffff;
        }
      }
    }
    return (crc[1] << 16) | crc[0];
  }

  private static int littleInt(byte[] bytes, int offset) {
    return (bytes[offset] & 255) | ((bytes[offset + 1] & 255) << 8)
        | ((bytes[offset + 2] & 255) << 16) | ((bytes[offset + 3] & 255) << 24);
  }

  /** Resolves only each listed path component, never searches the drive for executables. */
  private static File resolveGuestFile(File drives, String guest) throws IOException {
    String normalized = safeGuestPath(guest);
    if (normalized.charAt(0) == 'z') return null;
    File drive = inside(drives, new File(drives, normalized.substring(0, 1)));
    File current = drive;
    String relative = guest.substring(3).replace('\\', '/');
    for (String component : relative.split("/", -1)) {
      File exact = new File(current, component);
      // Symbian is case-insensitive; enumerate this component only, not descendants.
      String[] names = current.list();
      if (names == null) {
        if (!current.exists()) {
          current = inside(drive, exact);
          continue;
        }
        throw failure("Cannot read an installed executable path");
      }
      String match = null;
      for (String name : names) {
        if (name.equalsIgnoreCase(component)) {
          if (match != null) throw failure("Ambiguous case in an installed executable path");
          match = name;
        }
      }
      current = inside(drive, match == null ? exact : new File(exact.getParentFile(), match));
    }
    return current;
  }

  private static boolean isRomTarget(String target) {
    return target != null && !target.isEmpty() && Character.toLowerCase(target.charAt(0)) == 'z';
  }

  private static String safeGuestPath(String target) throws IOException {
    if (target == null || target.length() < 4 || target.length() > 256
        || !asciiLetter(target.charAt(0)) || target.charAt(1) != ':'
        || (target.charAt(2) != '\\' && target.charAt(2) != '/')
        || target.charAt(target.length() - 1) == '\\' || target.charAt(target.length() - 1) == '/') {
      throw failure("Unsafe SIS installed target path");
    }
    String normalized = target.replace('\\', '/').toLowerCase(Locale.ROOT);
    String[] rawComponents = normalized.substring(3).split("/", -1);
    List<String> canonicalComponents = new ArrayList<>();
    for (int index = 0; index < rawComponents.length; index++) {
      String component = rawComponents[index];
      if (component.isEmpty()) {
        // EKA rejects doubled separators, but a final separator is a directory spelling.
        if (index == rawComponents.length - 1 && !canonicalComponents.isEmpty()) continue;
        throw failure("Unsafe SIS installed target path component in " + target);
      }
      if (component.equals(".")) continue; // EKA accepts and the guest filesystem resolves this in-place.
      if (component.equals(".."))
        throw failure("Unsafe SIS installed target path component in " + target);
      for (int i = 0; i < component.length(); i++) {
        if (component.charAt(i) == 0)
          throw failure("Unsafe SIS installed target path character in " + target);
      }
      canonicalComponents.add(component);
    }
    if (canonicalComponents.isEmpty()) throw failure("SIS installed target has no filename: " + target);
    normalized = normalized.substring(0, 3) + String.join("/", canonicalComponents);
    if (normalized.startsWith(normalized.substring(0, 3) + "sys/bin/")) {
      String filename = canonicalComponents.get(canonicalComponents.size() - 1);
      for (int i = 0; i < filename.length(); i++) {
        if (filename.charAt(i) > 127) throw failure("Non-ASCII SIS executable name");
      }
    }
    return normalized;
  }

  private static boolean asciiLetter(char value) {
    return (value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z');
  }

  private static File inside(File parent, File child) throws IOException {
    return SafeStoragePaths.child(parent, child);
  }

  private static long unsigned(int value) { return value & 0xffffffffL; }
  private static IOException failure(String message) { return new IOException(message); }

  private static final class Registry {
    final Package key;
    final Set<Long> sids = new LinkedHashSet<Long>();
    final Set<Long> allInstalledSids = new LinkedHashSet<Long>();
    final Set<Long> legacyUids = new LinkedHashSet<Long>();
    final Set<String> targets = new LinkedHashSet<String>();
    final Set<String> deletionTargets = new LinkedHashSet<String>();
    final Set<Long> privateSids = new LinkedHashSet<Long>();
    final Map<Long, Set<String>> sidTargets = new LinkedHashMap<Long, Set<String>>();
    final List<String> legacyExecutables = new ArrayList<String>();
    final List<Package> embedded = new ArrayList<Package>();
    int installType;
    boolean inRom;
    boolean removable;
    boolean legacyRead;
    Registry(Package key) { this.key = key; }
  }

  /** Bounded little-endian native serializer plus Symbian cardinality/SCSU descriptors. */
  private static final class Reader {
    final byte[] data;
    int position;
    Reader(byte[] data) { this.data = data; }
    int remaining() { return data.length - position; }
    boolean finished() { return position == data.length; }
    int u8() throws IOException {
      if (remaining() < 1) throw failure("Truncated SIS registry");
      return data[position++] & 255;
    }
    int u16() throws IOException { return u8() | (u8() << 8); }
    int i32() throws IOException {
      if (remaining() < 4) throw failure("Truncated SIS registry integer");
      int result = littleInt(data, position);
      position += 4;
      return result;
    }
    void skip(int bytes) throws IOException {
      if (bytes < 0 || bytes > remaining()) throw failure("Truncated SIS registry field");
      position += bytes;
    }
    int count(int minimumItemBytes) throws IOException {
      long count = unsigned(i32());
      if (count > MAX_ITEMS || count > remaining() / minimumItemBytes) {
        throw failure("Invalid SIS registry array count");
      }
      return (int) count;
    }
    void skipItems(int itemBytes) throws IOException { skip(count(itemBytes) * itemBytes); }
    int cardinality() throws IOException {
      int first = u8();
      if ((first & 1) == 0) return first >>> 1;
      if ((first & 3) == 1) return (first | (u8() << 8)) >>> 2;
      // EKA's 4-byte writer / 3-byte reader branch disagrees. Never desynchronize on it.
      throw failure("Unsupported oversized Symbian descriptor cardinality");
    }
    void bytesDescriptor() throws IOException {
      int value = cardinality();
      int units = value >>> 1;
      if (units > MAX_DESCRIPTOR_UNITS) throw failure("Oversized SIS byte descriptor");
      skip(units);
    }
    String unicodeDescriptor() throws IOException {
      int value = cardinality();
      int units = value >>> 1;
      if (units > MAX_DESCRIPTOR_UNITS) throw failure("Oversized SIS Unicode descriptor");
      if ((value & 1) != 0) {
        if (units > remaining() / 2) throw failure("Truncated raw SIS Unicode descriptor");
        StringBuilder result = new StringBuilder(units);
        for (int i = 0; i < units; i++) result.append((char) u16());
        return result.toString();
      }
      int[] dynamic = {0x80, 0xc0, 0x400, 0x600, 0x900, 0x3040, 0x30a0, 0xff00};
      int[] fixed = {0, 0x80, 0x100, 0x300, 0x2000, 0x2080, 0x2100, 0x3000};
      int active = 0x80;
      boolean unicode = false;
      StringBuilder result = new StringBuilder(units);
      while (result.length() < units) {
        int ch = u8();
        int codepoint = -1;
        if (unicode) {
          if (ch <= 0xdf || ch >= 0xf3) codepoint = (ch << 8) | u8();
          else if (ch == 0xf0) codepoint = (u8() << 8) | u8();
          else if (ch >= 0xe0 && ch <= 0xe7) { active = dynamic[ch - 0xe0]; unicode = false; }
          else if (ch >= 0xe8 && ch <= 0xef) {
            active = dynamic[ch - 0xe8] = windowBase(u8()); unicode = false;
          } else if (ch == 0xf1) {
            int hi = u8(), lo = u8();
            active = dynamic[hi >>> 5] = 0x1000 + 0x80 * ((hi & 31) * 256 + lo);
            unicode = false;
          } else throw failure("Invalid SIS Unicode-mode SCSU command");
        } else {
          if (ch == 0 || ch == 9 || ch == 10 || ch == 13 || (ch >= 0x20 && ch <= 0x7f)) codepoint = ch;
          else if (ch >= 0x80) codepoint = active + ch - 0x80;
          else if (ch == 0x0e) codepoint = (u8() << 8) | u8();
          else if (ch == 0x0f) unicode = true;
          else if (ch >= 1 && ch <= 8) {
            int quoted = u8();
            codepoint = quoted < 0x80 ? fixed[ch - 1] + quoted : dynamic[ch - 1] + quoted - 0x80;
          } else if (ch >= 0x10 && ch <= 0x17) active = dynamic[ch - 0x10];
          else if (ch >= 0x18 && ch <= 0x1f) active = dynamic[ch - 0x18] = windowBase(u8());
          else if (ch == 0x0b) {
            int hi = u8(), lo = u8();
            active = dynamic[hi >>> 5] = 0x1000 + 0x80 * ((hi & 31) * 256 + lo);
          } else throw failure("Invalid SIS single-byte SCSU command");
        }
        if (codepoint >= 0) {
          if (codepoint > 0x10ffff || result.length() + Character.charCount(codepoint) > units) {
            throw failure("SIS SCSU output exceeds its declared length");
          }
          result.appendCodePoint(codepoint);
        }
      }
      return result.toString();
    }
    int windowBase(int index) throws IOException {
      if (index >= 1 && index <= 0x67) return index * 0x80;
      if (index >= 0x68 && index <= 0xa7) return index * 0x80 + 0xac00;
      int[] special = {0xc0, 0x250, 0x370, 0x530, 0x3040, 0x30a0, 0xff60};
      if (index >= 0xf9) return special[index - 0xf9];
      throw failure("Reserved SIS SCSU window definition");
    }
  }
}
