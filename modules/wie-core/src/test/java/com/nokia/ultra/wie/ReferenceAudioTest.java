package com.nokia.ultra.wie;

import static org.junit.Assert.*;
import org.junit.Test;

public class ReferenceAudioTest {
  private static byte[] packet(int type, int channels, int rate, int sampleCount, short... pcm) {
    byte[] bytes = new byte[10 + pcm.length * 2];
    bytes[0] = (byte) type; bytes[1] = (byte) channels;
    putInt(bytes, 2, rate); putInt(bytes, 6, sampleCount);
    for (int i = 0; i < pcm.length; i++) {
      bytes[10 + i * 2] = (byte) pcm[i]; bytes[11 + i * 2] = (byte) (pcm[i] >>> 8);
    }
    return bytes;
  }
  private static void putInt(byte[] bytes, int offset, int value) {
    for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (8 * i));
  }

  @Test public void routesReferencePacketOpcodesAndDuplicatesMono() {
    ReferenceAudio audio = new ReferenceAudio();
    audio.accept(packet(ReferenceAudio.OP_PCM_STREAM, 1, 44100, 4,
        (short) 1000, (short) -1000, (short) 2000, (short) -2000), null, null);
    assertEquals(8, audio.queuedBytes());
    short[] output = new short[8];
    assertEquals(4, audio.read(output, 4));
    assertArrayEquals(new short[] {1000, 1000, -1000, -1000, 2000, 2000, -2000, -2000}, output);
    assertEquals(0, audio.queuedBytes());
  }

  @Test public void oneShotWaveChannelIsASlotAndItsMonoSamplesAreDuplicated() {
    ReferenceAudio audio = new ReferenceAudio();
    audio.accept(packet(ReferenceAudio.OP_PLAY_WAVE, 7, 44100, 3,
        (short)1000, (short)-2000, (short)3000), null, null);
    short[] output = new short[6];
    assertEquals(3, audio.read(output, 3));
    assertArrayEquals(new short[] {1000,1000,-2000,-2000,3000,3000}, output);
  }

  @Test public void resamplesStereoStreamToConfiguredOutputRate() {
    ReferenceAudio audio = new ReferenceAudio(44100);
    audio.accept(packet(ReferenceAudio.OP_PCM_STREAM, 2, 22050, 8,
        (short) 0, (short) 100, (short) 1000, (short) 1100,
        (short) 2000, (short) 2100, (short) 3000, (short) 3100), null, null);
    short[] output = new short[16];
    assertEquals(8, audio.read(output, 8));
    assertEquals(0, output[0]); assertEquals(100, output[1]);
    assertEquals(500, output[2]); assertEquals(600, output[3]);
    assertTrue(audio.queuedBytes() == 0);
  }

  @Test public void routesMidiAndRendersHeaderedTwentyMillisecondStream() {
    final int[] handled = {0}; final int[] rendered = {0};
    ReferenceAudio.MidiSynth midi = new ReferenceAudio.MidiSynth() {
      public boolean available() { return true; }
      public byte[] handle(byte[] packet) { handled[0]++; return null; }
      public byte[] render(int millis) { rendered[0] = millis; return packet(2, 2, 44100, 8, (short)1,(short)2,(short)3,(short)4,(short)5,(short)6,(short)7,(short)8); }
      public void reset() { }
    };
    ReferenceAudio audio = new ReferenceAudio();
    audio.accept(new byte[] {3, 1, 2}, midi, null);
    assertEquals(1, handled[0]);
    audio.renderMidiSlice(midi);
    assertEquals(20, rendered[0]);
    assertEquals(16, audio.queuedBytes());
  }

  @Test public void appliesQueueLatencyCapAndCountsDroppedBytes() {
    ReferenceAudio audio = new ReferenceAudio();
    byte[] pcm = new byte[90_000];
    byte[] large = new byte[10 + pcm.length];
    large[0] = 2; large[1] = 2; putInt(large, 2, 44100); putInt(large, 6, pcm.length / 2);
    System.arraycopy(pcm, 0, large, 10, pcm.length);
    audio.accept(large, null, null);
    assertTrue(audio.queuedBytes() <= ReferenceAudio.MAX_QUEUED_BYTES);
    assertTrue(audio.droppedBytes() > 0);
  }
}
