package com.nokia.ultra;

import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;

/** Pure JVM address and SAF-path validation shared by the embedded browser. */
public final class BrowserSafety {
  private BrowserSafety() {}

  /** Normalize a user-entered address to HTTP(S), or turn a search phrase into a search URL. */
  public static String normalizeAddress(String input) {
    if (input == null) return null;
    String value = input.trim();
    if (value.isEmpty()) return null;

    int schemeEnd = value.indexOf("://");
    if (schemeEnd >= 0) {
      String scheme = value.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
      if (!scheme.equals("http") && !scheme.equals("https")) return null;
      try {
        URI uri = new URI(value.replace(" ", "%20"));
        if (uri.getHost() == null || uri.getHost().isEmpty()) return null;
        return uri.toASCIIString();
      } catch (Exception invalid) {
        return null;
      }
    }

    // Reject URI schemes such as javascript:, file:, and tel: instead of treating them as a
    // search. A colon followed by a numeric port remains a valid unqualified web address.
    int colon = value.indexOf(':');
    if (colon > 0
        && value.substring(0, colon).matches("[A-Za-z][A-Za-z0-9+.-]*")
        && !value.matches("^[A-Za-z0-9.-]+:[0-9]{1,5}([/?#].*)?$")) return null;

    // A dotted host, localhost, an IP literal, or an explicit port is an address. A bare
    // word/phrase is a search query, matching what users expect from a handset address bar.
    String authority = value.split("[/?#]", 2)[0];
    boolean hostCandidate =
        !authority.matches(".*\\s.*")
            && (authority.contains(".")
                || authority.equalsIgnoreCase("localhost")
                || authority.startsWith("[")
                || authority.matches("^[^\\s/:]+:[0-9]{1,5}$"));
    if (hostCandidate) {
      try {
        String candidate = "https://" + value.replace(" ", "%20");
        URI uri = new URI(candidate);
        if (uri.getHost() != null && !uri.getHost().isEmpty()) return uri.toASCIIString();
      } catch (Exception invalid) {
        return null;
      }
    }
    try {
      return "https://www.bing.com/search?q=" + URLEncoder.encode(value, "UTF-8");
    } catch (java.io.UnsupportedEncodingException impossible) {
      return null;
    }
  }

  /**
   * Decode and validate a SAF-relative path. Returns a normalized relative path, or null for
   * traversal, query/fragment syntax, or malformed percent escapes.
   */
  public static String safeLocalPath(String requestPath) {
    if (requestPath == null) return null;
    String raw = requestPath.trim();
    if (raw.isEmpty() || raw.indexOf('\\') >= 0 || raw.indexOf('?') >= 0 || raw.indexOf('#') >= 0)
      return null;
    while (raw.startsWith("/")) raw = raw.substring(1);
    if (raw.startsWith("/") || raw.startsWith("\\")) return null;
    try {
      URI parsed = new URI("https://nokia-browser.local/" + raw);
      String decoded = parsed.getPath();
      if (decoded == null || !decoded.startsWith("/")) return null;
      decoded = decoded.substring(1);
      if (decoded.isEmpty()) return "";
      String[] parts = decoded.split("/", -1);
      StringBuilder safe = new StringBuilder();
      for (String part : parts) {
        if (part.isEmpty() || part.equals(".") || part.equals("..")) return null;
        for (int i = 0; i < part.length(); i++) {
          char c = part.charAt(i);
          if (c < 0x20 || c == 0x7f || c == '\\') return null;
        }
        if (safe.length() > 0) safe.append('/');
        safe.append(part);
      }
      return safe.toString();
    } catch (Exception invalid) {
      return null;
    }
  }
}
