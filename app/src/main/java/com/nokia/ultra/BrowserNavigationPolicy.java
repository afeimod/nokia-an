package com.nokia.ultra;

import java.net.URI;
import java.util.Locale;

/** Pure policy for the browser's one-shot HTTPS-to-HTTP fallback on local/LAN main pages. */
public final class BrowserNavigationPolicy {
  private BrowserNavigationPolicy() {}

  /** Returns an HTTP retry URL for the exact local/LAN HTTPS main-frame GET, or null. */
  public static String httpsFallback(
      String failingUrl,
      String currentMainDocumentUrl,
      String method,
      boolean mainFrame,
      boolean alreadyRetried) {
    if (!mainFrame
        || alreadyRetried
        || failingUrl == null
        || currentMainDocumentUrl == null
        || method == null
        || !"GET".equalsIgnoreCase(method)) return null;
    if (!failingUrl.equals(currentMainDocumentUrl)) return null;
    try {
      URI uri = new URI(failingUrl);
      if (!"https".equalsIgnoreCase(uri.getScheme())
          || uri.getHost() == null
          || uri.getRawUserInfo() != null
          || uri.getPort() > 65535
          || uri.getPort() == 0) return null;
      String host = uri.getHost().toLowerCase(Locale.ROOT);
      if (!isLocalOrLanHost(host)) return null;
      return "http" + failingUrl.substring(failingUrl.indexOf(':'));
    } catch (Exception invalid) {
      return null;
    }
  }

  private static boolean isLocalOrLanHost(String host) {
    if (host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local"))
      return true;
    if (host.indexOf(':') >= 0) return true; // IPv6 literal.
    String[] parts = host.split("\\.", -1);
    if (parts.length != 4) return false;
    for (String part : parts) {
      if (part.isEmpty() || part.length() > 3) return false;
      for (int i = 0; i < part.length(); i++) if (!Character.isDigit(part.charAt(i))) return false;
      try {
        if (Integer.parseInt(part) > 255) return false;
      } catch (NumberFormatException invalid) {
        return false;
      }
    }
    return true;
  }
}
