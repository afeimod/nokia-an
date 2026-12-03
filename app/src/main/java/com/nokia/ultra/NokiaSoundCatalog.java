package com.nokia.ultra;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

/** Immutable, Android-independent sound provenance and explicit cue mappings. */
public final class NokiaSoundCatalog {
  public enum Cue {
    KEY,
    MOVE,
    CONFIRM,
    BACK,
    ERROR
  }

  public static final String SYNTHETIC = "synthetic-v1";
  public static final String DEFAULT_SCHEME = "5320-system";
  public static final String COVERAGE_NOTICE =
      "已核实 Nokia 5320 的 9 个短操作音；不覆盖所有 Nokia 型号。未找到独立原版按键 WAV，按键映射为明确标注的场景复用。可导入自己有权使用的短 WAV 扩充。";

  public static final class Sample {
    public final String assetPath;
    public final String title;
    public final String originalRole;
    public final boolean originalFirmwareAudio;
    public final boolean fallback;
    public final String mappingNote;

    private Sample(
        String path, String title, String role, boolean original, boolean fallback, String note) {
      this.assetPath = path;
      this.title = title;
      this.originalRole = role;
      this.originalFirmwareAudio = original;
      this.fallback = fallback;
      this.mappingNote = note;
    }
  }

  public static final class Scheme {
    public final String id;
    public final String title;
    public final String description;
    public final String source;
    public final String rights;
    public final boolean imported;
    private final EnumMap<Cue, Sample> samples;

    private Scheme(
        String id,
        String title,
        String description,
        String source,
        String rights,
        boolean imported,
        EnumMap<Cue, Sample> samples) {
      this.id = id;
      this.title = title;
      this.description = description;
      this.source = source;
      this.rights = rights;
      this.imported = imported;
      this.samples = new EnumMap<>(samples);
      for (Cue cue : Cue.values()) {
        if (!this.samples.containsKey(cue))
          throw new IllegalArgumentException("Missing cue: " + cue);
      }
    }

    public Sample sample(Cue cue) {
      if (cue == null) throw new IllegalArgumentException("Missing cue");
      return samples.get(cue);
    }

    /** UI should show this before committing a selection, especially for key schemes. */
    public String mappingSummary() {
      StringBuilder text = new StringBuilder(description);
      for (Cue cue : Cue.values()) {
        Sample sample = sample(cue);
        text.append('\n')
            .append(cue)
            .append(": ")
            .append(sample.title)
            .append(" — ")
            .append(sample.mappingNote);
      }
      return text.toString();
    }
  }

  private static final String FIRMWARE_SOURCE =
      "项目既有 Nokia 5320 RM-409 固件 assets/presets/nokia-5320.zip.000…003；"
          + "SHA-256 e32aa3a1b630d9206ed04b1127145f5e9b085d55dc22930f93f520ee061f78e9；"
          + "原路径 z:/system/sounds/digital/；详见 sounds/nokia-5320/provenance.json";
  private static final String FIRMWARE_RIGHTS =
      "Nokia 专有固件音频；仅从用户项目既有固件提取，未声称开放授权或获得新增再分发许可。分发 APK 前需核实固件/音频权利。";
  private static final List<Scheme> BUILT_INS = createBuiltIns();

  private NokiaSoundCatalog() {}

  public static List<Scheme> builtIns() {
    return BUILT_INS;
  }

  public static Scheme findBuiltIn(String id) {
    for (Scheme scheme : BUILT_INS) if (scheme.id.equals(id)) return scheme;
    return null;
  }

  public static boolean isSafeImportedId(String id) {
    return id != null && id.matches("local-[a-f0-9]{32}");
  }

  /** Local files never acquire a Nokia-original claim, even if the user labels them Nokia. */
  public static Scheme imported(String id, String title, String rightsNote) {
    if (!isSafeImportedId(id)) throw new IllegalArgumentException("Invalid imported sound id");
    EnumMap<Cue, Sample> map = new EnumMap<>(Cue.class);
    for (Cue cue : Cue.values())
      map.put(
          cue,
          new Sample(
              null, title, "用户本地音频", false, true, "用户导入的同一短音用于 " + cue + "；来源未经应用鉴定，不声称 Nokia 原音"));
    return new Scheme(
        id, title, "本地导入 · 同一 WAV 映射五类操作", "用户选择的本地 PCM16 WAV", rightsNote, true, map);
  }

  private static Sample original(String file, String title, boolean repurposed, String note) {
    return new Sample("sounds/nokia-5320/" + file + ".wav", title, file, true, repurposed, note);
  }

