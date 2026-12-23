/*
 * Copyright 2015-2016 Nickolay Savchenko
 * Copyright 2017-2021 Nikita Shakarun
 * Copyright 2019-2026 Yury Kharchenko
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package javax.microedition.shell;

import static android.content.pm.ActivityInfo.*;
import static ru.playsoftware.j2meloader.util.Constants.*;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.IBinder;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.method.DigitsKeyListener;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.view.ViewGroup;
import javax.microedition.lcdui.overlay.OverlayView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.lifecycle.Lifecycle;
import androidx.preference.PreferenceManager;

import com.google.android.material.textfield.TextInputLayout;

import org.acra.ACRA;
import org.acra.ErrorReporter;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;

import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Screen;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextureResources;
import javax.microedition.lcdui.ViewHandler;
import javax.microedition.lcdui.event.SimpleEvent;
import javax.microedition.lcdui.keyboard.VirtualKeyboard;
import javax.microedition.lcdui.skin.SkinLayer;
import javax.microedition.util.ContextHolder;

import io.reactivex.SingleObserver;
import io.reactivex.disposables.Disposable;
import ru.playsoftware.j2meloader.BuildConfig;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.MidletResolutionPolicy;
import ru.playsoftware.j2meloader.config.ProfileModel;
import ru.playsoftware.j2meloader.config.ProfilesManager;
import ru.playsoftware.j2meloader.databinding.JlmodActivityMicroBinding;
import ru.playsoftware.j2meloader.databinding.JlmodDialogInputBinding;
import ru.playsoftware.j2meloader.util.Constants;
import ru.playsoftware.j2meloader.util.LogUtils;

public class MicroActivity extends AppCompatActivity {
	private static final int MENU_PHONE_MODEL = 0x10000101;
	private static final int MENU_PHONE_ORIENTATION = 0x10000102;
	private static final int MENU_VIEWPORT_EDIT = 0x10000103;
	private static final int MENU_PHONE_FRAME = 0x10000104;
	private static final int MENU_CONTROLS_EDIT = 0x10000105;
	private static final int MENU_CONTROLS_NAVIGATION = 0x10000106;
	private static final int MENU_CONTROLS_OPACITY = 0x10000107;
	private static final int MENU_CONTROLS_FINISH = 0x10000108;
	private static final int ORIENTATION_DEFAULT = 0;
	private static final int ORIENTATION_AUTO = 1;
	private static final int ORIENTATION_PORTRAIT = 2;
	private static final int ORIENTATION_LANDSCAPE = 3;

	private volatile Displayable current;
	private Displayable inlinePresented;
	private Canvas inlineTextReturnTarget;
	private Displayable inlinePendingCommand;
	private final java.util.Set<Integer> inlineScreenActionKeys = new java.util.HashSet<>();
	private final java.util.concurrent.atomic.AtomicLong inlinePresentationGeneration = new java.util.concurrent.atomic.AtomicLong();
	private final java.util.Set<Canvas> retainedInlineCanvases = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
	private long inlineInputFocusEpoch;
	private EditText inlineHostKeyboardEditor;
	private boolean actionBarEnabled;
	private boolean statusBarEnabled;
	private MicroLoader microLoader;
	private String appName;
	private InputMethodManager inputMethodManager;
	private int menuKey;
	private String appPath;
	private JlmodActivityMicroBinding binding;
	private FrameLayout phoneShell;
	private OverlayView controlsOverlay;
	private VirtualKeyboard ownedKeyboard;
	private final boolean embeddedHost = detectEmbeddedHost();
	private boolean hostControlsHidden;
	private boolean inlineHost;
	private boolean inlineActive;
	private FrameLayout inlineContainer;
	private OverlayView inlineOverlay;
	private String inlineAppPath;
	private String inlineAppName;
	private MidletResolutionPolicy.Detection inlineDetectedResolution;
	private String pendingInlinePath, pendingInlineTitle;
	private FrameLayout pendingInlineContainer;
	private boolean inlineGuestChromeVisible;

	@Override
	protected void attachBaseContext(Context base) {
		if (isInlineHost()) {
			Configuration configuration = new Configuration(base.getResources().getConfiguration());
			configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
			configuration.setLayoutDirection(Locale.SIMPLIFIED_CHINESE);
			base = base.createConfigurationContext(configuration);
		}
		super.attachBaseContext(base);
	}

	/** Let the handset's physical keys replace JL-Mod's extra on-screen soft-key bar. */
	public final void setInlineGuestChromeVisible(boolean visible) {
		inlineGuestChromeVisible = visible;
		runOnUiThread(() -> {
			if (!inlineHost || current == null) return;
			View root = current.getDisplayableView();
			View softBar = root == null ? null : root.findViewById(R.id.softBar);
			if (softBar != null) softBar.setVisibility(
					isInlineGuestChromeVisible() && current.getHostCommands().length > 0 ? View.VISIBLE : View.GONE);
		});
	}

	public final boolean isInlineGuestChromeVisible() {
		// Native text Screens must retain their explicit game commands even when
		// the host hides Canvas chrome in favour of the physical handset keys.
		return !inlineHost || inlineGuestChromeVisible || current instanceof TextBox || current instanceof Form;
	}

	/** Opt in from a host Activity that renders the MIDlet inside its own LCD view. */
	protected boolean isInlineHost() { return false; }

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		ContextHolder.setAppContext(getApplicationContext());
		ContextHolder.setCurrentActivity(this);
		inlineHost = isInlineHost();
		if (inlineHost) { onInlineLifecycle(Lifecycle.Event.ON_CREATE); return; }
		lockNightMode();
		// Apply EKA2L1's selected orientation before the phone shell and MIDlet
		// surface are inflated, so launch never paints a frame in the old
		// orientation first.
		boolean hostOrientationControlled = applyHostOrientation();
		binding = JlmodActivityMicroBinding.inflate(getLayoutInflater());
		phoneShell = createPhoneShell();
		if (isEmbeddedInEka2l1()) {
			FrameLayout root = new FrameLayout(this);
			root.addView(phoneShell, new FrameLayout.LayoutParams(-1, -1));
			controlsOverlay = new OverlayView(this, null);
			root.addView(controlsOverlay, new FrameLayout.LayoutParams(-1, -1));
			controlsOverlay.setOnTouchListener((view, event) -> current instanceof Canvas
					&& ((Canvas) current).dispatchControlTouch(view, event));
			controlsOverlay.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
				if (current instanceof Canvas && (l != ol || t != ot || r != or || b != ob)) {
					((Canvas) current).cancelPointerInput();
					((Canvas) current).refreshControlLayout();
				}
			});
			setContentView(root);
		} else {
			controlsOverlay = binding.overlay;
			setContentView(phoneShell);
		}
		setSupportActionBar(binding.toolbar);
		setVolumeControlStream(AudioManager.STREAM_MUSIC);
		SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
		boolean embeddedInEka2l1 = isEmbeddedInEka2l1();
		actionBarEnabled = !embeddedInEka2l1 && sp.getBoolean(PREF_TOOLBAR, false);
		statusBarEnabled = !embeddedInEka2l1 && sp.getBoolean(PREF_STATUSBAR, false);
		if (sp.getBoolean(PREF_KEEP_SCREEN, false)) {
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}
		ContextHolder.setVibration(sp.getBoolean(PREF_VIBRATION, true));
		Canvas.setScreenshotRawMode(sp.getBoolean(PREF_SCREENSHOT_SWITCH, false));
		Intent intent = getIntent();
		if (BuildConfig.FULL_EMULATOR) {
			appName = intent.getStringExtra(KEY_MIDLET_NAME);
			Uri data = intent.getData();
			if (data == null) {
				showErrorDialog("Invalid intent: app path is null");
				return;
			}
			appPath = data.toString();
		} else {
			appName = getTitle().toString();
			appPath = getApplicationInfo().dataDir + "/files/converted/midlet";
			File dir = new File(appPath);
			if (!dir.exists() && !dir.mkdirs()) {
				throw new RuntimeException("Can't access file system");
			}
		}
		microLoader = new MicroLoader(appPath);
		if (!microLoader.init()) {
			Config.openSettings(this, appName, appPath);
			finish();
			return;
		}
		setPhoneGameLayoutKey(microLoader.getOrientation());
		microLoader.applyConfiguration();
		SkinLayer skinLayer = SkinLayer.getInstance();
		if (skinLayer != null) {
			binding.overlay.addLayer(skinLayer);
			if (!statusBarEnabled && !actionBarEnabled) {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
					WindowManager.LayoutParams attributes = getWindow().getAttributes();
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
						attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
					} else {
						attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
					}
					getWindow().setAttributes(attributes);
				}
			}
		}
		VirtualKeyboard vk = ContextHolder.getVk();
		ownedKeyboard = vk;
		int orientation = microLoader.getOrientation();
		if (vk != null) {
			vk.setView(controlsOverlay);
			controlsOverlay.addLayer(vk);
			if (vk.isPhone()) {
				orientation = ORIENTATION_PORTRAIT;
			}
		}
		if (!hostOrientationControlled) {
			setOrientation(orientation);
		}
		binding.displayableContainer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
			if (l != ol || t != ot || r != or || b != ob) {
				cancelGamePointers();
				updateGamePresentation();
			}
		});
		menuKey = microLoader.getMenuKeyCode();
		inputMethodManager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);

		getOnBackPressedDispatcher().addCallback(new OnBackPressedCallback(true) {
			@Override
			public void handleOnBackPressed() {
				// Gesture navigation must keep the host menu reachable when no toolbar is shown.
				if (embeddedHost) openOptionsMenu();
			}
		});
		loadMIDlet();
	}

	/** Launch one installed MIDlet in the supplied in-LCD container; no Activity is started. */
	public final void launchInlineMidlet(String path, String title, FrameLayout container) {
		if (!inlineHost) throw new IllegalStateException("Activity did not opt into inline JL-Mod mode");
		if (inlineActive) {
			pendingInlinePath = path; pendingInlineTitle = title; pendingInlineContainer = container;
			MidletThread.destroyApp();
			return;
		}
		if (path == null || container == null) throw new NullPointerException("path/container");
		File appDir = new File(path).getAbsoluteFile();
		File convertedDir = appDir.getParentFile();
		File workDir = convertedDir == null ? null : convertedDir.getParentFile();
		if (workDir == null || !appDir.isDirectory()) throw new IllegalArgumentException("Invalid installed MIDlet path: " + path);
		ContextHolder.setAppContext(getApplicationContext());
		ContextHolder.setCurrentActivity(this);
		com.nokia.mid.payment.IAPClientPaymentManager.resetRuntime();
		Config.initializeInlineWorkDir(workDir);
		inlineContainer = container;
		inlineAppPath = appDir.getAbsolutePath();
		inlineAppName = title == null ? appDir.getName() : title;
		appPath = inlineAppPath;
		appName = inlineAppName;
		try {
			inlineDetectedResolution = MidletResolutionPolicy.detectInstalled(appDir, inlineAppName);
			int[] hostFallback = getInlineFallbackCanvasResolution();
			if (!inlineDetectedResolution.declared && hostFallback != null
					&& hostFallback.length >= 2 && MidletResolutionPolicy.validSize(hostFallback[0], hostFallback[1]))
				inlineDetectedResolution = MidletResolutionPolicy.withFallback(
						inlineDetectedResolution, hostFallback[0], hostFallback[1]);
			File profileDir = new File(workDir, Config.MIDLET_CONFIGS_DIR + appDir.getName());
			File profileFile = new File(profileDir, Config.MIDLET_CONFIG_FILE);
			if (!profileFile.isFile()) {
				if (!profileDir.isDirectory() && !profileDir.mkdirs()) throw new IOException("Cannot create MIDlet profile directory");
				ProfileModel defaults = new ProfileModel(profileDir);
				defaults.screenWidth = inlineDetectedResolution.width;
				defaults.screenHeight = inlineDetectedResolution.height;
				defaults.showKeyboard = false;
				defaults.graphicsMode = 2;
				if (!ProfilesManager.saveConfig(defaults)) throw new IOException("Cannot save default MIDlet profile");
			}
			microLoader = new MicroLoader(appPath);
			if (!microLoader.init()) throw new IOException("Cannot load MIDlet profile");
			// Only this profile's explicit marker can override detection. Historical screenWidth/
			// screenHeight may have been seeded from global host defaults and are not opt-in.
			int[] size = MidletResolutionPolicy.effectiveSize(inlineDetectedResolution,
					microLoader.params.inlineCanvasResolution);
			microLoader.params.screenWidth = size[0];
			microLoader.params.screenHeight = size[1];
			if (MidletResolutionPolicy.isAutomatic(microLoader.params.inlineCanvasResolution))
				microLoader.params.inlineCanvasResolution = null;
			microLoader.params.showKeyboard = false;
			microLoader.params.graphicsMode = 2;
			ProfilesManager.saveConfig(microLoader.params);
			// A launch default only: MIDlet Canvas.setFullScreenMode() remains authoritative.
			microLoader.params.forceFullscreen = true;
			ContextHolder.setVk(null);
			microLoader.applyConfiguration();
			menuKey = microLoader.getMenuKeyCode();
			inlineOverlay = new OverlayView(this, null);
			inlineContainer.removeAllViews();
			inlineContainer.addView(inlineOverlay, new FrameLayout.LayoutParams(-1, -1));
			onInlineControlsReady(inlineOverlay);
			inlineActive = true;
			notifyInlineCanvasResolutionChanged();
			loadInlineMIDlet();
		} catch (Throwable error) {
			inlineActive = false;
			clearInlineViews();
			onInlineRuntimeError(error.getMessage() == null ? error.toString() : error.getMessage(), error);
		}
	}

	/** Request graceful MIDP destroy without finishing the host Activity. */
	public final void closeInlineMidlet() {
		pendingInlinePath = null; pendingInlineTitle = null; pendingInlineContainer = null;
		if (!inlineHost || !inlineActive) return;
		cancelGamePointers();
		MidletThread.destroyApp();
	}

	/** Forward a physical Android key as a paired MIDP key event through the configured map. */
	public final boolean inlineKeyDown(int androidKeyCode) {
		return dispatchInlineKey(androidKeyCode, KeyEvent.ACTION_DOWN);
	}

	public final boolean inlineKeyUp(int androidKeyCode) {
		return dispatchInlineKey(androidKeyCode, KeyEvent.ACTION_UP);
	}

	public final boolean inlineKeyDown(int androidKeyCode, int repeatCount) {
		if (dispatchInlineScreenActionKey(androidKeyCode, true)) return true;
		if (inlineContainer == null || current == null) return false;
		return inlineContainer.dispatchKeyEvent(new KeyEvent(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, androidKeyCode, repeatCount));
	}

	private boolean dispatchInlineKey(int code, int action) {
		if (dispatchInlineScreenActionKey(code, action == KeyEvent.ACTION_DOWN)) return true;
		if (!inlineHost || inlineContainer == null || current == null) return false;
		long now = SystemClock.uptimeMillis();
		return inlineContainer.dispatchKeyEvent(new KeyEvent(now, now, action, code, 0));
	}

	private void loadInlineMIDlet() throws IOException {
		Map<String, String> entries = microLoader.loadMIDletList();
		if (entries.isEmpty()) throw new IOException("No MIDlet entry points found in JAR/JAD");
		String mainClass = onInlineSelectMidlet(entries);
		if (mainClass == null || !entries.containsKey(mainClass)) throw new IOException("No MIDlet entry point selected");
		microLoader.loadMidlet(mainClass, inlineAppName);
	}

	private void setInlineCurrent(Displayable previous, Displayable next) {
		previous = inlinePresented;
		// setCurrent can be coalesced while the MIDlet is ahead of the Android UI.
		// Never detach an already presented Canvas/editor just to present it again.
		if (previous == next) {
			if (next instanceof Canvas) ((Canvas) next).resumeHostPresentation();
			return;
		}
		inlineInputFocusEpoch++;
		dismissInlineHostTextInput();
		inlinePendingCommand = null;
		if (next instanceof TextBox && previous instanceof Canvas)
			inlineTextReturnTarget = (Canvas) previous;
		else if (!(next instanceof TextBox)) inlineTextReturnTarget = null;
		if (previous instanceof Canvas) {
			((Canvas) previous).cancelPointerInput();
			// Surface destruction pauses its renderer. Keep the View so returning from
			// TextBox/Form resumes that renderer rather than replacing its GL owner.
			retainedInlineCanvases.add((Canvas) previous);
		} else if (previous != null && previous != next) previous.clearDisplayableView();
		inlinePresented = next;
		if (inlineContainer == null) return;
		for (int i = inlineContainer.getChildCount() - 1; i >= 0; i--) {
			View child = inlineContainer.getChildAt(i);
			if (child != inlineOverlay) inlineContainer.removeViewAt(i);
		}
		View view = next == null ? null : next.getDisplayableView();
		if (view != null) inlineContainer.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
		if (view != null && !(next instanceof Canvas)) {
			inlineScreenStyle().applyScreen(view);
			view.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
				if (r - l != oldR - oldL && current == next && inlinePresented == next)
					inlineScreenStyle().applyScreen(v);
			});
		}
		if (next instanceof Canvas) ((Canvas) next).setHostViewportOverride(true);
		if (inlineOverlay != null) {
			inlineOverlay.setHostLcdColorEnabled(next instanceof Canvas);
			inlineOverlay.bringToFront();
		}
		EditText editor = findInlineEditor(view);
		// Native Screens own Android focus/IME, including TextFields appended later.
		// The host must permit IME windows for the Screen's entire lifetime.
		onInlineInputVisibilityChanged(next != null && !(next instanceof Canvas));
		onInlineDisplayableChanged(previous, next, view);
		if (next instanceof Canvas) {
			hideSoftInput();
			((Canvas) next).resumeHostPresentation();
		} else if (editor != null && !view.hasFocus()) {
			editor.requestFocus();
		}
	}

	/** Whether this editor still belongs to the live inline MIDlet screen. UI thread only. */
	public final boolean isInlineTextInputActive(EditText editor) {
		if (!inlineHost || !inlineActive || inlineContainer == null || current == null
				|| current != inlinePresented || editor == null || !editor.isEnabled()) return false;
		View node = editor;
		while (node != null) {
			if (node == inlineContainer) return true;
			android.view.ViewParent parent = node.getParent();
			node = parent instanceof View ? (View) parent : null;
		}
		return false;
	}

	/** Keep the upstream native EditText; an optional host keyboard edits that same instance. */
	public final void prepareInlineTextInput(EditText editor) {
		if (!inlineHost || editor == null) return;
		editor.setShowSoftInputOnFocus(!isInlineHostKeyboardEnabled());
		editor.setOnClickListener(view -> {
			if (isInlineHostKeyboardEnabled()) requestInlineTextInput(editor);
		});
		editor.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
				| android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
				| android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
		editor.setOnEditorActionListener((view, action, event) -> {
			if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE
					|| !isInlineTextInputActive(editor)) return false;
			return finishInlineTextInput();
		});
		inlineScreenStyle().applyContent(editor);
	}

	private InlineScreenStyle inlineScreenStyle() {
		return new InlineScreenStyle(getInlineScreenBackgroundColor(), getInlineScreenTextColor(),
				getInlineScreenAccentColor(), inlineContainer == null ? 0 : inlineContainer.getWidth());
	}

	/** Theme newly appended Form labels/items without replacing their native views. */
	public final void prepareInlineScreenView(View view) {
		if (inlineHost && view != null) inlineScreenStyle().applyContent(view);
	}

	/** Adapter rows also need a theme background when hosted in a Spinner popup. */
	public final void prepareInlineAdapterView(View view) {
		if (inlineHost && view != null) inlineScreenStyle().applyScreen(view);
	}

	/** Reapply the handset theme to the current native Screen after a theme change. */
	public final void refreshInlineScreenStyle() {
		runOnUiThread(() -> {
			if (!inlineHost || !inlineActive || inlineContainer == null || inlineContainer.getWidth() <= 0
					|| current == null || current != inlinePresented || current instanceof Canvas) return;
			inlineScreenStyle().applyScreen(current.getDisplayableView());
		});
	}

	protected int getInlineScreenBackgroundColor() { return 0xfff4f4f4; }
	protected int getInlineScreenTextColor() { return 0xff202020; }
	protected int getInlineScreenAccentColor() { return 0xff3f51b5; }

	/** The live native editor, preferring the focused TextField in multi-field Forms. */
	public final EditText getInlineTextInputEditor() {
		if (!inlineHost || !inlineActive || current == null || current != inlinePresented
				|| current instanceof Canvas || inlineContainer == null) return null;
		EditText editor = findInlineEditor(current.getDisplayableView());
		return isInlineTextInputActive(editor) ? editor : null;
	}

	/** Explicit keyboard action targets the guest's real editor and InputConnection. */
	public final boolean requestInlineTextInput() {
		return requestInlineTextInput(getInlineTextInputEditor());
	}

	/** A clicked Form field must remain the target even when another field held focus. */
	public final boolean requestInlineTextInput(EditText editor) {
		if (!isInlineTextInputActive(editor)) return false;
		editor.requestFocus();
		if (isInlineHostKeyboardEnabled()) {
			if (inlineHostKeyboardEditor == editor) return true;
			dismissInlineHostTextInput();
			editor.setShowSoftInputOnFocus(false);
			hideSoftInput();
			inlineHostKeyboardEditor = editor;
			if (onInlineHostTextInputRequested(editor)) {
				if (!isInlineTextInputActive(editor)) dismissInlineHostTextInput();
				return true;
			}
			if (inlineHostKeyboardEditor == editor) inlineHostKeyboardEditor = null;
			// A host that cannot present its keyboard may decline and retain native IME.
			if (!isInlineTextInputActive(editor)) return false;
		}
		editor.setShowSoftInputOnFocus(true);
		if (inputMethodManager == null)
			inputMethodManager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
		if (inputMethodManager != null)
			inputMethodManager.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
		return true;
	}

	/** Close only the host keyboard; the real field, its text and commands stay intact. */
	public final void dismissInlineHostTextInput() {
		EditText editor = inlineHostKeyboardEditor;
		inlineHostKeyboardEditor = null;
		if (editor != null) onInlineHostTextInputClosed(editor);
	}

	/** Complete native editing without guessing the meaning of a game command. UI thread only. */
	public final boolean finishInlineTextInput() {
		EditText editor = getInlineTextInputEditor();
		if (editor == null) return false;
		Displayable screen = current;
		// TextWatcher has already synchronized the live Editable to the MIDP model.
		// Finish composition before the game's listener observes that model.
		editor.clearComposingText();
		dismissInlineHostTextInput();
		View root = screen.getDisplayableView();
		root.setFocusableInTouchMode(true);
		root.requestFocus();
		hideSoftInput();
		if (screen instanceof TextBox) {
			Command confirm = null;
			for (Command command : screen.getHostCommands()) {
				if (command.getCommandType() != Command.OK) continue;
				if (confirm != null) return true; // Ambiguous: choose an original visible command.
				confirm = command;
			}
			if (confirm != null && screen.hasHostCommandListener())
				return dispatchInlineScreenCommand(screen, confirm);
			// A commandless TextBox has no application action to infer. An explicit
			// completion can close it to the Canvas that actually presented it.
			Display display = Display.getDisplay(null);
			if (screen.getHostCommands().length == 0 && inlineTextReturnTarget != null
					&& display != null && display.getCurrent() == screen)
				display.setCurrent(inlineTextReturnTarget);
		}
		// In a Form this ends one field; only an explicit game command submits it.
		return true;
	}

	/** Execute only a live, explicitly selected native game command. UI thread only. */
	public final boolean dispatchInlineScreenCommand(Displayable screen, Command command) {
		if (!inlineHost || !inlineActive || screen == null || screen != current
				|| screen != inlinePresented || screen instanceof Canvas
				|| inlinePendingCommand == screen || !screen.hasHostCommandListener()) return false;
		boolean present = false;
		for (Command candidate : screen.getHostCommands()) if (candidate == command) present = true;
		if (!present) return false;
		EditText editor = getInlineTextInputEditor();
		if (editor != null) editor.clearComposingText();
		dismissInlineHostTextInput();
		View root = screen.getDisplayableView();
		root.setFocusableInTouchMode(true);
		root.requestFocus();
		hideSoftInput();
		inlinePendingCommand = screen;
		long generation = inlinePresentationGeneration.get();
		screen.fireCommandAction(command);
		// Suppress repeated taps/IME actions until this callback has run, while
		// allowing a validation failure on the same Screen to be corrected/retried.
		Display display = Display.getDisplay(null);
		if (display != null) display.callSerially(() -> ViewHandler.postEvent(() -> {
			if (inlinePresentationGeneration.get() == generation && inlinePendingCommand == screen)
				inlinePendingCommand = null;
		}));
		return true;
	}

	/** Pair completion/soft-key releases even when DOWN switches back to a Canvas. */
	private boolean dispatchInlineScreenActionKey(int code, boolean down) {
		if (!down && inlineScreenActionKeys.remove(code)) return true;
		if (down && inlineScreenActionKeys.contains(code)) return true;
		if (!inlineHost || !inlineActive || current != inlinePresented || !(current instanceof Screen))
			return false;
		boolean handled = false;
		if (code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_SOFT_RIGHT) {
			handled = true;
			if (down) ((Screen) current).dispatchHostSoftKey(code);
		} else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
			EditText editor = getInlineTextInputEditor();
			if (editor != null && editor.hasFocus()) {
				handled = true;
				if (down) finishInlineTextInput();
			}
		}
		if (handled && down) inlineScreenActionKeys.add(code);
		return handled;
	}

	/** Route handset digit/D-pad/delete keys before the host's game/navigation handlers. */
	public final boolean dispatchInlineTextInputKey(int androidKeyCode, boolean down) {
		if (dispatchInlineScreenActionKey(androidKeyCode, down)) return true;
		EditText editor = getInlineTextInputEditor();
		if (editor == null) return false;
		View view = current.getDisplayableView();
		if (!view.hasFocus()) editor.requestFocus();
		long now = SystemClock.uptimeMillis();
		return view.dispatchKeyEvent(new KeyEvent(now, now,
				down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, androidKeyCode, 0));
	}

	/** Restore the existing guest presentation after the host editor/menu closes. */
	public final void resumeInlinePresentationAfterInput() {
		runOnUiThread(() -> {
			inlineInputFocusEpoch++;
			if (!inlineHost || !inlineActive || inlineContainer == null) return;
			if (inlinePresented instanceof Canvas) {
				((Canvas) inlinePresented).resumeHostPresentation();
			}
			// Preserve the guest editor/caret. Regaining focus no longer requests host input.
			inlineContainer.invalidate();
		});
	}

	private EditText findInlineEditor(View view) {
		if (view instanceof EditText) {
			EditText editor = (EditText) view;
			return editor.isEnabled() ? editor : null;
		}
		EditText first = null;
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;
			for (int i = 0; i < group.getChildCount(); i++) {
				EditText editor = findInlineEditor(group.getChildAt(i));
				if (editor != null && editor.hasFocus()) return editor;
				if (first == null) first = editor;
			}
		}
		return first;
	}

	private void clearInlineViews() {
		dismissInlineHostTextInput();
		inlinePresentationGeneration.incrementAndGet();
		inlineInputFocusEpoch++;
		if (current instanceof Canvas) ((Canvas) current).cancelPointerInput();
		if (current != null) current.clearDisplayableView();
		for (Canvas canvas : retainedInlineCanvases) {
			if (canvas != current) canvas.clearDisplayableView();
		}
		retainedInlineCanvases.clear();
		inlinePresented = null;
		inlineTextReturnTarget = null;
		inlinePendingCommand = null;
		inlineScreenActionKeys.clear();
		current = null;
		hideSoftInput();
		onInlineInputVisibilityChanged(false);
		if (inlineContainer != null) inlineContainer.removeAllViews();
		inlineOverlay = null;
		inlineContainer = null;
	}

	/** Called by the MIDP thread when notifyDestroyed completes; does not finish the host. */
	final void onInlineRuntimeDestroyed() {
		if (!inlineHost) return;
		inlineActive = false;
		com.nokia.mid.payment.IAPClientPaymentManager.resetRuntime();
		setInlineCurrent(current, null);
		clearInlineViews();
		ContextHolder.setVk(null);
		String nextPath = pendingInlinePath, nextTitle = pendingInlineTitle;
		FrameLayout nextContainer = pendingInlineContainer;
		pendingInlinePath = null; pendingInlineTitle = null; pendingInlineContainer = null;
		if (nextPath != null && nextContainer != null) launchInlineMidlet(nextPath, nextTitle, nextContainer);
		else onInlineMidletFinished();
	}

	public final boolean isInlineHostMode() { return inlineHost; }
	public final OverlayView getControlsOverlay() { return inlineHost ? inlineOverlay : controlsOverlay; }

	public final int[] getInlineCanvasResolution() {
		if (!inlineHost || !inlineActive || microLoader == null || microLoader.params == null) return null;
		return new int[] {microLoader.params.screenWidth, microLoader.params.screenHeight};
	}

	/** Native metadata result, also available while a custom per-game size is active. */
	public final int[] getInlineDetectedCanvasResolution() {
		return !inlineHost || !inlineActive || inlineDetectedResolution == null
				? null : inlineDetectedResolution.dimensions();
	}

	/** False means the shown automatic dimensions are a compatibility fallback, not a detected native size. */
	public final boolean isInlineCanvasResolutionDetected() {
		return inlineHost && inlineActive && inlineDetectedResolution != null && inlineDetectedResolution.declared;
	}

	public final String getInlineCanvasResolutionSource() {
		return !inlineHost || !inlineActive || inlineDetectedResolution == null ? null : inlineDetectedResolution.source;
	}

	/** No active MIDlet also has no explicit override. */
	public final boolean isInlineCanvasResolutionAuto() {
		return !inlineHost || !inlineActive || microLoader == null || microLoader.params == null
				|| MidletResolutionPolicy.isAutomatic(microLoader.params.inlineCanvasResolution);
	}

	/**
	 * Compatibility entry point for older hosts. Global defaults are intentionally ignored:
	 * only setInlineCanvasResolution() can opt the active game into a custom size.
	 */
	@Deprecated
	public final void setInlineDefaultCanvasResolution(int width, int height) {
		if (!MidletResolutionPolicy.validSize(width, height))
			throw new IllegalArgumentException("Default logical resolution must be 64..1280");
	}

	/** Persist and apply an explicit logical size to only the currently inline-hosted MIDlet. UI thread. */
	public final boolean setInlineCanvasResolution(int width, int height) {
		if (!MidletResolutionPolicy.validSize(width, height)) return false;
		return saveInlineCanvasResolution(new MidletResolutionPolicy.CustomSize(width, height));
	}

	/** Remove this game's override and restore its detected size (or documented fallback). UI thread. */
	public final boolean resetInlineCanvasResolution() {
		return saveInlineCanvasResolution(null);
	}

	private boolean saveInlineCanvasResolution(MidletResolutionPolicy.CustomSize custom) {
		if (!inlineHost || !inlineActive || microLoader == null || microLoader.params == null
				|| inlineDetectedResolution == null) return false;
		ProfileModel profile = microLoader.params;
		MidletResolutionPolicy.CustomSize oldCustom = profile.inlineCanvasResolution;
		int oldWidth = profile.screenWidth, oldHeight = profile.screenHeight;
		int[] size = MidletResolutionPolicy.effectiveSize(inlineDetectedResolution, custom);
		profile.inlineCanvasResolution = custom;
		profile.screenWidth = size[0]; profile.screenHeight = size[1];
		if (!ProfilesManager.saveConfig(profile)) {
			profile.inlineCanvasResolution = oldCustom;
			profile.screenWidth = oldWidth; profile.screenHeight = oldHeight;
			return false;
		}
		Displayable.setVirtualSize(size[0], size[1]);
		Canvas.setHostLogicalResolution(size[0], size[1]);
		notifyInlineCanvasResolutionChanged();
		return true;
	}

	private void notifyInlineCanvasResolutionChanged() {
		final MicroLoader owner = microLoader;
		final String path = inlineAppPath;
		final long generation = inlinePresentationGeneration.get();
		runOnUiThread(() -> {
			if (!inlineActive || microLoader != owner || generation != inlinePresentationGeneration.get()
					|| !Objects.equals(path, inlineAppPath)) return;
			onInlineCanvasResolutionChanged(owner.params.screenWidth, owner.params.screenHeight,
					MidletResolutionPolicy.isAutomatic(owner.params.inlineCanvasResolution),
					inlineDetectedResolution == null ? "" : inlineDetectedResolution.orientationHint());
		});
	}

	/** Hooks are called on the UI thread. Override these in the handset shell for LCD-owned UI. */
	protected void onInlineLifecycle(Lifecycle.Event event) {}
	protected void onInlineControlsReady(OverlayView overlay) {}
	/** UI thread: initial effective size is ready before guest startup; also called after custom/reset saves. */
	protected int[] getInlineFallbackCanvasResolution() { return null; }
	protected void onInlineCanvasResolutionChanged(int width, int height, boolean automatic) {}
	protected void onInlineCanvasResolutionChanged(int width, int height, boolean automatic, String orientationHint) {
		onInlineCanvasResolutionChanged(width, height, automatic);
	}
	protected void onInlineDisplayableChanged(Displayable previous, Displayable next, View view) {}
	protected void onInlineRuntimeError(String message, Throwable cause) {}
	protected void onInlineMidletFinished() {}
	protected String onInlineSelectMidlet(Map<String, String> entries) { return entries.isEmpty() ? null : entries.keySet().iterator().next(); }
	protected void onInlineExitRequested() { closeInlineMidlet(); }
	protected boolean onInlinePlatformRequest(String url) { return false; }
	protected boolean onInlineAlert(Alert alert, Runnable dismiss) { return false; }
	protected void onInlineMenuRequested() {}
	protected void onInlineTitleChanged(String title) {}
	protected void onInlineWindowFocusChanged(boolean hasFocus) {}
	protected void onInlineInputVisibilityChanged(boolean visible) {}
	/** Return true to offer an LCD keyboard for the existing native TextBox/Form editor. */
	protected boolean isInlineHostKeyboardEnabled() { return false; }
	/** Return true only after taking ownership of this exact editor, without replacing it. */
	protected boolean onInlineHostTextInputRequested(EditText editor) { return false; }
	/** Called before completion, a game command, screen replacement or runtime cleanup. */
	protected void onInlineHostTextInputClosed(EditText editor) {}
	protected void onInlineTextInputRequested(EditText editor) {}

	public final boolean dispatchInlineAlert(Alert alert, Runnable dismiss) {
		return inlineHost && onInlineAlert(alert, dismiss);
	}

	public final boolean dispatchInlinePlatformRequest(String url) { return inlineHost && onInlinePlatformRequest(url); }

	@Override
	public void setTitle(CharSequence title) {
		if (inlineHost) { onInlineTitleChanged(title == null ? null : title.toString()); return; }
		super.setTitle(title);
	}

	@Override
	protected void onStart() {
		super.onStart();
		if (inlineHost) onInlineLifecycle(Lifecycle.Event.ON_START);
	}

	@Override
	protected void onStop() {
		super.onStop();
		if (inlineHost) onInlineLifecycle(Lifecycle.Event.ON_STOP);
	}

	/**
	 * EKA2L1 owns the handset orientation while JL-Mod runs inside its phone shell.
	 * Keep the reflective bridge optional so the upstream JL-Mod source still works
	 * when built as a standalone application.
	 */
	private boolean applyHostOrientation() {
		try {
			Class<?> modelClass = Class.forName("com.github.eka2l1.phone.PhoneModel");
			modelClass.getMethod("applyOrientation", android.app.Activity.class).invoke(null, this);
			Class<?> storeClass = Class.forName("com.github.eka2l1.settings.AppDataStore");
			Object store = storeClass.getMethod("getAndroidStore").invoke(null);
			String choice = (String) storeClass.getMethod("getString", String.class, String.class)
					.invoke(store, "phone-orientation", "auto");
			return isHostFrameEnabled() || !"auto".equals(choice);
		} catch (ReflectiveOperationException | LinkageError e) {
			return false;
		}
	}

	/**
	 * The JL-Mod Android library is intentionally standalone at compile time. When
	 * embedded in EKA2L1, attach its shared handset shell through this small runtime
	 * bridge so native and Java games share the optional frame and viewport editor.
	 */
	private FrameLayout createPhoneShell() {
		try {
			Class<?> modelClass = Class.forName("com.github.eka2l1.phone.PhoneModel");
			Class<?> shellClass = Class.forName("com.github.eka2l1.phone.PhoneShellLayout");
			Class<?> storeClass = Class.forName("com.github.eka2l1.settings.AppDataStore");
			Object store = storeClass.getMethod("getAndroidStore").invoke(null);
			String modelName = (String) storeClass.getMethod("getString", String.class, String.class)
					.invoke(store, "phone-shell", "ULTRA");
			Object model = modelClass.getMethod("parse", String.class).invoke(null,
					modelName);
			FrameLayout shell = (FrameLayout) shellClass.getConstructor(android.content.Context.class).newInstance(this);
			int shellId = getResources().getIdentifier("phone_shell", "id", getPackageName());
			if (shellId != 0) shell.setId(shellId);
			shellClass.getMethod("setModel", modelClass).invoke(shell, model);
			try {
				Class<?> phoneUi = Class.forName("com.github.eka2l1.phone.PhoneUi");
				boolean frameEnabled = (Boolean) phoneUi.getMethod("isFrameEnabled").invoke(null);
				shellClass.getMethod("setFrameEnabled", boolean.class).invoke(shell, frameEnabled);
			} catch (ReflectiveOperationException | LinkageError ignored) {
			}
			Class<?> listenerClass = Class.forName("com.github.eka2l1.phone.PhoneShellLayout$KeyListener");
			Object listener = java.lang.reflect.Proxy.newProxyInstance(listenerClass.getClassLoader(),
					new Class<?>[]{listenerClass}, (proxy, method, args) -> {
						if (method.getName().equals("onKey")) {
							int keyCode = toAndroidKeyCode((Integer) args[0]);
							if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
								dispatchKeyEvent(new KeyEvent((Boolean) args[1]
										? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, keyCode));
							}
						}
						return null;
					});
			shellClass.getMethod("setKeyListener", listenerClass).invoke(shell, listener);
			shell.addView(binding.getRoot());
			try {
				shellClass.getMethod("setViewportTarget", View.class).invoke(shell, binding.displayableContainer);
				Class<?> editListenerClass = Class.forName("com.github.eka2l1.phone.PhoneShellLayout$ViewportEditListener");
				Object editListener = java.lang.reflect.Proxy.newProxyInstance(editListenerClass.getClassLoader(),
						new Class<?>[]{editListenerClass}, (proxy, method, args) -> {
							if (method.getName().equals("onViewportEditChanged")) {
								boolean editing = (Boolean) args[0];
								runOnUiThread(() -> {
									cancelGamePointers();
									if (editing && ownedKeyboard != null && ownedKeyboard.getLayoutEditMode() != VirtualKeyboard.LAYOUT_EOF) ownedKeyboard.finishControlEditor();
									updateGamePresentation();
								});
							}
							return null;
						});
				shellClass.getMethod("setViewportEditListener", editListenerClass).invoke(shell, editListener);
			} catch (ReflectiveOperationException | LinkageError ignored) {
				// Older host versions keep the unmodified JL-Mod layout.
			}
			return shell;
		} catch (ReflectiveOperationException e) {
			if (isEmbeddedInEka2l1()) {
				throw new IllegalStateException("Failed to attach EKA2L1 phone shell", e);
			}
			// JL-Mod can still run by itself if loaded outside the EKA2L1 host APK.
			FrameLayout shell = new FrameLayout(this);
			shell.addView(binding.getRoot());
			return shell;
		}
	}

	private void setPhoneGameLayoutKey(int orientation) {
		if (phoneShell == null || appPath == null) return;
		try {
			phoneShell.getClass().getMethod("setGameLayoutKey", String.class).invoke(phoneShell,
					"jlmod:" + new File(appPath).getAbsolutePath() + ":" + orientation);
		} catch (ReflectiveOperationException | LinkageError ignored) {
			// Standalone JL-Mod and older host builds retain their profile layout.
		}
	}

	private void editGameViewport() {
		if (phoneShell == null || !(current instanceof Canvas)) return;
		try {
			phoneShell.getClass().getMethod("showViewportEditor").invoke(phoneShell);
		} catch (ReflectiveOperationException | LinkageError ignored) {
			Toast.makeText(this, "当前宿主不支持游戏画面编辑", Toast.LENGTH_SHORT).show();
		}
	}

	private void choosePhoneFrameMode() {
		try {
			Class<?> phoneUi = Class.forName("com.github.eka2l1.phone.PhoneUi");
			phoneUi.getMethod("chooseFrameMode", android.app.Activity.class, Runnable.class)
					.invoke(null, this, (Runnable) () -> {
						try {
							boolean enabled = (Boolean) phoneUi.getMethod("isFrameEnabled").invoke(null);
							phoneShell.getClass().getMethod("setFrameEnabled", boolean.class).invoke(phoneShell, enabled);
							if (enabled && ownedKeyboard != null && ownedKeyboard.getLayoutEditMode() != VirtualKeyboard.LAYOUT_EOF)
								ownedKeyboard.finishControlEditor();
							updateGamePresentation();
						} catch (ReflectiveOperationException | LinkageError ignored) {
						}
					});
		} catch (ReflectiveOperationException | LinkageError ignored) {
		}
	}

	private boolean isHostFrameEnabled() {
		try {
			return (Boolean) Class.forName("com.github.eka2l1.phone.PhoneUi")
					.getMethod("isFrameEnabled").invoke(null);
		} catch (ReflectiveOperationException | LinkageError ignored) { return false; }
	}

	private boolean shellFlag(String method) {
		try { return (Boolean) phoneShell.getClass().getMethod(method).invoke(phoneShell); }
		catch (ReflectiveOperationException | LinkageError ignored) { return false; }
	}

	public void cancelGamePointers() {
		if (current instanceof Canvas) ((Canvas) current).cancelPointerInput();
		if (ownedKeyboard != null) ownedKeyboard.cancel();
	}

	private void updateGamePresentation() {
		boolean canvas = current instanceof Canvas;
		boolean editing = shellFlag("isViewportEditing");
		hostControlsHidden = editing || isHostFrameEnabled();
		boolean keys = canvas && !hostControlsHidden;
		if (controlsOverlay != null && controlsOverlay != binding.overlay) {
			controlsOverlay.setVisibility(keys ? View.VISIBLE : View.GONE);
			controlsOverlay.setVisibility(keys);
		}
		if (canvas) {
			Canvas game = (Canvas) current;
			game.setHostViewportOverride(!isHostFrameEnabled() && shellFlag("hasViewportLayout"));
			game.refreshControlLayout();
		}
		invalidateOptionsMenu();
	}

	private String hostLabel(String name, String fallback) {
		int id = getResources().getIdentifier(name, "string", getPackageName());
		return id == 0 ? fallback : getString(id);
	}

	private void editControls() {
		cancelGamePointers();
		try { phoneShell.getClass().getMethod("finishViewportEditor", boolean.class).invoke(phoneShell, true); }
		catch (ReflectiveOperationException | LinkageError ignored) { }
		VirtualKeyboard vk = ContextHolder.getVk();
		if (vk == null && current instanceof Canvas) {
			microLoader.params.showKeyboard = true;
			vk = new VirtualKeyboard(microLoader.params);
			ContextHolder.setVk(vk);
			ownedKeyboard = vk;
			vk.setView(controlsOverlay);
			controlsOverlay.addLayer(vk);
			((Canvas) current).attachVirtualKeyboard(vk);
			if (!ru.playsoftware.j2meloader.config.ProfilesManager.saveConfig(microLoader.params))
				Toast.makeText(this, R.string.jlmod_error, Toast.LENGTH_SHORT).show();
		}
		if (vk != null) vk.showControlEditor();
		updateGamePresentation();
	}

	private void chooseNavigation() {
		VirtualKeyboard vk = ContextHolder.getVk();
		if (vk == null) return;
		new AlertDialog.Builder(this).setTitle(hostLabel("controls_navigation", "方向控制"))
				.setSingleChoiceItems(new String[]{hostLabel("controls_dpad", "八方向十字键"),
						hostLabel("controls_joystick", "摇杆")}, vk.getNavigationMode(), (dialog, which) -> {
					vk.setNavigationMode(which);
					vk.onLayoutChanged(VirtualKeyboard.TYPE_CUSTOM);
					dialog.dismiss();
				}).setNegativeButton(android.R.string.cancel, null).show();
	}

	private void chooseControlsOpacity() {
		VirtualKeyboard vk = ContextHolder.getVk();
		if (vk == null) return;
		int previous = vk.getAlpha();
		boolean previousForceOpacity = microLoader.params.vkForceOpacity;
		Runnable restoreOpacity = () -> {
			vk.setAlpha(previous);
			microLoader.params.vkForceOpacity = previousForceOpacity;
			ru.playsoftware.j2meloader.config.ProfilesManager.saveConfig(microLoader.params);
			if (controlsOverlay != null) controlsOverlay.postInvalidate();
		};
		SeekBar seek = new SeekBar(this);
		seek.setMax(255); seek.setProgress(previous);
		seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			public void onProgressChanged(SeekBar bar, int value, boolean fromUser) { vk.setAlpha(value); }
			public void onStartTrackingTouch(SeekBar bar) { }
			public void onStopTrackingTouch(SeekBar bar) { }
		});
		new AlertDialog.Builder(this).setTitle(hostLabel("controls_opacity", "按键透明度"))
				.setView(seek).setPositiveButton(android.R.string.ok, (d,w) -> vk.onLayoutChanged(VirtualKeyboard.TYPE_CUSTOM))
				.setNegativeButton(android.R.string.cancel, (d,w) -> restoreOpacity.run())
				.setOnCancelListener(d -> restoreOpacity.run()).show();
	}

	private int toAndroidKeyCode(int code) {
		return switch (code) {
			case 0x10 -> KeyEvent.KEYCODE_DPAD_UP;
			case 0x11 -> KeyEvent.KEYCODE_DPAD_DOWN;
			case 0x0E -> KeyEvent.KEYCODE_DPAD_LEFT;
			case 0x0F -> KeyEvent.KEYCODE_DPAD_RIGHT;
			case 0xA7 -> KeyEvent.KEYCODE_ENTER;
			case 0xA4 -> KeyEvent.KEYCODE_SOFT_LEFT;
			case 0xA5 -> KeyEvent.KEYCODE_SOFT_RIGHT;
			case 0xB4, 10 -> KeyEvent.KEYCODE_CALL;
			case 0xB5 -> KeyEvent.KEYCODE_ENDCALL;
			case 0x94 -> KeyEvent.KEYCODE_MENU;
			case 0x01 -> KeyEvent.KEYCODE_DEL;
			case '*' -> KeyEvent.KEYCODE_STAR;
			case 0x7F -> KeyEvent.KEYCODE_POUND;
			case 'A' -> KeyEvent.KEYCODE_A;
			case 'B' -> KeyEvent.KEYCODE_B;
			case ' ' -> KeyEvent.KEYCODE_SPACE;
			case '+' -> KeyEvent.KEYCODE_PLUS;
			case '-' -> KeyEvent.KEYCODE_MINUS;
			case '.' -> KeyEvent.KEYCODE_PERIOD;
			case ',' -> KeyEvent.KEYCODE_COMMA;
			case '/' -> KeyEvent.KEYCODE_SLASH;
			case ';' -> KeyEvent.KEYCODE_SEMICOLON;
			case '=' -> KeyEvent.KEYCODE_EQUALS;
			case '[' -> KeyEvent.KEYCODE_LEFT_BRACKET;
			case ']' -> KeyEvent.KEYCODE_RIGHT_BRACKET;
			default -> code >= '0' && code <= '9' ? KeyEvent.KEYCODE_0 + code - '0'
					: code >= 'C' && code <= 'Z' ? KeyEvent.KEYCODE_A + code - 'A'
					: KeyEvent.KEYCODE_UNKNOWN;
		};
	}

	public void lockNightMode() {
		int current = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		if (current == Configuration.UI_MODE_NIGHT_YES) {
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
		} else {
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
		}
	}

	@Override
	public void onPause() {
		cancelGamePointers();
		hideSoftInput();
		super.onPause();
		if (inlineHost) onInlineLifecycle(Lifecycle.Event.ON_PAUSE);
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (inlineHost) onInlineLifecycle(Lifecycle.Event.ON_RESUME);
	}

	@Override
	protected void onDestroy() {
		cancelGamePointers();
		if (ownedKeyboard != null) {
			ownedKeyboard.dispose();
			if (ContextHolder.getVk() == ownedKeyboard) ContextHolder.setVk(null);
			ownedKeyboard = null;
		}
		super.onDestroy();
		if (inlineHost) {
			inlineActive = false;
			clearInlineViews();
			ContextHolder.clearCurrentActivity(this);
			ContextHolder.clearAppContext(getApplicationContext());
		}
	}

	private void hideSoftInput() {
		if (inputMethodManager == null) return;
		View target = inlineHost ? inlineContainer : binding == null ? null : binding.displayableContainer;
		if (target == null) return;
		IBinder windowToken = target.getWindowToken();
		if (windowToken != null) inputMethodManager.hideSoftInputFromWindow(windowToken, 0);
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (!hasFocus) cancelGamePointers();
		if (!inlineHost && hasFocus && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT &&
				(isEmbeddedInEka2l1() || current instanceof Canvas)) {
			hideSystemUI();
		}
		if (inlineHost) onInlineWindowFocusChanged(hasFocus);
	}

	@SuppressLint("SourceLockedOrientationActivity")
	private void setOrientation(int orientation) {
		setRequestedOrientation(switch (orientation) {
			case ORIENTATION_DEFAULT -> SCREEN_ORIENTATION_UNSPECIFIED;
			case ORIENTATION_AUTO -> SCREEN_ORIENTATION_FULL_SENSOR;
			case ORIENTATION_PORTRAIT -> SCREEN_ORIENTATION_SENSOR_PORTRAIT;
			case ORIENTATION_LANDSCAPE -> SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
			default -> SCREEN_ORIENTATION_UNSPECIFIED;
		});
	}

	private void loadMIDlet() {
		Map<String, String> midlets;
		try {
			midlets = microLoader.loadMIDletList();
		} catch (IOException e) {
			showErrorDialog(e.toString());
			return;
		}
		int size = midlets.size();
		String[] midletsNameArray = midlets.values().toArray(new String[0]);
		String[] midletsClassArray = midlets.keySet().toArray(new String[0]);
		if (size == 0) {
			showErrorDialog("No MIDlets found");
		} else if (size == 1) {
			microLoader.loadMidlet(midletsClassArray[0], appName);
		} else {
			showMidletDialog(midletsNameArray, midletsClassArray);
		}
	}

	private void showMidletDialog(String[] names, final String[] classes) {
		AlertDialog.Builder builder = new AlertDialog.Builder(this)
				.setTitle(R.string.jlmod_select_dialog_title)
				.setItems(names, (d, n) -> {
					String clazz = classes[n];
					ErrorReporter errorReporter = ACRA.getErrorReporter();
					String report = errorReporter.getCustomData(Constants.KEY_APPCENTER_ATTACHMENT);
					StringBuilder sb = new StringBuilder();
					if (report != null) {
						sb.append(report).append("\n");
					}
					sb.append("Begin app: ").append(names[n]).append(", ").append(clazz);
					errorReporter.putCustomData(Constants.KEY_APPCENTER_ATTACHMENT, sb.toString());
					microLoader.loadMidlet(clazz, appName);
				})
				.setOnCancelListener(d -> {
					d.dismiss();
					MidletThread.notifyDestroyed();
				});
		builder.show();
	}

	void showErrorDialog(String message) {
		AlertDialog.Builder builder = new AlertDialog.Builder(this)
				.setIcon(android.R.drawable.ic_dialog_alert)
				.setTitle(R.string.jlmod_error)
				.setMessage(message)
				.setPositiveButton(android.R.string.ok, (d, w) -> MidletThread.notifyDestroyed());
		builder.setOnCancelListener(dialogInterface -> MidletThread.notifyDestroyed());
		builder.show();
	}

	private float getToolBarHeight() {
		TypedValue typedValue = new TypedValue();
		if (getTheme().resolveAttribute(androidx.appcompat.R.attr.actionBarSize, typedValue, true)) {
			return typedValue.getDimension(getResources().getDisplayMetrics());
		}
		return 0;
	}

	private void hideSystemUI() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
			int flags = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
			if (!statusBarEnabled) {
				flags |= View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_FULLSCREEN;
			}
			getWindow().getDecorView().setSystemUiVisibility(flags);
		} else if (!statusBarEnabled) {
			getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
					WindowManager.LayoutParams.FLAG_FULLSCREEN);
		}
	}

	private void showSystemUI() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
			getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
		} else {
			getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
		}
	}

	public void setCurrent(Displayable displayable) {
		if (inlineHost) {
			Displayable previous = current;
			current = displayable;
			long generation = inlinePresentationGeneration.incrementAndGet();
			ViewHandler.postEvent(() -> {
				if (generation == inlinePresentationGeneration.get() && current == displayable && inlineActive)
					setInlineCurrent(previous, displayable);
			});
			return;
		}
		ViewHandler.postEvent(new SetCurrentEvent(current, displayable));
		current = displayable;
	}

	public Displayable getCurrent() {
		return current;
	}

	public boolean isVisible() {
		return getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
	}

	public void showExitConfirmation() {
		if (inlineHost) { onInlineExitRequested(); return; }
		AlertDialog.Builder alertBuilder = new AlertDialog.Builder(this);
		DialogInterface.OnClickListener onClickListener = (d, w) -> {
			hideSoftInput();
			if (w == DialogInterface.BUTTON_NEUTRAL) {
				Config.openSettings(this, appName, appPath);
			}
			MidletThread.destroyApp();
		};
		alertBuilder.setTitle(R.string.jlmod_CONFIRMATION_REQUIRED)
				.setMessage(R.string.jlmod_FORCE_CLOSE_CONFIRMATION)
				.setPositiveButton(android.R.string.ok, onClickListener)
				.setNeutralButton(R.string.jlmod_action_settings, onClickListener)
				.setNegativeButton(android.R.string.cancel, null);
		alertBuilder.create().show();
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (inlineHost) {
			if ((event.getAction() == KeyEvent.ACTION_DOWN || event.getAction() == KeyEvent.ACTION_UP)
					&& dispatchInlineScreenActionKey(event.getKeyCode(), event.getAction() == KeyEvent.ACTION_DOWN))
				return true;
			if (event.getKeyCode() == KeyEvent.KEYCODE_MENU || event.getKeyCode() == menuKey) {
				if (event.getAction() == KeyEvent.ACTION_DOWN) {
					if (event.getRepeatCount() == 0) { event.startTracking(); return true; }
					if (event.isLongPress()) return onKeyLongPress(event.getKeyCode(), event);
				} else if (event.getAction() == KeyEvent.ACTION_UP) return onKeyUp(event.getKeyCode(), event);
			}
			if (inlineContainer != null && inlineContainer.dispatchKeyEvent(event)) return true;
			return super.dispatchKeyEvent(event);
		}
		if (event.getKeyCode() == KeyEvent.KEYCODE_MENU)
			if (current instanceof Canvas && binding.displayableContainer.dispatchKeyEvent(event)) {
				return true;
			} else if (event.getAction() == KeyEvent.ACTION_DOWN) {
				if (event.getRepeatCount() == 0) {
					event.startTracking();
					return true;
				} else if (event.isLongPress()) {
					return onKeyLongPress(event.getKeyCode(), event);
				}
			} else if (event.getAction() == KeyEvent.ACTION_UP) {
				return onKeyUp(event.getKeyCode(), event);
			}
		return super.dispatchKeyEvent(event);
	}

	@Override
	public void openOptionsMenu() {
		if (inlineHost) { cancelGamePointers(); onInlineMenuRequested(); return; }
		if (!actionBarEnabled && !isEmbeddedInEka2l1() &&
				Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT && current instanceof Canvas) {
			showSystemUI();
		}
		cancelGamePointers();
		if (isEmbeddedInEka2l1()) {
			onPrepareOptionsMenu(binding.toolbar.getMenu());
			try {
				Class.forName("com.github.eka2l1.phone.PhoneUi")
						.getMethod("showMenu", AppCompatActivity.class, Menu.class)
						.invoke(null, this, binding.toolbar.getMenu());
				return;
			} catch (ReflectiveOperationException | LinkageError ignored) { }
		}
		super.openOptionsMenu();
	}

	@Override
	public boolean onKeyLongPress(int keyCode, KeyEvent event) {
		if (keyCode == menuKey || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
			showExitConfirmation();
			return true;
		}
		return super.onKeyLongPress(keyCode, event);
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (keyCode == KeyEvent.KEYCODE_MENU) {
			return false;
		}
		return super.onKeyDown(keyCode, event);
	}

	@Override
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if ((keyCode == menuKey || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU)
				&& (event.getFlags() & (KeyEvent.FLAG_LONG_PRESS | KeyEvent.FLAG_CANCELED)) == 0) {
			openOptionsMenu();
			return true;
		}
		return super.onKeyUp(keyCode, event);
	}

	@Override
	public boolean onCreateOptionsMenu(Menu menu) {
		MenuInflater inflater = getMenuInflater();
		inflater.inflate(R.menu.jlmod_midlet_displayable, menu);
		if (actionBarEnabled) {
			MidletMenu.showAsAction(menu, R.id.action_ime_keyboard, MenuItem.SHOW_AS_ACTION_ALWAYS);
			MidletMenu.showAsAction(menu, R.id.action_take_screenshot, MenuItem.SHOW_AS_ACTION_ALWAYS);
		}
		if (inputMethodManager == null) {
			MidletMenu.visible(menu, R.id.action_ime_keyboard, false);
		}
		if (isEmbeddedInEka2l1()) {
			MidletMenu.visible(menu, R.id.action_lock_orientation, false);
			MidletMenu.visible(menu, R.id.action_save_log, false);
			menu.setGroupVisible(R.id.action_group_canvas, false);
			menu.add(Menu.NONE, MENU_PHONE_MODEL, Menu.NONE, "机型");
			menu.add(Menu.NONE, MENU_PHONE_ORIENTATION, Menu.NONE, "屏幕方向");
			menu.add(Menu.NONE, MENU_PHONE_FRAME, Menu.NONE, hostLabel("frame_mode", "设备外观"));
			menu.add(Menu.NONE, MENU_VIEWPORT_EDIT, Menu.NONE, hostLabel("viewport_edit", "调整游戏画面"));
			menu.add(Menu.NONE, MENU_CONTROLS_EDIT, Menu.NONE, hostLabel("controls_edit", "调整虚拟按键"));
			menu.add(Menu.NONE, MENU_CONTROLS_NAVIGATION, Menu.NONE, hostLabel("controls_navigation", "方向控制"));
			menu.add(Menu.NONE, MENU_CONTROLS_OPACITY, Menu.NONE, hostLabel("controls_opacity", "按键透明度"));
			menu.add(Menu.NONE, MENU_CONTROLS_FINISH, Menu.NONE, hostLabel("controls_finish", "完成按键编辑"));
		}
		if (ContextHolder.getVk() == null) {
			MidletMenu.visible(menu, R.id.action_submenu_vk, false);
		}
		return true;
	}

	private boolean isEmbeddedInEka2l1() { return embeddedHost; }

	private static boolean detectEmbeddedHost() {
		try {
			Class.forName("com.github.eka2l1.phone.PhoneModel");
			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	@Override
	public boolean onPrepareOptionsMenu(Menu menu) {
		MidletMenu.checked(menu, R.id.action_texture_dump, TextureResources.isDumpEnabled());
		MidletMenu.checked(menu, R.id.action_texture_replace, TextureResources.isReplaceEnabled());
		if (isEmbeddedInEka2l1()) {
			boolean canvas = current instanceof Canvas;
			VirtualKeyboard vk = ContextHolder.getVk();
			boolean keys = canvas && vk != null && !isHostFrameEnabled();
			menu.setGroupVisible(R.id.action_group_canvas, canvas);
			MidletMenu.visible(menu, R.id.action_submenu_vk, keys);
			MidletMenu.visible(menu, MENU_VIEWPORT_EDIT, canvas && !isHostFrameEnabled());
			MidletMenu.visible(menu, MENU_CONTROLS_EDIT, canvas && !isHostFrameEnabled());
			MidletMenu.visible(menu, MENU_CONTROLS_NAVIGATION, keys);
			MidletMenu.visible(menu, MENU_CONTROLS_OPACITY, keys);
			MidletMenu.visible(menu, MENU_CONTROLS_FINISH, keys && vk.getLayoutEditMode() != VirtualKeyboard.LAYOUT_EOF);
			MidletMenu.visible(menu, R.id.action_control_editor, false);
			MidletMenu.visible(menu, R.id.action_navigation_mode, false);
			MidletMenu.visible(menu, R.id.action_keyboard_alpha, false);
			MidletMenu.visible(menu, R.id.action_layout_edit_finish, keys && vk.getLayoutEditMode() != VirtualKeyboard.LAYOUT_EOF);
		} else if (current instanceof Canvas) {
			menu.setGroupVisible(R.id.action_group_canvas, true);
			VirtualKeyboard vk = ContextHolder.getVk();
			if (vk != null) {
				boolean visible = vk.getLayoutEditMode() != VirtualKeyboard.LAYOUT_EOF;
				MidletMenu.visible(menu, R.id.action_layout_edit_finish, visible);
			}
		} else {
			menu.setGroupVisible(R.id.action_group_canvas, false);
		}
		return true;
	}

	@Override
	public boolean onOptionsItemSelected(@NonNull MenuItem item) {
		int id = item.getItemId();
		if (id == MENU_PHONE_MODEL || id == MENU_PHONE_ORIENTATION) {
			try {
				Class<?> phoneUi = Class.forName("com.github.eka2l1.phone.PhoneUi");
				phoneUi.getMethod(id == MENU_PHONE_MODEL ? "chooseModel" : "chooseOrientation",
						android.app.Activity.class).invoke(null, this);
			} catch (ReflectiveOperationException | LinkageError ignored) {
			}
		} else if (id == MENU_PHONE_FRAME) {
			choosePhoneFrameMode();
		} else if (id == MENU_VIEWPORT_EDIT) {
			editGameViewport();
		} else if (id == MENU_CONTROLS_EDIT) {
			editControls();
		} else if (id == MENU_CONTROLS_NAVIGATION) {
			chooseNavigation();
		} else if (id == MENU_CONTROLS_OPACITY) {
			chooseControlsOpacity();
		} else if (id == MENU_CONTROLS_FINISH) {
			VirtualKeyboard vk = ContextHolder.getVk();
			if (vk != null) vk.finishControlEditor();
			invalidateOptionsMenu();
		} else if (id == R.id.action_exit_midlet) {
			showExitConfirmation();
		} else if (id == R.id.action_save_log) {
			saveLog();
		} else if (id == R.id.action_texture_dump || id == R.id.action_texture_replace) {
			try {
				TextureResources.setOptions(id == R.id.action_texture_dump
						? !TextureResources.isDumpEnabled() : TextureResources.isDumpEnabled(),
						id == R.id.action_texture_replace
						? !TextureResources.isReplaceEnabled() : TextureResources.isReplaceEnabled());
				invalidateOptionsMenu();
				Toast.makeText(this, "纹理设置已保存，请完全退出并重启游戏", Toast.LENGTH_LONG).show();
			} catch (IOException e) {
				Toast.makeText(this, "纹理设置保存失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
			}
		} else if (id == R.id.action_texture_options) {
			showTextureOptions();
		} else if (id == R.id.action_lock_orientation) {
			if (item.isChecked()) {
				VirtualKeyboard vk = ContextHolder.getVk();
				int orientation = vk != null && vk.isPhone() ? ORIENTATION_PORTRAIT : microLoader.getOrientation();
				if (!applyHostOrientation()) {
					setOrientation(orientation);
				}
				item.setChecked(false);
			} else {
				lockOrientation();
				item.setChecked(true);
			}
		} else if (id == R.id.action_ime_keyboard) {
			inputMethodManager.toggleSoftInputFromWindow(binding.displayableContainer.getWindowToken(),
					InputMethodManager.SHOW_FORCED, 0);
		} else if (id == R.id.action_take_screenshot) {
			takeScreenshot();
		} else if (id == R.id.action_limit_fps) {
			showLimitFpsDialog();
		} else if (ContextHolder.getVk() != null) {
			// Handled only when virtual keyboard is enabled
			handleVkOptions(id);
		}
		return true;
	}

	private void showTextureOptions() {
		int padding = Math.round(24 * getResources().getDisplayMetrics().density);
		LinearLayout content = new LinearLayout(this);
		content.setOrientation(LinearLayout.VERTICAL);
		content.setPadding(padding, padding / 2, padding, padding / 2);

		AppCompatCheckBox dump = new AppCompatCheckBox(this);
		dump.setText("导出游戏内部图片 PNG");
		dump.setChecked(TextureResources.isDumpEnabled());
		content.addView(dump);
		AppCompatCheckBox replace = new AppCompatCheckBox(this);
		replace.setText("启用高清 PNG 替换（整数等比放大）");
		replace.setChecked(TextureResources.isReplaceEnabled());
		content.addView(replace);

		TextView details = new TextView(this);
		details.setText("扫描当前游戏资源包，并识别运行时解码的图片；Canvas 截图和双缓冲不会作为贴图导出。"
				+ "\n高清替换保持游戏逻辑坐标；2D 缓冲按渲染倍率设置，部分直接帧缓冲 / 3D 接口保持 1×。"
				+ "\n保存后请完全退出并重启游戏。"
				+ "\n\n导出目录：\n" + TextureResources.getDumpPath()
				+ "\n\n替换目录：\n" + TextureResources.getReplacementPath());
		details.setTextIsSelectable(true);
		content.addView(details);
		ScrollView scroll = new ScrollView(this);
		scroll.addView(content);
		new AlertDialog.Builder(this)
				.setTitle("纹理资源")
				.setView(scroll)
				.setPositiveButton(android.R.string.ok, (dialog, which) -> {
					try {
						TextureResources.setOptions(dump.isChecked(), replace.isChecked());
						Toast.makeText(this, "纹理设置已保存，请完全退出并重启游戏", Toast.LENGTH_LONG).show();
					} catch (IOException e) {
						Toast.makeText(this, "纹理设置保存失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void lockOrientation() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
			setRequestedOrientation(SCREEN_ORIENTATION_LOCKED);
			return;
		}
		Configuration configuration = getResources().getConfiguration();
		int rotation = getWindowManager().getDefaultDisplay().getRotation();

		// Search for the natural position of the device
		if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
				(rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180) ||
				configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
						(rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270)) {
			// Natural position is Landscape
			setRequestedOrientation(switch (rotation) {
				case Surface.ROTATION_0 -> SCREEN_ORIENTATION_LANDSCAPE;
				case Surface.ROTATION_90 -> SCREEN_ORIENTATION_REVERSE_PORTRAIT;
				case Surface.ROTATION_180 -> SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
				case Surface.ROTATION_270 -> SCREEN_ORIENTATION_PORTRAIT;
				default -> SCREEN_ORIENTATION_UNSPECIFIED;
			});
		} else {
			// Natural position is Portrait
			setRequestedOrientation(switch (rotation) {
				case Surface.ROTATION_0 -> SCREEN_ORIENTATION_PORTRAIT;
				case Surface.ROTATION_90 -> SCREEN_ORIENTATION_LANDSCAPE;
				case Surface.ROTATION_180 -> SCREEN_ORIENTATION_REVERSE_PORTRAIT;
				case Surface.ROTATION_270 -> SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
				default -> SCREEN_ORIENTATION_UNSPECIFIED;
			});
		}
	}

	private void handleVkOptions(int id) {
		VirtualKeyboard vk = ContextHolder.getVk();
		if (id == R.id.action_control_editor) {
			editControls();
		} else if (id == R.id.action_navigation_mode) {
			chooseNavigation();
		} else if (id == R.id.action_keyboard_alpha) {
			chooseControlsOpacity();
		} else if (id == R.id.action_layout_edit_mode) {
			vk.setLayoutEditMode(VirtualKeyboard.LAYOUT_KEYS);
			Toast.makeText(this, R.string.jlmod_layout_edit_mode, Toast.LENGTH_SHORT).show();
		} else if (id == R.id.action_layout_scale_mode) {
			vk.setLayoutEditMode(VirtualKeyboard.LAYOUT_SCALES);
			Toast.makeText(this, R.string.jlmod_layout_scale_mode, Toast.LENGTH_SHORT).show();
		} else if (id == R.id.action_layout_edit_finish) {
			vk.finishControlEditor();
			Toast.makeText(this, R.string.jlmod_layout_edit_finished, Toast.LENGTH_SHORT).show();
			invalidateOptionsMenu();
		} else if (id == R.id.action_layout_switch) {
			showSetLayoutDialog();
		} else if (id == R.id.action_hide_buttons) {
			showHideButtonDialog();
		}
	}

	@SuppressLint("CheckResult")
	private void takeScreenshot() {
		microLoader.takeScreenshot(current, new SingleObserver<>() {
			@Override
			public void onSubscribe(@NonNull Disposable d) {
			}

			@Override
			public void onSuccess(@NonNull String s) {
				Toast.makeText(MicroActivity.this, getString(R.string.jlmod_screenshot_saved)
						+ " " + s, Toast.LENGTH_LONG).show();
				MediaScannerConnection.scanFile(MicroActivity.this, new String[]{s}, null, null);
			}

			@Override
			public void onError(@NonNull Throwable e) {
				e.printStackTrace();
				Toast.makeText(MicroActivity.this, R.string.jlmod_error, Toast.LENGTH_SHORT).show();
			}
		});
	}

	private void saveLog() {
		try {
			LogUtils.writeLog();
			Toast.makeText(this, R.string.jlmod_log_saved, Toast.LENGTH_SHORT).show();
		} catch (IOException e) {
			e.printStackTrace();
			Toast.makeText(this, R.string.jlmod_error, Toast.LENGTH_SHORT).show();
		}
	}

	private void showHideButtonDialog() {
		final VirtualKeyboard vk = ContextHolder.getVk();
		boolean[] states = vk.getKeysVisibility();
		boolean[] changed = states.clone();
		new AlertDialog.Builder(this)
				.setTitle(R.string.jlmod_hide_buttons)
				.setMultiChoiceItems(vk.getKeyNames(), changed, (dialog, which, isChecked) -> {})
				.setPositiveButton(android.R.string.ok, (dialog, which) -> {
					if (!Arrays.equals(states, changed)) {
						vk.setKeysVisibility(changed);
						showSaveVkAlert(true);
					}
				}).show();
	}

	private void showSaveVkAlert(boolean keepScreenPreferred) {
		AlertDialog.Builder builder = new AlertDialog.Builder(this);
		builder.setTitle(R.string.jlmod_CONFIRMATION_REQUIRED);
		builder.setMessage(R.string.jlmod_pref_vk_save_alert);
		builder.setNegativeButton(android.R.string.no, null);
		AlertDialog dialog = builder.create();

		final VirtualKeyboard vk = ContextHolder.getVk();
		if (vk.isPhone()) {
			AppCompatCheckBox cb = new AppCompatCheckBox(this);
			cb.setText(R.string.jlmod_opt_save_screen_params);
			cb.setChecked(keepScreenPreferred);

			TypedValue out = new TypedValue();
			getTheme().resolveAttribute(androidx.appcompat.R.attr.dialogPreferredPadding, out, true);
			int paddingH = getResources().getDimensionPixelOffset(out.resourceId);
			int paddingT = getResources().getDimensionPixelOffset(androidx.appcompat.R.dimen.abc_dialog_padding_top_material);
			dialog.setView(cb, paddingH, paddingT, paddingH, 0);

			dialog.setButton(dialog.BUTTON_POSITIVE, getText(android.R.string.yes), (d, w) -> {
				if (cb.isChecked()) {
					vk.saveScreenParams();
				}
				vk.onLayoutChanged(VirtualKeyboard.TYPE_CUSTOM);
			});
		} else {
			dialog.setButton(dialog.BUTTON_POSITIVE, getText(android.R.string.yes), (d, w) ->
					ContextHolder.getVk().onLayoutChanged(VirtualKeyboard.TYPE_CUSTOM));
		}
		dialog.show();
	}

	private void showSetLayoutDialog() {
		final VirtualKeyboard vk = ContextHolder.getVk();
		AlertDialog.Builder builder = new AlertDialog.Builder(this)
				.setTitle(R.string.jlmod_layout_switch)
				.setSingleChoiceItems(R.array.jlmod_PREF_VK_TYPE_ENTRIES, vk.getLayout(), null)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					vk.setLayout(((AlertDialog) d).getListView().getCheckedItemPosition());
					if (!applyHostOrientation()) setOrientation(vk.isPhone()
							? ORIENTATION_PORTRAIT : microLoader.getOrientation());
				});
		builder.show();
	}

	private void showLimitFpsDialog() {
		TextInputLayout inputLayout = JlmodDialogInputBinding.inflate(getLayoutInflater()).getRoot();
		EditText editText = Objects.requireNonNull(inputLayout.getEditText());
		editText.setHint(R.string.jlmod_unlimited);
		editText.setInputType(InputType.TYPE_CLASS_NUMBER);
		editText.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
		editText.setMaxLines(1);
		editText.setSingleLine(true);
		new AlertDialog.Builder(this)
				.setTitle(R.string.jlmod_PREF_LIMIT_FPS)
				.setView(inputLayout)
				.setPositiveButton(android.R.string.ok, (d, w) -> {
					Editable text = editText.getText();
					int fps = 0;
					try {
						fps = TextUtils.isEmpty(text) ? 0 : Integer.parseInt(text.toString().trim());
					} catch (NumberFormatException ignored) {
					}
					Canvas.setLimitFps(fps);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.setNeutralButton(R.string.jlmod_reset, ((d, which) -> Canvas.setLimitFps(-1)))
				.show();
	}

	@Override
	public boolean onContextItemSelected(@NonNull MenuItem item) {
		if (current instanceof Form) {
			((Form) current).contextMenuItemSelected(item);
		}

		return super.onContextItemSelected(item);
	}

	public void onActivityResult(int requestCode, int resultCode, Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		ContextHolder.notifyOnActivityResult(requestCode, resultCode, data);
	}

	public String getAppName() {
		return appName;
	}

	public void toast(@StringRes int message) {
		runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
	}

	private class SetCurrentEvent extends SimpleEvent {
		private final Displayable current;
		private final Displayable next;

		private SetCurrentEvent(Displayable current, Displayable next) {
			this.current = current;
			this.next = next;
		}

		@Override
		public void process() {
			closeOptionsMenu();
			if (current instanceof Canvas) ((Canvas) current).cancelPointerInput();
			if (current != null) {
				current.clearDisplayableView();
			}
			binding.displayableContainer.removeAllViews();
			ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
			LinearLayout.LayoutParams layoutParams = (LinearLayout.LayoutParams) binding.toolbar.getLayoutParams();
			int toolbarHeight = 0;
			if (next instanceof Canvas) {
				hideSystemUI();
				if (!actionBarEnabled) {
					actionBar.hide();
				} else {
					final String title = next.getTitle();
					actionBar.setTitle(title == null ? appName : title);
					toolbarHeight = (int) (getToolBarHeight() / 1.5);
					layoutParams.height = toolbarHeight;
				}
			} else {
				showSystemUI();
				actionBar.show();
				final String title = next != null ? next.getTitle() : null;
				actionBar.setTitle(title == null ? appName : title);
				toolbarHeight = (int) getToolBarHeight();
				layoutParams.height = toolbarHeight;
			}
			binding.overlay.setLocation(0, toolbarHeight);
			binding.toolbar.setLayoutParams(layoutParams);
			if (next instanceof Canvas) ((Canvas) next).setHostViewportOverride(
					!isHostFrameEnabled() && shellFlag("hasViewportLayout"));
			if (next != null) {
				binding.displayableContainer.addView(next.getDisplayableView());
			}
			binding.displayableContainer.post(MicroActivity.this::updateGamePresentation);
		}
	}
}
