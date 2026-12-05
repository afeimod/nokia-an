import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Desktop-JDK check of the actual pixels in AAPT-packaged launcher PNG resources. */
public final class LauncherIconPixelsTest {
  public static void main(String[] args) throws Exception {
    if (args.length != 3) throw new IllegalArgumentException("APK, resource entry, original PNG");
    try (ZipFile apk = new ZipFile(args[0])) {
      ZipEntry entry = apk.getEntry(args[1]);
      if (entry == null) throw new AssertionError("Missing resource " + args[1]);
      try (InputStream stored = apk.getInputStream(entry)) {
        BufferedImage actual = ImageIO.read(stored);
        BufferedImage expected = ImageIO.read(Paths.get(args[2]).toFile());
        if (actual == null || expected == null) throw new AssertionError("Cannot decode PNG");
        int width = expected.getWidth(), height = expected.getHeight();
        if (actual.getWidth() != width || actual.getHeight() != height)
          throw new AssertionError("Launcher dimensions changed");
        if (!Arrays.equals(
            actual.getRGB(0, 0, width, height, null, 0, width),
            expected.getRGB(0, 0, width, height, null, 0, width)))
          throw new AssertionError("Launcher pixels changed: " + args[1]);
      }
    }
    System.out.println("PASS: packaged launcher pixels match " + args[1]);
  }
}