  private static List<Scheme> createBuiltIns() {
    List<Scheme> schemes = new ArrayList<>();
    EnumMap<Cue, Sample> system = new EnumMap<>(Cue.class);
    system.put(
        Cue.KEY, original("basic_tone", "5320 基本提示音", true, "未找到独立按键音；复用原始 basic_tone，非原机按键音"));
    system.put(
        Cue.MOVE, original("basic_tone", "5320 基本提示音", true, "导航场景复用原始 basic_tone，非已证实原机导航映射"));
    system.put(
        Cue.CONFIRM, original("namediallerconfirmtone", "5320 语音确认", true, "确认场景复用原始语音拨号确认音"));
    system.put(Cue.BACK, original("stopping_tone", "5320 停止提示", true, "返回场景复用原始 stopping_tone"));
    system.put(Cue.ERROR, original("error_tone", "5320 错误提示", false, "原始 error_tone；错误提示用途，未合成"));
    schemes.add(
        new Scheme(
            DEFAULT_SCHEME,
            "Nokia 5320 · 系统原音",
            "系统提示原音组合，部分场景复用已明确标注。",
            FIRMWARE_SOURCE,
            FIRMWARE_RIGHTS,
            false,
            system));

    EnumMap<Cue, Sample> camera = new EnumMap<>(Cue.class);
    camera.put(Cue.KEY, original("camcorderstart", "5320 相机启动", true, "未找到独立按键音；复用原始相机启动音，非原机按键音"));
    camera.put(Cue.MOVE, original("camcorderstart", "5320 相机启动", true, "导航场景复用原始相机启动音"));
    camera.put(Cue.CONFIRM, original("camcordercapture", "5320 相机快门", true, "确认场景复用原始相机快门音"));
    camera.put(Cue.BACK, original("camcorderstop", "5320 相机停止", true, "返回场景复用原始相机停止音"));
    camera.put(
        Cue.ERROR, original("error_tone", "5320 错误提示", true, "相机方案缺少错误专用音；回退到5320系统原始 error_tone"));
    schemes.add(
        new Scheme(
            "5320-camera",
            "Nokia 5320 · 相机原音",
            "相机启动/快门/停止原音；PCM8 音仅无损展开为 PCM16。",
            FIRMWARE_SOURCE,
            FIRMWARE_RIGHTS,
            false,
            camera));

    EnumMap<Cue, Sample> voice = new EnumMap<>(Cue.class);
    voice.put(
        Cue.KEY, original("namediallerconfirmtone", "5320 语音确认", true, "未找到独立按键音；复用语音确认音，非原机按键音"));
    voice.put(Cue.MOVE, original("namediallerstarttone", "5320 语音启动", true, "导航场景复用原始语音拨号启动音"));
    voice.put(
        Cue.CONFIRM, original("namediallerconfirmtone", "5320 语音确认", true, "确认场景复用原始语音拨号确认音"));
    voice.put(
        Cue.BACK,
        original("stopping_tone", "5320 停止提示", true, "语音方案缺少返回专用音；回退到5320系统 stopping_tone"));
    voice.put(
        Cue.ERROR,
        original(
            "camcorderjavacapture", "5320 Java 相机快门", true, "语音方案缺少错误专用音；复用原始 Java 相机快门，非原机错误映射"));
    schemes.add(
        new Scheme(
            "5320-voice",
            "Nokia 5320 · 语音原音",
            "语音启动/确认原音；缺失场景使用明示的5320原音回退。",
            FIRMWARE_SOURCE,
            FIRMWARE_RIGHTS,
            false,
            voice));

    EnumMap<Cue, Sample> synthetic = new EnumMap<>(Cue.class);
    String[] files = {"move", "move", "confirm", "back", "error"};
    for (Cue cue : Cue.values())
      synthetic.put(
          cue,
          new Sample(
              "sounds/" + files[cue.ordinal()] + ".wav",
              "原创合成 " + cue,
              "项目自合成",
              false,
              false,
              "原创程序合成，非 Nokia 原版录音"));
    schemes.add(
        new Scheme(
            SYNTHETIC,
            "原创复古合成 · 非 Nokia 原音",
            "保留原有合成音效作为独立方案。",
            "tools/generate-nokia-sounds.py",
            "项目原创程序合成；不含 Nokia 设备采样。",
            false,
            synthetic));
    return Collections.unmodifiableList(schemes);
  }
}
