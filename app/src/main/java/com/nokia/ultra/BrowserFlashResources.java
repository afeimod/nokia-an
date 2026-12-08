package com.nokia.ultra;

import android.content.Context;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** AnwindWeb-compatible Flash subresource transport; Chromium keeps all non-Flash/POST traffic. */
final class BrowserFlashResources {
  interface Network {
    InetAddress[] resolve(String host) throws IOException;
    HttpURLConnection open(URL url) throws IOException;
  }
  interface LocalSource {
    WebResourceResponse open(String relative) throws IOException;
  }
  // Only lightweight bootstrap scripts are cached in Java. Large WASM/font/runtime assets
  // stay streamed; Chromium retains its usual compiled-code/HTTP cache and shared origin storage.
  private static final Map<String, String> SCRIPT_CACHE = new java.util.LinkedHashMap<>();
  private static int cachedScriptBytes;
  private volatile LocalSource localSource;
  private final BrowserDiagnostics diagnostics;
  private final Network network;
  private final Set<String> movieDirectories = java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
  private volatile String pageUrl = "";
  private volatile boolean game4399;
  private volatile boolean closed;
  private long navigationGeneration;
  private final Set<HttpURLConnection> connections = java.util.Collections.newSetFromMap(new ConcurrentHashMap<HttpURLConnection, Boolean>());

  BrowserFlashResources(BrowserDiagnostics diagnostics) {
    this(diagnostics, new Network() {
      public InetAddress[] resolve(String host) throws IOException { return InetAddress.getAllByName(host); }
      public HttpURLConnection open(URL url) throws IOException { return (HttpURLConnection) url.openConnection(); }
    });
  }
  // Package-private seam runs the production HTTP/redirect/stream policy against controlled servers.
  BrowserFlashResources(BrowserDiagnostics diagnostics, Network network) {
    this.diagnostics = diagnostics; this.network = network;
  }

  void setLocalSource(LocalSource source) { localSource = source; }

  static String readBrowserAsset(Context context, String file) throws IOException {
    if (!file.matches("[A-Za-z0-9_.-]+\\.js") || file.contains("..")) throw new IOException("Invalid browser script");
    synchronized (SCRIPT_CACHE) {
      String cached = SCRIPT_CACHE.get(file);
      if (cached != null) return cached;
    }
    String script;
    try (InputStream input = context.getAssets().open("browser/" + file);
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
      byte[] buffer = new byte[4096];
      int count;
      while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
      script = output.toString("UTF-8");
    }
    synchronized (SCRIPT_CACHE) {
      if (!SCRIPT_CACHE.containsKey(file) && script.length() <= 262144
          && cachedScriptBytes + script.length() * 2 <= 1048576) {
        SCRIPT_CACHE.put(file, script);
        cachedScriptBytes += script.length() * 2;
      }
    }
    return script;
  }

  /** Same virtual HTTPS origin in both panels: offline runtime, local SWF siblings and saves. */
  WebResourceResponse interceptLocal(Context context, Uri uri) {
    if (uri == null || !FlashPlaybackPolicy.HOST.equalsIgnoreCase(uri.getHost())
        || !"https".equalsIgnoreCase(uri.getScheme())) return null;
    if (closed) return localError(410, "Gone");
    String path = uri.getEncodedPath() == null ? "" : uri.getEncodedPath();
    try {
      if (path.startsWith(FlashPlaybackPolicy.ASSETS)) {
        String filename = path.substring(FlashPlaybackPolicy.ASSETS.length());
        if (!filename.matches("(?:anwind-ruffle/)?[A-Za-z0-9_.-]+") || filename.contains(".."))
          return localError(403, "Forbidden");
        String mime = filename.endsWith(".wasm") ? "application/wasm"
            : filename.endsWith(".otf") ? "font/otf" : filename.endsWith(".ttf") ? "font/ttf"
            : filename.endsWith(".swf") ? "application/x-shockwave-flash" : "application/javascript";
        InputStream stream = context.getAssets().open("browser/" + filename);
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*"); headers.put("Cache-Control", "no-cache");
        headers.put("X-Content-Type-Options", "nosniff");
        diagnostics.record("ruffle-asset", "served local asset " + filename, uri);
        return new WebResourceResponse(mime, filename.endsWith(".js") ? "UTF-8" : null,
            200, "OK", headers, stream);
      }
      if (path.startsWith("/local/")) {
        String relative = BrowserSafety.safeLocalPath(path.substring("/local/".length()));
        if (relative == null || relative.isEmpty()) return localError(403, "Forbidden");
        LocalSource source = localSource;
        WebResourceResponse response = source == null ? null : source.open(relative);
        return response == null ? localError(404, "Not Found") : response;
      }
    } catch (IOException | SecurityException error) {
      diagnostics.record("flash-local-error", error.getClass().getSimpleName(), uri);
      return localError(404, "Unavailable");
    }
    return null;
  }

