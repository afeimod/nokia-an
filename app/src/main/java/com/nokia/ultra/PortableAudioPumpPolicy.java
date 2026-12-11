package com.nokia.ultra;

/** Device-adaptive chunk and buffering constants copied from the reference MmfAudioPump. */
final class PortableAudioPumpPolicy {
  static final int OUTPUT_RATE = 44_100;
  static final int DEFAULT_CHUNK_FRAMES = 256;
  static final int MIN_CHUNK_FRAMES = 96;
  static final int MAX_CHUNK_FRAMES = 2048;
  static final int PREFILL_FRAMES = 1323;
  static final int TARGET_BUFFER_BYTES = 0x2958;

  private PortableAudioPumpPolicy() {}

  static int chunkFrames(int outputFramesPerBuffer, int outputSampleRate) {
    if (outputFramesPerBuffer <= 0 || outputSampleRate <= 0) return DEFAULT_CHUNK_FRAMES;
    long converted = (long) outputFramesPerBuffer * OUTPUT_RATE / outputSampleRate;
    return (int) Math.max(MIN_CHUNK_FRAMES, Math.min(MAX_CHUNK_FRAMES, converted));
  }

  static int trackBufferBytes(int minBufferSizeBytes) {
    if (minBufferSizeBytes <= 0) throw new IllegalArgumentException("invalid min buffer size");
    return Math.max(minBufferSizeBytes, TARGET_BUFFER_BYTES);
  }

  static boolean shouldStartPlayback(long framesWritten) { return framesWritten >= PREFILL_FRAMES; }
}
