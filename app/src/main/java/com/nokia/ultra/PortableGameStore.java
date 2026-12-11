package com.nokia.ultra;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Private, Android-independent store for small-console ROMs and original WIE ZIP packages. */
public final class PortableGameStore {
  public static final String CONSOLE = "console";
  public static final String KOREAN = "korean";
  public static final long MAX_BYTES = 128L * 1024 * 1024;
  public static final int MAX_ZIP_ENTRIES = 4096;

  private static final String[] CONSOLE_EXTENSIONS = {
      "nes", "fds", "sfc", "smc", "gb", "gbc", "gba", "md", "gen", "bin", "pce"};
  private final File root, items, saves, staging;
  private final String category;

  /** A committed item. Only one of rom and packageFile is non-null. */
  public static final class Entry {
    public final String id, title, system;
    public final File rom, packageFile;
    public final long size;
    private Entry(String id, String title, String system, File rom, File packageFile, long size) {
      this.id = id; this.title = title; this.system = system;
      this.rom = rom; this.packageFile = packageFile; this.size = size;
    }
  }

  /** category must be exactly {@link #CONSOLE} or {@link #KOREAN}. */
  public PortableGameStore(File filesDir, String category) {
    if (filesDir == null || (!CONSOLE.equals(category) && !KOREAN.equals(category)))
      throw new IllegalArgumentException("filesDir/category invalid");
    this.category = category;
    try {
      File base = filesDir.getCanonicalFile();
      root = child(base, "portable-games");
      File cat = child(root, category);
      items = child(cat, "items"); saves = child(cat, "saves"); staging = child(cat, ".staging");
    } catch (IOException e) { throw new IllegalArgumentException("filesDir invalid", e); }
  }

  /** Caller owns the input stream. ZIP packages are retained byte-for-byte for WIE. */
  public synchronized Entry importPackage(InputStream input, String filename) throws IOException {
    if (input == null) throw new IllegalArgumentException("input == null");
    String name = baseName(filename);
    verifyRoots();
    File temp = child(staging, "import-" + UUID.randomUUID()); ensureDir(temp);
    try {
      File source = child(temp, "source.tmp");
      long sourceSize = copyBounded(input, source, MAX_BYTES);
      String ext = extension(name);
      String system;
      String title = stripExtension(name);
      File payload;
      long payloadSize;
      String digest;
      if (CONSOLE.equals(category)) {
        if ("zip".equals(ext)) {
          ZipChoice choice = extractUniqueRom(source, temp);
          system = systemFor(choice.extension);
          title = stripExtension(choice.name);
          payload = choice.file; payloadSize = choice.size; digest = sha256(payload);
        } else {
          system = systemFor(ext);
          payload = child(temp, "payload." + ext);
          if (!source.renameTo(payload)) copyFile(source, payload, MAX_BYTES);
          payloadSize = payload.length(); digest = sha256(payload);
        }
      } else {
        if (!"zip".equals(ext)) throw new IOException("韩版 WIE 游戏必须是原始 ZIP 文件");
        validateZip(source, true);
        system = "WIE"; payload = source; payloadSize = sourceSize; digest = sha256(payload);
      }
      String id = digest;
      File existing = child(items, id);
      if (existing.exists()) { deleteTree(temp); return readEntry(existing); }
      Properties metadata = new Properties();
      metadata.setProperty("id", id);
      metadata.setProperty("title", title);
      metadata.setProperty("system", system);
      metadata.setProperty("size", Long.toString(payloadSize));
      metadata.setProperty("file", CONSOLE.equals(category) ? "rom." + ("zip".equals(ext) ? payload.getName().substring("payload.".length()) : ext) : "package.zip");
      // Normalize the console payload name before moving the staged directory.
      String storedName = CONSOLE.equals(category) ? "rom." + extension(payload.getName()) : "package.zip";
      if (!payload.getName().equals(storedName)) {
        File normalized = child(temp, storedName);
        if (!payload.renameTo(normalized)) throw new IOException("无法整理游戏文件");
        payload = normalized;
      }
      metadata.setProperty("file", storedName);
      writePropertiesAtomic(child(temp, "entry.properties"), metadata);
      if (!source.equals(payload) && source.exists() && !source.delete()) throw new IOException("无法清理临时文件");
      if (existing.exists()) { deleteTree(temp); return readEntry(existing); }
      if (!temp.renameTo(existing)) throw new IOException("无法提交游戏文件");
      return readEntry(existing);
    } finally { if (temp.exists()) deleteTree(temp); }
  }

