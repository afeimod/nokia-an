package com.nokia.ultra;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.documentfile.provider.DocumentFile;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import org.json.JSONObject;

/** A retained LCD player. Owns a WebView, never a browser panel or browser navigation UI. */
public final class FlashPanel extends LinearLayout {
  public interface Host {
    default void onOpenLocalRequested() {}
    default void onExitRequested() {}
    default void onOrientationRequested(boolean landscape) {}
    default void onTitleChanged(String title) {}
    default void onUserOperation() {}
    default void showMessage(String title, String message) {}
  }

  private final Activity activity;
  private final Context uiContext;
  private final Host host;
  private final BrowserDiagnostics diagnostics;
  private final BrowserFlashResources resources;
  private final SharedPreferences prefs;
  private final FrameLayout content;
  private final BrowserKeyInput heldKeys = new BrowserKeyInput();
  private BrowserKeyMapping mappings;
  private boolean mappingEnabled;
  private final float rendererDensity;
  private WebView webView;
  private BrowserZoomLayout viewport;
  private View overlay;
  private boolean destroyed;
  private boolean paused;
  private boolean scriptsInstalled;
  private String title = "Flash 播放器";
  private String currentMovie;
  private boolean performance;

  public FlashPanel(Activity activity, Host host) {
    super(activity);
    this.activity = activity;
    this.host = host;
    Configuration config = new Configuration(activity.getResources().getConfiguration());
    config.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
    uiContext = activity.createConfigurationContext(config);
    rendererDensity = BrowserZoomPolicy.normalizeRendererDensity(activity.getResources().getDisplayMetrics().density);
    prefs = activity.getSharedPreferences("nokia-browser-panel", Activity.MODE_PRIVATE);
    performance = prefs.getBoolean("flashPerformance", true);
    diagnostics = new BrowserDiagnostics(activity);
    resources = new BrowserFlashResources(diagnostics);
    readMappings();
    setOrientation(VERTICAL);
    setBackgroundColor(Color.BLACK);
    LinearLayout actions = new LinearLayout(uiContext);
    addView(actions, new LayoutParams(LayoutParams.MATCH_PARENT, 28));
    button(actions, "打开 SWF", () -> { releaseInputForOverlay(); if (host != null) host.onOpenLocalRequested(); });
    button(actions, "菜单", this::showMenu);
    button(actions, "竖屏", () -> requestOrientation(false));
    button(actions, "横屏", () -> requestOrientation(true));
    button(actions, "退出", this::requestExit);
    content = new FrameLayout(uiContext);
    addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
    createRenderer();
    showEmpty();
  }

  private void button(LinearLayout parent, String label, Runnable action) {
    Button button = new Button(uiContext);
    button.setText(label);
    button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11);
    button.setPadding(1, 0, 1, 0);
    button.setMinWidth(0);
    button.setMinimumWidth(0);
    button.setMinHeight(0);
    button.setMinimumHeight(0);
    button.setAllCaps(false);
    button.setOnClickListener(v -> { if (host != null) host.onUserOperation(); action.run(); });
    parent.addView(button, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
  }

