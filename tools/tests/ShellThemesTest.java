package com.nokia.ultra;

import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import javax.imageio.ImageIO;

/** Standalone Java test: no Android SDK, JUnit, Gradle, or external image library required. */
public final class ShellThemesTest {
  private static int checks;

  public static void main(String[] args) throws Exception {
    Path assets = Paths.get(args.length == 0 ? "app/src/main/assets" : args[0]);
    check(ShellThemes.count() == 17, "Seven stable themes plus ten documented web adaptations");
    check(ShellThemes.LEGACY_COUNT == 3, "Three stable legacy slots");
    legacy();
    fallback();
    Properties metadata = new Properties();
    try (Reader input =
        new InputStreamReader(
            Files.newInputStream(assets.resolve("shell-themes/catalog.properties")),
            StandardCharsets.UTF_8)) {
      metadata.load(input);
    }
    check(Integer.parseInt(metadata.getProperty("count")) == ShellThemes.count(), "Metadata count");
    check(Integer.parseInt(metadata.getProperty("legacyCount")) == 3, "Metadata legacy count");
    check(
        "original-reference-adaptation".equals(metadata.getProperty("artwork")),
        "Honest provenance");
    Set<String> names = new HashSet<>(), images = new HashSet<>();
    for (int i = 0; i < ShellThemes.count(); i++) {
      check(names.add(ShellThemes.name(i)), "Unique names");
      check(ShellThemes.foreground(i) >>> 24 == 255, "Opaque foreground");
      check(ShellThemes.ink(i) >>> 24 == 255, "Opaque ink");
      check(
          contrast(ShellThemes.ink(i), ShellThemes.accent(i)) >= 4.5, "Accent selection text " + i);
      check(ShellThemes.iconStyle(i).matches("classic|deep-blue|violet"), "Existing icon style");
      if (i < 3) continue;
      String prefix = "theme." + i + ".";
      check(ShellThemes.name(i).endsWith(i < 7 ? "·参考适配" : "·网页适配"), "Adaptation label " + i);
      check(ShellThemes.name(i).equals(metadata.getProperty(prefix + "name")), "Name metadata");
      check(
          ShellThemes.iconStyle(i).equals(metadata.getProperty(prefix + "iconStyle")),
          "Style metadata");
      check(hex(ShellThemes.top(i)).equals(metadata.getProperty(prefix + "top")), "Top metadata");
      check(
          hex(ShellThemes.bottom(i)).equals(metadata.getProperty(prefix + "bottom")),
          "Bottom metadata");
      check(
          hex(ShellThemes.accent(i)).equals(metadata.getProperty(prefix + "accent")),
          "Accent metadata");
      check(
          hex(ShellThemes.foreground(i)).equals(metadata.getProperty(prefix + "foreground")),
          "Text metadata");
      check(hex(ShellThemes.ink(i)).equals(metadata.getProperty(prefix + "ink")), "Ink metadata");
      String asset = ShellThemes.backgroundAsset(i);
      check(asset.matches("shell-themes/[a-z0-9-]+\\.png"), "Safe asset path");
      check(asset.equals(metadata.getProperty(prefix + "asset")), "Asset metadata");
      if (i < 7) {
        check(metadata.getProperty(prefix + "referenceUid").matches("[0-9a-f]{8}"), "Source UID");
      } else {
        check(metadata.getProperty(prefix + "referencePage", "").startsWith("https://www.nokioteca.net/blog/"), "Verified source article");
        check(metadata.getProperty(prefix + "referenceImage", "").startsWith("https://www.nokioteca.net/blog/"), "Public source preview");
        check(metadata.getProperty(prefix + "sourceSha256", "").matches("[0-9a-f]{64}"), "Pinned source hash");
        check(metadata.getProperty(prefix + "crop", "").matches("[0-9]+,[0-9]+,[0-9]+,[0-9]+"), "Reproducible crop");
        check(!metadata.getProperty(prefix + "referenceAuthor", "").isEmpty(), "Original author attribution");
        check("web-preview-background-adaptation".equals(metadata.getProperty(prefix + "provenance")), "Honest screenshot adaptation");
      }
      check(!metadata.getProperty(prefix + "referenceName", "").isEmpty(), "Embedded source name");
      Path path = assets.resolve(asset);
      byte[] data = Files.readAllBytes(path);
      String digest = digest(data);
      check(digest.equals(metadata.getProperty(prefix + "sha256")), "PNG SHA-256");
      check(images.add(digest), "Distinct backgrounds");
      check(
          data.length == Integer.parseInt(metadata.getProperty(prefix + "bytes")), "Byte metadata");
      check(data.length < (i < 7 ? 32768 : 262144), "Bounded PNG payload");
      BufferedImage image = ImageIO.read(path.toFile());
      check(image != null, "Decodable PNG");
      check(image.getWidth() == ShellThemes.BACKGROUND_WIDTH, "PNG width");
      check(image.getHeight() == ShellThemes.BACKGROUND_HEIGHT, "PNG height");
      check(image.getWidth() == Integer.parseInt(metadata.getProperty("width")), "Width metadata");
      check(
          image.getHeight() == Integer.parseInt(metadata.getProperty("height")), "Height metadata");
      double minimum = Double.POSITIVE_INFINITY;
      Set<Integer> colors = new HashSet<>();
      for (int y = 0; y < image.getHeight(); y++) {
        for (int x = 0; x < image.getWidth(); x++) {
          int color = image.getRGB(x, y);
          check(color >>> 24 == 255, "Opaque background pixel");
          colors.add(color);
          minimum = Math.min(minimum, contrast(ShellThemes.foreground(i), color));
        }
      }
      check(colors.size() > (i < 7 ? image.getHeight() : 16), "Non-flat source background");
      check(minimum >= 4.5, "All background pixels meet 4.5:1 text contrast: " + i + " " + minimum);
      for (int sample = 0; sample <= 255; sample++) {
        check(
            contrast(
                    ShellThemes.foreground(i),
                    mix(ShellThemes.top(i), ShellThemes.bottom(i), sample))
                >= 4.5,
            "Gradient fallback text " + i);
      }
      System.out.printf(
          "%d %s: %,d bytes, minimum text contrast %.2f:1%n",
          i, ShellThemes.name(i), data.length, minimum);
    }
    check(!ShellThemes.backgroundAsset(6).isEmpty(), "Light background retained");
    check(ShellThemes.foreground(6) != 0xffffffff, "Light background uses dark foreground");
    System.out.println(
        "ShellThemesTest: " + checks + " checks passed; legacy indices and palettes unchanged.");
  }

