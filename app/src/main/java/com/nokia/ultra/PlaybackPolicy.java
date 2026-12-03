package com.nokia.ultra;

import java.util.Random;

/** Pure-Java queue and time policies shared by the local media panel and its tests. */
public final class PlaybackPolicy {
  private PlaybackPolicy() {}

  public enum Mode {
    LIST_LOOP("列表循环"),
    SINGLE_LOOP("单曲循环"),
    SEQUENTIAL("顺序播放"),
    SHUFFLE("随机播放");

    private final String label;

    Mode(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }

    public Mode next() {
      Mode[] modes = values();
      return modes[(ordinal() + 1) % modes.length];
    }
  }

  /** Returns the automatically selected next index, or -1 at the end of sequential playback. */
  public static int nextIndex(int current, int size, Mode mode, Random random) {
    if (size <= 0) return -1;
    int index = normalize(current, size);
    Mode selected = mode == null ? Mode.LIST_LOOP : mode;
    switch (selected) {
      case SINGLE_LOOP:
        return index;
      case SEQUENTIAL:
        return index + 1 < size ? index + 1 : -1;
      case SHUFFLE:
        return randomOther(index, size, random);
      case LIST_LOOP:
      default:
        return (index + 1) % size;
    }
  }

  /**
   * Returns the previous-track index. A single-loop mode still permits explicit user navigation.
   */
  public static int previousIndex(int current, int size, Mode mode, Random random) {
    if (size <= 0) return -1;
    int index = normalize(current, size);
    Mode selected = mode == null ? Mode.LIST_LOOP : mode;
    if (selected == Mode.SHUFFLE) return randomOther(index, size, random);
    if (selected == Mode.SEQUENTIAL || selected == Mode.SINGLE_LOOP)
      return index > 0 ? index - 1 : index;
    return (index + size - 1) % size;
  }

  /** A manually requested next track advances in single-loop mode too. */
  public static int manualNextIndex(int current, int size, Mode mode, Random random) {
    if (size <= 0) return -1;
    int index = normalize(current, size);
    Mode selected = mode == null ? Mode.LIST_LOOP : mode;
    if (selected == Mode.SHUFFLE) return randomOther(index, size, random);
    if (selected == Mode.SEQUENTIAL) return index + 1 < size ? index + 1 : index;
    return (index + 1) % size;
  }

  /** Clamp an absolute seek destination; a negative duration means the upper bound is unknown. */
  public static long clampPosition(long positionMs, long durationMs) {
    long nonNegative = Math.max(0L, positionMs);
    return durationMs < 0 ? nonNegative : Math.min(nonNegative, Math.max(0L, durationMs));
  }

  /** Add a seek delta without overflowing, then clamp to [0,duration] when duration is known. */
  public static long seekTarget(long positionMs, long durationMs, long deltaMs) {
    long base = Math.max(0L, positionMs);
    long target;
    if (deltaMs > 0 && base > Long.MAX_VALUE - deltaMs) target = Long.MAX_VALUE;
    else if (deltaMs < 0 && base < Long.MIN_VALUE - deltaMs) target = Long.MIN_VALUE;
    else target = base + deltaMs;
    return clampPosition(target, durationMs);
  }

  /** Format milliseconds as m:ss, switching to h:mm:ss for durations of one hour or more. */
  public static String formatTime(long milliseconds) {
    long totalSeconds = Math.max(0L, milliseconds) / 1000L;
    long seconds = totalSeconds % 60L;
    long minutes = (totalSeconds / 60L) % 60L;
    long hours = totalSeconds / 3600L;
    if (hours > 0) return hours + ":" + twoDigits(minutes) + ":" + twoDigits(seconds);
    return (totalSeconds / 60L) + ":" + twoDigits(seconds);
  }

  private static String twoDigits(long value) {
    return value < 10 ? "0" + value : Long.toString(value);
  }

  private static int normalize(int current, int size) {
    if (current < 0) return 0;
    return current % size;
  }

  private static int randomOther(int current, int size, Random random) {
    if (size <= 1) return 0;
    Random source = random == null ? new Random() : random;
    int candidate = source.nextInt(size - 1);
    return candidate >= current ? candidate + 1 : candidate;
  }
}