  static WebResourceResponse localResponse(String name, String declaredMime, InputStream stream) {
    String mime = declaredMime;
    if (mime == null || mime.isEmpty() || "application/octet-stream".equalsIgnoreCase(mime)) {
      String extension = name == null || name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      mime = FlashPlaybackPolicy.isSwf(name) ? "application/x-shockwave-flash"
          : MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
    }
    return new WebResourceResponse(mime == null ? "application/octet-stream" : mime, null,
        200, "OK", java.util.Collections.singletonMap("Cache-Control", "no-store"), stream);
  }

  private static WebResourceResponse localError(int status, String reason) {
    return new WebResourceResponse("text/plain", "UTF-8", status, reason,
        java.util.Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(new byte[0]));
  }

  synchronized void onNavigation(String url) {
    cancelConnections();
    pageUrl = url == null ? "" : url;
    game4399 = isSwf(Uri.parse(pageUrl)) && is4399(Uri.parse(pageUrl).getHost());
    movieDirectories.clear();
  }

  synchronized void close() {
    closed = true;
    localSource = null;
    cancelConnections();
    movieDirectories.clear();
  }

  private void cancelConnections() {
    navigationGeneration++;
    for (HttpURLConnection connection : connections) connection.disconnect();
    connections.clear();
  }

  private void releaseConnection(HttpURLConnection connection) {
    connections.remove(connection);
    connection.disconnect();
  }