  private static void legacy() {
    String[] names = {"经典蓝绿", "深海蓝", "紫罗兰"};
    String[] styles = {"classic", "deep-blue", "violet"};
    int[][] colors = {
      {0xff0754a5, 0xff65c69b, 0xffb6ebdb, 0xff00346e},
      {0xff031a3c, 0xff164869, 0xff78cedc, 0xff001d3b},
      {0xff382050, 0xff8c5889, 0xffefbadc, 0xff3a1245}
    };
    for (int i = 0; i < 3; i++) {
      check(ShellThemes.name(i).equals(names[i]), "Legacy name " + i);
      check(ShellThemes.top(i) == colors[i][0], "Legacy top " + i);
      check(ShellThemes.bottom(i) == colors[i][1], "Legacy bottom " + i);
      check(ShellThemes.accent(i) == colors[i][2], "Legacy accent " + i);
      check(ShellThemes.ink(i) == colors[i][3], "Legacy ink " + i);
      check(ShellThemes.foreground(i) == 0xffffffff, "Legacy foreground " + i);
      check(ShellThemes.iconStyle(i).equals(styles[i]), "Legacy icon style " + i);
      check(ShellThemes.backgroundAsset(i).isEmpty(), "Legacy gradient " + i);
    }
  }

  private static void fallback() {
    for (int value : new int[] {-1, Integer.MIN_VALUE, ShellThemes.count(), Integer.MAX_VALUE}) {
      check(ShellThemes.normalizeIndex(value) == 0, "Invalid preference fallback");
      check(ShellThemes.name(value).equals(ShellThemes.name(0)), "Invalid name");
      check(ShellThemes.top(value) == ShellThemes.top(0), "Invalid top");
      check(ShellThemes.bottom(value) == ShellThemes.bottom(0), "Invalid bottom");
      check(ShellThemes.accent(value) == ShellThemes.accent(0), "Invalid accent");
      check(ShellThemes.foreground(value) == ShellThemes.foreground(0), "Invalid foreground");
      check(ShellThemes.ink(value) == ShellThemes.ink(0), "Invalid ink");
      check(ShellThemes.iconStyle(value).equals(ShellThemes.iconStyle(0)), "Invalid style");
      check(ShellThemes.backgroundAsset(value).isEmpty(), "Invalid asset");
    }
  }

  private static int mix(int first, int last, int sample) {
    int result = 0xff000000;
    for (int shift : new int[] {16, 8, 0}) {
      int a = first >> shift & 255, b = last >> shift & 255;
      result |= (a + (b - a) * sample / 255) << shift;
    }
    return result;
  }

  private static double contrast(int first, int last) {
    double a = luminance(first), b = luminance(last);
    return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
  }

  private static double luminance(int color) {
    double[] weights = {.2126, .7152, .0722};
    double total = 0;
    for (int i = 0; i < 3; i++) {
      double channel = (color >> (16 - i * 8) & 255) / 255.0;
      total +=
          weights[i]
              * (channel <= .04045 ? channel / 12.92 : Math.pow((channel + .055) / 1.055, 2.4));
    }
    return total;
  }

  private static String hex(int color) {
    return String.format("%06x", color & 0xffffff);
  }

  private static String digest(byte[] data) throws Exception {
    StringBuilder result = new StringBuilder();
    for (byte value : MessageDigest.getInstance("SHA-256").digest(data)) {
      result.append(String.format("%02x", value & 255));
    }
    return result.toString();
  }

  private static void check(boolean value, String message) {
    checks++;
    if (!value) throw new AssertionError(message);
  }
}
