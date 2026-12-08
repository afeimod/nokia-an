package com.nokia.ultra;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;

/** Shared, Android-free contract for the browser and the dedicated LCD Flash player. */
final class FlashPlaybackPolicy {
  static final String HOST = "nokia-browser.local";
  static final String ORIGIN = "https://" + HOST;
  static final String ASSETS = "/assets/browser/";

  private FlashPlaybackPolicy() {}

  static String remoteMovie(String value) {
    if (value == null) return null;
    try {
      URI uri = new URI(value.trim().replace(" ", "%20"));
      String scheme = uri.getScheme();
      if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
          || uri.getHost() == null || uri.getRawUserInfo() != null || !isSwf(uri.getPath())) return null;
      return uri.toASCIIString();
    } catch (Exception invalid) { return null; }
  }

  static boolean isSwf(String name) {
    return name != null && name.toLowerCase(Locale.ROOT).endsWith(".swf");
  }

  /** Input is an actual file name/path, never an already URL-encoded request path. */
  static String localUrl(String relative) {
    if (relative == null || relative.isEmpty()) return null;
    StringBuilder result = new StringBuilder(ORIGIN).append("/local/");
    for (String segment : relative.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.contains("\\")) return null;
      for (int i = 0; i < segment.length(); i++)
        if (segment.charAt(i) < 0x20 || segment.charAt(i) == 0x7f) return null;
      if (result.charAt(result.length() - 1) != '/') result.append('/');
      try { result.append(URLEncoder.encode(segment, "UTF-8").replace("+", "%20")); }
      catch (java.io.UnsupportedEncodingException impossible) { return null; }
    }
    return result.toString();
  }

  static String movieBase(String movie) {
    try {
      URI uri = new URI(movie);
      String path = uri.getRawPath();
      if (path == null || path.isEmpty()) path = "/";
      return new URI(uri.getScheme() + "://" + uri.getRawAuthority()
          + path.substring(0, path.lastIndexOf('/') + 1)).toASCIIString();
    } catch (Exception invalid) { return ORIGIN + "/local-player/"; }
  }

  /** Also rejects symlinks that escape the selected movie's directory. */
  static File containedFile(File root, String relative) throws IOException {
    if (root == null || localUrl(relative) == null) return null;
    File canonicalRoot = root.getCanonicalFile();
    File file = new File(canonicalRoot, relative).getCanonicalFile();
    String prefix = canonicalRoot.getPath();
    if (!prefix.endsWith(File.separator)) prefix += File.separator;
    return file.getPath().startsWith(prefix) ? file : null;
  }

  static String playerHtml(String movieUrl, boolean performance, boolean bootstrapInstalled) {
    String options = "{\"url\":" + quote(movieUrl) + ",\"base\":" + quote(movieBase(movieUrl))
        + ",\"allowScriptAccess\":false}";
    String bootstrap = bootstrapInstalled ? "" : "<script src='" + ORIGIN + ASSETS
        + "flash-bootstrap.js'></script><script src='" + ORIGIN + ASSETS + "handset-keys.js'></script>";
    return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport'"
        + " content='width=device-width,initial-scale=1'><title>SWF 播放器</title>"
        + "<style>html,body{width:100%;height:100%;margin:0;background:#000;color:#fff}"
        + "#game,ruffle-player{width:100%;height:100%}"
        + "#error{position:absolute;inset:10px;white-space:pre-wrap}</style></head><body>"
        + "<div id='game'></div><div id='error' hidden></div>"
        + "<script>window.__nokiaFlashPerformance=" + performance + ";</script>" + bootstrap + "<script>"
        + "window.__nokiaLoadRuffle().then(function(source){var player=source.createPlayer();"
        + "document.getElementById('game').appendChild(player);return player.ruffle().load(" + options + ");"
        + "}).catch(function(error){console.error('[Ruffle] standalone-load-failed',error.message);"
        + "var out=document.getElementById('error');out.hidden=false;out.textContent='SWF 加载失败：'+error.message;});"
        + "</script></body></html>";
  }

  /** JSON strings embedded in HTML must not terminate the script element. */
  private static String quote(String value) {
    StringBuilder out = new StringBuilder("\"");
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '\\' || c == '"') out.append('\\').append(c);
      else if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == '\u2028' || c == '\u2029')
        out.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
      else out.append(c);
    }
    return out.append('"').toString();
  }
}
