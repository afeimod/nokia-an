package com.nokia.ultra.wie;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;

public class WieReferenceAdapterTest {
  private static byte[] guestJar() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream jar = new ZipOutputStream(bytes)) {
      jar.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
      jar.write("Manifest-Version: 1.0\r\n\r\n".getBytes("US-ASCII"));
      jar.closeEntry();
      jar.putNextEntry(new ZipEntry("binary.mod"));
      jar.write(new byte[] {1, 2, 3, 4, 5});
      jar.closeEntry();
    }
    return bytes.toByteArray();
  }

  private static byte[] read(File file) throws Exception {
    Method method = WieNative.class.getDeclaredMethod("readPackageBytes", File.class);
    method.setAccessible(true);
    return (byte[]) method.invoke(null, file);
  }

  @Test public void carrierBytesArePassedWholeBecauseReferenceNeedsAppInfo() throws Exception {
    File carrier = File.createTempFile("wie-carrier", ".zip");
    byte[] jar = guestJar();
    try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(carrier))) {
      zip.putNextEntry(new ZipEntry("app_info")); zip.write("MClass:Clet\n".getBytes("US-ASCII")); zip.closeEntry();
      zip.putNextEntry(new ZipEntry("game.jar")); zip.write(jar); zip.closeEntry();
    }
    byte[] expected = java.nio.file.Files.readAllBytes(carrier.toPath());
    assertArrayEquals(expected, read(carrier));
    carrier.delete();
  }

  @Test public void jarInputIsPassedThroughByteForByte() throws Exception {
    File jarFile = File.createTempFile("wie-direct", ".jar");
    byte[] jar = guestJar();
    try (FileOutputStream out = new FileOutputStream(jarFile)) { out.write(jar); }
    assertArrayEquals(jar, read(jarFile));
    jarFile.delete();
  }

  @Test public void referenceFrameValidationRequiresTwoHeaderShortsAndAllRgb565Pixels() throws Exception {
    Method method = WieNative.class.getDeclaredMethod("setDimensions", short[].class);
    method.setAccessible(true);
    assertTrue((Boolean) method.invoke(null, (Object) new short[] {2, 2, 0, 1, 2, 3}));
    assertFalse((Boolean) method.invoke(null, (Object) new short[] {2, 2, 0, 1, 2}));
    assertFalse((Boolean) method.invoke(null, (Object) new short[] {0, 2, 0, 1}));
  }
}
