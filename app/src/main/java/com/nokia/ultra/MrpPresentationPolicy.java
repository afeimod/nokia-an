package com.nokia.ultra;

/** Fixed MRP guest geometry and host-only presentation buffers. Never changes mr_screen_w/h. */
final class MrpPresentationPolicy {
  static final int WIDTH = 240;
  static final int HEIGHT = 320;
  final String filter;
  final int scale;
  final int width;
  final int height;

  MrpPresentationPolicy(String filter, int scale) {
    this.scale = GameGraphicsPolicy.normalizeUpscale(scale);
    this.filter = GameGraphicsPolicy.effectiveFilter(filter, this.scale);
    width = WIDTH * this.scale;
    height = HEIGHT * this.scale;
  }

  String description() {
    return "游戏逻辑240×320；呈现缓冲" + width + "×" + height + "（" + scale
        + "×，不增加游戏原生细节）";
  }

  static int guestCoordinate(float position, int offset, int extent, int guestExtent) {
    if (extent <= 0) return 0;
    return Math.max(0, Math.min(guestExtent - 1,
        (int) ((position - offset) * guestExtent / extent)));
  }
}
