package com.nokia.ultra;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** User-visible diagnostics for the exact imported package, independent of handset skin. */
final class KoreanRuntimeDiagnostics {
  private static final Pattern AID = Pattern.compile("(?:AID[: ]+|AID:)([0-9A-Fa-f]{8})");

  private KoreanRuntimeDiagnostics() {}

  static String failure(String nativeMessage, String title, String sha256) {
    String original = nativeMessage == null ? "" : nativeMessage.trim();
    String message = original;
    if (original.contains("OMA DRM") || original.contains("DRM 보호")) {
      Matcher id = AID.matcher(original);
      String aid = id.find() ? id.group(1).toUpperCase(java.util.Locale.ROOT) : "";
      message = "此安装项包含 OMA DRM（DCF）加密内容"
          + (aid.isEmpty() ? "。" : "，内容 AID " + aid + "。")
          + "当前包没有可用的解密授权，核心无法读取其中的程序。"
          + "同名游戏可能有不同发行版；请在本地游戏库导入已解密的版本，再选择新导入的条目。"
          + "可在“游戏包信息”中核对 AID 和文件指纹，避免继续启动旧的加密安装项。";
    } else if (original.isEmpty()) {
      message = "核心停止运行且未提供错误原因。可从游戏包信息核对实际导入的文件。";
    }
    return message + "\n\n游戏：" + title + "\nZIP 指纹：" + fingerprint(sha256);
  }

  static String fingerprint(String sha256) {
    return sha256 != null && sha256.matches("[0-9a-fA-F]{64}") ? sha256 : "未知";
  }

  static String packageInfo(String title, String sha256, long bytes, String nativeReport) {
    return "游戏：" + title + "\nZIP 大小：" + bytes + " 字节\nSHA-256：" + fingerprint(sha256)
        + "\n\n核心识别：\n" + (nativeReport == null || nativeReport.trim().isEmpty() ? "未返回识别信息" : nativeReport)
        + "\n同一文件的加密标记由包内容决定；机身外观不改变它。";
  }
}
