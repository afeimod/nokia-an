package com.nokia.ultra;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Bounded, dependency-free PCM16 WAV validation shared by playback and user import. */
final class NokiaWave {
  static final int MAX_BYTES = 1024 * 1024;
  static final double MAX_SECONDS = 2.0;
  final int sampleRate;
  final int channels;
  final byte[] pcm;

  private NokiaWave(int sampleRate, int channels, byte[] pcm) {
    this.sampleRate = sampleRate;
    this.channels = channels;
    this.pcm = pcm;
  }

  static NokiaWave read(File file) throws IOException {
    try (InputStream input = new FileInputStream(file)) {
      return parse(readBounded(input));
    }
  }

  static byte[] readBounded(InputStream input) throws IOException {
    if (input == null) throw new IOException("未选择音频");
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int count;
    while ((count = input.read(buffer)) != -1) {
      if (count == 0) continue;
      if (output.size() + count > MAX_BYTES) throw new IOException("WAV 不能超过 1 MiB");
      output.write(buffer, 0, count);
    }
    return output.toByteArray();
  }

  static NokiaWave parse(byte[] bytes) throws IOException {
    if (bytes == null
        || bytes.length > MAX_BYTES
        || bytes.length < 44
        || !ascii(bytes, 0, "RIFF")
        || !ascii(bytes, 8, "WAVE")
        || u32(bytes, 4) + 8 != bytes.length) throw new IOException("无效的 RIFF/WAV 文件");
    int channels = 0, rate = 0, encoding = 0, bits = 0, alignment = 0;
    long byteRate = 0;
    int dataOffset = -1, dataLength = 0;
    boolean formatSeen = false;
    int offset = 12;
    while (offset + 8 <= bytes.length) {
      long sizeLong = u32(bytes, offset + 4);
      int start = offset + 8;
      if (sizeLong > Integer.MAX_VALUE || start + sizeLong > bytes.length)
        throw new IOException("WAV 数据块超出文件范围");
      int size = (int) sizeLong;
      if (ascii(bytes, offset, "fmt ")) {
        if (formatSeen || size < 16) throw new IOException("无效/重复的 WAV 格式块");
        formatSeen = true;
        encoding = u16(bytes, start);
        channels = u16(bytes, start + 2);
        rate = (int) u32(bytes, start + 4);
        byteRate = u32(bytes, start + 8);
        alignment = u16(bytes, start + 12);
        bits = u16(bytes, start + 14);
      } else if (ascii(bytes, offset, "data")) {
        if (dataOffset != -1) throw new IOException("WAV 不允许多个音频数据块");
        dataOffset = start;
        dataLength = size;
      }
      offset = start + size + (size & 1);
    }
    if (offset != bytes.length
        || !formatSeen
        || encoding != 1
        || bits != 16
        || (channels != 1 && channels != 2)
        || rate < 8000
        || rate > 48000
        || alignment != channels * 2
        || byteRate != (long) rate * channels * 2
        || dataOffset < 0
        || dataLength <= 0
        || dataLength % (channels * 2) != 0)
      throw new IOException("仅支持 8–48 kHz、单/双声道、未压缩 PCM16 WAV");
    if (dataLength / (double) (rate * channels * 2) > MAX_SECONDS)
      throw new IOException("操作音不能超过 2 秒");
    boolean audible = false;
    for (int i = dataOffset; i < dataOffset + dataLength; i += 2)
      if ((short) u16(bytes, i) != 0) {
        audible = true;
        break;
      }
    if (!audible) throw new IOException("音频只有静音");
    byte[] pcm = new byte[dataLength];
    System.arraycopy(bytes, dataOffset, pcm, 0, dataLength);
    return new NokiaWave(rate, channels, pcm);
  }

  static String safeLabel(String text) {
    String label = text == null ? "" : text.replaceAll("[\\p{Cntrl}]", " ").trim();
    if (label.isEmpty()) label = "本地音效";
    return label.substring(0, Math.min(80, label.length()));
  }

  static String safeRightsNote(String text) {
    if (text == null) return "";
    String note = text.replaceAll("[\\p{Cntrl}]", " ").trim();
    return note.substring(0, Math.min(500, note.length()));
  }

  private static boolean ascii(byte[] bytes, int offset, String value) {
    if (offset < 0 || offset + value.length() > bytes.length) return false;
    for (int i = 0; i < value.length(); i++) if (bytes[offset + i] != value.charAt(i)) return false;
    return true;
  }

  private static int u16(byte[] b, int o) {
    return (b[o] & 255) | ((b[o + 1] & 255) << 8);
  }

  private static long u32(byte[] b, int o) {
    return (long) u16(b, o) | ((long) u16(b, o + 2) << 16);
  }
}