  WebResourceResponse intercept(WebResourceRequest request) {
    Uri uri = request.getUrl();
    if (closed || request.isForMainFrame() || !web(uri) || "nokia-browser.local".equalsIgnoreCase(uri.getHost())) return null;
    if (isSwf(uri)) {
      if (movieDirectories.size() < 64) movieDirectories.add(directory(uri));
      if (is4399(uri.getHost()) || is4399(Uri.parse(header(request, "Referer")).getHost())
          || is4399(Uri.parse(pageUrl).getHost())) game4399 = true;
    }
    boolean known = false;
    for (String directory : movieDirectories) if (uri.toString().startsWith(directory)) { known = true; break; }
    String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
    String extension = path.substring(path.lastIndexOf('.') + 1);
    boolean resource = isSwf(uri) || (game4399 && is4399(uri.getHost())) || known &&
        (path.indexOf('.', path.lastIndexOf('/')) < 0 || java.util.Arrays.asList(
        "xml", "json", "txt", "bin", "dat", "data", "pack", "pck", "bytes", "ini", "cfg",
        "zip", "swz", "atf", "png", "jpg", "jpeg", "gif", "mp3", "wav", "ogg", "aac",
        "m4a", "flv", "f4v", "mp4", "webm", "wasm", "ttf", "otf", "woff", "woff2").contains(extension));
    if (!resource) return null;
    String document = header(request, "Origin");
    if (document.isEmpty() || "null".equals(document)) document = header(request, "Referer");
    if (document.isEmpty()) document = pageUrl;
    if (origin(uri).equals(origin(Uri.parse(document)))) return null;
    if ("OPTIONS".equals(request.getMethod())) {
      String method = header(request, "Access-Control-Request-Method");
      if (!method.isEmpty() && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) return null;
      return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content", cors(request), new ByteArrayInputStream(new byte[0]));
    }
    if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) return null;
    return fetch(request);
  }

  private WebResourceResponse fetch(WebResourceRequest request) {
    HttpURLConnection connection = null;
    final long generation;
    synchronized (this) { generation = navigationGeneration; }
    try {
      URL current = new URL(request.getUrl().toString());
      for (int redirect = 0; redirect < 6; redirect++) {
        Uri uri = Uri.parse(current.toString());
        if (!web(uri) || !publicHost(current.getHost())) return error(request, 403, "Blocked Flash resource host");
        connection = network.open(current);
        synchronized (this) {
          if (closed || generation != navigationGeneration) return error(request, 410, "Flash navigation ended");
          connections.add(connection);
        }
        connection.setConnectTimeout(10000); connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(false); connection.setRequestMethod(request.getMethod());
        for (Map.Entry<String, String> item : request.getRequestHeaders().entrySet()) {
          String name = item.getKey().toLowerCase(Locale.ROOT);
          boolean originalOrigin = origin(uri).equals(origin(request.getUrl()));
          // The page deliberately addressed the original origin: keep its API headers
          // there (including X-Requested-With/X-Token), but never leak them across an
          // origin-changing redirect. Exclude conditional cache headers: a synthetic
          // 304 cannot reuse Chromium's cached body through this interception path.
          boolean transportHeader = java.util.Arrays.asList("host", "connection", "cookie", "origin", "referer",
              "accept-encoding", "content-length", "if-none-match", "if-modified-since").contains(name);
          if (!transportHeader && (originalOrigin || java.util.Arrays.asList(
              "accept", "accept-language", "user-agent", "range", "if-range").contains(name)))
            connection.setRequestProperty(item.getKey(), item.getValue());
        }
        connection.setRequestProperty("Accept-Encoding", "identity");
        String requestOrigin = header(request, "Origin");
        String referer = header(request, "Referer");
        String document = !requestOrigin.isEmpty() && !"null".equals(requestOrigin) ? requestOrigin
            : !referer.isEmpty() ? referer : pageUrl;
        String gameHost = is4399(Uri.parse(referer).getHost()) ? Uri.parse(referer).getHost()
            : is4399(Uri.parse(document).getHost()) ? Uri.parse(document).getHost() : Uri.parse(pageUrl).getHost();
        boolean same4399 = game4399 && is4399(uri.getHost()) && is4399(gameHost);
        boolean sameDocumentOrigin = origin(uri).equals(origin(Uri.parse(document)));
        if (sameDocumentOrigin || same4399) {
          String cookie = CookieManager.getInstance().getCookie(current.toString());
          if (cookie != null && !cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
        }
        if (!requestOrigin.isEmpty() && (origin(uri).equals(origin(request.getUrl())) || same4399 && is4399(Uri.parse(requestOrigin).getHost())))
          connection.setRequestProperty("Origin", requestOrigin);
        if (!referer.isEmpty() && !(referer.startsWith("https:") && "http".equals(uri.getScheme()))) {
          Uri source = Uri.parse(referer);
          if (!origin(uri).equals(origin(request.getUrl()))) source = source.buildUpon().encodedPath("/").clearQuery().fragment(null).build();
          connection.setRequestProperty("Referer", source.buildUpon().fragment(null).build().toString());
        } else if (same4399 && "https".equalsIgnoreCase(uri.getScheme())) {
          // 4399 CDN anti-hotlinking also applies to direct SWFs/no-referrer pages.
          connection.setRequestProperty("Referer", "https://" + gameHost + "/");
        }
        int status = connection.getResponseCode();
        if (status >= 400 || !header(request, "Range").isEmpty())
          diagnostics.record("flash-resource", request.getMethod() + " HTTP " + status, request.getUrl());
        if (sameDocumentOrigin || same4399) for (Map.Entry<String, java.util.List<String>> item : connection.getHeaderFields().entrySet())
          if ("Set-Cookie".equalsIgnoreCase(item.getKey())) for (String value : item.getValue()) CookieManager.getInstance().setCookie(current.toString(), value);
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
          String location = connection.getHeaderField("Location");
          if (location == null) throw new IOException("Redirect without location");
          URL next = new URL(current, location);
          if ("https".equals(current.getProtocol()) && "http".equals(next.getProtocol())) return error(request, 403, "Blocked insecure Flash redirect");
          releaseConnection(connection); connection = null; current = next; continue;
        }
        Map<String, String> headers = cors(request);
        for (String name : new String[]{"Content-Length", "Content-Range", "Accept-Ranges", "Cache-Control", "ETag", "Last-Modified"}) {
          String value = connection.getHeaderField(name); if (value != null) headers.put(name, value);
        }
        String type = connection.getContentType();
        String mime = type == null ? "" : type.split(";", 2)[0];
        if (mime.isEmpty() || "application/octet-stream".equals(mime)) {
          mime = isSwf(uri) ? "application/x-shockwave-flash" : MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(current.toString()));
          if (mime == null) mime = "application/octet-stream";
        }
        InputStream raw = "HEAD".equals(request.getMethod()) ? new ByteArrayInputStream(new byte[0])
            : status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (raw == null) raw = new ByteArrayInputStream(new byte[0]);
        String contentEncoding = connection.getHeaderField("Content-Encoding");
        if (!"HEAD".equals(request.getMethod()) && contentEncoding != null && !contentEncoding.trim().isEmpty()
            && !"identity".equalsIgnoreCase(contentEncoding.trim())) {
          // Some CDNs ignore Accept-Encoding: identity. WebResourceResponse supplies
          // decoded entity bytes, not a compressed body with its encoding header lost.
          String[] encodings = contentEncoding.split(",");
          for (int i = encodings.length - 1; i >= 0; i--) {
            String encoding = encodings[i].trim();
            if ("gzip".equalsIgnoreCase(encoding) || "x-gzip".equalsIgnoreCase(encoding)) raw = new java.util.zip.GZIPInputStream(raw);
            else if ("deflate".equalsIgnoreCase(encoding)) raw = new java.util.zip.InflaterInputStream(raw);
            else if (!"identity".equalsIgnoreCase(encoding)) throw new IOException("Unsupported content encoding");
          }
          headers.remove("Content-Length");
        }
        final HttpURLConnection owned = connection;
        InputStream stream = new FilterInputStream(raw) { @Override public void close() throws IOException { try { super.close(); } finally { releaseConnection(owned); } } };
        String reason = connection.getResponseMessage();
        java.util.regex.Matcher charset = java.util.regex.Pattern.compile("(?i)charset\\s*=\\s*[\\\"']?([^;\\s\\\"']+)").matcher(type == null ? "" : type);
        WebResourceResponse response = new WebResourceResponse(mime, charset.find() ? charset.group(1) : null, status,
            reason == null || reason.isEmpty() ? "Response" : reason, headers, stream);
        connection = null; // Transfer ownership only after response construction succeeds.
        return response;
      }
    } catch (Exception error) {
      diagnostics.record("flash-resource-error", error.getClass().getSimpleName(), request.getUrl());
    } finally { if (connection != null) releaseConnection(connection); }
    return error(request, 502, "Flash resource unavailable");
  }

  private WebResourceResponse error(WebResourceRequest request, int status, String message) {
    diagnostics.record("flash-resource-error", message + " HTTP " + status, request.getUrl());
    return new WebResourceResponse("text/plain", "UTF-8", status, message, cors(request), new ByteArrayInputStream(message.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  }
  private static Map<String, String> cors(WebResourceRequest request) {
    Map<String, String> headers = new HashMap<>();
    String origin = header(request, "Origin");
    headers.put("Access-Control-Allow-Origin", origin.isEmpty() || "null".equals(origin) ? "*" : origin);
    if (!origin.isEmpty() && !"null".equals(origin)) headers.put("Access-Control-Allow-Credentials", "true");
    headers.put("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS"); headers.put("Vary", "Origin");
    headers.put("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges, ETag, Last-Modified");
    String requested = header(request, "Access-Control-Request-Headers");
    if (requested.matches("[A-Za-z0-9, _-]+")) headers.put("Access-Control-Allow-Headers", requested);
    return headers;
  }
  private static String header(WebResourceRequest request, String name) {
    for (Map.Entry<String, String> entry : request.getRequestHeaders().entrySet()) if (name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
    return "";
  }
  static boolean isSwf(Uri uri) { return uri != null && uri.getPath() != null && uri.getPath().toLowerCase(Locale.ROOT).endsWith(".swf"); }
  private static boolean web(Uri uri) { return "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()); }
  private static boolean is4399(String host) {
    if (host == null) return false;
    for (String domain : new String[]{"4399.com", "me4399.com", "my4399.com", "4399pk.com"}) if (host.equalsIgnoreCase(domain) || host.toLowerCase(Locale.ROOT).endsWith("." + domain)) return true;
    return false;
  }
  private static String origin(Uri uri) { return uri.getScheme() + "://" + uri.getHost() + ":" + (uri.getPort() >= 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80); }
  private static String directory(Uri uri) {
    String path = uri.getEncodedPath() == null ? "/" : uri.getEncodedPath();
    return uri.buildUpon().encodedPath(path.substring(0, path.lastIndexOf('/') + 1)).clearQuery().fragment(null).build().toString();
  }
  private boolean publicHost(String host) throws IOException {
    if (host == null || host.isEmpty()) return false;
    InetAddress[] addresses = network.resolve(host);
    if (addresses.length == 0) return false;
    for (InetAddress address : addresses) {
      int first = address.getAddress()[0] & 255;
      if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()
          || address.getAddress().length == 16 && (first & 0xfe) == 0xfc) return false;
    }
    return true;
  }
}