  private void createRenderer() {
    webView = new WebView(uiContext) {
      @Override protected void onMeasure(int width, int height) {
        super.onMeasure(rendererSpec(width), rendererSpec(height));
      }
      @Override public boolean onCheckIsTextEditor() { return false; }
      @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo info) { return null; }
    };
    webView.setBackgroundColor(Color.BLACK);
    WebSettings settings = webView.getSettings();
    settings.setJavaScriptEnabled(true);
    settings.setDomStorageEnabled(true);
    settings.setDatabaseEnabled(true);
    settings.setAllowFileAccess(false);
    settings.setAllowContentAccess(false);
    settings.setMediaPlaybackRequiresUserGesture(false);
    settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
    settings.setSupportMultipleWindows(false);
    settings.setSupportZoom(true);
    settings.setBuiltInZoomControls(true);
    settings.setDisplayZoomControls(false);
    settings.setUseWideViewPort(true);
    settings.setLoadWithOverviewMode(false);
    viewport = new BrowserZoomLayout(uiContext, webView, rendererDensity);
    content.addView(viewport, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    webView.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        WebResourceResponse local = resources.interceptLocal(activity, request.getUrl());
        return local != null ? local : resources.intercept(request);
      }
      @Override public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
        return resources.interceptLocal(activity, Uri.parse(url));
      }
      @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return request.isForMainFrame(); // A movie never opens a browser or external application.
      }
      @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
      @Override public void onPageFinished(WebView view, String url) {
        if (destroyed) return;
        view.evaluateJavascript("window.__nokiaSetFlashActive&&window.__nokiaSetFlashActive(" + !paused + ")", null);
      }
      @Override public void onScaleChanged(WebView view, float oldScale, float newScale) {
        if (viewport != null) viewport.onPageScaleChanged(newScale);
      }
    });
    webView.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onConsoleMessage(ConsoleMessage message) {
        diagnostics.record("flash-console", message.message(), Uri.parse(currentMovie == null ? "" : currentMovie));
        return true;
      }
    });
    try {
      String scripts = "window.__nokiaFlashPerformance=" + performance + ";\n"
          + BrowserFlashResources.readBrowserAsset(activity, "page-zoom.js") + "\n;"
          + BrowserFlashResources.readBrowserAsset(activity, "flash-bootstrap.js") + "\n;"
          + BrowserFlashResources.readBrowserAsset(activity, "handset-keys.js");
      if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        WebViewCompat.addDocumentStartJavaScript(webView, scripts, Collections.singleton("*"));
        scriptsInstalled = true;
      }
    } catch (IOException | RuntimeException unavailable) {
      diagnostics.record("flash-bootstrap", unavailable.getClass().getSimpleName(), null);
    }
  }

  private int rendererSpec(int spec) {
    return View.MeasureSpec.makeMeasureSpec(Math.round(View.MeasureSpec.getSize(spec) * rendererDensity), View.MeasureSpec.getMode(spec));
  }

  private void showEmpty() {
    TextView empty = new TextView(uiContext);
    empty.setText("Flash 播放器\n选择本地 SWF 文件开始播放\n使用浏览器相同的离线 Ruffle 引擎");
    empty.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14);
    empty.setTextColor(Color.WHITE);
    empty.setGravity(android.view.Gravity.CENTER);
    overlay = empty;
    content.addView(empty, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
  }

  /** Resolve all sibling resources within the selected movie's canonical parent directory. */
  public void openLocal(File movie) {
    if (destroyed) return;
    try {
      if (movie == null || !movie.isFile() || !FlashPlaybackPolicy.isSwf(movie.getName())) throw new IOException("请选择可读取的 SWF 文件。");
      File selected = movie.getCanonicalFile();
      File root = selected.getParentFile();
      resources.setLocalSource(relative -> {
        File file = FlashPlaybackPolicy.containedFile(root, relative);
        if (file == null || !file.isFile()) return null;
        return BrowserFlashResources.localResponse(file.getName(), null, new FileInputStream(file));
      });
      play(FlashPlaybackPolicy.localUrl(selected.getName()), selected.getName());
    } catch (IOException | SecurityException error) { message("无法打开 SWF", error.getMessage()); }
  }

  /** The caller owns the persisted SAF grant; relativePath is a decoded path within its tree. */
  public void openLocalTree(Uri treeUri, String relativePath) {
    if (destroyed) return;
    if (FlashPlaybackPolicy.localUrl(relativePath) == null || !FlashPlaybackPolicy.isSwf(relativePath)) {
      message("无法打开 SWF", "SWF 路径无效。"); return;
    }
    try {
      DocumentFile root = DocumentFile.fromTreeUri(activity, treeUri);
      DocumentFile selected = findDocument(root, relativePath);
      if (selected == null || !selected.isFile()) throw new IOException("SWF 文件不可读取。");
      resources.setLocalSource(relative -> {
        DocumentFile file = findDocument(root, relative);
        if (file == null || !file.isFile()) return null;
        InputStream stream = activity.getContentResolver().openInputStream(file.getUri());
        return stream == null ? null : BrowserFlashResources.localResponse(file.getName(), file.getType(), stream);
      });
      play(FlashPlaybackPolicy.localUrl(relativePath), selected.getName());
    } catch (IOException | RuntimeException error) { message("无法打开 SWF", error.getMessage()); }
  }

  /** Open a picker document directly; standard tree document IDs also retain sibling assets. */
  public void openLocalDocument(Uri documentUri) {
    if (destroyed) return;
    try {
      if (documentUri == null || !"content".equalsIgnoreCase(documentUri.getScheme())) throw new IOException("文件 URI 无效。");
      DocumentFile selected = DocumentFile.fromSingleUri(activity, documentUri);
      if (selected == null || !selected.isFile() || !FlashPlaybackPolicy.isSwf(selected.getName())) throw new IOException("请选择 SWF 文件。");
      try {
        String treeId = android.provider.DocumentsContract.getTreeDocumentId(documentUri);
        String documentId = android.provider.DocumentsContract.getDocumentId(documentUri);
        if (documentId.startsWith(treeId + "/")) {
          String relative = documentId.substring(treeId.length() + 1);
          if (FlashPlaybackPolicy.localUrl(relative) != null) {
            Uri tree = android.provider.DocumentsContract.buildTreeDocumentUri(documentUri.getAuthority(), treeId);
            openLocalTree(tree, relative);
            return;
          }
        }
      } catch (IllegalArgumentException noTreePath) { /* Opaque document provider: stream selected movie only. */ }
      String name = selected.getName();
      if (FlashPlaybackPolicy.localUrl(name) == null) throw new IOException("文件名无效。");
      resources.setLocalSource(relative -> {
        if (!name.equals(relative)) return null;
        InputStream stream = activity.getContentResolver().openInputStream(documentUri);
        return stream == null ? null : BrowserFlashResources.localResponse(name, selected.getType(), stream);
      });
      play(FlashPlaybackPolicy.localUrl(name), name);
    } catch (IOException | RuntimeException error) { message("无法打开 SWF", error.getMessage()); }
  }

  private static DocumentFile findDocument(DocumentFile root, String relative) {
    if (root == null || FlashPlaybackPolicy.localUrl(relative) == null) return null;
    DocumentFile file = root;
    for (String segment : relative.split("/")) {
      if (!file.isDirectory()) return null;
      file = file.findFile(segment);
      if (file == null) return null;
    }
    return file;
  }

  public void open(String url) {
    if (destroyed) return;
    String movie = FlashPlaybackPolicy.remoteMovie(url);
    if (movie == null) { message("Flash 播放器", "仅支持 HTTP / HTTPS SWF 文件。"); return; }
    resources.setLocalSource(null);
    play(movie, Uri.parse(movie).getLastPathSegment());
  }

  private void play(String movie, String name) {
    releaseInputForOverlay();
    hideOverlay();
    currentMovie = movie;
    title = "Flash · " + name;
    resources.onNavigation(movie);
    viewport.resetZoom();
    String html = FlashPlaybackPolicy.playerHtml(movie, performance, scriptsInstalled);
    webView.loadDataWithBaseURL(FlashPlaybackPolicy.movieBase(movie), html, "text/html", "UTF-8", null);
    if (host != null) host.onTitleChanged(title);
  }

  private void hideOverlay() {
    if (overlay != null) { content.removeView(overlay); overlay = null; }
  }

  public void showMenu() {
    if (destroyed) return;
    releaseInputForOverlay();
    hideOverlay();
    ScrollView scroll = new ScrollView(uiContext);
    scroll.setTag("flash-panel-overlay");
    scroll.setBackgroundColor(0xff102139);
    LinearLayout rows = new LinearLayout(uiContext);
    rows.setOrientation(VERTICAL);
    scroll.addView(rows);
    menuRow(rows, "返回播放器", this::hideOverlay);
    menuRow(rows, "打开本地 SWF", () -> { hideOverlay(); if (host != null) host.onOpenLocalRequested(); });
    menuRow(rows, "重新播放", () -> { if (currentMovie != null) play(currentMovie, title.replaceFirst("^Flash · ", "")); });
    menuRow(rows, "竖屏", () -> { hideOverlay(); requestOrientation(false); });
    menuRow(rows, "横屏", () -> { hideOverlay(); requestOrientation(true); });
    menuRow(rows, "退出 Flash 播放器", this::requestExit);
    overlay = scroll;
    content.addView(scroll, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    for (View control : rows.getFocusables(View.FOCUS_FORWARD)) {
      if (control != rows && control.isFocusable()) {
        control.requestFocusFromTouch();
        break;
      }
    }
  }

  private void menuRow(LinearLayout rows, String label, Runnable action) {
    LinearLayout row = new LinearLayout(uiContext);
    rows.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 34));
    button(row, label, action);
  }

  public boolean onBackPressed() {
    if (overlay != null && currentMovie != null) { hideOverlay(); return true; }
    return false;
  }

  public void requestOrientation(boolean landscape) {
    if (destroyed) return;
    releaseInputForOverlay();
    if (host != null) host.onOrientationRequested(landscape);
  }

  public void requestExit() {
    if (destroyed) return;
    destroy();
    if (host != null) host.onExitRequested();
  }

  private void readMappings() {
    mappings = new BrowserKeyMapping(prefs.getInt("handsetKeyMapping", 0));
    for (BrowserKeyMapping.Control control : BrowserKeyMapping.controls()) {
      String saved = prefs.getString("handsetKeyBinding.v2." + control.id, null);
      if (saved != null) mappings.set(control.id, saved);
    }
    mappingEnabled = prefs.getBoolean("handsetKeyBindingEnabled.v2", true);
  }

  public boolean hasHandsetMapping(String control) {
    return !destroyed && !paused && currentMovie != null && overlay == null && mappingEnabled && mappings.target(control) != null;
  }

  public boolean isGameKeyMode() { return !destroyed && !paused && currentMovie != null && overlay == null; }
  public boolean isMappedHardwareKey(KeyEvent event) {
    return event != null && (heldKeys.hasSource(hardwareSource(event)) || hasHandsetMapping(BrowserKeyMapping.controlForEvent(event.getKeyCode())));
  }
  private static String hardwareSource(KeyEvent event) { return "hardware:" + event.getDeviceId() + ":" + event.getKeyCode() + ":" + event.getScanCode(); }

  public boolean dispatchHandsetKey(String control, boolean down) {
    String canonical = BrowserKeyMapping.canonicalControl(control);
    if (canonical == null || destroyed) return false;
    return changeKey("phone:" + canonical, canonical, down, false, 0, SystemClock.uptimeMillis());
  }

  public boolean dispatchGameKey(KeyEvent event) {
    if (destroyed || event == null || (event.getAction() != KeyEvent.ACTION_DOWN && event.getAction() != KeyEvent.ACTION_UP)) return false;
    return changeKey(hardwareSource(event), BrowserKeyMapping.controlForEvent(event.getKeyCode()),
        event.getAction() == KeyEvent.ACTION_DOWN, event.getRepeatCount() > 0, event.getMetaState(), event.getEventTime());
  }

  private boolean changeKey(String source, String control, boolean down, boolean repeat, int meta, long time) {
    if (!down && heldKeys.hasSource(source)) { dispatchStroke(heldKeys.change(source, null, false, false, meta, time)); return true; }
    if (!hasHandsetMapping(control)) return false;
    if (down) dispatchStroke(heldKeys.change(source, mappings.target(control), true, repeat, meta, time));
    return true;
  }

  private void dispatchStroke(BrowserKeyInput.Stroke stroke) {
    if (stroke == null || webView == null) return;
    BrowserKeyboard.Key key = stroke.key;
    if (stroke.down) webView.requestFocusFromTouch();
    if (key.androidCode >= 0) {
      webView.dispatchKeyEvent(new KeyEvent(stroke.downTime, stroke.eventTime,
          stroke.down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, key.androidCode,
          stroke.repeat ? 1 : 0, stroke.metaState, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD));
    } else {
      int meta = stroke.metaState;
      webView.evaluateJavascript("window.__nokiaDispatchHandsetKey&&window.__nokiaDispatchHandsetKey({code:"
          + JSONObject.quote(key.code) + ",key:" + JSONObject.quote(key.key) + ",keyCode:" + key.keyCode
          + ",location:" + key.location + ",action:" + JSONObject.quote(stroke.down ? "down" : "up")
          + ",repeat:" + stroke.repeat + ",shiftKey:" + ((meta & KeyEvent.META_SHIFT_ON) != 0)
          + ",ctrlKey:" + ((meta & KeyEvent.META_CTRL_ON) != 0) + ",altKey:" + ((meta & KeyEvent.META_ALT_ON) != 0)
          + ",metaKey:" + ((meta & KeyEvent.META_META_ON) != 0) + ",capsLock:" + ((meta & KeyEvent.META_CAPS_LOCK_ON) != 0)
          + ",numLock:" + ((meta & KeyEvent.META_NUM_LOCK_ON) != 0) + ",scrollLock:" + ((meta & KeyEvent.META_SCROLL_LOCK_ON) != 0)
          + ",fnKey:" + ((meta & KeyEvent.META_FUNCTION_ON) != 0) + ",fnLock:" + stroke.fnLock + "})", null);
    }
  }

  public void releaseInputForOverlay() {
    for (String source : heldKeys.sources()) dispatchStroke(heldKeys.change(source, null, false, false, 0, SystemClock.uptimeMillis()));
    heldKeys.clear();
    if (viewport != null) viewport.releaseGesture();
  }

  public void pauseForTaskSwitch() { onPause(); }
  public void resumeFromTaskSwitch() { onResume(); }
  public void onPause() {
    if (destroyed) return;
    releaseInputForOverlay();
    paused = true;
    if (webView != null) {
      webView.evaluateJavascript("window.__nokiaFlashActive=false;window.__nokiaSetFlashActive&&window.__nokiaSetFlashActive(false)", null);
      webView.onPause();
    }
    CookieManager.getInstance().flush();
    diagnostics.persist();
  }
  public void onResume() {
    if (destroyed) return;
    paused = false;
    readMappings();
    if (webView != null) {
      webView.onResume();
      webView.evaluateJavascript("window.__nokiaFlashActive=true;window.__nokiaSetFlashActive&&window.__nokiaSetFlashActive(true)", null);
      webView.requestLayout();
    }
  }
  public boolean isRunning() { return !destroyed && webView != null; }
  public String getCurrentTitle() { return title; }
  public WebView getWebView() { return webView; }
  public void onDestroy() { destroy(); }

  /** Wait for Ruffle's save flush before removing the renderer; idempotent task termination. */
  public void destroy() {
    if (destroyed) return;
    releaseInputForOverlay();
    destroyed = true;
    resources.close();
    diagnostics.persist();
    CookieManager.getInstance().flush();
    WebView view = webView;
    if (view == null) return;
    long deadline = SystemClock.uptimeMillis() + 1500;
    view.postDelayed(() -> finishDestroy(view), 1600);
    try {
      view.evaluateJavascript("(function(){if(typeof window.__nokiaDisposeFlash!=='function')return true;window.__nokiaDisposeFlash();return false;})()", result -> {
        if ("true".equals(result)) finishDestroy(view); else awaitDispose(view, deadline);
      });
    } catch (RuntimeException unavailable) { view.postDelayed(() -> finishDestroy(view), 250); }
  }

  private void awaitDispose(WebView view, long deadline) {
    if (view != webView) return;
    try {
      view.evaluateJavascript("window.__nokiaFlashDisposeDone===true", result -> {
        if (view != webView) return;
        if ("true".equals(result) || SystemClock.uptimeMillis() >= deadline) finishDestroy(view);
        else view.postDelayed(() -> awaitDispose(view, deadline), 40);
      });
    } catch (RuntimeException unavailable) { finishDestroy(view); }
  }

  private void finishDestroy(WebView view) {
    if (view != webView) return;
    view.stopLoading();
    view.onPause();
    if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
    view.removeAllViews();
    view.destroy();
    webView = null;
    viewport = null;
    content.removeAllViews();
  }

  private void message(String heading, String detail) { if (host != null) host.showMessage(heading, detail == null ? "文件不可读取。" : detail); }
}
