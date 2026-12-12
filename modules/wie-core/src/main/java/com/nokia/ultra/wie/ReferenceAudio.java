package com.nokia.ultra.wie;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Audio packet adapter for the reference Mini Mobile WIE JNI ABI.
 *
 * <p>Reference NativeBridge output packets are not a flat PCM stream:
 * opcode 1 is one-shot waveform PCM, opcode 2 is an optionally-headered PCM
 * stream, opcodes 3..7 are MIDI messages, and opcode 8 is vibration. PCM stream
 * payload headers are little-endian: opcode, channel count, sample rate (u32),
 * sample count (u32), then signed PCM16. This class buffers only PCM; callers
 * own AudioTrack lifetime and should call {@link #renderMidiSlice()} on a
 * dedicated ~20 ms MIDI pump when the reference MIDI library is available.
 * All methods are thread-safe so JNI polling, MIDI rendering, and AudioTrack
 * consumption may use distinct owner threads.
 */
public final class ReferenceAudio {
  public static final int OP_PLAY_WAVE = 1;
  public static final int OP_PCM_STREAM = 2;
  public static final int OP_VIBRATE = 8;
  public static final int HEADER_BYTES = 10;
  public static final int DEFAULT_OUTPUT_RATE = 44_100;
  public static final int MAX_SAMPLE_RATE = 192_000;
  /** Same queued-byte latency ceiling as the reference PcmStreamWriter. */
  public static final int MAX_QUEUED_BYTES = 0x15888;
  private static final int MAX_PACKET_BYTES = 4 * 1024 * 1024;

  public interface MidiSynth {
    boolean available();
    byte[] handle(byte[] event);
    /** Render exactly the requested duration in milliseconds. */
    byte[] render(int durationMs);
    void reset();
  }

  public interface Vibrator { void vibrate(byte[] packet); }

  private static final class Pcm {
    final byte[] bytes;
    final int rate, channels, frames;
    double position;
    Pcm(byte[] bytes, int rate, int channels) {
      this.bytes = bytes; this.rate = rate; this.channels = channels;
      this.frames = bytes.length / (channels * 2);
    }
  }

  private final ArrayDeque<Pcm> queue = new ArrayDeque<>();
  private int queuedBytes;
  private int outputRate;
  private long droppedBytes;

  public ReferenceAudio() { this(DEFAULT_OUTPUT_RATE); }
  public ReferenceAudio(int outputRate) { setOutputRate(outputRate); }

  public synchronized void setOutputRate(int rate) {
    if (rate < 8_000 || rate > MAX_SAMPLE_RATE) throw new IllegalArgumentException("Unsupported output rate " + rate);
    if (outputRate != 0 && outputRate != rate) clear();
    outputRate = rate;
  }

  /** Route one native output packet according to the reference AndroidAudioOutput opcode table. */
  public void accept(byte[] packet, MidiSynth midi, Vibrator vibrator) {
    if (packet == null || packet.length == 0) return;
    int kind = packet[0] & 0xff;
    if (kind == OP_PLAY_WAVE) {
      enqueueWave(packet);
    } else if (kind == OP_PCM_STREAM) {
      if (packet.length >= HEADER_BYTES) enqueueStream(packet);
      else if (midi != null) midi.handle(packet.clone());
    } else if (kind >= 3 && kind <= 7) {
      if (midi != null) midi.handle(packet.clone());
    } else if (kind == OP_VIBRATE && vibrator != null) {
      vibrator.vibrate(packet.clone());
    }
  }

  private void enqueueWave(byte[] packet) {
    if (packet.length < HEADER_BYTES || packet.length > MAX_PACKET_BYTES) return;
    int rate = readIntLE(packet, 2);
    int declaredSamples = readIntLE(packet, 6);
    if (!validRate(rate) || declaredSamples <= 0) return;
    int bytes = Math.min(packet.length - HEADER_BYTES, safeTimesTwo(declaredSamples));
    // Opcode 1's byte after the opcode identifies the playback slot, not
    // channel count. The native clip payload is always mono PCM16.
    bytes &= ~1;
    if (bytes == 0) return;
    enqueue(Arrays.copyOfRange(packet, HEADER_BYTES, HEADER_BYTES + bytes), rate, 1);
  }

  private void enqueueStream(byte[] packet) {
    if (packet.length < HEADER_BYTES || packet.length > MAX_PACKET_BYTES) return;
    int channels = packet[1] & 0xff;
    int rate = readIntLE(packet, 2);
    int declaredSamples = readIntLE(packet, 6);
    if ((channels != 1 && channels != 2) || !validRate(rate) || declaredSamples <= 0) return;
    int bytes = Math.min(packet.length - HEADER_BYTES, safeTimesTwo(declaredSamples));
    bytes -= bytes % (channels * 2);
    if (bytes == 0) return;
    enqueue(Arrays.copyOfRange(packet, HEADER_BYTES, HEADER_BYTES + bytes), rate, channels);
  }

  /** Feed the reference MIDI stream packet into this queue; render(20) uses the same type-2 header. */
  public void renderMidiSlice(MidiSynth midi) {
    if (midi == null || !midi.available()) return;
    byte[] packet = midi.render(20);
    if (packet != null && packet.length >= HEADER_BYTES && (packet[0] & 0xff) == OP_PCM_STREAM)
      enqueueStream(packet);
  }

  private synchronized void enqueue(byte[] bytes, int rate, int channels) {
    if (outputRate == 0) outputRate = DEFAULT_OUTPUT_RATE;
    if (rate != outputRate && rate != DEFAULT_OUTPUT_RATE) {
      // Linear resampling occurs while pulling; retain source-rate packet metadata.
    }
    while (queuedBytes + bytes.length > MAX_QUEUED_BYTES && !queue.isEmpty()) {
      Pcm stale = queue.removeFirst();
      queuedBytes -= stale.bytes.length;
      droppedBytes += stale.bytes.length;
    }
    if (bytes.length > MAX_QUEUED_BYTES) {
      int originalLength = bytes.length;
      int aligned = MAX_QUEUED_BYTES - MAX_QUEUED_BYTES % (channels * 2);
      bytes = Arrays.copyOfRange(bytes, bytes.length - aligned, bytes.length);
      droppedBytes += originalLength - aligned;
    }
    queue.addLast(new Pcm(bytes, rate, channels));
    queuedBytes += bytes.length;
  }

  /**
   * Fill interleaved stereo PCM16 at {@link #outputRate}; returns frames written.
   * If the guest stream underruns, the remaining output is silenced. Source packets
   * are linearly resampled and mono packets duplicated to stereo.
   */
  public synchronized int read(short[] output, int requestedFrames) {
    if (output == null || requestedFrames <= 0 || output.length < 2) return 0;
    int frames = Math.min(requestedFrames, output.length / 2);
    Arrays.fill(output, 0, frames * 2, (short) 0);
    int written = 0;
    while (written < frames && !queue.isEmpty()) {
      Pcm pcm = queue.peekFirst();
      if (pcm.frames == 0 || pcm.position >= pcm.frames) {
        queue.removeFirst(); queuedBytes -= pcm.bytes.length; continue;
      }
      int left = sample(pcm, 0, pcm.position);
      int right = pcm.channels == 1 ? left : sample(pcm, 1, pcm.position);
      output[written * 2] = (short) left;
      output[written * 2 + 1] = (short) right;
      pcm.position += (double) pcm.rate / outputRate;
      written++;
      if (pcm.position >= pcm.frames) { queue.removeFirst(); queuedBytes -= pcm.bytes.length; }
    }
    return frames; // includes zero-filled underrun region, ready for AudioTrack.write
  }

  private static int sample(Pcm pcm, int channel, double position) {
    int i0 = Math.min((int) position, pcm.frames - 1);
    int i1 = Math.min(i0 + 1, pcm.frames - 1);
    double fraction = position - i0;
    int a = readShortLE(pcm.bytes, (i0 * pcm.channels + channel) * 2);
    int b = readShortLE(pcm.bytes, (i1 * pcm.channels + channel) * 2);
    return (int) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(a + (b - a) * fraction)));
  }

  public synchronized int queuedBytes() { return queuedBytes; }
  public synchronized long droppedBytes() { return droppedBytes; }
  public synchronized void clear() { queue.clear(); queuedBytes = 0; }
  public synchronized void reset(MidiSynth midi) { clear(); droppedBytes = 0; if (midi != null) midi.reset(); }

  private static boolean validRate(int rate) { return rate >= 4_000 && rate <= MAX_SAMPLE_RATE; }
  private static int safeTimesTwo(int value) { return value > (Integer.MAX_VALUE / 2) ? Integer.MAX_VALUE : value * 2; }
  private static int readIntLE(byte[] bytes, int offset) {
    return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8)
        | ((bytes[offset + 2] & 0xff) << 16) | (bytes[offset + 3] << 24);
  }
  private static int readShortLE(byte[] bytes, int offset) { return (short) ((bytes[offset] & 0xff) | (bytes[offset + 1] << 8)); }
}