  public synchronized List<Entry> list() throws IOException {
    verifyRoots();
    File[] dirs = items.listFiles();
    if (dirs == null) throw new IOException("无法读取游戏目录");
    List<Entry> result = new ArrayList<>();
    for (File dir : dirs) {
      requirePlain(dir);
      if (!dir.isDirectory()) throw new IOException("游戏目录损坏");
      result.add(readEntry(dir));
    }
    Collections.sort(result, (left, right) -> {
      int titleOrder = String.CASE_INSENSITIVE_ORDER.compare(left.title, right.title);
      return titleOrder != 0 ? titleOrder : left.id.compareTo(right.id);
    });
    return Collections.unmodifiableList(result);
  }

  /** Removes the selected package and its isolated save directory; never touches other IDs. */
  public synchronized void remove(String id) throws IOException {
    Entry entry = find(id);
    File item = child(items, entry.id);
    File save = child(saves, entry.id);
    validateTree(item);
    if (save.exists()) validateTree(save);
    if (!deleteTree(item)) throw new IOException("无法删除游戏文件");
    if (save.exists() && !deleteTree(save)) throw new IOException("无法删除游戏存档");
  }

  /** Returns/creates this game's private save directory. */
  public synchronized File saveDirectory(String id) throws IOException {
    find(id);
    File save = child(saves, id); ensureDir(save); return save;
  }

  private Entry find(String id) throws IOException {
    verifyRoots();
    checkedId(id);
    File dir = child(items, id);
    if (!dir.isDirectory()) throw new IOException("游戏不存在");
    return readEntry(dir);
  }

  private Entry readEntry(File dir) throws IOException {
    String id = checkedId(dir.getName()); requirePlain(dir);
    File record = child(dir, "entry.properties"); requirePlain(record);
    Properties p = new Properties();
    try (InputStream in = new FileInputStream(record)) { p.load(in); }
    if (!id.equals(p.getProperty("id"))) throw new IOException("游戏索引损坏");
    String filename = p.getProperty("file", "");
    if (!filename.matches("(?:rom\\.(?:nes|fds|sfc|smc|gb|gbc|gba|md|gen|bin|pce)|package\\.zip)"))
      throw new IOException("游戏文件索引无效");
    File payload = child(dir, filename); requirePlain(payload);
    if (!payload.isFile() || payload.length() != parseSize(p.getProperty("size"))) throw new IOException("游戏文件缺失或大小不符");
    String title = p.getProperty("title", "");
    String system = p.getProperty("system", "");
    boolean consoleItem = CONSOLE.equals(category);
    boolean knownConsoleSystem = "FC".equals(system) || "SFC".equals(system)
        || "GB".equals(system) || "GBC".equals(system) || "GBA".equals(system)
        || "MD".equals(system) || "PCE".equals(system);
    if (consoleItem != filename.startsWith("rom.") || title.isEmpty()
        || (consoleItem && !knownConsoleSystem)
        || (!consoleItem && !"WIE".equals(system))) throw new IOException("游戏信息无效");
    return new Entry(id, title, system, consoleItem ? payload : null, consoleItem ? null : payload, payload.length());
  }

