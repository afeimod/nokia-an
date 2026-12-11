package com.nokia.ultra;

/** Validation and preset selection for the Java Canvas logical size. */
public final class JavaResolutionPolicy {
  public static final int MIN_DIMENSION = 64;
  public static final int MAX_DIMENSION = 1280;
  private static final int[][] PRESETS = {
      {128, 128}, {128, 160}, {176, 208}, {176, 220}, {240, 320},
      {320, 240}, {352, 416}, {360, 640}, {480, 800}
  };

  private JavaResolutionPolicy() {}

  public static int[][] presets() {
    int[][] sizes = new int[PRESETS.length][];
    for (int n = 0; n < PRESETS.length; n++) sizes[n] = PRESETS[n].clone();
    return sizes;
  }

  /** The custom entry follows all presets. Both dimensions must match a preset. */
  public static int selectionIndex(int width, int height) {
    for (int n = 0; n < PRESETS.length; n++) {
      if (PRESETS[n][0] == width && PRESETS[n][1] == height) return n;
    }
    return PRESETS.length;
  }

  public static boolean isValidDimension(int value) {
    return value >= MIN_DIMENSION && value <= MAX_DIMENSION;
  }

  public static int parseDimension(String input) {
    String value = input == null ? "" : input.trim();
    if (!value.matches("[0-9]+")) throw invalidDimension();
    final int dimension;
    try {
      dimension = Integer.parseInt(value);
    } catch (NumberFormatException overflow) {
      throw invalidDimension();
    }
    if (!isValidDimension(dimension)) throw invalidDimension();
    return dimension;
  }

  public static void validateSize(int width, int height) {
    if (!isValidDimension(width) || !isValidDimension(height)) throw invalidDimension();
  }

  private static IllegalArgumentException invalidDimension() {
    return new IllegalArgumentException("请输入 64..1280 的整数。");
  }
}
