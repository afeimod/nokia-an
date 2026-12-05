package com.nokia.ultra;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SisFrameRateConfigTest {
  @Rule public final TemporaryFolder folder = new TemporaryFolder();

  private File config(File root, int uid) throws IOException {
    File compat = new File(root, "compat");
    assertTrue(compat.isDirectory() || compat.mkdirs());
    return new File(compat, String.format(java.util.Locale.ROOT, "%X.yml", uid));
  }
  private String text(File file) throws IOException {
    return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
  }
  private void put(File file, String value) throws IOException {
    Files.write(file.toPath(), value.getBytes(StandardCharsets.UTF_8));
  }

  @Test public void allModesReachNativeCompatAndRestoreOriginalScalar() throws Exception {
    File root = folder.newFolder();
    int uid = 0xf0123456;
    File file = config(root, uid);
    put(file, "# game config\nfps: 45 # original\ntime-delay: 9\ntexture-replace: true\n");
    SisFrameRateConfig.apply(root, uid, "30");
    assertEquals("# game config\nfps: 30\ntime-delay: 9\ntexture-replace: true\n", text(file));
    SisFrameRateConfig.apply(root, uid, "60");
    assertTrue(text(file).contains("fps: 60\n"));
    SisFrameRateConfig.apply(root, uid, "unlimited");
    assertTrue(text(file).contains("fps: 255\n"));
    // Another subsystem may change a different parameter while override is active.
    put(file, text(file).replace("time-delay: 9", "time-delay: 7"));
    SisFrameRateConfig.apply(root, uid, "native");
    assertEquals("# game config\nfps: 45 # original\ntime-delay: 7\ntexture-replace: true\n", text(file));
    SisFrameRateConfig.apply(root, uid, "30");
    SisFrameRateConfig.apply(root, uid, "native");
    assertTrue(text(file).contains("fps: 45 # original"));
  }

  @Test public void missingNativeScalarRestoresCoreDefaultAndDoesNotTouchOtherApp() throws Exception {
    File root = folder.newFolder();
    File file = config(root, 123);
    put(file, "screen-rotation: 90\n");
    File other = config(root, 124);
    put(other, "fps: 20\n");
    SisFrameRateConfig.apply(root, 123, "30");
    assertTrue(text(file).contains("fps: 30\n"));
    SisFrameRateConfig.apply(root, 123, "native");
    assertEquals("screen-rotation: 90\n", text(file));
    assertEquals("fps: 20\n", text(other));
  }

  @Test public void absentConfigAndRepeatedRestoresProduceValidYaml() throws Exception {
    File root = folder.newFolder();
    SisFrameRateConfig.apply(root, 123, "native");
    assertFalse(new File(root, "compat").exists());
    SisFrameRateConfig.apply(root, 123, "unlimited");
    File file = config(root, 123);
    assertEquals("fps: 255\n", text(file));
    SisFrameRateConfig.apply(root, 123, "native");
    assertEquals("{}\n", text(file));
    SisFrameRateConfig.apply(root, 123, "native");
    assertEquals("{}\n", text(file));
    SisFrameRateConfig.apply(root, 123, "60");
    assertEquals("fps: 60\n", text(file));
  }

  @Test public void restoringOriginalWithoutTrailingNewlineKeepsNewKeysSeparate() throws Exception {
    File root = folder.newFolder();
    File file = config(root, 123);
    put(file, "fps: 45");
    SisFrameRateConfig.apply(root, 123, "30");
    put(file, text(file) + "time-delay: 7\n");
    SisFrameRateConfig.apply(root, 123, "native");
    assertEquals("fps: 45\ntime-delay: 7\n", text(file));
  }

  @Test public void unsupportedYamlFailsWithoutClobberingConfig() throws Exception {
    File root = folder.newFolder();
    File file = config(root, 123);
    for (String original : new String[] {"{fps: 45, time-delay: 9}", "fps: 45\nfps: 60\n"}) {
      put(file, original);
      assertThrows(IOException.class, () -> SisFrameRateConfig.apply(root, 123, "30"));
      assertEquals(original, text(file));
    }
  }
}