  private static final class ZipChoice { final File file; final String extension, name; final long size; ZipChoice(File f,String e,String n,long s){file=f;extension=e;name=n;size=s;} }
  private ZipChoice extractUniqueRom(File archive, File temp) throws IOException {
    validateZip(archive, false);
    int count = 0; String ext = null, selectedName = null; long size = 0, total = 0; int entries = 0;
    try (ZipInputStream zin = new ZipInputStream(new FileInputStream(archive))) {
      ZipEntry ze;
      while ((ze = zin.getNextEntry()) != null) {
        if (++entries > MAX_ZIP_ENTRIES) throw new IOException("ZIP 文件条目过多");
        validateEntryName(ze.getName());
        if (ze.isDirectory()) {
          byte[] buffer = new byte[32768]; int n;
          while ((n = zin.read(buffer)) != -1) {
            if (n == 0) continue;
            if (n > MAX_BYTES - total) throw new IOException("ZIP 解压总大小超过 128 MB");
            total += n;
          }
          zin.closeEntry();
          continue;
        }
        String e = extension(zipBaseName(ze.getName()));
        boolean candidate = isConsoleExtension(e);
        File out = null; FileOutputStream output = null;
        if (candidate) {
          if (++count > 1) throw new IOException("ZIP 中包含多个 ROM，请每次只导入一个游戏");
          ext = e; selectedName = zipBaseName(ze.getName()); out = child(temp, "payload." + e); output = new FileOutputStream(out);
        }
        try {
          byte[] buffer = new byte[32768]; int n;
          while ((n = zin.read(buffer)) != -1) {
            if (n == 0) continue;
            if (n > MAX_BYTES - total) throw new IOException("ZIP 解压总大小超过 128 MB");
            total += n;
            if (output != null) { size += n; output.write(buffer,0,n); }
          }
        } finally { if (output != null) output.close(); }
        zin.closeEntry();
      }
    }
    if (count != 1) throw new IOException("ZIP 中未找到支持的 ROM 文件");
    return new ZipChoice(child(temp, "payload." + ext), ext, selectedName, size);
  }

  /** Validates every archive member and enforces expanded limits before accepting the ZIP. */
  private static void validateZip(File archive, boolean requireNonEmpty) throws IOException {
    int count = 0; long total = 0;
    try (ZipFile zip = new ZipFile(archive)) {
      java.util.Enumeration<? extends ZipEntry> all = zip.entries();
      while (all.hasMoreElements()) {
        ZipEntry entry = all.nextElement();
        if (++count > MAX_ZIP_ENTRIES) throw new IOException("ZIP 文件条目过多");
        validateEntryName(entry.getName());
        try (InputStream in = zip.getInputStream(entry)) {
          byte[] buffer = new byte[32768]; int n;
          while ((n=in.read(buffer))!=-1) {
            if (n==0) continue;
            if (n > MAX_BYTES - total) throw new IOException("ZIP 解压总大小超过 128 MB");
            total += n;
          }
        }
      }
    } catch (java.util.zip.ZipException e) { throw new IOException("ZIP 文件损坏或格式无效", e); }
    if (requireNonEmpty && count == 0) throw new IOException("WIE ZIP 包为空");
  }

  private static void validateEntryName(String name) throws IOException {
    if (name == null || name.isEmpty() || name.length() > 4096 || name.indexOf('\0') >= 0 || name.indexOf(':') >= 0)
      throw new IOException("ZIP 路径无效");
    String normalized = name.replace('\\','/');
    if (normalized.startsWith("/") || normalized.matches("(?i)^[a-z]:.*")) throw new IOException("ZIP 路径越界");
    String[] parts = normalized.split("/", -1);
    for (int i = 0; i < parts.length; i++) {
      String part = parts[i];
      boolean trailingDirectorySeparator = i == parts.length - 1 && part.isEmpty();
      if (part.equals("..") || part.equals(".") || (part.isEmpty() && !trailingDirectorySeparator))
        throw new IOException("ZIP 路径越界或格式无效");
    }
  }

