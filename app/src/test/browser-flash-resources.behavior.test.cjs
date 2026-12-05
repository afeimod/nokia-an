// Runs the PRODUCTION Java transport against a real loopback HttpServer.
// Only Android framework classes and DNS/open routing are replaced; redirects,
// request headers, cookies, CORS, decompression and stream ownership remain real.
// Run: node --test app/src/test/browser-flash-resources.behavior.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const production = path.resolve(__dirname, '../main/java/com/nokia/ultra/BrowserFlashResources.java');
const fallbackJdk = '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64';
const javaHome = process.env.JAVA_HOME || (fs.existsSync(path.join(fallbackJdk, 'bin/javac')) ? fallbackJdk : '');
const binary = name => javaHome ? path.join(javaHome, 'bin', name) : name;
const sources = {
  'android/net/Uri.java': String.raw`package android.net;
import java.net.URI;
public final class Uri {
  private final URI uri; private Uri(URI value) { uri = value; }
  public static Uri parse(String value) { return new Uri(URI.create(value)); }
  public String getScheme() { return uri.getScheme(); }
  public String getHost() { return uri.getHost(); }
  public String getPath() { return uri.getPath(); }
  public String getEncodedPath() { return uri.getRawPath(); }
  public int getPort() { return uri.getPort(); }
  public String toString() { return uri.toString(); }
  public Builder buildUpon() { return new Builder(uri); }
  public static final class Builder {
    private final URI original; private String path, query, fragment;
    Builder(URI value) { original = value; path = value.getRawPath(); query = value.getRawQuery(); fragment = value.getRawFragment(); }
    public Builder path(String value) { path = value; return this; }
    public Builder encodedPath(String value) { path = value; return this; }
    public Builder clearQuery() { query = null; return this; }
    public Builder fragment(String value) { fragment = value; return this; }
    public Uri build() { return Uri.parse(original.getScheme() + "://" + original.getRawAuthority() +
      (path == null ? "" : path) + (query == null ? "" : "?" + query) + (fragment == null ? "" : "#" + fragment)); }
  }
}`,
  'android/webkit/CookieManager.java': String.raw`package android.webkit;
import java.util.concurrent.ConcurrentHashMap;
public final class CookieManager {
  private static final CookieManager INSTANCE = new CookieManager();
  public final ConcurrentHashMap<String,String> values = new ConcurrentHashMap<>();
  public static CookieManager getInstance() { return INSTANCE; }
  public String getCookie(String url) { return values.get(url); }
  public void setCookie(String url, String value) { values.put(url, value); }
}`,
  'android/webkit/MimeTypeMap.java': String.raw`package android.webkit;
public final class MimeTypeMap {
  public static MimeTypeMap getSingleton() { return new MimeTypeMap(); }
  public static String getFileExtensionFromUrl(String value) { String path = java.net.URI.create(value).getPath(); return path.substring(path.lastIndexOf('.') + 1); }
  public String getMimeTypeFromExtension(String extension) { return switch (extension) {
    case "xml" -> "application/xml"; case "json" -> "application/json"; case "txt" -> "text/plain"; default -> null;
  }; }
}`,
  'android/webkit/WebResourceRequest.java': String.raw`package android.webkit;
import android.net.Uri; import java.util.Map;
public interface WebResourceRequest {
  Uri getUrl(); boolean isForMainFrame(); String getMethod(); Map<String,String> getRequestHeaders();
}`,
  'android/webkit/WebResourceResponse.java': String.raw`package android.webkit;
import java.io.InputStream; import java.util.Map;
public final class WebResourceResponse {
  public final String mime, encoding; public final int status; public final Map<String,String> headers; public final InputStream data;
  public WebResourceResponse(String mime, String encoding, int status, String reason, Map<String,String> headers, InputStream data) {
    if (status >= 300 && status < 400) throw new IllegalArgumentException("WebView cannot synthesize redirects");
    this.mime = mime; this.encoding = encoding; this.status = status; this.headers = headers; this.data = data;
  }
}`,
  'com/nokia/ultra/BrowserDiagnostics.java': String.raw`package com.nokia.ultra;
import android.net.Uri;
final class BrowserDiagnostics { void record(String category, String message, Uri uri) {} }
`,
  'com/nokia/ultra/TransportBehavior.java': String.raw`package com.nokia.ultra;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class TransportBehavior {
  static int checks;
  static final byte[] BINARY = new byte[256];
  static { for (int i = 0; i < 256; i++) BINARY[i] = (byte) i; }
  static final List<Capture> captures = Collections.synchronizedList(new ArrayList<>());
  record Capture(String host, String path, String query, String method, Map<String,List<String>> headers) {
    String header(String name) { return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).findFirst().map(e -> String.join(",",e.getValue())).orElse(""); }
  }
  static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
  static void equal(Object actual, Object expected, String message) { check(Objects.equals(actual, expected), message + " actual=" + actual + " expected=" + expected); }
  static void bytes(byte[] actual, byte[] expected, String message) { check(Arrays.equals(actual, expected), message); }
  static WebResourceRequest request(String url, String method, Map<String,String> headers, boolean main) {
    return new WebResourceRequest() {
      public Uri getUrl() { return Uri.parse(url); } public boolean isForMainFrame() { return main; }
      public String getMethod() { return method; } public Map<String,String> getRequestHeaders() { return headers; }
    };
  }
  static WebResourceRequest request(String url) { return request(url,"GET",Map.of("Origin","http://page.example","Referer","http://page.example/arcade/index.html?level=2#private"),false); }
  static byte[] read(WebResourceResponse response) throws IOException {
    check(response != null, "response present"); try (InputStream stream = response.data) { return stream.readAllBytes(); }
  }
  static class Network implements BrowserFlashResources.Network {
    final int port; int opened; Runnable beforeOpen;
    Network(int port) { this.port = port; }
    public InetAddress[] resolve(String host) throws IOException {
      if (host.equals("private.example")) return new InetAddress[]{InetAddress.getByAddress(new byte[]{10,0,0,1})};
      if (host.equals("mixed.example")) return new InetAddress[]{InetAddress.getByAddress(new byte[]{8,8,8,8}), InetAddress.getByAddress(new byte[]{127,0,0,1})};
      if (host.equals("unique-local.example")) { byte[] local = new byte[16]; local[0] = (byte)0xfc; local[15] = 1; return new InetAddress[]{InetAddress.getByAddress(local)}; }
      if (host.equals("empty-dns.example")) return new InetAddress[0];
      return new InetAddress[]{InetAddress.getByAddress(new byte[]{8,8,8,8})};
    }
    public HttpURLConnection open(URL original) throws IOException {
      opened++; if (beforeOpen != null) { Runnable once = beforeOpen; beforeOpen = null; once.run(); }
      HttpURLConnection connection = (HttpURLConnection)new URL("http://127.0.0.1:" + port + original.getFile()).openConnection();
      connection.setRequestProperty("X-Test-Logical-Host",original.getHost()); return connection;
    }
  }
  static int active(BrowserFlashResources proxy) throws Exception {
    var field = BrowserFlashResources.class.getDeclaredField("connections"); field.setAccessible(true); return ((Set<?>)field.get(proxy)).size();
  }
  static void serve(HttpExchange exchange) throws IOException {
    String p = exchange.getRequestURI().getPath();
    Map<String,List<String>> headers = new HashMap<>(); exchange.getRequestHeaders().forEach((key,values) -> headers.put(key,List.copyOf(values)));
    captures.add(new Capture(exchange.getRequestHeaders().getFirst("X-Test-Logical-Host"),exchange.getRequestURI().getRawPath(),exchange.getRequestURI().getRawQuery(),exchange.getRequestMethod(),headers));
    String location = switch (p) {
      case "/back.swf" -> "http://page.example/protected.swf";
      case "/cross.swf" -> "http://cdn2.example/final.swf";
      case "/same.swf" -> "/final.swf";
      case "/private-redirect.swf" -> "http://private.example/final.swf";
      case "/downgrade.swf" -> "http://cdn2.example/final.swf";
      case "/loop.swf" -> "/loop.swf";
      default -> null;
    };
    if (location != null || p.equals("/no-location.swf")) {
      if (location != null) exchange.getResponseHeaders().set("Location",location);
      exchange.sendResponseHeaders(302,-1); exchange.close(); return;
    }
    byte[] body = BINARY; int status = p.equals("/error.swf") ? 404 : 200;
    exchange.getResponseHeaders().set("Content-Type", p.equals("/gbk.swf") ? "application/xml; charset=\"GBK\"" : "application/octet-stream");
    exchange.getResponseHeaders().set("Set-Cookie","server=new; Path=/");
    exchange.getResponseHeaders().set("Cache-Control","public, max-age=60");
    exchange.getResponseHeaders().set("ETag","\"test-etag\"");
    exchange.getResponseHeaders().set("Last-Modified","Wed, 01 Jan 2025 00:00:00 GMT");
    if (p.equals("/gbk.swf")) body = "中文编码".getBytes("GBK");
    if (p.equals("/range.swf")) { status=206; body=new byte[]{1,2}; exchange.getResponseHeaders().set("Content-Range","bytes 1-2/256"); exchange.getResponseHeaders().set("Accept-Ranges","bytes"); }
    if (p.equals("/gzip.swf") || p.equals("/deflate.swf")) {
      ByteArrayOutputStream output = new ByteArrayOutputStream();
      try (OutputStream compressor = p.equals("/gzip.swf") ? new GZIPOutputStream(output) : new DeflaterOutputStream(output)) { compressor.write(body); }
      body=output.toByteArray(); exchange.getResponseHeaders().set("Content-Encoding",p.equals("/gzip.swf")?"gzip":"deflate");
    }
    if (p.equals("/unsupported.swf")) exchange.getResponseHeaders().set("Content-Encoding","br");
    if (exchange.getRequestMethod().equals("HEAD")) { exchange.getResponseHeaders().set("Content-Length",String.valueOf(body.length)); exchange.sendResponseHeaders(status,-1); }
    else { exchange.sendResponseHeaders(status,body.length); exchange.getResponseBody().write(body); }
    exchange.close();
  }
  static void run(int port) throws Exception {
    Network network = new Network(port); BrowserFlashResources proxy = new BrowserFlashResources(new BrowserDiagnostics(),network);
    proxy.onNavigation("http://page.example/arcade/index.html");
    Map<String,String> authored = new HashMap<>(Map.of("Origin","http://page.example","Referer","http://page.example/arcade/index.html?level=2#private",
      "X-Game-Token","secret","X-Requested-With","GameClient","Authorization","Bearer deliberately-addressed-cdn","Cookie","raw=must-not-leak",
      "If-None-Match","stale","If-Modified-Since","stale","User-Agent","NokiaBehaviorTest"));
    WebResourceResponse response = proxy.intercept(request("http://cdn.example/headers.swf","GET",authored,false));
    equal(response.status,200,"first hop succeeds"); bytes(read(response),BINARY,"all 256 binary values remain exact");
    Capture first=captures.get(captures.size()-1);
    equal(first.header("X-Game-Token"),"secret","first hop preserves X-Game-Token");
    equal(first.header("X-Requested-With"),"GameClient","first hop preserves X-Requested-With");
    equal(first.header("Authorization"),"Bearer deliberately-addressed-cdn","first hop preserves page-selected Authorization");
    equal(first.header("Cookie"),"","arbitrary external origin does not receive raw Cookie");
    equal(first.header("Origin"),"http://page.example","first hop preserves Origin");
    equal(first.header("Referer"),"http://page.example/arcade/index.html?level=2","Referer strips fragment only at original origin");
    equal(first.header("Accept-Encoding"),"identity","request explicitly disables transfer compression");
    equal(first.header("If-None-Match"),"","ETag condition does not create an unbacked synthetic 304");
    equal(first.header("If-Modified-Since"),"","date condition does not create an unbacked synthetic 304");
    equal(response.headers.get("Access-Control-Allow-Origin"),"http://page.example","CORS echoes explicit origin");
    equal(response.headers.get("Access-Control-Allow-Credentials"),"true","CORS preserves credentials policy");
    check(response.headers.get("Access-Control-Expose-Headers").contains("Content-Range"),"range metadata exposed to JS");
    equal(response.headers.get("Cache-Control"),"public, max-age=60","cache policy preserved");
    equal(response.headers.get("ETag"),"\"test-etag\"","ETag response metadata preserved");
    equal(active(proxy),0,"consumed stream releases its connection");

    int begin=captures.size(); response=proxy.intercept(request("http://cdn.example/cross.swf","GET",authored,false)); bytes(read(response),BINARY,"cross-origin redirect body exact");
    Capture target=captures.get(begin+1);
    equal(target.host(),"cdn2.example","redirect reaches separate logical host");
    equal(target.header("X-Game-Token"),"","cross-origin redirect strips custom secret");
    equal(target.header("Authorization"),"","cross-origin redirect strips Authorization");
    equal(target.header("Origin"),"","untrusted redirect does not receive original Origin");
    equal(target.header("Cookie"),"","untrusted redirect does not receive document Cookie");
    equal(target.header("Referer"),"http://page.example/","cross-origin redirect reduces Referer to origin");
    begin=captures.size(); response=proxy.intercept(request("http://cdn.example/same.swf","GET",authored,false)); read(response);
    equal(captures.get(begin+1).header("X-Game-Token"),"secret","same-origin redirect retains deliberate API headers");

    CookieManager.getInstance().values.put("http://page.example/protected.swf","session=ok");
    begin=captures.size(); response=proxy.intercept(request("http://cdn.example/back.swf","GET",authored,false)); read(response);
    equal(captures.get(begin+1).header("Cookie"),"session=ok","redirect back to document origin restores CookieManager cookie");
    equal(captures.get(begin+1).header("Authorization"),"","return to document origin cannot receive original CDN authorization");
    equal(CookieManager.getInstance().getCookie("http://page.example/protected.swf"),"server=new; Path=/","same-document-origin Set-Cookie is committed");
    equal(CookieManager.getInstance().getCookie("http://cdn2.example/final.swf"),null,"unrelated response Set-Cookie is not committed");

    proxy.onNavigation("https://www.4399.com/game.swf");
    begin=captures.size(); response=proxy.intercept(request("https://cdn.4399.com/headers.swf","GET",Map.of("Origin","https://www.4399.com"),false)); read(response);
    equal(captures.get(begin).header("Referer"),"https://www.4399.com/","4399 no-referrer resources get game-origin anti-hotlink fallback");
    proxy.onNavigation("http://page.example/index.html");
    response=proxy.intercept(request("http://cdn.example/gbk.swf"));
    equal(response.mime,"application/xml","upstream MIME is retained"); equal(response.encoding,"GBK","quoted GBK charset retained");
    equal(new String(read(response),"GBK"),"中文编码","GBK entity is not converted through UTF-8");
    for (String encoding : new String[]{"gzip","deflate"}) {
      response=proxy.intercept(request("http://cdn.example/"+encoding+".swf"));
      equal(response.headers.get("Content-Length"),null,"decoded "+encoding+" clears encoded Content-Length");
      bytes(read(response),BINARY,encoding+" upstream ignoring identity still yields decoded exact bytes");
    }
    response=proxy.intercept(request("http://cdn.example/unsupported.swf")); equal(response.status,502,"unsupported encoded body reports failure"); read(response);
    response=proxy.intercept(request("http://cdn.example/error.swf")); equal(response.status,404,"upstream error status preserved"); bytes(read(response),BINARY,"binary error stream preserved");
    begin=captures.size(); response=proxy.intercept(request("http://cdn.example/range.swf","GET",Map.of("Origin","http://page.example","Range","bytes=1-2","If-Range","v1"),false));
    equal(response.status,206,"Range status retained"); equal(response.headers.get("Content-Range"),"bytes 1-2/256","Content-Range retained"); bytes(read(response),new byte[]{1,2},"Range bytes exact");
    equal(captures.get(begin).header("Range"),"bytes=1-2","Range request forwarded"); equal(captures.get(begin).header("If-Range"),"v1","If-Range request forwarded");
    response=proxy.intercept(request("http://cdn.example/headers.swf","HEAD",Map.of("Origin","http://page.example"),false));
    equal(response.status,200,"HEAD status retained"); equal(response.headers.get("Content-Length"),"256","HEAD size retained"); equal(read(response).length,0,"HEAD yields no entity");

    int opens=network.opened;
    response=proxy.intercept(request("http://cdn.example/headers.swf","OPTIONS",Map.of("Origin","http://page.example","Access-Control-Request-Method","GET","Access-Control-Request-Headers","X-Game-Token, Range"),false));
    equal(response.status,204,"GET preflight synthesized"); equal(response.headers.get("Access-Control-Allow-Headers"),"X-Game-Token, Range","preflight permits addressed API headers"); read(response); equal(network.opened,opens,"preflight does not send network traffic");
    equal(proxy.intercept(request("http://cdn.example/headers.swf","OPTIONS",Map.of("Access-Control-Request-Method","POST"),false)),null,"POST preflight stays with Chromium");
    equal(proxy.intercept(request("http://cdn.example/headers.swf","POST",Map.of(),false)),null,"POST body stays with Chromium");
    equal(proxy.intercept(request("http://page.example/same.swf")),null,"same-origin SWF stays with Chromium");
    equal(proxy.intercept(request("http://other.example/ordinary.js")),null,"ordinary JS stays with Chromium");
    equal(proxy.intercept(request("http://cdn.example/main.swf","GET",Map.of(),true)),null,"main frame stays with standalone document owner");
    equal(network.opened,opens,"all bypass paths avoid network seam");
    response=proxy.intercept(request("http://cdn.example/headers.swf","GET",Map.of("Origin","null"),false)); equal(response.headers.get("Access-Control-Allow-Origin"),"*","opaque Origin uses wildcard"); equal(response.headers.get("Access-Control-Allow-Credentials"),null,"wildcard Origin never claims credentials"); read(response);

    for (String host : new String[]{"private.example","mixed.example","unique-local.example","empty-dns.example"}) {
      opens=network.opened; response=proxy.intercept(request("http://"+host+"/game.swf")); equal(response.status,403,host+" rejected before open"); read(response); equal(network.opened,opens,"blocked DNS does not open connection");
    }
    opens=network.opened; response=proxy.intercept(request("http://cdn.example/private-redirect.swf")); equal(response.status,403,"public-to-private redirect blocked"); read(response); equal(network.opened,opens+1,"private redirect destination is never opened");
    opens=network.opened; response=proxy.intercept(request("https://cdn.example/downgrade.swf")); equal(response.status,403,"HTTPS-to-HTTP redirect blocked"); read(response); equal(network.opened,opens+1,"insecure redirect destination is never opened");
    opens=network.opened; response=proxy.intercept(request("http://cdn.example/loop.swf")); equal(response.status,502,"redirect loop reports failure"); read(response); equal(network.opened,opens+6,"redirect loop bounded to six opens");
    response=proxy.intercept(request("http://cdn.example/no-location.swf")); equal(response.status,502,"redirect missing Location reports failure"); read(response);
    response=proxy.intercept(request("http://cdn.example/encoded/Game%20Name.SWF?token=a%26b&path=%2Fkeep%2FCase")); read(response);
    Capture encoded=captures.get(captures.size()-1); equal(encoded.path(),"/encoded/Game%20Name.SWF","URL case and percent-encoded path preserved"); equal(encoded.query(),"token=a%26b&path=%2Fkeep%2FCase","query bytes are not decoded or double encoded");

    response=proxy.intercept(request("http://cdn.example/live.swf")); equal(active(proxy),1,"unconsumed response owns one active connection"); proxy.onNavigation("http://page.example/new-page"); equal(active(proxy),0,"navigation cancels live connection"); response.data.close();
    equal(proxy.intercept(request("http://cdn.example/level.xml")),null,"navigation forgets prior movie directories");
    network.beforeOpen=()->proxy.onNavigation("http://page.example/raced"); response=proxy.intercept(request("http://cdn.example/race.swf")); equal(response.status,410,"navigation during connection creation aborts stale fetch"); read(response); equal(active(proxy),0,"navigation race does not leak connections");
    response=proxy.intercept(request("http://cdn.example/live.swf")); equal(active(proxy),1,"live response tracked before close"); proxy.close(); equal(active(proxy),0,"close cancels live connection"); response.data.close(); equal(proxy.intercept(request("http://cdn.example/game.swf")),null,"closed transport cannot restart");
    System.out.println("TransportBehavior checks="+checks+" realHttpRequests="+captures.size());
  }
  public static void main(String[] args) throws Exception {
    HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    ExecutorService executor=Executors.newCachedThreadPool(); server.setExecutor(executor); server.createContext("/",TransportBehavior::serve); server.start();
    try { run(server.getAddress().getPort()); } finally { server.stop(0); executor.shutdownNow(); }
  }
}
`
};

