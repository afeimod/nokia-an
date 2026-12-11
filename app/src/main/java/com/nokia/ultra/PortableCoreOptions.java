package com.nokia.ultra;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Curated options backed by the retained emulator cores' declared option keys and values. */
public final class PortableCoreOptions {
  private PortableCoreOptions() {}

  /** The UI label and exact case-sensitive value accepted by the native core. */
  public static final class Option {
    public final String key;
    public final String title;
    public final String[] labels;
    public final String[] values;

    private Option(String key, String title, String[] labels, String[] values) {
      if (key == null || title == null || labels == null || values == null
          || labels.length == 0 || labels.length != values.length)
        throw new IllegalArgumentException("Invalid option schema");
      this.key = key;
      this.title = title;
      this.labels = labels.clone();
      this.values = values.clone();
    }
  }

  /** Returns a stable, immutable list; option arrays are independent copies. */
  public static List<Option> forSystem(String system) {
    if (system == null) return Collections.emptyList();
    List<Option> options = new ArrayList<>();
    switch (system.toUpperCase(java.util.Locale.ROOT)) {
      case "FC":
        // FCEUX is a direct engine, not FCEUmm/libretro. Its JNI setRegion API
        // maps 0=NTSC and 1=PAL (rom_loader.cpp:622-626).
        options.add(option("@region", "制式", new String[] {"NTSC（60 Hz）", "PAL（50 Hz）"},
            new String[] {"0", "1"}));
        options.add(option("fceumm_overclocking", "CPU 超频 / 减少拖慢", new String[] {"关闭（原始时序）", "2× · Postrender", "2× · VBlank"},
            new String[] {"disabled", "2x-Postrender", "2x-VBlank"}));
        break;
      case "SFC":
        options.add(option("snes9x_region", "主机地区", new String[] {"自动识别", "NTSC", "PAL"},
            new String[] {"auto", "ntsc", "pal"}));
        options.add(option("snes9x_audio_interpolation", "音频插值", new String[] {"高斯", "三次", "Sinc", "关闭", "线性"},
            new String[] {"gaussian", "cubic", "sinc", "none", "linear"}));
        options.add(option("snes9x_overclock_cycles", "CPU 超频 / 减少拖慢", new String[] {"关闭（原始时序）", "轻度", "兼容模式", "最大（可能破坏时序）"},
            new String[] {"disabled", "light", "compatible", "max"}));
        options.add(option("snes9x_overclock_superfx", "SuperFX 协处理器频率", new String[] {"100%（原始）", "50%", "60%", "70%", "80%", "90%", "150%", "200%", "250%", "300%", "350%", "400%", "450%", "500%"},
            new String[] {"100%", "50%", "60%", "70%", "80%", "90%", "150%", "200%", "250%", "300%", "350%", "400%", "450%", "500%"}));
        options.add(option("snes9x_reduce_sprite_flicker", "减少精灵闪烁（提高精灵数量）", new String[] {"关闭", "开启"},
            new String[] {"disabled", "enabled"}));
        break;
      case "GB":
      case "GBC":
      case "GBA":
        // This trimmed mGBA runtime does not register custom model/filter options.
        break;
      case "MD":
        options.add(option("genesis_plus_gx_region_detect", "主机地区", new String[] {"自动识别", "美洲 NTSC", "欧洲 PAL", "日本 NTSC"},
            new String[] {"auto", "ntsc-u", "pal", "ntsc-j"}));
        break;
      case "PCE":
        options.add(option("geargrafx_console_type", "主机型号", new String[] {"自动识别", "PC Engine（日版）", "SuperGrafx（日版）", "TurboGrafx-16（美版）"},
            new String[] {"Auto", "PC Engine (JAP)", "SuperGrafx (JAP)", "TurboGrafx-16 (USA)"}));
        options.add(option("geargrafx_no_sprite_limit", "取消精灵数量限制", new String[] {"关闭", "开启"},
            new String[] {"Disabled", "Enabled"}));
        break;
      default:
        return Collections.emptyList();
    }
    return Collections.unmodifiableList(options);
  }

  private static Option option(String key, String title, String[] labels, String[] values) {
    return new Option(key, title, labels, values);
  }
}
