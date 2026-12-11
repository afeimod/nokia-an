package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class PortableAudioPumpPolicyTest {
  @Test public void nativeChunkAdaptsDeviceBurstIntoReferenceRateFrames() {
    assertEquals(256, PortableAudioPumpPolicy.chunkFrames(0, 0));
    assertEquals(256, PortableAudioPumpPolicy.chunkFrames(256, 44100));
    assertEquals(220, PortableAudioPumpPolicy.chunkFrames(240, 48000));
    assertEquals(96, PortableAudioPumpPolicy.chunkFrames(1, 192000));
    assertEquals(2048, PortableAudioPumpPolicy.chunkFrames(8192, 44100));
  }

  @Test public void trackUsesReferenceSixtyMillisecondTargetAndThirtyMillisecondPrefill() {
    assertEquals(PortableAudioPumpPolicy.TARGET_BUFFER_BYTES,
        PortableAudioPumpPolicy.trackBufferBytes(4000));
    assertEquals(20000, PortableAudioPumpPolicy.trackBufferBytes(20000));
    assertFalse(PortableAudioPumpPolicy.shouldStartPlayback(1322));
    assertTrue(PortableAudioPumpPolicy.shouldStartPlayback(1323));
  }
}
