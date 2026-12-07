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
 * Read-only ownership inspection of EKA's native SIS registry, not an uninstaller.
 *
 * <p>The caller must serialize inspection and native uninstall with installation/session changes,
 * then verify native getPackages() and registry disappearance after the void JNI uninstall call.
 * An app UID is never treated as a package UID. Only packages in a fresh native getPackages()
 * snapshot can be returned. Unsupported or ambiguous ownership fails with IOException.</p>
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
   * A verified snapshot, not proof that uninstall succeeded. Currently exactly one package;
   * augmentation families and recursive embedded-package removal are deliberately unsupported.
   * ownedAppUids contains unsigned executable/SID identities, for intersection with the app catalog.
   */
  public static final class Plan {
    public final List<Package> packages;
    public final Set<Long> ownedAppUids;
    private final List<File> expectedDeletedFiles;

    private Plan(Package owner, Set<Long> appUids, List<File> expectedDeletedFiles) {
      packages = Collections.singletonList(owner);
      ownedAppUids = Collections.unmodifiableSet(new LinkedHashSet<Long>(appUids));
      this.expectedDeletedFiles = Collections.unmodifiableList(new ArrayList<File>(expectedDeletedFiles));
    }

    /**
     * After native key/registry disappearance is confirmed, verifies that the pre-resolved listed
     * targets are gone too. Native ignores individual delete failures; this method never deletes.
     * It does not claim to verify private directories or unlisted application data.
     */
    public void verifyRemoved() throws IOException {
      for (File target : expectedDeletedFiles) {
        if (target.exists()) throw failure("A SIS package target remains after native uninstall");
      }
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
    if (deviceDrives == null || appUid == 0) throw failure("Missing device drives or app UID");
    List<Package> candidates = parsePackageList(removablePackages);
    if (candidates.isEmpty()) throw failure("No removable SIS packages");
    File drives = deviceDrives.getCanonicalFile();
    if (!drives.isDirectory()) throw failure("Device drives are unavailable");
    File registryRoot = inside(drives, new File(drives, "c/sys/install/sisregistry"));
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
    if (owners.isEmpty()) throw failure("No removable SIS package owns this app UID");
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
    return new Plan(owner.key, appUids, expectedDeletedFiles);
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
    return inside(registryRoot, new File(registryRoot, path));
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
        String normalized = safeGuestPath(target);
        if ((operation == 0 || operation == 1) && sid != 0) {
          result.allInstalledSids.add(unsigned(sid));
        }
        // Native leaves ROM targets alone. Their SIDs still protect shared writable private data.
        if (normalized.charAt(0) == 'z') continue;
        result.deletionTargets.add(normalized); // op8 is FILENULL: deleted on uninstall only
        if (sid != 0) result.privateSids.add(unsigned(sid));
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
      int uid1 = littleInt(header, 0);
      if (uid1 != 0x1000007a && uid1 != 0x10000079) continue;
      if (header[16] != 'E' || header[17] != 'P' || header[18] != 'O' || header[19] != 'C') continue;
      int checksum = uidChecksum(header);
      if (littleInt(header, 12) != checksum) continue;
      int uid3 = littleInt(header, 8);
      if (uid3 != 0) registry.legacyUids.add(unsigned(uid3));
    }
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

  private static String safeGuestPath(String target) throws IOException {
    if (target == null || target.length() < 4 || target.length() > 256
        || !asciiLetter(target.charAt(0)) || target.charAt(1) != ':'
        || (target.charAt(2) != '\\' && target.charAt(2) != '/')) {
      throw failure("Unsafe SIS installed target path");
    }
    String normalized = target.replace('\\', '/').toLowerCase(Locale.ROOT);
    String[] components = normalized.substring(3).split("/", -1);
    for (String component : components) {
      if (component.isEmpty() || component.equals(".") || component.startsWith("..")) {
        throw failure("Unsafe SIS installed target path component");
      }
      for (int i = 0; i < component.length(); i++) {
        char ch = component.charAt(i);
        if (ch < 32 || ch == 127 || ch == ':' || ch == '*' || ch == '?' || ch == '|'
            || ch == '<' || ch == '>' || ch == '"') throw failure("Unsafe SIS installed target path character");
      }
    }
    if (normalized.startsWith(normalized.substring(0, 3) + "sys/bin/")) {
      String filename = components[components.length - 1];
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
    File canonicalParent = parent.getCanonicalFile();
    File canonicalChild = child.getCanonicalFile();
    if (!canonicalChild.getPath().startsWith(canonicalParent.getPath() + File.separator)) {
      throw failure("SIS path escapes its drive or registry root");
    }
    return canonicalChild;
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