test('production Flash transport preserves HTTP semantics and isolates redirected credentials', { timeout: 60000 }, t => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'nokia-flash-transport-behavior-'));
  try {
    const files = [];
    for (const [relative, text] of Object.entries(sources)) {
      const target = path.join(directory, relative);
      fs.mkdirSync(path.dirname(target), { recursive: true }); fs.writeFileSync(target, text); files.push(target);
    }
    const target = path.join(directory, 'com/nokia/ultra/BrowserFlashResources.java');
    fs.copyFileSync(production, target); files.push(target);
    const classes = path.join(directory, 'classes');
    const compile = spawnSync(binary('javac'), ['--add-modules', 'jdk.httpserver', '-d', classes, ...files], { encoding: 'utf8', timeout: 30000 });
    assert.equal(compile.status, 0, [compile.error, compile.stdout, compile.stderr].filter(Boolean).join('\n'));
    // Android's HttpURLConnection permits Origin; the desktop JDK otherwise drops it.
    const run = spawnSync(binary('java'), ['-Dsun.net.http.allowRestrictedHeaders=true', '--add-modules', 'jdk.httpserver', '-cp', classes, 'com.nokia.ultra.TransportBehavior'], { encoding: 'utf8', timeout: 25000 });
    t.diagnostic(run.stdout.trim());
    assert.equal(run.status, 0, [run.error, run.stdout, run.stderr].filter(Boolean).join('\n'));
    assert.match(run.stdout, /TransportBehavior checks=\d+ realHttpRequests=\d+/);
  } finally {
    assert.equal(path.dirname(directory), os.tmpdir());
    assert.ok(path.basename(directory).startsWith('nokia-flash-transport-behavior-'));
    fs.rmSync(directory, { recursive: true, force: true });
  }
});
