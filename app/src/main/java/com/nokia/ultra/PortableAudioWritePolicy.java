package com.nokia.ultra;

/** Keeps generated PCM intact when the native producer outruns the playback buffer. */
final class PortableAudioWritePolicy {
  private PortableAudioWritePolicy() {}

  static int requestedShorts(int pcmLength, int stereoFrames) {
    if (pcmLength < 0 || stereoFrames < 0) throw new IllegalArgumentException("negative audio size");
    return Math.min(pcmLength, Math.min(Integer.MAX_VALUE / 2, stereoFrames) * 2);
  }

  static int nextOffset(int offset, int written, int requested) {
    if (offset < 0 || written < 0 || requested < 0 || offset > requested || written > requested - offset)
      throw new IllegalArgumentException("invalid audio write progress");
    return offset + written;
  }
}
