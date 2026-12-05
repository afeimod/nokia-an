package com.nokia.ultra;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import androidx.webkit.WebViewCompat;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded local diagnostic evidence. Never records cookies, request bodies or URL query strings. */
final class BrowserDiagnostics {
  private static final int MAX_EVENTS = 256;
  private final ArrayDeque<JSONObject> events = new ArrayDeque<>();
  private final File file;
  private final String webViewVersion;

  BrowserDiagnostics(Context context) {
    file = new File(context.getFilesDir(), "browser-diagnostics.json");
    android.content.pm.PackageInfo pkg = WebViewCompat.getCurrentWebViewPackage(context);
    webViewVersion = pkg == null ? "unavailable" : pkg.packageName + " " + pkg.versionName;
    try (FileInputStream input = new FileInputStream(file)) {
      if (file.length() <= 262144) {
        byte[] bytes = new byte[(int) file.length()];
        int offset = 0, read;
        while (offset < bytes.length && (read = input.read(bytes, offset, bytes.length - offset)) >= 0) offset += read;
        JSONArray prior = new JSONObject(new String(bytes, 0, offset, StandardCharsets.UTF_8)).optJSONArray("events");
        if (prior != null) for (int i = Math.max(0, prior.length() - MAX_EVENTS); i < prior.length(); i++)
          if (prior.optJSONObject(i) != null) events.addLast(prior.optJSONObject(i));
      }
    } catch (Exception ignored) { }
    String appVersion = "unavailable";
    try {
      android.content.pm.PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
      appVersion = app.versionName + "/" + app.versionCode;
    } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
    record("session", "App " + appVersion + "; Android " + Build.VERSION.RELEASE + "; WebView " + webViewVersion, null);
  }

  synchronized void record(String kind, String detail, Uri url) {
    try {
      JSONObject event = new JSONObject().put("timeMs", System.currentTimeMillis())
          .put("kind", kind).put("detail", redact(detail, "page-snapshot".equals(kind) ? 16384 : 700));
      if (url != null) event.put("url", safeUrl(url));
      events.addLast(event);
      while (events.size() > MAX_EVENTS) events.removeFirst();
    } catch (Exception ignored) { }
  }

  synchronized String snapshot() {
    try {
      return new JSONObject().put("format", 1).put("webView", webViewVersion)
          .put("referenceCommit", "9a7b299ca767450f77130d06ea1f92a524cd10ef")
          .put("privacy", "URL queries/fragments/credentials and request bodies omitted; local bounded log")
          .put("events", new JSONArray(events)).toString(2);
    } catch (Exception ignored) { return "{}"; }
  }

  synchronized void persist() {
    try (FileOutputStream output = new FileOutputStream(file)) {
      output.write(snapshot().getBytes(StandardCharsets.UTF_8));
    } catch (Exception ignored) { }
  }

  static String safeUrl(Uri uri) {
    if (uri == null) return "";
    if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
      return String.valueOf(uri.getScheme()) + ":<local>";
    return uri.buildUpon().encodedAuthority(uri.getHost() + (uri.getPort() >= 0 ? ":" + uri.getPort() : ""))
        .clearQuery().fragment(null).build().toString();
  }

  private static String redact(String value, int limit) {
    if (value == null) return "";
    java.util.regex.Matcher match = java.util.regex.Pattern.compile("https?://[^\\s\\\"'<>]+", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(value);
    StringBuffer result = new StringBuffer();
    while (match.find()) match.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(safeUrl(Uri.parse(match.group()))));
    match.appendTail(result);
    return result.length() <= limit ? result.toString() : result.substring(0, limit);
  }
}
