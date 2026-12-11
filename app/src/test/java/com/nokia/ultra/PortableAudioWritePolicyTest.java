package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class PortableAudioWritePolicyTest {
  @Test public void clipsRequestedStereoSamplesToBufferCapacity() {
    assertEquals(0, PortableAudioWritePolicy.requestedShorts(8192, 0));
    assertEquals(2048, PortableAudioWritePolicy.requestedShorts(8192, 1024));
    assertEquals(6, PortableAudioWritePolicy.requestedShorts(6, 1024));
    assertEquals(8192, PortableAudioWritePolicy.requestedShorts(8192, 10000));
  }

  @Test public void partialBlockingWritesResumeAtNextUnwrittenShort() {
    assertEquals(512, PortableAudioWritePolicy.nextOffset(0, 512, 2048));
    assertEquals(1536, PortableAudioWritePolicy.nextOffset(512, 1024, 2048));
    assertEquals(2048, PortableAudioWritePolicy.nextOffset(1536, 512, 2048));
  }
}
