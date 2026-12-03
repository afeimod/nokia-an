package com.nokia.ultra;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.documentfile.provider.DocumentFile;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A self-contained, LCD-sized Android WebView browser with an offline Ruffle Flash runtime. Add
 * this view directly to the host's clipped LCD body; no external browser is launched.
 */
@SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
public final class BrowserPanel extends LinearLayout {
  public static final int REQUEST_OPEN_TREE = 0x4e42;
  private static final String APP_HOST = "nokia-browser.local";
  private static final String APP_ORIGIN = "https://" + APP_HOST;
  private static final String RUFFLE_DIR = "/assets/browser/";
  private static final int INK = 0xff00346e;
  private static final int BLUE = 0xff0754a5;
  private static final int PALE = 0xffd9f3eb;
  private static final String PREFS = "nokia-browser-panel";
  private static final String PREF_KEY_MAPPING = "handsetKeyMapping";
  private static final String DEFAULT_HOME = "https://www.wikipedia.org";
  private static final String DESKTOP_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko)"
          + " Chrome/120.0.0.0 Safari/537.36";

  private static final String WEB_ZOOM_SCRIPT =
      "function"
          + " unlockViewport(){Array.prototype.forEach.call(document.querySelectorAll('meta'),function(m){"
          + "if((m.getAttribute('name')||'').toLowerCase()!=='viewport')return;var"
          + " content=(m.getAttribute('content')||'').split(/[,;]/).map(function(p){return"
          + " p.trim();}).filter(function(p){return"
          + " p&&!/^(user-scalable|minimum-scale|maximum-scale)\\s*=/i.test(p);})"
          + ".concat(['user-scalable=yes','maximum-scale=10']).join(',');"
          + "if(m.getAttribute('content')!==content)m.setAttribute('content',content);});}"
          + "unlockViewport();if(!s.zoomObserver&&window.MutationObserver){s.zoomObserver=new"
          + " MutationObserver(unlockViewport);s.zoomObserver.observe(document.documentElement,"
          + "{subtree:true,childList:true,attributes:true,attributeFilter:['name','content']});}";

  // No JavaScript interface is exposed. These helpers only edit fields in the current document,
  // remember the field before a native menu detaches WebView, and reject stale field selections.
  private static final String WEB_INPUT_HELPERS =
      "function editor(e){if(!e)return null;"
          + "if(e.isContentEditable){while(e.parentElement&&e.parentElement.isContentEditable)e=e.parentElement;}"
          + "if(e.ownerDocument!==document||!document.documentElement.contains(e)||e.disabled||e.readOnly||!e.getClientRects().length)return"
          + " null;var t=(e.tagName||'').toLowerCase(),k=(e.type||'text').toLowerCase();return"
          + " t==='textarea'||e.isContentEditable||(t==='input'&&"
          + "['text','search','url','email','tel','number','password'].indexOf(k)>=0)?e:null;}var"
          + " s=window.__nokiaBrowserInput;"
          + "if(!s||s.doc!==document){s={doc:document,last:null,target:null,token:0};"
          + "window.__nokiaBrowserInput=s;document.addEventListener('focusin',function(e){var"
          + " t=editor(e.target);if(t)s.last=t;},true);}";
  private static final String WEB_INPUT_LIST_SCRIPT =
      "(function(){"
          + WEB_INPUT_HELPERS
          + "var fields=Array.prototype.slice.call(document.querySelectorAll('input,textarea,[contenteditable]')).filter(function(e,i,a){return"
          + " editor(e)===e&&a.indexOf(e)===i;});s.fields=fields;s.token++;var"
          + " active=editor(document.activeElement)||editor(s.last);return"
          + " {token:s.token,selected:fields.indexOf(active),items:fields.map(function(e,i){var"
          + " label=(e.labels&&e.labels[0]&&e.labels[0].textContent)||e.getAttribute('aria-label')||e.getAttribute('placeholder')||e.name||e.id||('输入框"
          + " '+(i+1));return String(label).replace(/\\s+/g,' ').slice(0,80);})};})()";
  private static final String WEB_INPUT_EDIT_SCRIPT =
      "(function(index,token){"
          + WEB_INPUT_HELPERS
          + "if(s.token!==token||!s.fields)return null;var"
          + " e=s.fields[index];if(editor(e)!==e)return null;s.target=e;return"
          + " {token:token,value:e.isContentEditable?e.textContent:e.value,"
          + "multiline:e.tagName.toLowerCase()==='textarea'||e.isContentEditable,type:e.type||'text'};})";
  private static final String WEB_INPUT_APPLY_SCRIPT =
      "(function(value,token){"
          + WEB_INPUT_HELPERS
          + "var e=s.target;if(s.token!==token||!e||editor(e)!==e)return false;"
          + "if(e.isContentEditable)e.textContent=value;else{var"
          + " p=e.tagName.toLowerCase()==='textarea'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;var"
          + " d=Object.getOwnPropertyDescriptor(p,'value');if(d&&d.set)d.set.call(e,value);else"
          + " e.value=value;}e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new"
          + " Event('change',{bubbles:true}));s.last=e;return true;})";

  /** Pure sizing policy, kept independent of Android APIs for local JVM tests. */
  static final class ViewportSizing {
    static float density(float value) {
      if (Float.isNaN(value) || Float.isInfinite(value) || value <= 0f) return 1f;
      return Math.max(0.5f, Math.min(6f, value));
    }

    static int renderSize(int logicalSize, float density) {
      return Math.round(Math.max(0, logicalSize) * density(density));
    }
  }

  public interface TextCallback {
    void onText(String value);
  }

  /** Optional host integration. All visual menus and chooser lists remain children of this view. */
  public interface Host {
    /** Legacy integration; browser editing now uses its own LCD editor and the Android IME. */
    default boolean requestTextInput(String title, String initial, TextCallback callback) {
      return false;
    }

    default void showMessage(String title, String message) {}

    default void onTitleChanged(String title) {}

    default void onNavigationChanged(String url) {}

    default void onFullscreenChanged(boolean fullscreen) {}

    /** The shell allows Android IME only after the user explicitly opens it from the browser. */
    default void onManualImeChanged(boolean open) {}

    /** An explicit browser chrome/menu operation, never a page touch or game/pinch gesture. */
    default void onUserOperation() {}
  }

  private final Activity activity;
  private final Context uiContext;
  private final Host host;
  private final SharedPreferences prefs;
  private final LinearLayout toolbar;
  private final EditText address;
  private final FrameLayout content;
  private final ProgressBar progress;
  private Button uaButton;
  private final ArrayList<DocumentFile> directoryStack = new ArrayList<>();
  private WebView webView;
  private DocumentFile treeRoot;
  private FrameLayout fullScreenLayer;
  private View customVideoView;
  private WebChromeClient.CustomViewCallback customVideoCallback;
  private ValueCallback<Uri[]> fileChooserCallback;
  private Runnable pendingJsDialogCancel;
  private View lastControlFocus;
  private View focusBeforeInternalPage;
  private String currentTitle = "浏览器";
  private String mobileUa = "";
  private String pendingMovie = "";
  private String rufflePolyfillScript;
  private String handsetKeyScript;
  private boolean documentStartScriptsInstalled;
  private boolean desktopMode;
  private boolean destroyed;
  private boolean historyRecorded;
  private boolean flashKeyboardMode;
  private boolean fullscreenMode;
  private boolean fullscreenNotified;
  private boolean manualImeOpen;
  private int keyMappingProfile;
  private final Set<Integer> heldBrowserKeys = new HashSet<>();
  private boolean showingLocalPage;
  private boolean showingSavedPage;
  private float rendererDensity;
  private float pageScale = 1f;
  private float defaultPageScale;
  private int pageGeneration;
  private View pendingImeTarget;
  private View lastImeTarget;
  private final Runnable showIme = this::showPendingIme;

  public BrowserPanel(Activity activity) {
    this(activity, null);
  }

  public BrowserPanel(Activity activity, Host host) {
    super(activity);
    this.activity = activity;
    this.uiContext = logicalPixelContext(activity);
    this.rendererDensity =
        ViewportSizing.density(activity.getResources().getDisplayMetrics().density);
    this.host = host;
    this.prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
    this.desktopMode = prefs.getBoolean("desktopMode", false);
    this.keyMappingProfile = readKeyMappingProfile();
    setOrientation(VERTICAL);
    if (host != null) host.onManualImeChanged(false);
    setFocusable(true);
    setFocusableInTouchMode(true);
    setBackgroundColor(Color.BLACK);

    toolbar = new LinearLayout(uiContext);
    toolbar.setOrientation(VERTICAL);
    toolbar.setBackgroundColor(BLUE);
    addView(toolbar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

    LinearLayout nav = new LinearLayout(uiContext);
    nav.setGravity(Gravity.CENTER_VERTICAL);
    nav.setPadding(dp(2), dp(2), dp(2), dp(1));
    toolbar.addView(nav, new LayoutParams(LayoutParams.MATCH_PARENT, dp(34)));
    addButton(nav, "‹", 0.62f, this::goBack);
    addButton(nav, "›", 0.62f, this::goForward);
    addButton(nav, "↻", 0.68f, this::reload);
    addButton(nav, "⌂", 0.68f, this::openFlashHome);
    address = new EditText(uiContext);
    address.setSingleLine(true);
    address.setSoundEffectsEnabled(false);
    address.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12);
    address.setTextColor(Color.WHITE);
    address.setHintTextColor(0xffd7e6ff);
    address.setHint("网址 / 搜索");
    address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    address.setImeOptions(
        EditorInfo.IME_ACTION_GO
            | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_FLAG_NO_FULLSCREEN);
    address.setShowSoftInputOnFocus(false);
    address.setSelectAllOnFocus(true);
    address.setOnFocusChangeListener(
        (v, focused) -> {
          if (focused) lastImeTarget = v;
        });
    address.setPadding(dp(5), 0, dp(5), 0);
    address.setBackgroundColor(0x44204173);
    nav.addView(address, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
    Button go = makeButton("前往");
    nav.addView(go, new LayoutParams(dp(39), LayoutParams.MATCH_PARENT));
    go.setOnClickListener(v -> performUserOperation(this::navigateFromAddress));
    address.setOnEditorActionListener(
        (v, actionId, event) -> {
          if (actionId == EditorInfo.IME_ACTION_GO
              || actionId == EditorInfo.IME_ACTION_DONE
              || actionId == EditorInfo.IME_ACTION_SEARCH
              || (event != null
                  && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                  && event.getAction() == KeyEvent.ACTION_DOWN)) {
            notifyUserOperation();
            navigateFromAddress();
            return true;
          }
          return false;
        });
    address.setOnClickListener(v -> performUserOperation(this::requestAddressText));

    HorizontalScrollView menuStrip = new HorizontalScrollView(uiContext);
    menuStrip.setHorizontalScrollBarEnabled(false);
    menuStrip.setFillViewport(true);
    toolbar.addView(menuStrip, new LayoutParams(LayoutParams.MATCH_PARENT, dp(31)));
    LinearLayout menuRow = new LinearLayout(uiContext);
    menuRow.setGravity(Gravity.CENTER_VERTICAL);
    menuStrip.addView(
        menuRow,
        new HorizontalScrollView.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    addButton(menuRow, "菜单", 1f, this::showMenu);
    addButton(menuRow, "收藏", 1f, this::bookmarkCurrent);
    addButton(menuRow, "本地SWF", 1.2f, this::openLocalFlash);
    uaButton = makeButton(desktopMode ? "手机版" : "桌面版");
    menuRow.addView(uaButton, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1.2f));
    uaButton.setOnClickListener(v -> performUserOperation(this::toggleUserAgent));
    addButton(menuRow, "停止", 0.9f, this::stopLoading);
    addButton(menuRow, "输入法", 1f, this::toggleManualIme);

    content = new FrameLayout(uiContext);
    content.setBackgroundColor(Color.BLACK);
    addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    webView = createWebView();
    content.addView(
        webView,
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    progress = new ProgressBar(uiContext, null, android.R.attr.progressBarStyleHorizontal);
    progress.setMax(100);
    FrameLayout.LayoutParams progressLp =
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(2), Gravity.TOP);
    content.addView(progress, progressLp);
    progress.setVisibility(GONE);
    restoreTree();
    String last = prefs.getString("lastUrl", "");
    if (!last.isEmpty()) open(last);
    else openFlashHome();
  }

  /** Navigate to an HTTP(S) URL or search phrase. */
  public void open(String url) {
    if (destroyed) return;
    closeManualIme();
    releaseHeldBrowserKeys();
    String normalized = BrowserSafety.normalizeAddress(url);
    if (normalized == null) {
      message("网址错误", "仅支持 HTTP/HTTPS 地址或普通搜索词。");
      return;
    }
    if (isSwfUrl(normalized)) {
      openRemoteSwf(normalized);
      return;
    }
    showingLocalPage = showingSavedPage = false;
    flashKeyboardMode = false;
    hideInternalPage();
    pendingMovie = "";
    webView.loadUrl(normalized);
  }

  /** Display the browser/Flash landing page, embedded in this LCD panel. */
  public void openFlashHome() {
    if (destroyed) return;
    hideInternalPage();
    showingLocalPage = showingSavedPage = false;
    flashKeyboardMode = false;
    pendingMovie = "";
    String html =
        "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'><meta"
            + " charset='utf-8'><title>Nokia"
            + " 浏览器</title><style>body{margin:0;padding:14px;background:#071932;color:#eaf6ff;font:14px"
            + " sans-serif}h2{font-size:18px;margin:3px 0"
            + " 10px}p{line-height:1.5;color:#bdd5ec}button{font-size:14px;padding:9px"
            + " 12px;margin:4px;border:0;border-radius:4px;background:#8bd5bc;color:#00346e}a{color:#b9e9ff}small{color:#91abc7}</style><h2>Nokia"
            + " Ultra · 网页与 Flash</h2><p>网页通过机身内 WebView 打开。Flash 使用随应用打包的 Ruffle WebAssembly"
            + " 播放器。</p><button onclick=\"location.href='nokia-browser://local-flash'\">选择本地"
            + " SWF</button><button onclick=\"location.href='nokia-browser://local-files'\">浏览本地"
            + " HTML / SWF</button><p><a href='https://www.wikipedia.org'>打开"
            + " Wikipedia</a></p><small>SWF 兼容性取决于 Ruffle 支持的 ActionScript / Stage3D 功能。</small>";
    html +=
        "<p><small>"
            + (documentStartScriptsInstalled
                ? "Ruffle：已注册页面脚本前注入（含框架）。"
                : "当前系统 WebView 仅支持页面加载后注入；旧网页的早期 Flash 检测可能受限，请更新系统 WebView。")
            + "<br>输入法由“输入法”按钮手动开关；点击文本框不会自动弹出。</small></p>";
    webView.loadDataWithBaseURL(APP_ORIGIN + "/home", html, "text/html", "UTF-8", null);
    setAddress("内部主页");
    setTitle("浏览器");
  }

  /** Show the in-panel SAF tree browser, filtered to local SWF files. */
  public void openLocalFlash() {
    if (fileChooserCallback != null) cancelFileChooser();
    showLocalBrowser(true, null);
  }

  /** Show browser actions and saved pages inside this panel. */
  public void showMenu() {
    if (destroyed) return;
    if (fileChooserCallback != null) cancelFileChooser();
    showInternalPage(
        "浏览器菜单",
        new String[] {
          "输入网址 / 搜索",
          "前进",
          "后退",
          "刷新",
          "停止加载",
          "浏览器主页",
          "书签",
          "历史记录",
          "本地 HTML / SWF",
          "选择 SAF 文件夹",
          "桌面 / 手机版",
          "网页按键映射（" + BrowserKeyMapping.label(keyMappingProfile) + "）",
          fullscreenMode ? "退出 LCD 全屏" : "LCD 全屏",
          "打开手机输入法",
          "关闭手机输入法",
          "网页输入（LCD编辑器）",
          "重置网页缩放"
        },
        new Runnable[] {
          this::requestAddressText,
          this::goForward,
          this::goBack,
          this::reload,
          this::stopLoading,
          this::openFlashHome,
          () -> showSavedPages(true),
          () -> showSavedPages(false),
          () -> showLocalBrowser(false, null),
          this::requestTree,
          this::toggleUserAgent,
          this::showKeyMappingMenu,
          this::toggleFullscreenMode,
          this::openManualIme,
          this::closeManualIme,
          this::requestWebText,
          this::resetPageZoom
        });
  }

  /** Return true if this panel consumed back (overlay, video fullscreen, or WebView history). */
  public boolean onBackPressed() {
    if (destroyed) return false;
    if (manualImeOpen) {
      closeManualIme();
      return true;
    }
    if (customVideoView != null) {
      hideCustomView();
      return true;
    }
    if (hideInternalPage()) return true;
    if (fullscreenMode) {
      setFullscreenMode(false);
      return true;
    }
    if (webView != null && webView.canGoBack()) {
      webView.goBack();
      return true;
    }
    return false;
  }

  /** Toggle the browser's own LCD-only fullscreen mode; the physical handset remains visible. */
  public void toggleFullscreenMode() {
    setFullscreenMode(!fullscreenMode);
  }

  /** Enter or leave fullscreen using the entire LCD body and hiding BrowserPanel chrome. */
  public void setFullscreenMode(boolean fullscreen) {
    if (destroyed || fullscreenMode == fullscreen) return;
    closeManualIme();
    releaseHeldBrowserKeys();
    fullscreenMode = fullscreen;
    if (toolbar != null) toolbar.setVisibility(fullscreen ? GONE : VISIBLE);
    notifyFullscreenChanged();
    if (fullscreen) {
      hideSystemKeyboard();
      if (webView != null) webView.requestFocusFromTouch();
    }
  }

  public boolean isFullscreenMode() {
    return fullscreenMode;
  }

  private void notifyFullscreenChanged() {
    boolean now = fullscreenMode || customVideoView != null;
    if (fullscreenNotified == now) return;
    fullscreenNotified = now;
    if (host != null) host.onFullscreenChanged(now);
  }

  /** True when the active page is a game or an explicitly key-mapped page. */
  public boolean isGameKeyMode() {
    return !destroyed && (flashKeyboardMode || keyMappingProfile != BrowserKeyMapping.PROFILE_OFF);
  }

  /** Softkeys are routed to the game only in the opt-in full mapping profile and LCD fullscreen. */
  public boolean shouldMapSoftKeys() {
    return !destroyed
        && fullscreenMode
        && keyMappingProfile == BrowserKeyMapping.PROFILE_FULL
        && content.findViewWithTag("browser-panel-overlay") == null;
  }

  /** Send an explicit handset-key down/up pair using the selected mapping profile. */
  public boolean dispatchHandsetKey(String control, boolean down) {
    if (destroyed || webView == null || control == null) return false;
    int code = BrowserKeyMapping.codeForControl(control, keyMappingProfile);
    if (code < 0 && flashKeyboardMode)
      code = BrowserKeyMapping.codeForControl(control, BrowserKeyMapping.PROFILE_STANDARD);
    if (("SOFT_LEFT".equals(control) || "SOFT_RIGHT".equals(control)) && !shouldMapSoftKeys())
      return false;
    if (code < 0
        || customVideoView != null
        || address.hasFocus()
        || content.findViewWithTag("browser-panel-overlay") != null) return false;
    if (down) {
      heldBrowserKeys.add(code);
      if (heldBrowserKeys.size() == 1) webView.requestFocusFromTouch();
    } else if (!heldBrowserKeys.remove(code)) {
      return false;
    }
    KeyEvent event = new KeyEvent(down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, code);
    dispatchMappedKey(event, code);
    return true;
  }

  /** Forward eligible hardware KeyEvents while preserving their real ACTION_DOWN/ACTION_UP. */
  public boolean dispatchGameKey(KeyEvent event) {
    if (destroyed
        || webView == null
        || event == null
        || customVideoView != null
        || address.hasFocus()
        || content.findViewWithTag("browser-panel-overlay") != null) return false;
    int code =
        BrowserKeyMapping.codeForEvent(event.getKeyCode(), keyMappingProfile, flashKeyboardMode);
    if (code < 0) return false;
    if (event.getAction() == KeyEvent.ACTION_DOWN) heldBrowserKeys.add(code);
    else if (event.getAction() == KeyEvent.ACTION_UP) heldBrowserKeys.remove(code);
    dispatchMappedKey(event, code);
    return true;
  }

  private void dispatchMappedKey(KeyEvent source, int code) {
    if (webView == null) return;
    if (source.getAction() == KeyEvent.ACTION_DOWN && source.getRepeatCount() == 0) {
      webView.requestFocusFromTouch();
      webView.evaluateJavascript(
          "(function(){document.querySelectorAll('ruffle-player,ruffle-object,ruffle-embed').forEach(function(p){try{p.focus();var"
              + " c=p.shadowRoot&&p.shadowRoot.querySelector('canvas');if(c)c.focus()}catch(e){}})})()",
          null);
    }
    KeyEvent forwarded =
        source.getKeyCode() == code
            ? source
            : new KeyEvent(
                source.getDownTime(),
                source.getEventTime(),
                source.getAction(),
                code,
                source.getRepeatCount(),
                source.getMetaState(),
                source.getDeviceId(),
                source.getScanCode(),
                source.getFlags(),
                source.getSource());
    boolean consumed = webView.dispatchKeyEvent(forwarded);
    // Native WebView events preserve trusted keyboard behaviour and focused cross-origin frames.
    // Only fall back to the non-privileged frame bridge when WebView declined the event.
    String name = BrowserKeyMapping.keyNameForCode(code);
    if (!consumed && name != null) {
      webView.evaluateJavascript(
          "(function(){var f=window.__nokiaDispatchHandsetKey;if(f)f({key:"
              + JSONObject.quote(name)
              + ",action:"
              + JSONObject.quote(source.getAction() == KeyEvent.ACTION_UP ? "up" : "down")
              + ",repeat:"
              + (source.getRepeatCount() > 0)
              + "})})()",
          null);
    }
  }

  /** User-selectable browser key mapping (left/right softkeys are reserved by default). */
  public void showKeyMappingMenu() {
    String[] choices = {
      BrowserKeyMapping.label(BrowserKeyMapping.PROFILE_OFF),
      BrowserKeyMapping.label(BrowserKeyMapping.PROFILE_STANDARD),
      BrowserKeyMapping.label(BrowserKeyMapping.PROFILE_FULL),
      "取消"
    };
    Runnable[] actions = {
      () -> setKeyMappingProfile(BrowserKeyMapping.PROFILE_OFF),
      () -> setKeyMappingProfile(BrowserKeyMapping.PROFILE_STANDARD),
      () -> setKeyMappingProfile(BrowserKeyMapping.PROFILE_FULL),
      () -> {}
    };
    showInternalPage("网页按键映射", choices, actions);
  }

  public int getKeyMappingProfile() {
    return keyMappingProfile;
  }

  public void setKeyMappingProfile(int profile) {
    if (profile < BrowserKeyMapping.PROFILE_OFF || profile > BrowserKeyMapping.PROFILE_FULL) return;
    if (keyMappingProfile == profile) return;
    releaseHeldBrowserKeys();
    keyMappingProfile = profile;
    prefs.edit().putInt(PREF_KEY_MAPPING, profile).apply();
    message("网页按键", BrowserKeyMapping.label(profile));
  }

  private int readKeyMappingProfile() {
    int profile = prefs.getInt(PREF_KEY_MAPPING, BrowserKeyMapping.PROFILE_OFF);
    return profile >= BrowserKeyMapping.PROFILE_OFF && profile <= BrowserKeyMapping.PROFILE_FULL
        ? profile
        : BrowserKeyMapping.PROFILE_OFF;
  }

  private void releaseHeldBrowserKeys() {
    if (webView != null) {
      for (Integer code : new HashSet<>(heldBrowserKeys)) {
        dispatchMappedKey(new KeyEvent(KeyEvent.ACTION_UP, code), code);
      }
    }
    heldBrowserKeys.clear();
  }

  /** Convenience callback for Activity.onActivityResult after a SAF directory picker returns. */
  public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
    if (requestCode != REQUEST_OPEN_TREE) return false;
    if (data == null || data.getData() == null || resultCode != Activity.RESULT_OK) {
      cancelFileChooser();
      message("本地文件", "没有选择文件夹。");
      return true;
    }
    Uri uri = data.getData();
    try {
      int flags =
          data.getFlags()
              & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      if ((flags & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
        try {
          activity
              .getContentResolver()
              .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
        }
      }
      treeRoot = DocumentFile.fromTreeUri(activity, uri);
      if (treeRoot == null || !treeRoot.isDirectory()) throw new IOException("所选位置不是文件夹");
      prefs.edit().putString("treeUri", uri.toString()).apply();
      directoryStack.clear();
      directoryStack.add(treeRoot);
      showLocalBrowser(false, fileChooserCallback);
    } catch (Exception error) {
      treeRoot = null;
      message("无法读取文件夹", error.getMessage() == null ? "SAF 文件访问失败。" : error.getMessage());
    }
    return true;
  }

  public void onPause() {
    closeManualIme();
    releaseHeldBrowserKeys();
    if (webView != null) webView.onPause();
  }

  public void onResume() {
    if (webView != null) webView.onResume();
  }

  public void onDestroy() {
    destroy();
  }

  /** Stop asynchronous loads, return any pending file chooser, and release WebView resources. */
  public void destroy() {
    if (destroyed) return;
    closeManualIme();
    releaseHeldBrowserKeys();
    destroyed = true;
    cancelPendingJsDialog();
    hideCustomView();
    if (fileChooserCallback != null) {
      fileChooserCallback.onReceiveValue(null);
      fileChooserCallback = null;
    }
    if (webView != null) {
      webView.stopLoading();
      webView.onPause();
      webView.removeAllViews();
      webView.destroy();
      webView = null;
    }
    content.removeAllViews();
  }

  public WebView getWebView() {
    return webView;
  }

  public View getInputFocus() {
    View focused = findFocus();
    return focused == null ? lastControlFocus : focused;
  }

  private WebView createWebView() {
    WebView view =
        new WebView(uiContext) {
          @Override
          public boolean onCheckIsTextEditor() {
            return manualImeOpen && super.onCheckIsTextEditor();
          }

          @Override
          public android.view.inputmethod.InputConnection onCreateInputConnection(EditorInfo info) {
            return manualImeOpen ? super.onCreateInputConnection(info) : null;
          }

          @Override
          protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            // Chromium may take DIP scale from the physical Display even when Context is 160 dpi.
            // Render at that density, then map one CSS pixel back to one LCD logical pixel.
            super.onMeasure(
                rendererMeasureSpec(widthMeasureSpec), rendererMeasureSpec(heightMeasureSpec));
          }
        };
    view.setPivotX(0f);
    view.setPivotY(0f);
    view.setScaleX(1f / rendererDensity);
    view.setScaleY(1f / rendererDensity);
    view.setBackgroundColor(Color.WHITE);
    view.setFocusable(true);
    view.setFocusableInTouchMode(true);
    view.setOnFocusChangeListener(
        (target, focused) -> {
          if (focused) lastImeTarget = target;
        });
    WebSettings settings = view.getSettings();
    // Native chrome uses density 160; WebView's physical renderer density is compensated above.
    // Shell remains the only LCD-to-phone scale. Auto overview fits legacy/desktop pages while
    // authored mobile viewports keep their intended CSS width, without a fixed 100% crop.
    settings.setUseWideViewPort(true);
    settings.setLoadWithOverviewMode(true);
    settings.setTextZoom(100);
    settings.setSupportZoom(true);
    settings.setBuiltInZoomControls(true); // Enables WebView's real two-finger pinch recognizer.
    settings.setDisplayZoomControls(false); // Never show floating +/- zoom buttons over the LCD.
    view.setInitialScale(
        0); // Let viewport + overview choose the initial scale; no fixed 100% crop.
    settings.setJavaScriptEnabled(true);
    settings.setDomStorageEnabled(true);
    settings.setDatabaseEnabled(true);
    settings.setAllowFileAccess(false);
    settings.setAllowContentAccess(true);
    settings.setAllowFileAccessFromFileURLs(false);
    settings.setAllowUniversalAccessFromFileURLs(false);
    settings.setSupportMultipleWindows(false);
    settings.setJavaScriptCanOpenWindowsAutomatically(false);
    settings.setLoadsImagesAutomatically(true);
    settings.setMediaPlaybackRequiresUserGesture(false);
    String nativeUa = settings.getUserAgentString();
    if (mobileUa.isEmpty()) mobileUa = nativeUa;
    settings.setUserAgentString(desktopMode ? DESKTOP_UA : mobileUa);
    if (Build.VERSION.SDK_INT >= 21)
      settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
    if (Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
    CookieManager.getInstance().setAcceptCookie(true);
    if (Build.VERSION.SDK_INT >= 21)
      CookieManager.getInstance().setAcceptThirdPartyCookies(view, true);

    view.setWebViewClient(
        new WebViewClient() {
          @Override
          public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
            if (!request.isForMainFrame()) return false;
            return routeTopLevelUrl(request.getUrl().toString());
          }

          @Override
          public boolean shouldOverrideUrlLoading(WebView v, String url) {
            return routeTopLevelUrl(url);
          }

          @Override
          public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
            return interceptLocalResource(request.getUrl());
          }

          @Override
          public WebResourceResponse shouldInterceptRequest(WebView v, String url) {
            return interceptLocalResource(Uri.parse(url));
          }

          @Override
          public void onPageStarted(WebView v, String url, android.graphics.Bitmap favicon) {
            closeManualIme();
            releaseHeldBrowserKeys();
            pageGeneration++;
            defaultPageScale = 0f;
            if (pendingJsDialogCancel != null) hideInternalPage();
            historyRecorded = false;
            progress.setVisibility(VISIBLE);
            progress.setProgress(5);
            setAddress(url);
            if (host != null) host.onNavigationChanged(url);
          }

          @Override
          public void onScaleChanged(WebView v, float oldScale, float newScale) {
            if (newScale > 0f) pageScale = newScale;
          }

          @Override
          public void onPageCommitVisible(WebView v, String url) {
            configureWebPage(v);
            injectRufflePolyfill(v, url);
            defaultPageScale = pageScale;
          }

          @Override
          public void onPageFinished(WebView v, String url) {
            if (defaultPageScale <= 0f) defaultPageScale = pageScale;
            configureWebPage(v);
            progress.setProgress(100);
            progress.setVisibility(GONE);
            if (!historyRecorded && isWebUrl(url)) {
              recordHistory(url, v.getTitle());
              historyRecorded = true;
            }
            injectRufflePolyfill(v, url);
            if (!TextUtils.isEmpty(v.getTitle())) setTitle(v.getTitle());
            setAddress(url);
          }

          @Override
          public void onReceivedError(
              WebView v, WebResourceRequest request, WebResourceError error) {
            if (Build.VERSION.SDK_INT >= 23 && request.isForMainFrame()) {
              int code = error.getErrorCode();
              if (code != ERROR_HOST_LOOKUP
                  && code != ERROR_CONNECT
                  && code != ERROR_TIMEOUT
                  && code != ERROR_FAILED_SSL_HANDSHAKE
                  && code != ERROR_IO) return;
              progress.setVisibility(GONE);
              message(
                  "网页加载失败",
                  error.getDescription() == null
                      ? "连接失败，可重试或取消。"
                      : error.getDescription().toString());
            }
          }
        });
    view.setWebChromeClient(
        new WebChromeClient() {
          @Override
          public void onProgressChanged(WebView v, int value) {
            progress.setProgress(value);
            progress.setVisibility(value >= 100 ? GONE : VISIBLE);
            setTitle(value < 100 ? "浏览器 " + value + "%" : v.getTitle());
          }

          @Override
          public void onReceivedTitle(WebView v, String title) {
            setTitle(title);
          }

          @Override
          public boolean onJsAlert(WebView v, String url, String message, JsResult result) {
            showConfirm(
                "网页提示",
                message,
                new String[] {"确定"},
                new Runnable[] {result::confirm},
                result::cancel);
            return true;
          }

          @Override
          public boolean onJsConfirm(WebView v, String url, String message, JsResult result) {
            showConfirm(
                "网页确认",
                message,
                new String[] {"确定", "取消"},
                new Runnable[] {result::confirm, result::cancel},
                result::cancel);
            return true;
          }

          @Override
          public boolean onJsPrompt(
              WebView v, String url, String message, String defaultValue, JsPromptResult result) {
            requestText("网页输入", defaultValue, value -> result.confirm(value), result::cancel);
            return true;
          }

          @Override
          public boolean onShowFileChooser(
              WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileChooserCallback != null) fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = callback;
            showLocalBrowser(false, callback);
            return true;
          }

          @Override
          public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customVideoView != null) {
              callback.onCustomViewHidden();
              return;
            }
            customVideoView = view;
            customVideoCallback = callback;
            toolbar.setVisibility(GONE);
            progress.setVisibility(GONE);
            closeManualIme();
            releaseHeldBrowserKeys();
            notifyFullscreenChanged();
            view.setBackgroundColor(Color.BLACK);
            fullScreenLayer = new FrameLayout(uiContext);
            fullScreenLayer.setBackgroundColor(Color.BLACK);
            fullScreenLayer.addView(
                view,
                new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            content.addView(
                fullScreenLayer,
                new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
          }

          @Override
          public void onHideCustomView() {
            hideCustomView();
          }

          @Override
          public boolean onCreateWindow(
              WebView v, boolean dialog, boolean userGesture, android.os.Message resultMsg) {
            return false;
          }
        });
    installDocumentStartScripts(view);
    return view;
  }

  private String readBrowserAsset(String file) throws IOException {
    try (InputStream input = activity.getAssets().open("browser/" + file);
        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      byte[] bytes = new byte[4096];
      int count;
      while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
      return output.toString("UTF-8");
    }
  }

  private void installDocumentStartScripts(WebView view) {
    try {
      rufflePolyfillScript = readBrowserAsset("ruffle-polyfill.js");
      handsetKeyScript = readBrowserAsset("handset-keys.js");
      if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        // The wildcard intentionally covers embedded cross-origin games as well as the top page.
        // Both scripts are page-only; no Android JavascriptInterface is exposed to any origin.
        WebViewCompat.addDocumentStartJavaScript(
            view, rufflePolyfillScript + "\n;" + handsetKeyScript, Collections.singleton("*"));
        documentStartScriptsInstalled = true;
      }
    } catch (IOException | RuntimeException unavailable) {
      documentStartScriptsInstalled = false;
    }
  }

  private boolean routeTopLevelUrl(String raw) {
    if (raw == null) return true;
    Uri uri = Uri.parse(raw);
    if (APP_HOST.equalsIgnoreCase(uri.getHost())) {
      String path = uri.getPath() == null ? "" : uri.getPath();
      if (path.equals("/local-flash")) {
        openLocalFlash();
        return true;
      }
      if (path.equals("/local-files")) {
        showLocalBrowser(false, null);
        return true;
      }
      if (path.equals("/home")) {
        openFlashHome();
        return true;
      }
      if (path.startsWith("/assets/browser/") || path.startsWith("/local/")) return false;
    }
    String scheme = uri.getScheme();
    if ("nokia-browser".equalsIgnoreCase(scheme)) {
      if ("local-flash".equals(uri.getHost())) openLocalFlash();
      else if ("local-files".equals(uri.getHost())) showLocalBrowser(false, null);
      else openFlashHome();
      return true;
    }
    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
      message("不支持的链接", "此浏览器只在机身内打开 HTTP / HTTPS 页面。");
      return true;
    }
    if (isSwfUrl(raw)) {
      openRemoteSwf(raw);
      return true;
    }
    return false;
  }

  private WebResourceResponse interceptLocalResource(Uri uri) {
    if (uri == null
        || !APP_HOST.equalsIgnoreCase(uri.getHost())
        || !"https".equalsIgnoreCase(uri.getScheme())) return null;
    String path = uri.getEncodedPath() == null ? "" : uri.getEncodedPath();
    try {
      if (path.startsWith(RUFFLE_DIR)) {
        String filename = path.substring(RUFFLE_DIR.length());
        if (filename.contains("/") || filename.contains(".."))
          return errorResponse(403, "Forbidden");
        String mime = filename.endsWith(".wasm") ? "application/wasm" : "application/javascript";
        InputStream stream = activity.getAssets().open("browser/" + filename);
        return new WebResourceResponse(mime, "UTF-8", 200, "OK", ruffleHeaders(), stream);
      }
      if (path.startsWith("/local/")) {
        String relative = BrowserSafety.safeLocalPath(path.substring("/local/".length()));
        if (relative == null || relative.isEmpty()) return errorResponse(403, "Forbidden");
        DocumentFile file = findLocal(relative);
        if (file == null || !file.isFile()) return errorResponse(404, "Not Found");
        InputStream stream = activity.getContentResolver().openInputStream(file.getUri());
        if (stream == null) return errorResponse(404, "Not Found");
        return new WebResourceResponse(
            mimeFor(file.getName(), file.getType()),
            null,
            200,
            "OK",
            Collections.singletonMap("Cache-Control", "no-store"),
            stream);
      }
    } catch (IOException | SecurityException error) {
      return errorResponse(404, "Unavailable");
    }
    return null;
  }

  private static java.util.Map<String, String> ruffleHeaders() {
    java.util.HashMap<String, String> headers = new java.util.HashMap<>();
    headers.put("Access-Control-Allow-Origin", "*");
    headers.put("Cache-Control", "public, max-age=31536000, immutable");
    headers.put("X-Content-Type-Options", "nosniff");
    return headers;
  }

  private static WebResourceResponse errorResponse(int status, String reason) {
    return new WebResourceResponse(
        "text/plain",
        "UTF-8",
        status,
        reason,
        Collections.singletonMap("Cache-Control", "no-store"),
        new ByteArrayInputStream(new byte[0]));
  }

  private void injectRufflePolyfill(WebView view, String url) {
    if (!isWebUrl(url)
        || (isInternalUrl(url) && !isLocalHtmlUrl(url))
        || isBuiltInPlayerUrl(url)
        || isSwfUrl(url)) return;
    // The document-start hook is authoritative on supported WebView builds. Commit/finished
    // are idempotent retries and the documented fallback for older engines; they cannot restore
    // plugin detection already performed by an earlier page script.
    try {
      if (rufflePolyfillScript == null)
        rufflePolyfillScript = readBrowserAsset("ruffle-polyfill.js");
      if (handsetKeyScript == null) handsetKeyScript = readBrowserAsset("handset-keys.js");
      view.evaluateJavascript(rufflePolyfillScript + "\n;" + handsetKeyScript, null);
    } catch (IOException ignored) {
    }
  }

  private void openRemoteSwf(String url) {
    if (destroyed) return;
    hideInternalPage();
    showingLocalPage = showingSavedPage = false;
    pendingMovie = url;
    flashKeyboardMode = true;
    String base;
    try {
      Uri movie = Uri.parse(url);
      base = movie.getScheme() + "://" + movie.getAuthority() + "/";
    } catch (Exception ignored) {
      base = url;
    }
    String html = playerHtml(url);
    webView.loadDataWithBaseURL(base, html, "text/html", "UTF-8", url);
    setAddress(url);
    setTitle("Flash · " + lastSegment(url));
  }

  private String playerHtml(String movieUrl) {
    return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport'"
               + " content='width=device-width,initial-scale=1'>"
               + "<style>html,body{width:100%;height:100%;margin:0;background:#000;overflow:hidden}"
               + "object{display:block;width:100vw;height:100vh}ruffle-player{width:100vw;height:100vh}</style>"
               + "<script>window.RufflePlayer={config:{publicPath:'"
        + APP_ORIGIN
        + RUFFLE_DIR
        + "',autoplay:'on',splashScreen:false,allowFullscreen:true,letterbox:'on',logLevel:'warn'}};</script><script"
        + " src='"
        + APP_ORIGIN
        + RUFFLE_DIR
        + "ruffle.js'></script></head><body>"
        + "<object data='"
        + TextUtils.htmlEncode(movieUrl)
        + "' type='application/x-shockwave-flash' width='100%' height='100%'><param"
        + " name='allowScriptAccess' value='sameDomain'><param name='allowFullScreen'"
        + " value='true'></object></body></html>";
  }

  private void openLocalMovie(DocumentFile file) {
    if (file == null || treeRoot == null) return;
    String relative = relativePath(file);
    if (relative == null) {
      message("Flash", "无法解析 SAF 文件路径。");
      return;
    }
    pendingMovie = localUrl(relative);
    flashKeyboardMode = true;
    showingLocalPage = showingSavedPage = false;
    hideInternalPage();
    String html = playerHtml(pendingMovie);
    webView.loadDataWithBaseURL(
        APP_ORIGIN + "/local-player/", html, "text/html", "UTF-8", pendingMovie);
    setAddress("本地 Flash · " + file.getName());
    setTitle("Flash · " + file.getName());
  }

  private String localUrl(String relative) {
    StringBuilder encoded = new StringBuilder(APP_ORIGIN).append("/local/");
    String[] parts = relative.split("/");
    for (int i = 0; i < parts.length; i++) {
      if (i > 0) encoded.append('/');
      encoded.append(Uri.encode(parts[i]));
    }
    return encoded.toString();
  }

  private void openLocalHtml(DocumentFile file) {
    if (file == null) return;
    String relative = relativePath(file);
    if (relative == null) {
      message("本地网页", "无法解析 SAF 文件路径。");
      return;
    }
    showingLocalPage = showingSavedPage = false;
    flashKeyboardMode = false;
    hideInternalPage();
    String url = localUrl(relative);
    webView.loadUrl(url);
    setAddress("本地 · " + file.getName());
  }

  private void showLocalBrowser(boolean swfOnly, ValueCallback<Uri[]> callback) {
    if (destroyed) return;
    hideCustomView();
    closeManualIme();
    releaseHeldBrowserKeys();
    rememberFocusBeforeInternalPage();
    cancelPendingJsDialog();
    if (callback != null) fileChooserCallback = callback;
    if (treeRoot == null || !treeRoot.isDirectory()) {
      showInternalPage(
          "本地文件",
          new String[] {"选择 SAF 文件夹", "取消"},
          new Runnable[] {this::requestTree, this::cancelFileChooser},
          false);
      message("首次使用", "请通过 SAF 授权一个包含 HTML / SWF 的文件夹；之后可在 LCD 内选择文件。");
      return;
    }
    if (directoryStack.isEmpty()) directoryStack.add(treeRoot);
    showingLocalPage = true;
    showingSavedPage = false;
    FrameLayout page = new FrameLayout(uiContext);
    page.setTag("browser-panel-overlay");
    LinearLayout box = new LinearLayout(uiContext);
    box.setOrientation(VERTICAL);
    box.setBackgroundColor(0xfff2f7fc);
    page.addView(
        box, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    LinearLayout head = new LinearLayout(uiContext);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setPadding(dp(5), 0, dp(5), 0);
    head.setBackgroundColor(PALE);
    box.addView(head, new LayoutParams(LayoutParams.MATCH_PARENT, dp(34)));
    addButton(head, "‹", 0.6f, this::localParent);
    TextView caption = label("本地文件 · SAF", 13, INK);
    head.addView(caption, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
    addButton(head, "文件夹", 1f, this::requestTree);
    addButton(head, "关闭", 0.8f, this::hideInternalPage);
    ScrollView scroller = new ScrollView(uiContext);
    box.addView(scroller, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    LinearLayout list = new LinearLayout(uiContext);
    list.setOrientation(VERTICAL);
    scroller.addView(list);
    DocumentFile current = directoryStack.get(directoryStack.size() - 1);
    DocumentFile[] children = current.listFiles();
    ArrayList<DocumentFile> sorted = new ArrayList<>();
    if (children != null) Collections.addAll(sorted, children);
    Collections.sort(
        sorted,
        (a, b) -> {
          int directoryOrder = Boolean.compare(!a.isDirectory(), !b.isDirectory());
          return directoryOrder != 0
              ? directoryOrder
              : String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName()));
        });
    int shown = 0;
    TextView firstRow = null;
    for (DocumentFile child : sorted) {
      String name = child.getName();
      if (name == null || name.startsWith(".")) continue;
      boolean isHtml = hasExtension(name, ".html") || hasExtension(name, ".htm");
      boolean isSwf =
          hasExtension(name, ".swf")
              || "application/x-shockwave-flash".equalsIgnoreCase(child.getType());
      if (!child.isDirectory()
          && (swfOnly ? !isSwf : !(isHtml || isSwf || fileChooserCallback != null))) continue;
      if (++shown > 350) break;
      String icon = child.isDirectory() ? "📁 " : isSwf ? "▶ " : "▤ ";
      TextView row = label(icon + name, 13, Color.BLACK);
      row.setPadding(dp(8), dp(5), dp(5), dp(5));
      prepareNavigationRow(row, shown % 2 == 0 ? Color.WHITE : 0xffedf3f8);
      if (firstRow == null) firstRow = row;
      list.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(32)));
      row.setOnClickListener(
          v -> {
            notifyUserOperation();
            if (child.isDirectory()) {
              directoryStack.add(child);
              showLocalBrowser(swfOnly, fileChooserCallback);
            } else chooseLocalDocument(child);
          });
    }
    if (shown == 0) {
      TextView empty = label("当前文件夹没有可显示的 HTML / SWF。", 13, INK);
      empty.setPadding(dp(10), dp(12), dp(10), dp(10));
      list.addView(empty);
    }
    content.removeAllViews();
    content.addView(
        page, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    if (progress.getParent() == null) content.addView(progress);
    if (firstRow != null) {
      selectNavigationControl(firstRow);
      firstRow.requestFocusFromTouch();
    }
  }

  private void chooseLocalDocument(DocumentFile file) {
    ValueCallback<Uri[]> callback = fileChooserCallback;
    if (callback != null) {
      fileChooserCallback = null;
      callback.onReceiveValue(new Uri[] {file.getUri()});
      hideInternalPage();
      return;
    }
    String name = file.getName() == null ? "" : file.getName();
    if (hasExtension(name, ".swf")
        || "application/x-shockwave-flash".equalsIgnoreCase(file.getType())) openLocalMovie(file);
    else if (hasExtension(name, ".html") || hasExtension(name, ".htm")) openLocalHtml(file);
    else message("本地文件", "请选择 HTML 或 SWF 文件。");
  }

  private void requestTree() {
    try {
      Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
      intent.addFlags(
          Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
      if (Build.VERSION.SDK_INT >= 26 && treeRoot != null)
        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, treeRoot.getUri());
      activity.startActivityForResult(intent, REQUEST_OPEN_TREE);
    } catch (Exception error) {
      message("SAF 不可用", "无法打开系统文件夹授权器。");
    }
  }

  private void restoreTree() {
    String value = prefs.getString("treeUri", "");
    if (value.isEmpty()) return;
    try {
      Uri uri = Uri.parse(value);
      treeRoot = DocumentFile.fromTreeUri(activity, uri);
      if (treeRoot != null && treeRoot.isDirectory()) directoryStack.add(treeRoot);
      else treeRoot = null;
    } catch (Exception ignored) {
      treeRoot = null;
    }
  }

  private void localParent() {
    if (directoryStack.size() > 1) directoryStack.remove(directoryStack.size() - 1);
    else {
      hideInternalPage();
      return;
    }
    showLocalBrowser(false, fileChooserCallback);
  }

  private String relativePath(DocumentFile document) {
    if (treeRoot == null || document == null || directoryStack.isEmpty()) return null;
    StringBuilder relative = new StringBuilder();
    for (int i = 1; i <= directoryStack.size(); i++) {
      String name = (i == directoryStack.size() ? document : directoryStack.get(i)).getName();
      if (name == null
          || name.isEmpty()
          || name.contains("/")
          || name.contains("\\")
          || name.equals(".")
          || name.equals("..")) return null;
      if (relative.length() > 0) relative.append('/');
      relative.append(name);
    }
    return relative.toString();
  }

  /** The interceptor has already decoded and checked this relative path exactly once. */
  private DocumentFile findLocal(String relative) {
    if (treeRoot == null || relative == null || relative.isEmpty()) return null;
    DocumentFile current = treeRoot;
    for (String segment : relative.split("/", -1)) {
      if (segment.isEmpty()
          || segment.equals(".")
          || segment.equals("..")
          || segment.contains("\\")) return null;
      current = current.findFile(segment);
      if (current == null) return null;
    }
    return current;
  }

  private void showSavedPages(boolean bookmarks) {
    JSONArray entries = readArray(bookmarks ? "bookmarks" : "history");
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> actions = new ArrayList<>();
    for (int i = entries.length() - 1; i >= 0; i--) {
      JSONObject item = entries.optJSONObject(i);
      if (item == null) continue;
      String url = item.optString("url", "");
      if (url.isEmpty()) continue;
      String title = item.optString("title", url);
      labels.add(title + "\n" + url);
      actions.add(
          () -> {
            hideInternalPage();
            open(url);
          });
    }
    labels.add(bookmarks ? "添加当前页到书签" : "清除历史记录");
    actions.add(
        bookmarks
            ? this::bookmarkCurrent
            : () -> {
              prefs.edit().remove("history").apply();
              showSavedPages(false);
            });
    labels.add("关闭");
    actions.add(this::hideInternalPage);
    showInternalPage(
        bookmarks ? "书签" : "历史记录", labels.toArray(new String[0]), actions.toArray(new Runnable[0]));
    showingSavedPage = true;
  }

  private void showMenuPageForAction(String title, String[] entries, Runnable[] actions) {
    showInternalPage(title, entries, actions);
  }

  private void showInternalPage(String title, String[] entries, Runnable[] actions) {
    showInternalPage(title, entries, actions, true);
  }

  private void showInternalPage(
      String title, String[] entries, Runnable[] actions, boolean closeOnSelect) {
    showInternalPage(title, "", entries, actions, closeOnSelect);
  }

  private void showInternalPage(
      String title, String message, String[] entries, Runnable[] actions, boolean closeOnSelect) {
    hideCustomView();
    closeManualIme();
    releaseHeldBrowserKeys();
    rememberFocusBeforeInternalPage();
    if (content.findViewWithTag("browser-panel-overlay") != null && pendingJsDialogCancel != null)
      cancelPendingJsDialog();
    FrameLayout overlay = new FrameLayout(uiContext);
    overlay.setTag("browser-panel-overlay");
    overlay.setBackgroundColor(0xdd001132);
    LinearLayout box = new LinearLayout(uiContext);
    box.setOrientation(VERTICAL);
    box.setBackgroundColor(0xfff4f8fc);
    overlay.addView(
        box, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    TextView heading = label(title, 16, Color.WHITE);
    heading.setPadding(dp(8), 0, dp(8), 0);
    heading.setBackgroundColor(BLUE);
    box.addView(heading, new LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));
    if (message != null && !message.isEmpty()) {
      ScrollView messageScroll = new ScrollView(uiContext);
      TextView text = label(message, 13, INK);
      text.setGravity(Gravity.TOP);
      text.setPadding(dp(9), dp(7), dp(9), dp(7));
      messageScroll.addView(text);
      box.addView(
          messageScroll,
          new LayoutParams(
              LayoutParams.MATCH_PARENT, Math.min(140, 34 + (message.length() / 24) * 18)));
    }
    ScrollView scroller = new ScrollView(uiContext);
    box.addView(scroller, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    LinearLayout rows = new LinearLayout(uiContext);
    rows.setOrientation(VERTICAL);
    scroller.addView(rows);
    TextView firstRow = null;
    for (int i = 0; i < entries.length; i++) {
      final Runnable action = actions[i];
      TextView row = label(entries[i], 13, INK);
      row.setPadding(dp(9), dp(5), dp(8), dp(5));
      prepareNavigationRow(row, i % 2 == 0 ? Color.WHITE : 0xffedf3f8);
      rows.addView(
          row,
          new LayoutParams(LayoutParams.MATCH_PARENT, entries[i].contains("\n") ? dp(54) : dp(35)));
      row.setOnClickListener(
          v -> {
            notifyUserOperation();
            if (closeOnSelect) hideInternalPage();
            action.run();
          });
      if (firstRow == null) firstRow = row;
    }
    content.removeAllViews();
    content.addView(
        overlay,
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    if (firstRow != null) {
      selectNavigationControl(firstRow);
      firstRow.requestFocusFromTouch();
    }
  }

  private boolean hideInternalPage() {
    View overlay = content.findViewWithTag("browser-panel-overlay");
    if (overlay == null) return false;
    closeManualIme();
    if (fileChooserCallback != null) {
      fileChooserCallback.onReceiveValue(null);
      fileChooserCallback = null;
    }
    cancelPendingJsDialog();
    content.removeView(overlay);
    if (webView != null && webView.getParent() == null)
      content.addView(
          webView,
          0,
          new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    if (progress.getParent() == null) content.addView(progress);
    showingLocalPage = showingSavedPage = false;
    View restore = focusBeforeInternalPage;
    focusBeforeInternalPage = null;
    if (restore == null || !restore.isAttachedToWindow() || !restore.isShown()) restore = webView;
    if (restore != null) {
      lastControlFocus = restore;
      restore.requestFocusFromTouch();
    }
    return true;
  }

  private void showConfirm(
      String title, String text, String[] buttons, Runnable[] actions, Runnable cancel) {
    cancelPendingJsDialog();
    Runnable[] wrapped = new Runnable[actions.length];
    for (int i = 0; i < actions.length; i++) {
      final Runnable action = actions[i];
      wrapped[i] =
          () -> {
            pendingJsDialogCancel = null;
            hideInternalPage();
            action.run();
          };
    }
    showInternalPage(title, text, buttons, wrapped, false);
    pendingJsDialogCancel = cancel;
  }

  private void cancelPendingJsDialog() {
    Runnable cancel = pendingJsDialogCancel;
    pendingJsDialogCancel = null;
    if (cancel != null) cancel.run();
  }

  private void rememberFocusBeforeInternalPage() {
    if (content.findViewWithTag("browser-panel-overlay") == null) {
      View focused = findFocus();
      focusBeforeInternalPage = focused != null ? focused : lastControlFocus;
    }
  }

  private void requestAddressText() {
    if (destroyed) return;
    hideInternalPage();
    address.setFocusableInTouchMode(true);
    address.requestFocusFromTouch();
    address.setSelection(0, address.length());
    lastImeTarget = address;
  }

  public void openManualIme() {
    if (destroyed) return;
    View target = manualImeTarget();
    showManualIme(target);
  }

  public void toggleManualIme() {
    if (manualImeOpen) closeManualIme();
    else openManualIme();
  }

  private View manualImeTarget() {
    View focused = findFocus();
    if (focused instanceof EditText && focused.isShown()) return focused;
    if (webView != null && webView.hasFocus()) return webView;
    if (lastImeTarget != null && lastImeTarget.isShown()) return lastImeTarget;
    if (address.hasFocus()) return address;
    return webView;
  }

  /** Open the Android IME only in response to an explicit browser control. */
  private void showManualIme(View target) {
    if (destroyed || target == null) return;
    manualImeOpen = true;
    pendingImeTarget = target;
    target.requestFocus();
    if (host != null) host.onManualImeChanged(true);
    showSystemKeyboard(target);
  }

  public void closeManualIme() {
    manualImeOpen = false;
    hideSystemKeyboard();
    if (host != null) host.onManualImeChanged(false);
  }

  private int rendererMeasureSpec(int spec) {
    return MeasureSpec.makeMeasureSpec(
        ViewportSizing.renderSize(MeasureSpec.getSize(spec), rendererDensity),
        MeasureSpec.getMode(spec));
  }

  private void configureWebPage(WebView view) {
    final int generation = pageGeneration;
    view.evaluateJavascript(
        "(function(){"
            + WEB_INPUT_HELPERS
            + WEB_ZOOM_SCRIPT
            + "return window.devicePixelRatio||1;})()",
        result -> {
          if (destroyed || generation != pageGeneration) return;
          try {
            float density = Float.parseFloat(result);
            if (Float.isNaN(density) || Float.isInfinite(density) || density < 0.5f || density > 6f)
              return;
            if (Math.abs(rendererDensity - density) > 0.01f) {
              rendererDensity = density;
              view.setScaleX(1f / density);
              view.setScaleY(1f / density);
              view.requestLayout();
            }
          } catch (NumberFormatException ignored) {
          }
        });
  }

  private void requestWebText() {
    if (destroyed || webView == null) return;
    final int generation = pageGeneration;
    webView.evaluateJavascript(
        WEB_INPUT_LIST_SCRIPT,
        result -> {
          if (destroyed || generation != pageGeneration) return;
          try {
            JSONObject fields = new JSONObject(result);
            JSONArray items = fields.getJSONArray("items");
            if (items.length() == 0) {
              message("网页输入", "当前页面没有可编辑的文本框。请先点网页输入框，再手动选择“输入法”；跨域框架也需先点选输入框。");
              return;
            }
            int token = fields.getInt("token");
            int selected = fields.optInt("selected", -1);
            if (selected >= 0 && selected < items.length()) {
              editWebField(selected, token, generation);
              return;
            }
            String[] labels = new String[items.length() + 1];
            Runnable[] actions = new Runnable[labels.length];
            for (int i = 0; i < items.length(); i++) {
              final int index = i;
              labels[i] = items.optString(i, "输入框 " + (i + 1));
              actions[i] = () -> editWebField(index, token, generation);
            }
            labels[items.length()] = "取消";
            actions[items.length()] = () -> {};
            showInternalPage("选择网页输入框", labels, actions);
          } catch (JSONException invalid) {
            message("网页输入", "无法读取此网页的输入框，请先点击网页输入框，再手动选择“输入法”。");
          }
        });
  }

  private void editWebField(int index, int token, int generation) {
    if (destroyed || webView == null || generation != pageGeneration) return;
    webView.evaluateJavascript(
        WEB_INPUT_EDIT_SCRIPT + "(" + index + "," + token + ")",
        result -> {
          if (destroyed || generation != pageGeneration) return;
          try {
            JSONObject field = new JSONObject(result);
            boolean multiline = field.optBoolean("multiline", false);
            requestText(
                "网页输入 · 手机输入法",
                field.optString("value", ""),
                webFieldInputType(field.optString("type", "text"), multiline),
                multiline,
                value -> {
                  if (destroyed || generation != pageGeneration) return;
                  webView.evaluateJavascript(
                      WEB_INPUT_APPLY_SCRIPT + "(" + JSONObject.quote(value) + "," + token + ")",
                      applied -> {
                        if (!destroyed && generation == pageGeneration && !"true".equals(applied))
                          message("网页输入", "输入框已变化，请重新选择后输入。");
                      });
                },
                () -> {});
          } catch (JSONException invalid) {
            message("网页输入", "输入框已变化，请重新选择后输入。");
          }
        });
  }

  private static int webFieldInputType(String type, boolean multiline) {
    if (multiline) return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
    if ("password".equals(type))
      return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    if ("email".equals(type))
      return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
    if ("url".equals(type)) return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
    if ("tel".equals(type)) return InputType.TYPE_CLASS_PHONE;
    if ("number".equals(type))
      return InputType.TYPE_CLASS_NUMBER
          | InputType.TYPE_NUMBER_FLAG_DECIMAL
          | InputType.TYPE_NUMBER_FLAG_SIGNED;
    return InputType.TYPE_CLASS_TEXT;
  }

  private void requestText(String title, String initial, TextCallback callback) {
    requestText(title, initial, callback, () -> {});
  }

  private void requestText(String title, String initial, TextCallback callback, Runnable cancel) {
    requestText(title, initial, InputType.TYPE_CLASS_TEXT, false, callback, cancel);
  }

  private void requestText(
      String title,
      String initial,
      int inputType,
      boolean multiline,
      TextCallback callback,
      Runnable cancel) {
    if (destroyed) {
      cancel.run();
      return;
    }
    hideInternalPage();
    cancelPendingJsDialog();
    final boolean[] active = {true};
    Runnable cancelOnce =
        () -> {
          if (active[0]) {
            active[0] = false;
            cancel.run();
          }
        };
    TextCallback resultOnce =
        value -> {
          if (!active[0]) return;
          active[0] = false;
          pendingJsDialogCancel = null;
          if (value == null) cancel.run();
          else callback.onText(value);
        };
    pendingJsDialogCancel = cancelOnce;
    EditText input = new EditText(uiContext);
    input.setSoundEffectsEnabled(false);
    input.setInputType(inputType);
    input.setSingleLine(!multiline);
    input.setFocusableInTouchMode(true);
    input.setShowSoftInputOnFocus(false);
    input.setOnFocusChangeListener(
        (view, focused) -> {
          if (focused) lastImeTarget = view;
        });
    input.setImeOptions(
        (multiline ? EditorInfo.IME_ACTION_NONE : EditorInfo.IME_ACTION_DONE)
            | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_FLAG_NO_FULLSCREEN);
    input.setText(initial == null ? "" : initial);
    showInputPage(title, input, resultOnce, multiline);
  }

  private void showInputPage(
      String title, EditText input, TextCallback callback, boolean multiline) {
    closeManualIme();
    rememberFocusBeforeInternalPage();
    FrameLayout overlay = new FrameLayout(uiContext);
    overlay.setTag("browser-panel-overlay");
    overlay.setBackgroundColor(0xdd001132);
    LinearLayout box = new LinearLayout(uiContext);
    box.setOrientation(VERTICAL);
    box.setPadding(dp(8), dp(8), dp(8), dp(8));
    box.setBackgroundColor(0xfff4f8fc);
    overlay.addView(
        box,
        new FrameLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    TextView heading = label(title, 15, INK);
    box.addView(heading, new LayoutParams(LayoutParams.MATCH_PARENT, dp(30)));
    input.setTextColor(Color.BLACK);
    input.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14);
    box.addView(input, new LayoutParams(LayoutParams.MATCH_PARENT, dp(multiline ? 88 : 42)));
    Runnable confirm =
        () -> {
          String value = input.getText().toString();
          pendingJsDialogCancel = null;
          hideInternalPage();
          callback.onText(value);
        };
    input.setOnEditorActionListener(
        (v, actionId, event) -> {
          if (!multiline
              && (actionId == EditorInfo.IME_ACTION_DONE
                  || (event != null
                      && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                      && event.getAction() == KeyEvent.ACTION_DOWN))) {
            notifyUserOperation();
            confirm.run();
            return true;
          }
          return false;
        });
    LinearLayout imeRow = new LinearLayout(uiContext);
    box.addView(imeRow, new LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));
    addButton(imeRow, "打开手机输入法", 1f, this::openManualIme);
    addButton(imeRow, "关闭手机输入法", 1f, this::closeManualIme);
    LinearLayout row = new LinearLayout(uiContext);
    box.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));
    addButton(row, "确定", 1f, confirm);
    addButton(
        row,
        "取消",
        1f,
        () -> {
          cancelPendingJsDialog();
          hideInternalPage();
        });
    content.removeAllViews();
    content.addView(
        overlay,
        new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    selectNavigationControl(input);
    lastImeTarget = input;
    input.requestFocusFromTouch();
    input.setSelection(input.length());
  }

  private void showSystemKeyboard(View target) {
    pendingImeTarget = target;
    target.requestFocus();
    removeCallbacks(showIme);
    // Wait for focus/attachment to reach the input method. A second attempt covers slow IME
    // binding.
    post(showIme);
    postDelayed(showIme, 150);
  }

  private void showPendingIme() {
    View target = pendingImeTarget;
    if (destroyed
        || !manualImeOpen
        || target == null
        || !target.isAttachedToWindow()
        || !target.hasWindowFocus()
        || !target.hasFocus()) return;
    InputMethodManager ime =
        (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    if (ime != null) {
      ime.restartInput(target);
      ime.showSoftInput(target, 0);
    }
  }

  private void hideSystemKeyboard() {
    pendingImeTarget = null;
    removeCallbacks(showIme);
    InputMethodManager ime =
        (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
    if (ime != null) ime.hideSoftInputFromWindow(getWindowToken(), 0);
  }

  @Override
  public void onWindowFocusChanged(boolean hasWindowFocus) {
    super.onWindowFocusChanged(hasWindowFocus);
    if (hasWindowFocus && manualImeOpen && pendingImeTarget != null) post(showIme);
  }

  private void navigateFromAddress() {
    String value = address.getText().toString();
    hideSystemKeyboard();
    address.clearFocus();
    if (webView != null) webView.requestFocusFromTouch();
    open(value);
  }

  private void resetPageZoom() {
    if (destroyed || webView == null) return;
    webView.getSettings().setTextZoom(100);
    webView.setInitialScale(0);
    if (defaultPageScale > 0f && pageScale > 0f) {
      float factor = Math.max(0.01f, Math.min(100f, defaultPageScale / pageScale));
      webView.zoomBy(
          factor); // API 21+: reset this page without reloading forms or the Flash player.
    }
  }

  private void goBack() {
    if (hideInternalPage()) return;
    if (webView != null && webView.canGoBack()) webView.goBack();
  }

  private void goForward() {
    if (webView != null && webView.canGoForward()) webView.goForward();
  }

  private void reload() {
    if (webView != null) webView.reload();
  }

  private void stopLoading() {
    if (webView != null) {
      webView.stopLoading();
      progress.setVisibility(GONE);
    }
  }

  private void toggleUserAgent() {
    desktopMode = !desktopMode;
    prefs.edit().putBoolean("desktopMode", desktopMode).apply();
    if (webView != null) {
      WebSettings settings = webView.getSettings();
      settings.setUserAgentString(desktopMode ? DESKTOP_UA : mobileUa);
      webView.reload();
    }
    if (uaButton != null) uaButton.setText(desktopMode ? "手机版" : "桌面版");
    if (host != null) host.showMessage("浏览器", desktopMode ? "已切换桌面版 UA。" : "已切换手机版 UA。");
  }

  private void bookmarkCurrent() {
    String url = webView == null ? "" : webView.getUrl();
    if (url == null || url.isEmpty() || isInternalUrl(url)) {
      message("书签", "请先打开一个网页。");
      return;
    }
    JSONArray list = readArray("bookmarks");
    addEntry(list, url, webView.getTitle());
    prefs.edit().putString("bookmarks", list.toString()).apply();
    message("书签", "已收藏当前网页。");
  }

  private void recordHistory(String url, String title) {
    if (isInternalUrl(url) || isSwfUrl(url)) return;
    JSONArray list = readArray("history");
    addEntry(list, url, title);
    while (list.length() > 150) list.remove(0);
    prefs.edit().putString("history", list.toString()).putString("lastUrl", url).apply();
  }

  private static void addEntry(JSONArray list, String url, String title) {
    for (int i = list.length() - 1; i >= 0; i--) {
      JSONObject item = list.optJSONObject(i);
      if (item != null && url.equals(item.optString("url"))) {
        list.remove(i);
        break;
      }
    }
    JSONObject item = new JSONObject();
    try {
      item.put("url", url);
      item.put("title", TextUtils.isEmpty(title) ? url : title);
      item.put("time", System.currentTimeMillis());
      list.put(item);
    } catch (JSONException ignored) {
    }
  }

  private JSONArray readArray(String key) {
    try {
      return new JSONArray(prefs.getString(key, "[]"));
    } catch (JSONException ignored) {
      return new JSONArray();
    }
  }

  private void cancelFileChooser() {
    if (fileChooserCallback != null) {
      fileChooserCallback.onReceiveValue(null);
      fileChooserCallback = null;
    }
    hideInternalPage();
  }

  private void hideCustomView() {
    if (customVideoView == null) return;
    if (fullScreenLayer != null) content.removeView(fullScreenLayer);
    if (customVideoView.getParent() instanceof ViewGroup)
      ((ViewGroup) customVideoView.getParent()).removeView(customVideoView);
    customVideoView = null;
    if (customVideoCallback != null) {
      customVideoCallback.onCustomViewHidden();
      customVideoCallback = null;
    }
    fullScreenLayer = null;
    toolbar.setVisibility(fullscreenMode ? GONE : VISIBLE);
    notifyFullscreenChanged();
    if (webView != null) webView.requestFocus();
  }

  private void setAddress(String value) {
    if (address == null || value == null) return;
    if (!address.hasFocus()) address.setText(value);
  }

  private void setTitle(String value) {
    if (TextUtils.isEmpty(value)) return;
    currentTitle = value;
    if (host != null) host.onTitleChanged(value);
  }

  private void message(String title, String message) {
    if (host != null) host.showMessage(title, message);
    else {
      TextView notice = label(title + "：" + message, 12, Color.WHITE);
      notice.setPadding(dp(6), dp(4), dp(6), dp(4));
      notice.setBackgroundColor(0xdd10233f);
      FrameLayout.LayoutParams lp =
          new FrameLayout.LayoutParams(
              LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
      content.addView(notice, lp);
      notice.postDelayed(
          () -> {
            if (notice.getParent() != null) content.removeView(notice);
          },
          3500);
    }
  }

  private android.graphics.drawable.StateListDrawable navigationBackground(
      int normal, int focused) {
    android.graphics.drawable.StateListDrawable background =
        new android.graphics.drawable.StateListDrawable();
    background.addState(
        new int[] {android.R.attr.state_pressed},
        new android.graphics.drawable.ColorDrawable(PALE));
    background.addState(
        new int[] {android.R.attr.state_focused},
        new android.graphics.drawable.ColorDrawable(focused));
    background.addState(
        new int[] {android.R.attr.state_selected},
        new android.graphics.drawable.ColorDrawable(focused));
    background.addState(new int[0], new android.graphics.drawable.ColorDrawable(normal));
    return background;
  }

  private void prepareNavigationRow(TextView row, int normalBackground) {
    int normalText = row.getCurrentTextColor();
    row.setFocusable(true);
    row.setFocusableInTouchMode(true);
    row.setSoundEffectsEnabled(false);
    row.setBackground(navigationBackground(normalBackground, BLUE));
    row.setTextColor(
        new android.content.res.ColorStateList(
            new int[][] {
              new int[] {android.R.attr.state_pressed},
              new int[] {android.R.attr.state_focused},
              new int[] {android.R.attr.state_selected},
              new int[0]
            },
            new int[] {INK, Color.WHITE, Color.WHITE, normalText}));
    row.setOnFocusChangeListener(
        (v, focused) -> {
          if (focused) {
            selectNavigationControl(v);
            v.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight()), true);
          }
        });
  }

  private Button makeButton(String text) {
    Button button = new Button(uiContext);
    button.setFocusable(true);
    button.setFocusableInTouchMode(true);
    button.setSoundEffectsEnabled(false);
    button.setText(text);
    button.setTextColor(Color.WHITE);
    button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11);
    button.setAllCaps(false);
    button.setMinWidth(0);
    button.setMinimumWidth(0);
    button.setMinHeight(0);
    button.setMinimumHeight(0);
    button.setPadding(dp(2), 0, dp(2), 0);
    button.setBackground(navigationBackground(0x33204173, PALE));
    button.setTextColor(
        new android.content.res.ColorStateList(
            new int[][] {
              new int[] {android.R.attr.state_pressed},
              new int[] {android.R.attr.state_focused},
              new int[] {android.R.attr.state_selected},
              new int[0]
            },
            new int[] {INK, INK, INK, Color.WHITE}));
    button.setOnFocusChangeListener(
        (v, focused) -> {
          if (focused) selectNavigationControl(v);
        });
    return button;
  }

  private void selectNavigationControl(View view) {
    if (lastControlFocus != null && lastControlFocus != view) lastControlFocus.setSelected(false);
    lastControlFocus = view;
    view.setSelected(true);
  }

  private void addButton(LinearLayout parent, String text, float weight, Runnable action) {
    Button button = makeButton(text);
    parent.addView(button, new LayoutParams(0, LayoutParams.MATCH_PARENT, weight));
    button.setOnClickListener(v -> performUserOperation(action));
  }

  private void performUserOperation(Runnable action) {
    notifyUserOperation();
    action.run();
  }

  private void notifyUserOperation() {
    if (!destroyed && host != null) host.onUserOperation();
  }

  private TextView label(String text, int size, int color) {
    TextView view = new TextView(uiContext);
    view.setText(text);
    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    view.setTextColor(color);
    view.setGravity(Gravity.CENTER_VERTICAL);
    view.setIncludeFontPadding(false);
    return view;
  }

  private static Context logicalPixelContext(Activity activity) {
    Configuration configuration = new Configuration(activity.getResources().getConfiguration());
    configuration.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
    return activity.createConfigurationContext(configuration);
  }

  private int dp(float value) {
    return (int) (value + 0.5f);
  }

  private static boolean isWebUrl(String url) {
    String scheme = Uri.parse(url == null ? "" : url).getScheme();
    return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
  }

  private static boolean isSwfUrl(String url) {
    return url != null
        && Uri.parse(url).getPath() != null
        && Uri.parse(url).getPath().toLowerCase(Locale.ROOT).endsWith(".swf");
  }

  private static boolean isInternalUrl(String url) {
    return url != null && APP_HOST.equalsIgnoreCase(Uri.parse(url).getHost());
  }

  private static boolean isLocalHtmlUrl(String url) {
    if (!isInternalUrl(url)) return false;
    String path = Uri.parse(url).getPath();
    if (path == null) return false;
    String lower = path.toLowerCase(Locale.ROOT);
    return lower.startsWith("/local/") && (lower.endsWith(".html") || lower.endsWith(".htm"));
  }

  private static boolean isBuiltInPlayerUrl(String url) {
    if (!isInternalUrl(url)) return false;
    String path = Uri.parse(url).getPath();
    return path != null
        && (path.equals("/home")
            || path.startsWith("/local-player/")
            || path.startsWith(RUFFLE_DIR));
  }

  private static boolean hasExtension(String name, String ext) {
    return name != null && name.toLowerCase(Locale.ROOT).endsWith(ext);
  }

  private static String lastSegment(String url) {
    String path = Uri.parse(url).getLastPathSegment();
    return path == null ? url : path;
  }

  private static String mimeFor(String name, String declared) {
    if (declared != null
        && !declared.isEmpty()
        && !"application/octet-stream".equalsIgnoreCase(declared)) return declared;
    if (hasExtension(name, ".swf")) return "application/x-shockwave-flash";
    String ext = name == null ? "" : MimeTypeMap.getFileExtensionFromUrl(name);
    String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
    return mime == null ? "application/octet-stream" : mime;
  }
}
