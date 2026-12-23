package com.nokia.ultra;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.junit.Test;

public final class InstallDocumentPickerTest {
  @Test public void copiesJavaPackageLargerThanFormer512MiBLimitWithoutFixedCap() throws Exception {
    long size = 1024L * 1024L * 1024L + 1;
    CountingInputStream input = new CountingInputStream(size);
    CountingOutputStream output = new CountingOutputStream();

    InstallDocumentPicker.copy(input, output);

    assertEquals(size, input.consumed);
    assertEquals(size, output.written);
  }

  private static final class CountingInputStream extends InputStream {
    private long remaining;
    long consumed;

    CountingInputStream(long size) { remaining = size; }

    @Override public int read() {
      if (remaining == 0) return -1;
      remaining--;
      consumed++;
      return 0;
    }

    @Override public int read(byte[] buffer, int offset, int length) {
      if (remaining == 0) return -1;
      int count = (int) Math.min(remaining, length);
      remaining -= count;
      consumed += count;
      return count;
    }
  }

  private static final class CountingOutputStream extends OutputStream {
    long written;

    @Override public void write(int value) { written++; }

    @Override public void write(byte[] buffer, int offset, int length) throws IOException {
      written += length;
    }
  }
}
