package com.nokia.ultra;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.microedition.lcdui.graphics.PresentationPolicy;

/** Independent raster resolution and display-filter choices; never guest screen modes. */
public final class GameGraphicsPolicy {
  private GameGraphicsPolicy() {}

  // SIS-only opt-in. The input grid is the original guest screen, even if EKA has
  // already enlarged its bitmap into a higher resolution compositor surface.
  public static final String SIS_FIXED = "sis_fixed";

  static String savedFilter(boolean javaGame, String filter) {
    return !javaGame && SIS_FIXED.equals(filter) ? SIS_FIXED : normalizeFilter(filter);
  }

  private static final List<String> FILTERS = Collections.unmodifiableList(Arrays.asList(
      "nearest", "linear", "sharp", "hq2x", "hq3x", "hq4x",
      "xbr2x", "xbr3x", "xbr4x", "scanlines", "dot", "crt"));

  private static final List<String> COMPOSITE_PRESETS = Collections.unmodifiableList(Arrays.asList(
      "hq2x+sharp", "xbr2x+sharp", "linear+crt", "hq2x+dot",
      "xbr3x+sharp+crt", "sharp+scanlines"));

  public static List<String> filters() { return FILTERS; }

  public static List<String> compositePresets() { return COMPOSITE_PRESETS; }

  public static String normalizeFilter(String value) {
    try {
      return PresentationPolicy.normalizeFilterChain(value);
    } catch (IllegalArgumentException invalid) {
      return "nearest";
    }
  }

  /** Preserve the established raw 1x behavior for Java, SIS, and MRP renderers. */
  public static String effectiveFilter(String filter, int scale) {
    return PresentationPolicy.effectiveFilter(filter, normalizeUpscale(scale));
  }

  /** Prefix executed before the scaled texture is presented on the physical LCD. */
  public static String lcdBufferFilter(String value) {
    String[] layers = normalizeFilter(value).split("\\+");
    int split = layers.length;
    while (split > 0 && PresentationPolicy.isScreenMask(layers[split - 1])) split--;
    if (split == 0) return "nearest";
    return join(layers, 0, split);
  }

  /** Screen-mask suffix executed at final LCD pixel density, after any supersampled FBO. */
  public static String lcdOutputFilter(String value) {
    String[] layers = normalizeFilter(value).split("\\+");
    int split = layers.length;
    while (split > 0 && PresentationPolicy.isScreenMask(layers[split - 1])) split--;
    return split == layers.length ? "nearest" : join(layers, split, layers.length);
  }

  private static String join(String[] values, int start, int end) {
    StringBuilder result = new StringBuilder();
    for (int i = start; i < end; i++) {
      if (result.length() != 0) result.append('+');
      result.append(values[i]);
    }
    return result.toString();
  }

  public static int normalizeUpscale(int value) {
    return value >= 1 && value <= 8 ? value : 2;
  }

  /** Pixel-art reconstruction has its own factor, independent of raster resolution. */
  public static int filterScale(String value) {
    int scale = 1;
    for (String filter : normalizeFilter(value).split("\\+")) {
      if (filter.startsWith("hq")) scale = Math.max(scale, filter.charAt(2) - '0');
      if (filter.startsWith("xbr")) scale = Math.max(scale, filter.charAt(3) - '0');
    }
    return scale;
  }

  public static String filterLabel(String value) {
    if (SIS_FIXED.equals(value)) return "固定画面高清";
    String filter = normalizeFilter(value);
    if (filter.indexOf('+') >= 0) {
      StringBuilder label = new StringBuilder();
      for (String layer : filter.split("\\+")) {
        if (label.length() > 0) label.append(" → ");
        label.append(filterLabel(layer));
      }
      return label.toString();
    }
    switch (filter) {
      case "nearest": return "原始像素";
      case "sharp": return "清晰锐化";
      case "hq2x": return "HQX 2×";
      case "hq3x": return "HQX 3×";
      case "hq4x": return "HQX 4×";
      case "xbr2x": return "xBR 2×";
      case "xbr3x": return "xBR 3×";
      case "xbr4x": return "xBR 4×";
      case "scanlines": return "扫描线";
      case "dot": return "Dot 点阵";
      case "crt": return "CRT 细栅格";
      default: return "平滑滤镜";
    }
  }

  public static String filterDescription(String value) {
    String filter = normalizeFilter(value);
    if (filter.indexOf('+') >= 0)
      return "按箭头顺序叠加 " + filter.split("\\+").length + " 层效果；重建倍率不直接相乘";
    switch (filter) {
      case "nearest": return "不做平滑，保留像素边界";
      case "sharp": return "增强轮廓，限制过度锐化";
      case "hq2x": case "hq3x": case "hq4x":
        return "HQX 像素画边缘重建；滤镜倍率独立于渲染分辨率";
      case "xbr2x": case "xbr3x": case "xbr4x":
        return "xBR 斜线与轮廓重建；滤镜倍率独立于渲染分辨率";
      case "scanlines": return "细密横向扫描线，按最终显示像素绘制";
      case "dot": return "可见细点阵与暗色网格，按最终显示像素绘制";
      case "crt": return "RGB 三色细栅格与横向扫描纹理";
      default: return "双线性采样与轻度邻域平滑，柔化像素边缘";
    }
  }

  /** MRP currently uses a fixed guest framebuffer; this is presentation size only. */
  public static String mrpPresentationLabel(int value) {
    int scale = normalizeUpscale(value);
    return scale == 1 ? "1× 原尺寸呈现缓冲" : scale + "× 呈现缓冲（不增加客体分辨率）";
  }

  public static String upscaleLabel(int value) {
    int scale = normalizeUpscale(value);
    return scale == 1 ? "1× 原生渲染" : scale + "× 渲染分辨率";
  }
}
