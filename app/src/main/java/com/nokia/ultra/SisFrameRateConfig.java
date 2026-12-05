package com.nokia.ultra;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Edits only EKA's per-app fps scalar, preserving all other compat settings. */
final class SisFrameRateConfig {
  private static final Pattern FPS = Pattern.compile("(?m)^fps[ \\t]*:[^\\r\\n]*(?:\\r?\\n|$)");

  private SisFrameRateConfig() {}

  static synchronized void apply(File root, int uid, String mode) throws IOException {
    String id = String.format(Locale.ROOT, "%X", uid);
    File compat = new File(root, "compat");
    File config = new File(compat, id + ".yml");
    File originals = new File(root, ".frame-rate-originals");
    File baseline = new File(originals, id + ".properties");
    int limit = GameFrameRatePolicy.sisRefreshRate(mode);
    if (limit < 0 && !baseline.exists()) return;
    String text = config.isFile() ? read(config) : "";
    Matcher matcher = FPS.matcher(text);
    String oldLine = matcher.find() ? matcher.group() : "";
    if (matcher.find()) throw new IOException("Duplicate fps keys in " + config);
    // Pinned EKA emits block mappings. Refuse alternate YAML representations
    // rather than appending an ineffective duplicate key to a flow mapping.
    if (text.trim().startsWith("{") && !text.trim().equals("{}"))
      throw new IOException("Unsupported flow-style EKA compat config: " + config);
    String replacement;
    if (limit < 0) {
      Properties saved = new Properties();
      try (FileInputStream in = new FileInputStream(baseline)) { saved.load(in); }
      if (!saved.containsKey("fpsLine")) throw new IOException("Invalid original fps record: " + baseline);
      replacement = saved.getProperty("fpsLine");
    } else {
      if (!baseline.exists()) {
        ensureDirectory(originals);
        Properties saved = new Properties();
        saved.setProperty("fpsLine", oldLine);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        saved.store(bytes, "Original EKA fps scalar before Nokia shell override");
        atomicWrite(baseline, bytes.toByteArray());
      }
      replacement = "fps: " + limit + "\n";
    }
    matcher = FPS.matcher(text);
    if (matcher.find()) {
      // An original final scalar may have had no newline. If a later edit
      // appended other settings, keep their first key on a separate line.
      if (!replacement.isEmpty() && !replacement.endsWith("\n") && matcher.end() < text.length())
        replacement += "\n";
      text = matcher.replaceFirst(Matcher.quoteReplacement(replacement));
    } else if (!replacement.isEmpty()) {
      if (text.trim().equals("{}")) text = "";
      text += (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + replacement;
    }
    if (text.trim().isEmpty()) text = "{}\n";
    ensureDirectory(compat);
    atomicWrite(config, text.getBytes(StandardCharsets.UTF_8));
  }

  private static void ensureDirectory(File dir) throws IOException {
    if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
  }

  private static String read(File file) throws IOException {
    if (file.length() > 1024 * 1024) throw new IOException("Oversized compat config: " + file);
    try (FileInputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[4096];
      int count;
      while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
      return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  private static void atomicWrite(File target, byte[] bytes) throws IOException {
    File temporary = File.createTempFile(".frame-rate-", ".tmp", target.getParentFile());
    try {
      try (FileOutputStream out = new FileOutputStream(temporary)) {
        out.write(bytes);
        out.getFD().sync();
      }
      if (!temporary.renameTo(target)) throw new IOException("Cannot publish " + target);
    } finally {
      if (temporary.exists() && !temporary.delete()) temporary.deleteOnExit();
    }
  }
}