  private static String systemFor(String ext) throws IOException {
    switch (ext) {
      case "nes": case "fds": return "FC";
      case "sfc": case "smc": return "SFC";
      case "gb": return "GB";
      case "gbc": return "GBC";
      case "gba": return "GBA";
      case "md": case "gen": case "bin": return "MD";
      case "pce": return "PCE";
      default: throw new IOException("不支持的主机 ROM 格式: " + ext);
    }
  }
  private static boolean isConsoleExtension(String e) { for (String allowed:CONSOLE_EXTENSIONS) if (allowed.equals(e)) return true; return false; }
  private static String extension(String name) { int dot=name.lastIndexOf('.'); return dot < 0 ? "" : name.substring(dot+1).toLowerCase(Locale.ROOT); }
  private static String stripExtension(String name) { int dot=name.lastIndexOf('.'); return dot > 0 ? name.substring(0,dot) : name; }
  private static String baseName(String name) throws IOException {
    if (name == null || name.length() > 4096 || name.matches("(?s).*\\p{Cntrl}.*")
        || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0)
      throw new IOException("文件名无效");
    if (name.isEmpty() || name.equals(".") || name.equals("..")) throw new IOException("文件名无效");
    return name;
  }
  private static String zipBaseName(String name) throws IOException {
    String normalized = name.replace('\\', '/');
    String base = normalized.substring(normalized.lastIndexOf('/') + 1);
    if (base.isEmpty() || base.equals(".") || base.equals("..")) throw new IOException("ZIP 文件名无效");
    return base;
  }
  private static String checkedId(String id) throws IOException { if (id==null || !id.matches("[0-9a-f]{64}")) throw new IOException("游戏 ID 无效"); return id; }
  private static long parseSize(String s) throws IOException { try { long n=Long.parseLong(s); if(n<0||n>MAX_BYTES) throw new Exception(); return n; } catch(Exception e){ throw new IOException("游戏大小索引无效",e); } }
  private static String sha256(File f) throws IOException {
    try { MessageDigest md=MessageDigest.getInstance("SHA-256"); try(InputStream in=new FileInputStream(f)){ byte[] b=new byte[32768]; int n; while((n=in.read(b))!=-1) md.update(b,0,n); } StringBuilder out=new StringBuilder(); for(byte v:md.digest()) out.append(String.format(Locale.ROOT,"%02x",v&255)); return out.toString(); }
    catch(NoSuchAlgorithmException e){ throw new IOException(e); }
  }
  private static long copyBounded(InputStream in,File out,long max) throws IOException { long total=0; try(FileOutputStream os=new FileOutputStream(out)){ byte[] b=new byte[32768]; int n; while((n=in.read(b))!=-1){ if(n==0) continue; total+=n; if(total>max) throw new IOException("输入文件超过 128 MB"); os.write(b,0,n); } os.getFD().sync(); } return total; }
  private static void copyFile(File from,File to,long max) throws IOException { try(InputStream in=new FileInputStream(from)){ copyBounded(in,to,max); } }
  private static void writePropertiesAtomic(File file,Properties p) throws IOException { File temp=new File(file.getParentFile(),"meta-"+UUID.randomUUID()+".tmp"); try(FileOutputStream out=new FileOutputStream(temp)){p.store(out,"portable game");out.getFD().sync();} if(!temp.renameTo(file)) throw new IOException("无法保存游戏索引"); }
  private void verifyRoots() throws IOException {
    ensureDir(root); ensureDir(items); ensureDir(saves); ensureDir(staging);
    requirePlain(root); requirePlain(items); requirePlain(saves); requirePlain(staging);
  }
  private static File child(File parent,String name) throws IOException { if(name.contains("/")||name.contains("\\")||name.equals(".")||name.equals("..")) throw new IOException("存储路径无效"); File f=new File(parent,name); if(!f.getCanonicalFile().equals(f.getAbsoluteFile())) throw new IOException("存储路径包含符号链接"); return f; }
  private static void ensureDir(File f) throws IOException { requirePlain(f); if(!f.exists()&&!f.mkdirs()) throw new IOException("无法创建游戏目录"); if(!f.isDirectory()) throw new IOException("游戏路径不是目录"); }
  private static void requirePlain(File f) throws IOException { if(!f.getAbsoluteFile().equals(f.getCanonicalFile())) throw new IOException("存储路径包含符号链接"); }
  private static boolean deleteTree(File f) { if(!f.exists()) return true; File[] children=f.listFiles(); if(children!=null) for(File c:children) if(!deleteTree(c)) return false; return f.delete(); }
  private static void validateTree(File f) throws IOException { requirePlain(f); if(f.isDirectory()){ File[] c=f.listFiles(); if(c==null) throw new IOException("无法检查游戏目录"); for(File x:c) validateTree(x); } }
}
