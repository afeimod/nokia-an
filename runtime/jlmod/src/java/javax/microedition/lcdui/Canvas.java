/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2020 Nikita Shakarun
 * Copyright 2019-2025 Yury Kharchenko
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

package javax.microedition.lcdui;

import static android.opengl.GLES20.*;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.opengl.GLU;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.microedition.lcdui.commands.AbstractSoftKeysBar;
import javax.microedition.lcdui.event.CanvasEvent;
import javax.microedition.lcdui.event.Event;
import javax.microedition.lcdui.event.EventFilter;
import javax.microedition.lcdui.event.PointerEvent;
import javax.microedition.lcdui.event.RunnableEvent;
import javax.microedition.lcdui.graphics.CanvasView;
import javax.microedition.lcdui.graphics.CanvasWrapper;
import javax.microedition.lcdui.graphics.TextureEglView;
import javax.microedition.lcdui.graphics.LcdColorMatrix;
import javax.microedition.lcdui.graphics.ShaderProgram;
import javax.microedition.lcdui.graphics.PresentationPolicy;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;
import javax.microedition.lcdui.keyboard.KeyMapper;
import javax.microedition.lcdui.keyboard.VirtualKeyboard;
import javax.microedition.lcdui.overlay.FpsCounter;
import javax.microedition.lcdui.overlay.Layer;
import javax.microedition.lcdui.overlay.Overlay;
import javax.microedition.lcdui.overlay.OverlayView;
import javax.microedition.lcdui.skin.SkinLayer;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.config.ProfileModel;

@SuppressWarnings({"WeakerAccess", "unused"})
public abstract class Canvas extends Displayable {
	private static final String TAG = Canvas.class.getName();

	public static final int KEY_POUND = 35;
	public static final int KEY_STAR = 42;
	public static final int KEY_NUM0 = 48;
	public static final int KEY_NUM1 = 49;
	public static final int KEY_NUM2 = 50;
	public static final int KEY_NUM3 = 51;
	public static final int KEY_NUM4 = 52;
	public static final int KEY_NUM5 = 53;
	public static final int KEY_NUM6 = 54;
	public static final int KEY_NUM7 = 55;
	public static final int KEY_NUM8 = 56;
	public static final int KEY_NUM9 = 57;

	public static final int KEY_UP = -1;
	public static final int KEY_DOWN = -2;
	public static final int KEY_LEFT = -3;
	public static final int KEY_RIGHT = -4;
	public static final int KEY_FIRE = -5;
	public static final int KEY_SOFT_LEFT = -6;
	public static final int KEY_SOFT_RIGHT = -7;
	public static final int KEY_CLEAR = -8;
	public static final int KEY_SEND = -10;
	public static final int KEY_END = -11;

	public static final int UP = 1;
	public static final int LEFT = 2;
	public static final int RIGHT = 5;
	public static final int DOWN = 6;
	public static final int FIRE = 8;
	public static final int GAME_A = 9;
	public static final int GAME_B = 10;
	public static final int GAME_C = 11;
	public static final int GAME_D = 12;

	private static ProfileModel settings;
	private static boolean parallelRedraw;
	private static volatile int fpsLimit;
	// -1 follows the game's JL-Mod profile; 0 explicitly removes the host cap.
	private static volatile int presentationFpsOverride = -1;
	private static volatile PresentationPolicy presentationGraphicsOverride;
	private static volatile boolean presentationStretch;
	private static volatile LcdColorMatrix hostLcdColorMatrix = LcdColorMatrix.IDENTITY;
	private static volatile float[] hostPresentationPixelScale = {1.0f, 1.0f};
	// Weak references do not keep hidden or previous MIDlet canvases alive.
	private static final Set<Canvas> liveCanvases = Collections.newSetFromMap(new WeakHashMap<Canvas, Boolean>());
	private volatile PresentationPolicy presentationGraphics = presentationGraphicsOverride;
	private volatile String appliedFilterStatus = "等待首帧";
	private static boolean screenshotRawMode;

	private final Object bufferLock = new Object();
	private final Object surfaceLock = new Object();
	// Never acquired by UI lifecycle callbacks; native Surface waits stay off their lock.
	private final Object softwareDrawLock = new Object();
	private final AtomicBoolean sourceFramePending = new AtomicBoolean();
	private volatile boolean sourceFrameRequested;
	private final PaintEvent paintEvent = new PaintEvent();
	private final SoftBar softBar = new SoftBar();
	private final CanvasWrapper canvasWrapper = new CanvasWrapper(settings.screenFilter);
	// Both software output and mode 2 framebuffer drawing hold surfaceLock.
	// SurfaceView.draw CLEAR hole punching stays outside this content-only layer.
	private final Paint lcdContentPaint = new Paint();
	private LcdColorMatrix appliedSurfaceLcdColor;
	private final RectF virtualScreen = new RectF();

	protected int width, height;
	protected int maxHeight;
	private LinearLayout layout;
	private volatile View innerView;
	// UI-thread owned. The Surface buffer can be physical-sized while the View stays logical.
	private int fixedSurfaceWidth, fixedSurfaceHeight;
	private volatile Surface surface;
	private volatile long surfaceGeneration;
	private volatile GLRenderer renderer;
	private TextureEglView textureEglView;
	private int displayWidth;
	private int displayHeight;
	private boolean fullscreen;
	private volatile boolean visible;
	private boolean sizeChangedCalled;
	// Rendering buffers belong to this Canvas, including their HD backing scale.
	// A static buffer could retain a previous game's 1x/2x configuration.
	private volatile Image offscreen;
	private volatile Image offscreenCopy;
	private int onX, onY, onWidth, onHeight;
	private int logicalLayoutHeight;
	private float logicalSoftBarTextScale = 1.0f;
	private final Handler presentationHandler = new Handler(Looper.getMainLooper());
	private final PresentationFrameLimiter presentationLimiter = new PresentationFrameLimiter();
	private boolean presentationPending;
	private final Runnable presentFrame = () -> {
		synchronized (presentationLimiter) {
			presentationPending = false;
			presentationLimiter.presented(System.nanoTime());
		}
		flushToScreen();
	};
	private Handler uiHandler;
	private Overlay overlay;
	private FpsCounter fpsCounter;
	private boolean skipLeftSoft;
	private boolean skipRightSoft;
	private boolean hostViewportOverride;
	private int hostLogicalWidth, hostLogicalHeight, hostLogicalContentHeight;
	private ViewCallbacks viewCallbacks;
	private final Map<Integer, ActivePointer> activePointers = new HashMap<>();
	private static final int POINTER_IGNORED = 0, POINTER_CONTROL = 1, POINTER_GAME = 2;

	private static final class ActivePointer {
		final int owner;
		int x, y;
		ActivePointer(int owner) { this.owner = owner; }
	}

	protected Canvas() {
		this(settings.forceFullscreen);
	}

	protected Canvas(boolean fullscreen) {
		this.fullscreen = fullscreen;
		super.softBar = softBar;
		if (presentationGraphics != null || settings.graphicsMode == 1) {
			renderer = new GLRenderer();
		}
		if (parallelRedraw) {
			uiHandler = new Handler(Looper.getMainLooper(), msg -> repaintScreen());
		}
		displayWidth = ContextHolder.getDisplayWidth();
		displayHeight = ContextHolder.getDisplayHeight();
		updateSize();
		synchronized (liveCanvases) {
			presentationGraphics = presentationGraphicsOverride;
			liveCanvases.add(this);
		}
	}

	/**
	 * Host LCD matrix for independent Surface output only. Android row-major 4x5, biases 0..255.
	 * A copied immutable snapshot crosses UI/render threads; null/identity removes the effect.
	 * Mode 2 wraps only its onDraw framebuffer, after SurfaceView.draw has punched its hole.
	 * SIS TextureView receives its matrix from the host parent instead.
	 */
	public static void setHostLcdColorMatrix(float[] matrix) {
		LcdColorMatrix next = LcdColorMatrix.fromAndroid(matrix);
		if (next.sameAs(hostLcdColorMatrix)) return;
		hostLcdColorMatrix = next;
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) canvas.presentationHandler.post(() -> {
			if (canvas.visible) {
				canvas.flushToScreen(); // refresh even when the MIDlet producer is paused
				OverlayView controls = canvas.softBar.overlayView;
				if (controls != null) controls.postInvalidate();
			}
		});
	}

	/** Immutable host snapshot for inline overlays inside a Surface-containing View branch. */
	public static LcdColorMatrix getHostLcdColorTransform() {
		PresentationPolicy policy = presentationGraphicsOverride;
		return policy != null && policy.upscale == 1 ? LcdColorMatrix.IDENTITY : hostLcdColorMatrix;
	}

	/** Update real raster sampling and the separate presentation filter for live canvases. */
	public static void setPresentationGraphicsOverride(String filter, int renderScale) {
		RenderScalePolicy.validate(renderScale);
		PresentationPolicy policy = filter == null ? null : new PresentationPolicy(PresentationPolicy.effectiveFilter(filter, renderScale), renderScale);
		TextureResources.setRenderScale(renderScale);
		presentationGraphicsOverride = policy;
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) {
			canvas.presentationGraphics = policy;
			if (canvas.visible) Display.postEvent(RunnableEvent.getInstance(canvas::refreshPresentationSampling));
		}
	}

	/** Change the inline guest's logical Canvas resolution without changing the LCD viewport. */
	public static void setHostLogicalResolution(int logicalWidth, int logicalHeight) {
		if (logicalWidth < 64 || logicalWidth > 1280 || logicalHeight < 64 || logicalHeight > 1280)
			throw new IllegalArgumentException("Host logical resolution must be 64..1280 pixels per axis");
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) {
			if (!canvas.hostViewportOverride) continue;
			canvas.presentationHandler.post(() -> {
				int oldWidth = canvas.width, oldHeight = canvas.height;
				canvas.hostLogicalWidth = logicalWidth;
				canvas.hostLogicalHeight = logicalHeight;
				// A logical size change invalidates the cached height below the soft bar.
				canvas.hostLogicalContentHeight = 0;
				canvas.cancelPointerInput();
				if (canvas.displayWidth > 0 && canvas.displayHeight > 0) canvas.updateSize();
				if (oldWidth != canvas.width || oldHeight != canvas.height)
					Display.postEvent(CanvasEvent.getInstance(canvas, CanvasEvent.SIZE_CHANGED, canvas.width, canvas.height));
				canvas.flushToScreen();
			});
		}
	}

	/** Host display mode; guest dimensions, raster scale and profile remain unchanged. */
	public static void setPresentationStretch(boolean stretch) {
		if (presentationStretch == stretch) return;
		presentationStretch = stretch;
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) canvas.presentationHandler.post(() -> {
			canvas.cancelPointerInput();
			// The host settings page detaches the game. Recompute retained geometry
			// even while hidden: a same-size Surface reattach does not updateSize().
			if (canvas.displayWidth > 0 && canvas.displayHeight > 0) canvas.updateSize();
			if (canvas.visible) canvas.flushToScreen();
		});
	}

	private void refreshPresentationSampling() {
		// Same callback boundary as paint(), also safe in the optional immediate-event mode.
		synchronized (paintEvent) {
			synchronized (bufferLock) {
				synchronized (Image.RENDER_LOCK) {
					if (offscreen != null) offscreen.ensureRenderScale();
					if (offscreenCopy != null) offscreenCopy.ensureRenderScale();
					if (renderer != null && offscreenCopy != null && displayWidth > 0 && displayHeight > 0) {
						float[] uv = textureLimits(offscreenCopy);
						renderer.updateSize(2f * virtualScreen.left / displayWidth - 1f,
								1f - 2f * virtualScreen.top / displayHeight,
								2f * virtualScreen.right / displayWidth - 1f,
								1f - 2f * virtualScreen.bottom / displayHeight, uv[1], uv[0]);
					}
				}
			}
			repaintInternal();
		}
		// A paused producer still presents the changed filter/backing immediately.
		flushToScreen();
	}

	private boolean presentationBitmapFilter() {
		PresentationPolicy policy = presentationGraphics;
		return policy == null ? settings.screenFilter : "linear".equals(policy.filterKey);
	}

	/** Host UI status, including the producer target rather than just the presentation copy. */
	public static String getRenderScaleStatus() {
		int requested = TextureResources.renderScale();
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) {
			if (!canvas.visible) continue;
			int applied = canvas.getAppliedRenderScale();
			String reason = canvas.getRenderScaleFallbackReason();
			if ("legacy-bitmap-access".equals(reason))
				return "请求 " + requested + "×；直接帧缓冲 / 3D 兼容路径保持 1×";
			if ("legacy-source-1x".equals(reason))
				return "请求 " + requested + "×；2D 缓冲 " + applied + "×，部分直接帧缓冲 / 3D 来源保持 1×";
			if (reason != null)
				return "请求 " + requested + "×；当前实际 " + applied + "×（缓冲分配限制）";
			return "请求 " + requested + "×；当前 2D 渲染 " + applied + "×";
		}
		return "请求 " + requested + "×；将在游戏绘制时应用";
	}

	/** Last GL-thread result; reports actual fallback instead of just the saved choice. */
	public static String getPresentationStatus() {
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) {
			if (canvas.visible) return canvas.appliedFilterStatus;
		}
		return "尚无运行中的 Java 画面";
	}

	public int getRequestedRenderScale() { return TextureResources.renderScale(); }

	/** Canvas.paint target scale; GameCanvas/offscreen legacy sources can independently fall back. */
	public int getAppliedRenderScale() {
		synchronized (Image.RENDER_LOCK) {
			return offscreen == null ? (offscreenCopy == null ? 1 : offscreenCopy.getPixelsPerUnit())
					: offscreen.getPixelsPerUnit();
		}
	}

	public String getRenderScaleFallbackReason() {
		synchronized (Image.RENDER_LOCK) {
			return offscreen == null ? null : offscreen.getRenderScaleFallbackReason();
		}
	}

	/**
	 * Host-local coordinate to final physical pixel scale. Set before host measurement
	 * and launch. This is the final scale, including every ancestor transform, and never
	 * changes guest dimensions. GL surfaces get a separate physical-sized output buffer.
	 */
	public static void setHostPresentationPixelScale(float sx, float sy) {
		if (!(sx > 0) || !(sy > 0) || Float.isInfinite(sx) || Float.isInfinite(sy))
			throw new IllegalArgumentException("Host pixel scales must be positive and finite");
		float[] previous = hostPresentationPixelScale;
		if (previous[0] == sx && previous[1] == sy) return;
		hostPresentationPixelScale = new float[]{sx, sy};
		ArrayList<Canvas> canvases;
		synchronized (liveCanvases) { canvases = new ArrayList<>(liveCanvases); }
		for (Canvas canvas : canvases) canvas.presentationHandler.post(() -> {
			// Ancestor axes can change without a local View resize; refit the quad too.
			if (canvas.hostViewportOverride && canvas.displayWidth > 0 && canvas.displayHeight > 0) {
				canvas.cancelPointerInput();
				// updateSize only publishes geometry and updates the presentation copy under
				// bufferLock. paintEvent is held across guest paint(), so the UI must not take it.
				canvas.updateSize();
			}
			canvas.updatePresentationSurfaceSize();
		});
	}

	/** Keep the display backing independent of the guest raster and the local touch bounds. */
	private void updatePresentationSurfaceSize() {
		TextureEglView view = textureEglView;
		if (view == null) return;
		float[] axes = hostPresentationPixelScale;
		view.setDisplayPixelScale(hostViewportOverride ? axes[0] : 1f, hostViewportOverride ? axes[1] : 1f);
	}

	/** Set before launching a MIDlet; never sleeps on its update/repaint thread. */
	public static void setPresentationFpsOverride(int limit) {
		if (limit < -1) throw new IllegalArgumentException("Invalid presentation FPS limit");
		presentationFpsOverride = limit;
		fpsLimit = limit >= 0 ? limit : settings == null ? 0 : settings.fpsLimit;
	}

	public static void setLimitFps(int fpsLimit) {
		Canvas.fpsLimit = fpsLimit == -1 ? settings.fpsLimit : fpsLimit;
	}

	public static void setScreenshotRawMode(boolean enable) {
		screenshotRawMode = enable;
	}

	public static void setSettings(ProfileModel settings) {
		Canvas.settings = settings;
		fpsLimit = presentationFpsOverride >= 0 ? presentationFpsOverride : settings.fpsLimit;
		int mode = settings.graphicsMode;
		parallelRedraw = (mode == 0 || mode == 3) && settings.parallelRedrawScreen;
	}

	public int getKeyCode(int gameAction) {
		int res = KeyMapper.getKeyCode(gameAction);
		if (res != Integer.MAX_VALUE) {
			return res;
		} else {
			throw new IllegalArgumentException("unknown game action " + gameAction);
		}
	}

	public int getGameAction(int keyCode) {
		return KeyMapper.getGameAction(keyCode);
	}

	public String getKeyName(int keyCode) {
		String res = KeyMapper.getKeyName(keyCode);
		if (res != null) {
			return res;
		} else {
			throw new IllegalArgumentException("unknown keycode " + keyCode);
		}
	}

	public void postKeyPressed(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && softBar.fireLeftSoft()) {
			skipLeftSoft = true;
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && softBar.fireRightSoft()) {
			skipRightSoft = true;
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_PRESSED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public void postKeyReleased(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && skipLeftSoft) {
			skipLeftSoft = false;
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && skipRightSoft) {
			skipRightSoft = false;
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_RELEASED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public void postKeyRepeated(int keyCode) {
		if (keyCode == KEY_SOFT_LEFT && skipLeftSoft) {
			return;
		} else if (keyCode == KEY_SOFT_RIGHT && skipRightSoft) {
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this,
				CanvasEvent.KEY_REPEATED,
				KeyMapper.convertKeyCode(keyCode)));
	}

	public void doShowNotify() {
		visible = true;
		showNotify();
	}

	public void doHideNotify() {
		hideNotify();
		visible = false;
	}

	public void onDraw(android.graphics.Canvas canvas) {
		if (settings.graphicsMode != 2) return; // Fix for Android Pie
		// Do not wrap CanvasView.draw: its SurfaceView superclass must CLEAR the parent directly.
		// Only our actual framebuffer/background are converted, once, inside onDraw.
		synchronized (surfaceLock) {
			int lcdLayer = beginLcdContentLayer(canvas);
			try {
				CanvasWrapper g = canvasWrapper;
				g.setFilterBitmap(presentationBitmapFilter());
				g.bind(canvas);
				g.clear(settings.screenBackgroundColor | Color.BLACK);
				SkinLayer skinLayer = SkinLayer.getInstance();
				int p = hostViewportOverride || skinLayer != null && skinLayer.hasDisplayFrame() ? 0 : settings.screenPadding;
				canvas.clipRect(p, p, displayWidth - p, displayHeight - p);
				synchronized (bufferLock) {
					offscreenCopy.getRenderBitmap().prepareToDraw();
					g.drawImage(offscreenCopy, virtualScreen);
				}
			} finally {
				if (lcdLayer >= 0) canvas.restoreToCount(lcdLayer);
			}
		}
		if (fpsCounter != null) {
			fpsCounter.increment();
		}
	}

	public Single<Bitmap> getScreenshot() {
		if (renderer != null && !screenshotRawMode) {
			return renderer.takeScreenShot();
		}
		return Single.create(emitter -> {
			Bitmap bitmap;
			if (screenshotRawMode) {
				synchronized (bufferLock) {
					// Raw screenshots expose rendered pixels, not the logical MIDP grid.
					// Do not crop a 2x framebuffer using its logical dimensions.
					synchronized (Image.RENDER_LOCK) {
						Rect source = offscreenCopy.getPhysicalBounds();
						bitmap = Bitmap.createBitmap(offscreenCopy.getRenderBitmap(), source.left, source.top,
								source.width(), source.height());
					}
				}
			} else {
				int captureWidth = Math.max(1, onWidth), captureHeight = Math.max(1, onHeight);
				bitmap = Bitmap.createBitmap(captureWidth, captureHeight, Bitmap.Config.ARGB_8888);
				CanvasWrapper capture = new CanvasWrapper(presentationBitmapFilter());
				capture.bind(new android.graphics.Canvas(bitmap));
				synchronized (bufferLock) {
					capture.drawImage(offscreenCopy, new RectF(0, 0, captureWidth, captureHeight));
				}
			}
			emitter.onSuccess(bitmap);
		});
	}

	private boolean checkSizeChanged() {
		int tmpWidth = width;
		int tmpHeight = height;
		updateSize();
		return width != tmpWidth || height != tmpHeight;
	}

	/**
	 * Update the size and position of the virtual screen relative to the real one.
	 */
	public void updateSize() {
		// We turn the sizes of the virtual screen into the sizes of the visible canvas.
		// At the same time, we take into account that one or both virtual sizes can be less
		// than zero, which means auto-selection of this size so that the resulting canvas
		// has the same aspect ratio as the actual screen of the device.
		int scaledDisplayWidth;
		int scaledDisplayHeight;

		int padding = hostViewportOverride ? 0 : settings.screenPadding;
		SkinLayer skinLayer = hostViewportOverride ? null : SkinLayer.getInstance();
		if (skinLayer != null && skinLayer.hasDisplayFrame()) {
			skinLayer.resize(virtualScreen, 0, 0, displayWidth, displayHeight);
			scaledDisplayWidth = (int) virtualScreen.width();
			scaledDisplayHeight = (int) virtualScreen.height();
		} else {
			scaledDisplayWidth = displayWidth - padding * 2;
			VirtualKeyboard vk = ContextHolder.getVk();
			boolean isPhoneSkin = !hostViewportOverride && vk != null && vk.isPhone();

			// if phone keyboard layout is active, then scale down the virtual screen
			if (isPhoneSkin) {
				float vkHeight = vk.getPhoneKeyboardHeight(displayWidth, displayHeight);
				scaledDisplayHeight = (int) (displayHeight - vkHeight - 1) - settings.screenPadding;
			} else {
				scaledDisplayHeight = displayHeight - padding * 2;
			}
		}

		if (settings.screenWidth > 0) {
			if (settings.screenHeight > 0) {
				// the width and height of the canvas are strictly set
				width = settings.screenWidth;
				height = settings.screenHeight;
			} else {
				// only the canvas width is set
				// height is selected by the ratio of the real screen
				width = settings.screenWidth;
				height = scaledDisplayHeight * settings.screenWidth / scaledDisplayWidth;
			}
		} else {
			if (settings.screenHeight > 0) {
				// only the canvas height is set
				// width is selected by the ratio of the real screen
				width = scaledDisplayWidth * settings.screenHeight / scaledDisplayHeight;
				height = settings.screenHeight;
			} else {
				// nothing is set - screen-sized canvas
				width = scaledDisplayWidth;
				height = scaledDisplayHeight;
			}
		}

		if (hostViewportOverride) {
			if (hostLogicalWidth > 0 && hostLogicalHeight > 0) {
				width = hostLogicalWidth; height = hostLogicalHeight;
			} else {
				hostLogicalWidth = width; hostLogicalHeight = height;
			}
		}

		// We turn the size of the canvas into the size of the image
		// that will be displayed on the screen of the device.
		int scaleRatio = hostViewportOverride ? 100 : settings.screenScaleRatio;
		switch (hostViewportOverride ? 2 : settings.screenScaleType) {
			case 0 -> {
				// without scaling
				onWidth = width;
				onHeight = height;
			}
			case 1 -> {
				// try to fit in width
				onWidth = scaledDisplayWidth;
				onHeight = height * scaledDisplayWidth / width;
				if (onHeight > scaledDisplayHeight) {
					// if height is too big, then fit in height
					onHeight = scaledDisplayHeight;
					onWidth = width * scaledDisplayHeight / height;
				}
				if (scaleRatio > 100) {
					scaleRatio = 100;
				}
			}
			case 2 -> {
				// scaling without preserving the aspect ratio:
				// just stretch the picture to full screen
				onWidth = scaledDisplayWidth;
				onHeight = scaledDisplayHeight;
				if (scaleRatio > 100) {
					scaleRatio = 100;
				}
			}
		}

		onWidth = onWidth * scaleRatio / 100;
		onHeight = onHeight * scaleRatio / 100;

		switch (hostViewportOverride ? 2 : settings.screenGravity) {
			case 0 -> { // left
				onX = 0;
				onY = (scaledDisplayHeight - onHeight) / 2;
			}
			case 1 -> { // top
				onX = (scaledDisplayWidth - onWidth) / 2;
				onY = 0;
			}
			case 2 -> { // center
				onX = (scaledDisplayWidth - onWidth) / 2;
				onY = (scaledDisplayHeight - onHeight) / 2;
			}
			case 3 -> { // right
				onX = scaledDisplayWidth - onWidth;
				onY = (scaledDisplayHeight - onHeight) / 2;
			}
			case 4 -> { // bottom
				onX = (scaledDisplayWidth - onWidth) / 2;
				onY = scaledDisplayHeight - onHeight;
			}
		}

		if (skinLayer != null && skinLayer.hasDisplayFrame()) {
			onX += virtualScreen.left;
			onY += virtualScreen.top;
		} else {
			onX += padding;
			onY += padding;
		}

		// calculate the maximum height
		maxHeight = height;

		// calculate the current height
		if (presentationGraphics != null) softBar.textScale = logicalSoftBarTextScale;
		softBar.resize();
		float softBarHeight = softBar.bounds.height();
		if (softBarHeight > 0) {
			float scaleY = (float) onHeight / height;
			if (hostViewportOverride) {
				if (hostLogicalContentHeight <= 0)
					hostLogicalContentHeight = Math.max(1, (int) (height - softBarHeight / scaleY));
				height = hostLogicalContentHeight;
			} else {
				height = (int) (height - softBarHeight / scaleY);
			}
			onHeight -= softBarHeight;
		}

		logicalLayoutHeight = onHeight;
		logicalSoftBarTextScale = softBar.textScale;
		// Host geometry is independent of whether a display filter is enabled.
		if (presentationGraphics != null || hostViewportOverride) {
			// Fit only after the existing guest/softbar size calculation. Changing the
			// scale type earlier would change getHeight() for non-fullscreen MIDlets.
			// Apply the host fit/stretch choice only to presentation, after guest sizing.
			// Ancestors may stretch host-local LCD axes independently. Fit in final
			// physical pixels, then return to local coordinates for rendering and input.
			float[] pixelScale = hostPresentationPixelScale;
			int[] fitted = PresentationPolicy.layoutInHostPixels(width, height, Math.max(1, scaledDisplayWidth),
					Math.max(1, scaledDisplayHeight - (int) Math.ceil(softBarHeight)),
					hostViewportOverride ? pixelScale[0] : 1.0f,
					hostViewportOverride ? pixelScale[1] : 1.0f, presentationStretch);
			int originX = skinLayer != null && skinLayer.hasDisplayFrame() ? (int) virtualScreen.left : padding;
			int originY = skinLayer != null && skinLayer.hasDisplayFrame() ? (int) virtualScreen.top : padding;
			onWidth = fitted[0]; onHeight = fitted[1];
			onX = originX + (scaledDisplayWidth - onWidth) / 2;
			onY = originY + (scaledDisplayHeight - onHeight - (int) Math.ceil(softBarHeight)) / 2;
			softBar.bounds.set(onX, onY + onHeight, onX + onWidth, onY + onHeight + softBarHeight);
			softBar.textScale = Math.min(softBar.textScale,
					(float) onWidth / Math.max(1, Math.min(displayWidth, displayHeight)));
		}
		virtualScreen.set(onX, onY, onX + onWidth, onY + onHeight);

		synchronized (bufferLock) {
			if (offscreenCopy == null) {
				offscreenCopy = Image.createImage(width, maxHeight);
			}
			if (offscreenCopy.getWidth() != width || offscreenCopy.getHeight() != height) {
				offscreenCopy.setSize(width, height);
			}
		}
		refreshControlLayout();
		if (skinLayer != null && !skinLayer.hasDisplayFrame()) {
			skinLayer.resize(virtualScreen, 0, 0, displayWidth, displayHeight);
		}

		if (renderer != null) {
			float gl = 2.0f * virtualScreen.left / displayWidth - 1.0f;
			float gt = 1.0f - 2.0f * virtualScreen.top / displayHeight;
			float gr = 2.0f * virtualScreen.right / displayWidth - 1.0f;
			float gb = 1.0f - 2.0f * virtualScreen.bottom / displayHeight;
			// Bitmap capacity may exceed the active logical area after hiding the
			// soft bar. UVs address physical pixels, including the HD backing scale.
			float[] textureLimits;
			synchronized (bufferLock) {
				textureLimits = textureLimits(offscreenCopy);
			}
			renderer.updateSize(gl, gt, gr, gb, textureLimits[1], textureLimits[0]);
		}
		repaintInternal();
	}

	/** Render a custom host viewport without overwriting the saved JL-Mod profile. */
	public void setHostViewportOverride(boolean enabled) {
		if (hostViewportOverride == enabled) return;
		cancelPointerInput();
		hostLogicalWidth = enabled ? width : 0;
		hostLogicalHeight = enabled ? maxHeight : 0;
		hostLogicalContentHeight = 0;
		if (enabled && height > 0 && maxHeight > 0) {
			if (!fullscreen) hostLogicalContentHeight = height;
			else if (logicalLayoutHeight > 0) hostLogicalContentHeight = Math.max(1, maxHeight
					- (int) (canvasWrapper.getTextHeight() * logicalSoftBarTextScale * height / logicalLayoutHeight));
		}
		hostViewportOverride = enabled;
		presentationHandler.post(this::updatePresentationSurfaceSize);
		if (displayWidth > 0 && displayHeight > 0 && checkSizeChanged()) {
			Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SIZE_CHANGED, width, height));
		}
	}

	/** Rebase game layers locally; keyboard bounds use the full host window. */
	public void refreshControlLayout() {
		if (innerView == null) return;
		MicroActivity activity = ContextHolder.getActivity();
		OverlayView gameOverlay = activity.getControlsOverlay();
		SkinLayer configuredSkin = SkinLayer.getInstance();
		if (gameOverlay != null && configuredSkin != null) gameOverlay.post(() -> {
			if (activity.getCurrent() != this) return;
			if (hostViewportOverride) gameOverlay.removeLayer(configuredSkin);
			else gameOverlay.addLayer(configuredSkin, 0);
			gameOverlay.postInvalidate();
		});
		if (gameOverlay != null && gameOverlay.getParent() instanceof ViewGroup) {
			ViewGroup root = (ViewGroup) gameOverlay.getParent();
			android.view.ViewParent parent = innerView.getParent();
			while (parent != null && parent != root) parent = parent.getParent();
			if (parent == root) {
				Rect rect = new Rect(); innerView.getDrawingRect(rect);
				root.offsetDescendantRectToMyCoords(innerView, rect);
				gameOverlay.setLocation(rect.left - gameOverlay.getLeft(), rect.top - gameOverlay.getTop());
				gameOverlay.postInvalidate();
			}
		}
		OverlayView controls = activity.getControlsOverlay();
		if (overlay == null || controls == null || controls.getWidth() <= 0 || controls.getHeight() <= 0) return;
		if (controls == gameOverlay) {
			overlay.resize(new RectF(0, 0, displayWidth, displayHeight), onX, onY,
					onX + onWidth, onY + onHeight + softBar.bounds.height());
			return;
		}
		int[] gamePosition = new int[2], controlPosition = new int[2];
		innerView.getLocationOnScreen(gamePosition); controls.getLocationOnScreen(controlPosition);
		float x = gamePosition[0] - controlPosition[0], y = gamePosition[1] - controlPosition[1];
		overlay.resize(new RectF(0, 0, controls.getWidth(), controls.getHeight()),
				x + onX, y + onY, x + onX + onWidth, y + onY + onHeight + softBar.bounds.height());
	}

	public void attachVirtualKeyboard(VirtualKeyboard keyboard) {
		cancelPointerInput();
		overlay = keyboard;
		keyboard.setTarget(this);
		refreshControlLayout();
	}

	public boolean dispatchControlTouch(View source, MotionEvent event) {
		return viewCallbacks != null && routePointerEvent(source, event);
	}

	/** Pair every MIDlet press when canceling. Pointer ownership is Android UI-thread owned. */
	public void cancelPointerInput() {
		// A MIDlet is allowed to synchronize on its Canvas in paint/key callbacks.
		// Never acquire that guest-owned monitor while dispatching a MotionEvent.
		if (Looper.myLooper() != Looper.getMainLooper()) {
			presentationHandler.post(this::cancelPointerInput);
			return;
		}
		for (Map.Entry<Integer, ActivePointer> entry : activePointers.entrySet()) {
			ActivePointer pointer = entry.getValue();
			if (pointer.owner == POINTER_GAME) PointerEvent.sendReleased(this, entry.getKey(), pointer.x, pointer.y);
		}
		activePointers.clear();
		if (overlay != null) overlay.cancel();
	}

	private boolean routePointerEvent(View source, MotionEvent event) {
		if (innerView == null) return false;
		int action = event.getActionMasked();
		OverlayView controls = ContextHolder.getActivity().getControlsOverlay();
		Overlay keys = controls == null ? null : overlay;
		int[] sourcePosition = new int[2], gamePosition = new int[2], controlPosition = new int[2];
		source.getLocationOnScreen(sourcePosition); innerView.getLocationOnScreen(gamePosition);
		if (controls == ContextHolder.getActivity().getControlsOverlay()) {
			controlPosition[0] = gamePosition[0]; controlPosition[1] = gamePosition[1];
		} else if (controls != null) controls.getLocationOnScreen(controlPosition);
		float gameDx = sourcePosition[0] - gamePosition[0], gameDy = sourcePosition[1] - gamePosition[1];
		float keyDx = sourcePosition[0] - controlPosition[0], keyDy = sourcePosition[1] - controlPosition[1];
		if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
			if (action == MotionEvent.ACTION_DOWN) { cancelPointerInput(); if (keys != null) keys.show(); }
			int index = event.getActionIndex(), id = event.getPointerId(index);
			float x = event.getX(index), y = event.getY(index);
			boolean handled = keys != null && keys.pointerPressed(id, x + keyDx, y + keyDy);
			if (keys instanceof VirtualKeyboard) handled |= ((VirtualKeyboard) keys).checkPointerHandled(id);
			ActivePointer pointer = new ActivePointer(handled ? POINTER_CONTROL
					: settings.touchInput && virtualScreen.contains(x + gameDx, y + gameDy) ? POINTER_GAME : POINTER_IGNORED);
			activePointers.put(id, pointer);
			if (pointer.owner == POINTER_GAME) {
				pointer.x = convertPointerX(x + gameDx); pointer.y = convertPointerY(y + gameDy);
				PointerEvent.sendPressed(this, id, pointer.x, pointer.y);
			}
		} else if (action == MotionEvent.ACTION_MOVE) {
			for (int h = 0; h <= event.getHistorySize(); h++) {
				for (int p = 0; p < event.getPointerCount(); p++) {
					int id = event.getPointerId(p); ActivePointer pointer = activePointers.get(id);
					if (pointer == null) continue;
					float x = h < event.getHistorySize() ? event.getHistoricalX(p, h) : event.getX(p);
					float y = h < event.getHistorySize() ? event.getHistoricalY(p, h) : event.getY(p);
					if (pointer.owner == POINTER_CONTROL && keys != null) keys.pointerDragged(id, x + keyDx, y + keyDy);
					else if (pointer.owner == POINTER_GAME) {
						pointer.x = convertPointerX(x + gameDx); pointer.y = convertPointerY(y + gameDy);
						PointerEvent.sendDragged(this, id, pointer.x, pointer.y);
					}
				}
			}
		} else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
			int index = event.getActionIndex(), id = event.getPointerId(index);
			ActivePointer pointer = activePointers.remove(id);
			float x = event.getX(index), y = event.getY(index);
			if (pointer != null && pointer.owner == POINTER_CONTROL && keys != null) keys.pointerReleased(id, x + keyDx, y + keyDy);
			else if (pointer != null && pointer.owner == POINTER_GAME) PointerEvent.sendReleased(this, id,
					convertPointerX(x + gameDx), convertPointerY(y + gameDy));
			if (action == MotionEvent.ACTION_UP && keys != null) keys.hide();
		} else if (action == MotionEvent.ACTION_CANCEL) cancelPointerInput();
		else return false;
		return true;
	}

	/** Active UV extent; logical image bounds must never be used as texture pixels. */
	static float[] textureLimits(Image image) {
		synchronized (Image.RENDER_LOCK) {
			Rect active = image.getPhysicalBounds();
			Bitmap bitmap = image.getRenderBitmap();
			return new float[]{(float) active.width() / bitmap.getWidth(),
					(float) active.height() / bitmap.getHeight()};
		}
	}

	/**
	 * Convert the screen coordinates of the pointer into the virtual ones.
	 *
	 * @param x the pointer coordinate on the real screen
	 * @return the corresponding pointer coordinate on the virtual screen
	 */
	private int convertPointerX(float x) {
		return (int) ((x - onX) * width / onWidth);
	}

	/**
	 * Convert the screen coordinates of the pointer into the virtual ones.
	 *
	 * @param y the pointer coordinate on the real screen
	 * @return the corresponding pointer coordinate on the virtual screen
	 */
	private int convertPointerY(float y) {
		return (int) ((y - onY) * height / onHeight);
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public View getDisplayableView() {
		if (layout == null) {
			layout = (LinearLayout) super.getDisplayableView();
			MicroActivity activity = ContextHolder.getActivity();
			if (renderer != null) {
				// Each adapter owns its GL state; old asynchronous teardown cannot touch the new context.
				renderer = new GLRenderer();
				updateSize();
				TextureEglView[] viewRef = new TextureEglView[1];
				TextureEglView view = new TextureEglView(activity, new TextureEglView.Listener() {
					@Override public void onSurfaceCreated(Surface output) {
						presentationHandler.post(() -> {
							TextureEglView source = viewRef[0];
							if (source == null || innerView != source || !source.ownsSurface(output)) return;
							ViewCallbacks callbacks = viewCallbacks;
							if (callbacks != null && callbacks.mView == source) callbacks.surfaceCreated(output);
						});
					}
					@Override public void onSurfaceDestroyed(Surface output) {
						presentationHandler.post(() -> {
							TextureEglView source = viewRef[0];
							if (source == null || innerView != source || textureEglView != source) return;
							ViewCallbacks callbacks = viewCallbacks;
							if (callbacks != null && callbacks.mView == source && surface == output) callbacks.surfaceDestroyed();
						});
					}
				});
				viewRef[0] = view;
				textureEglView = view;
				updatePresentationSurfaceSize();
				view.setRenderer(renderer);
				renderer.setView(view);
				innerView = view;
			} else {
				CanvasView canvasView = new CanvasView(this, activity);
				if (settings.graphicsMode == 2) {
					canvasView.setWillNotDraw(false);
				}
				canvasView.getHolder().setFormat(PixelFormat.RGBA_8888);
				innerView = canvasView;
			}
			ViewCallbacks callback = new ViewCallbacks(innerView);
			viewCallbacks = callback;
			innerView.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
				if (l != ol || t != ot || r != or || b != ob) {
					cancelPointerInput();
					if (renderer != null || hostViewportOverride && settings.graphicsMode == 2)
						callback.updateDisplaySize(r - l, b - t);
					refreshControlLayout();
				}
				updatePresentationSurfaceSize();
			});
			if (renderer == null) ((SurfaceView) innerView).getHolder().addCallback(callback);
			innerView.setOnTouchListener(callback);
			innerView.setOnKeyListener(callback);
			innerView.setFocusableInTouchMode(true);
			layout.addView(innerView);
			innerView.requestFocus();
		}
		return layout;
	}

	/** UI-thread presentation restore after an inline host editor/menu closes. */
	public void resumeHostPresentation() {
		MicroActivity activity = ContextHolder.getActivity();
		if (innerView == null || activity == null || activity.getCurrent() != this) return;
		// Display.setCurrent marks a Canvas invisible before the UI transition. If
		// A -> TextBox -> A was coalesced, its Surface never left the window and no
		// surfaceCreated/SHOW_NOTIFY will arrive to restore this repaint gate.
		// No hide/show callback is needed because that Screen was never presented.
		Surface target = surface;
		if (target != null && target.isValid()) visible = true;
		if (!innerView.hasFocus()) innerView.requestFocus();
		innerView.postInvalidate();
		// Present the completed source even if the guest queue/paint is still busy.
		requestSourceFramePresentation();
		repaint(); // queues guest paint; never calls it on the UI thread
	}

	@Override
	public void clearDisplayableView() {
		synchronized (presentationLimiter) {
			presentationHandler.removeCallbacks(presentFrame);
			presentationPending = false;
			presentationLimiter.reset();
		}
		cancelPointerInput();
		ViewCallbacks callbacks = viewCallbacks;
		if (callbacks != null) callbacks.surfaceDestroyed();
		viewCallbacks = null;
		super.clearDisplayableView();
		TextureEglView oldTextureView = textureEglView;
		textureEglView = null;
		innerView = null;
		surface = null;
		surfaceGeneration++;
		if (oldTextureView != null) oldTextureView.release();
		layout = null;
		fixedSurfaceWidth = fixedSurfaceHeight = 0;
	}

	public void setFullScreenMode(boolean flag) {
		if (fullscreen == flag) {
			return;
		}
		fullscreen = flag;
		updateSize();
		if (!visible) {
			return;
		}
		Display.postEvent(CanvasEvent.getInstance(this, CanvasEvent.SIZE_CHANGED, width, height));
		repaintInternal();
	}

	public boolean hasPointerEvents() {
		return settings.touchInput;
	}

	public boolean hasPointerMotionEvents() {
		return settings.touchInput;
	}

	public boolean hasRepeatEvents() {
		return true;
	}

	public boolean isDoubleBuffered() {
		return true;
	}

	@Override
	public int getWidth() {
		return width;
	}

	@Override
	public int getHeight() {
		return height;
	}

	protected abstract void paint(Graphics g);

	public final void repaint() {
		repaint(0, 0, width, height);
	}

	public final void repaint(int x, int y, int width, int height) {
		boolean post;
		synchronized (paintEvent.clip) {
			post = paintEvent.invalidateClip(this, x, y, x + width, y + height) && !paintEvent.isPending;
			if (post) {
				paintEvent.isPending = true;
			}
		}
		if (post) {
			Display.postEvent(paintEvent);
		}
	}

	private void repaintInternal() {
		synchronized (paintEvent.clip) {
			paintEvent.invalidateClip(this, 0, 0, width, height);
		}
		Display.postEvent(paintEvent);
	}

	// GameCanvas
	protected void flushBuffer(Image image, int x, int y, int width, int height) {
		if (width <= 0 || height <= 0 ||
				x + width < 0 || y + height < 0 ||
				x >= this.width || y >= this.height) {
			return;
		}
		synchronized (bufferLock) {
			if (Thread.holdsLock(paintEvent)) {
				offscreen.getSingleGraphics().flush(image, x, y, width, height);
				return;
			}
			offscreenCopy.getSingleGraphics().flush(image, x, y, width, height);
		}
		requestFlushToScreen();
	}

	// ExtendedImage
	public void flushBuffer(Image image, int x, int y) {
		synchronized (bufferLock) {
			image.copyTo(offscreenCopy, x, y);
		}
		requestFlushToScreen();
	}

	/** Hold surfaceLock; never enclose a SurfaceView's own draw/CLEAR-hole operation. */
	private int beginLcdContentLayer(android.graphics.Canvas canvas) {
		LcdColorMatrix lcdMatrix = getHostLcdColorTransform();
		if (lcdMatrix.isIdentity()) return -1;
		if (appliedSurfaceLcdColor != lcdMatrix) {
			lcdContentPaint.setColorFilter(new ColorMatrixColorFilter(lcdMatrix.toAndroid()));
			appliedSurfaceLcdColor = lcdMatrix;
		}
		return canvas.saveLayer(0, 0, canvas.getWidth(), canvas.getHeight(), lcdContentPaint);
	}

	@SuppressLint("NewApi")
	private boolean repaintScreen() {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			requestSourceFramePresentation();
			return true;
		}
		Surface surface = this.surface;
		SurfaceView view = innerView instanceof SurfaceView ? (SurfaceView) innerView : null;
		long generation = surfaceGeneration;
		if (surface == null || !surface.isValid()) return true;
		// Serialize native Surface calls without holding the UI lifecycle lock.
		synchronized (softwareDrawLock) {
			if (surface != this.surface || view != innerView || generation != surfaceGeneration) return true;
			try {
				android.graphics.Canvas canvas = settings.graphicsMode == 3 ?
						surface.lockHardwareCanvas() : surface.lockCanvas(null);
				if (canvas == null) return true;
				try {
					synchronized (surfaceLock) {
						if (surface != this.surface || view != innerView || generation != surfaceGeneration) return true;
						int lcdLayer = -1;
						try {
							lcdLayer = beginLcdContentLayer(canvas);
							CanvasWrapper g = this.canvasWrapper;
							g.setFilterBitmap(presentationBitmapFilter());
				g.bind(canvas);
							g.clear(settings.screenBackgroundColor | Color.BLACK);
							SkinLayer skinLayer = SkinLayer.getInstance();
							int p = hostViewportOverride || skinLayer != null && skinLayer.hasDisplayFrame() ? 0 : settings.screenPadding;
							canvas.clipRect(p, p, displayWidth - p, displayHeight - p);
							synchronized (bufferLock) {
								g.drawImage(offscreenCopy, virtualScreen);
							}
						} finally {
							if (lcdLayer >= 0) canvas.restoreToCount(lcdLayer);
						}
					}
				} finally {
					// Posting can also wait for a native buffer; UI destruction must not wait on our monitor.
					surface.unlockCanvasAndPost(canvas);
				}
				if (fpsCounter != null) fpsCounter.increment();
				if (parallelRedraw) uiHandler.removeMessages(0);
			} catch (Exception e) {
				Log.w(TAG, "repaintScreen: " + e);
			}
		}
		return true;
	}

	/**
	 * After calling this method, an immediate redraw is guaranteed to occur,
	 * and the calling thread is blocked until it is completed.
	 */
	public final void serviceRepaints() {
		Display.getEventQueue().serviceRepaints(paintEvent);
	}

	@Override
	public boolean isShown() {
		return visible;
	}

	protected void showNotify() {
	}

	protected void hideNotify() {
	}

	protected void keyPressed(int keyCode) {
	}

	protected void keyRepeated(int keyCode) {
	}

	protected void keyReleased(int keyCode) {
	}

	public void pointerPressed(int pointer, int x, int y) {
		if (pointer == 0) {
			pointerPressed(x, y);
		}
	}

	public void pointerDragged(int pointer, int x, int y) {
		if (pointer == 0) {
			pointerDragged(x, y);
		}
	}

	public void pointerReleased(int pointer, int x, int y) {
		if (pointer == 0) {
			pointerReleased(x, y);
		}
	}

	protected void pointerPressed(int x, int y) {
	}

	protected void pointerDragged(int x, int y) {
	}

	protected void pointerReleased(int x, int y) {
	}

	void setInvisible() {
		this.visible = false;
	}

	public void doKeyPressed(int keyCode) {
		keyPressed(keyCode);
	}

	public void doKeyRepeated(int keyCode) {
		keyRepeated(keyCode);
	}

	public void doKeyReleased(int keyCode) {
		keyReleased(keyCode);
	}

	private class GLRenderer implements TextureEglView.ReleasableRenderer {
		private final FloatBuffer vbo = ByteBuffer.allocateDirect(8 * 2 * 4)
				.order(ByteOrder.nativeOrder()).asFloatBuffer();
		private TextureEglView mView;
		private final int[] bgTextureId = new int[1];
		private ShaderProgram program;
		private PresentationPostProcessor postProcessor;
		private PresentationPolicy appliedPresentationGraphics;
		// GL-thread owned; UI Surface callbacks must not disable a newly created context.
		private boolean contextReady;
		private int viewportWidth, viewportHeight;
		private int sourceTextureWidth, sourceTextureHeight;
		private final float[] renderedQuad = new float[4];

		@Override
		public void onSurfaceCreated() {
			// A new EGL context invalidates every old name. Do not delete stale names
			// in the new context, where the same integers may already refer to new objects.
			postProcessor = null;
			program = null;
			bgTextureId[0] = 0;
			sourceTextureWidth = sourceTextureHeight = 0;
			appliedPresentationGraphics = presentationGraphics;
			createPresentationResources(appliedPresentationGraphics);
			int c = settings.screenBackgroundColor;
			glClearColor((c >> 16 & 0xff) / 255.0f, (c >> 8 & 0xff) / 255.0f, (c & 0xff) / 255.0f, 1.0f);
			glDisable(GL_BLEND);
			glDisable(GL_DEPTH_TEST);
			glDepthMask(false);
			initTex();
			if (program != null) {
				synchronized (bufferLock) {
					Bitmap bitmap = offscreenCopy.getRenderBitmap();
					synchronized (vbo) { program.loadVbo(vbo, bitmap.getWidth(), bitmap.getHeight()); }
				}
				if (settings.shader != null && settings.shader.values != null && program.uSetting >= 0) {
					glUniform4fv(program.uSetting, 1, settings.shader.values, 0);
				}
			}
			contextReady = true;
		}

		private void createPresentationResources(PresentationPolicy policy) {
			if (policy != null) {
				try { postProcessor = new PresentationPostProcessor(policy); }
				catch (RuntimeException e) { Log.w(TAG, "Host postprocessing unavailable; using legacy GL", e); }
			}
			if (postProcessor == null) program = new ShaderProgram(settings.shader, policy != null);
		}

		private void updatePresentationResources() {
			PresentationPolicy policy = presentationGraphics;
			if (policy == appliedPresentationGraphics) return;
			if (postProcessor != null) { postProcessor.release(); postProcessor = null; }
			if (program != null) { program.release(); program = null; }
			appliedPresentationGraphics = policy;
			createPresentationResources(policy);
		}

		@Override
		public void onSurfaceChanged(int width, int height) {
			viewportWidth = width; viewportHeight = height;
			glViewport(0, 0, width, height);
			SkinLayer skinLayer = SkinLayer.getInstance();
			int p = hostViewportOverride || skinLayer != null && skinLayer.hasDisplayFrame() ? 0 : settings.screenPadding;
			glScissor(p, p, width - 2 * p, height - 2 * p);
			if (program != null && program.uPixelDelta >= 0) {
				glUniform2f(program.uPixelDelta, 1.0f / width, 1.0f / height);
			}
		}

		@Override
		public void onDrawFrame() {
			if (!contextReady || viewportWidth <= 0 || viewportHeight <= 0) return;
			updatePresentationResources();
			LcdColorMatrix lcdMatrix = LcdColorMatrix.IDENTITY;
			int background = settings.screenBackgroundColor | Color.BLACK;
			glClearColor((background >> 16 & 255) / 255f, (background >> 8 & 255) / 255f,
					(background & 255) / 255f, (background >>> 24) / 255f);
			glBindFramebuffer(GL_FRAMEBUFFER, 0);
			glDisable(GL_SCISSOR_TEST);
			glClear(GL_COLOR_BUFFER_BIT);
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			int bitmapWidth, bitmapHeight, activeWidth, activeHeight;
			synchronized (bufferLock) {
				synchronized (Image.RENDER_LOCK) {
					Bitmap bitmap = offscreenCopy.getRenderBitmap();
					bitmapWidth = bitmap.getWidth(); bitmapHeight = bitmap.getHeight();
					Rect active = offscreenCopy.getPhysicalBounds();
					activeWidth = active.width(); activeHeight = active.height();
					if (bitmapWidth != sourceTextureWidth || bitmapHeight != sourceTextureHeight) {
						GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0);
						sourceTextureWidth = bitmapWidth;
						sourceTextureHeight = bitmapHeight;
					} else {
						// Reuse storage; the complete ARGB_8888 source still uploads every frame.
						GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, bitmap);
					}
				}
			}
			synchronized (vbo) {
				for (int i = 0; i < 4; i++) {
					vbo.put(i * 4 + 2, i >= 2 ? (float) activeWidth / bitmapWidth : 0);
					vbo.put(i * 4 + 3, (i & 1) != 0 ? (float) activeHeight / bitmapHeight : 0);
				}
				// updateSize() fills the buffer with relative puts; every consumer receives
				// the complete 16-float quad with a normalized position and limit.
				vbo.position(0);
				vbo.limit(16);
				renderedQuad[0] = vbo.get(0); renderedQuad[1] = vbo.get(1);
				renderedQuad[2] = vbo.get(12); renderedQuad[3] = vbo.get(13);
				if (postProcessor != null) {
					// The EGL output buffer is physical-sized independently of the logical View.
					postProcessor.setDisplayPixelScale(1f, 1f);
					postProcessor.setColorMatrix(lcdMatrix);
					postProcessor.draw(bgTextureId[0], bitmapWidth, bitmapHeight,
							activeWidth, activeHeight, vbo, viewportWidth, viewportHeight);
					String fallback = postProcessor.getFallbackReason();
					appliedFilterStatus = "实际滤镜：" + postProcessor.getAppliedFilterChain()
							+ (fallback == null || fallback.isEmpty() ? "" : "；降级：" + fallback);
				} else {
					appliedFilterStatus = "兼容 GL 输出；所选滤镜未启用";
					glEnable(GL_SCISSOR_TEST);
					program.bind(lcdMatrix);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, presentationBitmapFilter() ? GL_LINEAR : GL_NEAREST);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, presentationBitmapFilter() ? GL_LINEAR : GL_NEAREST);
					if (program.uTextureUnit >= 0) glUniform1i(program.uTextureUnit, 0);
					if (program.uEkaTextureUnit >= 0) glUniform1i(program.uEkaTextureUnit, 0);
					if (program.uPixelDelta >= 0) glUniform2f(program.uPixelDelta, 1f / viewportWidth, 1f / viewportHeight);
					if (settings.shader != null && settings.shader.values != null && program.uSetting >= 0)
						glUniform4fv(program.uSetting, 1, settings.shader.values, 0);
					program.loadVbo(vbo, bitmapWidth, bitmapHeight);
					glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
				}
			}
			if (fpsCounter != null) fpsCounter.increment();
		}

		private void initTex() {
			glGenTextures(1, bgTextureId, 0);
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, bgTextureId[0]);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, presentationBitmapFilter() ? GL_LINEAR : GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, presentationBitmapFilter() ? GL_LINEAR : GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			if (program != null) {
				if (program.uTextureUnit >= 0) glUniform1i(program.uTextureUnit, 0);
				if (program.uEkaTextureUnit >= 0) glUniform1i(program.uEkaTextureUnit, 0);
			}
		}

		public void updateSize(float gl, float gt, float gr, float gb, float th, float tw) {
			synchronized (vbo) {
				FloatBuffer vertex_bg = vbo;
				vertex_bg.rewind();
				vertex_bg.put(gl).put(gt).put(0.0f).put(0.0f);// lt
				vertex_bg.put(gl).put(gb).put(0.0f).put(th);// lb
				vertex_bg.put(gr).put(gt).put(tw).put(0.0f);// rt
				vertex_bg.put(gr).put(gb).put(tw).put(th);// rb
				vertex_bg.rewind();
			}
			// Attribute pointers and shader dimensions are refreshed on the GL thread
			// in onDrawFrame; no queued callback may outlive a destroyed EGL context.
		}

		public void requestRender() {
			TextureEglView view = mView;
			if (view != null) view.requestRender();
		}

		public void setView(TextureEglView mView) {
			this.mView = mView;
		}

		public void stop() { mView.onPause(); }

		public void start() { mView.onResume(); }

		@Override public void onSurfaceDestroyed() {
			// This EGL context is about to be destroyed; its GL names are invalid afterward.
			postProcessor = null;
			program = null;
			bgTextureId[0] = 0;
			contextReady = false;
		}

		private Single<Bitmap> takeScreenShot() {
			int[] cropSize = new int[2];
			return Single.<int[]>create(emitter -> {
						TextureEglView view = mView;
						if (view == null) { emitter.onError(new IllegalStateException("No GL presentation view")); return; }
						view.captureFrame(() -> {
							if (emitter.isDisposed()) return;
							try {
								if (viewportWidth <= 0 || viewportHeight <= 0)
									throw new IllegalStateException("No GL presentation surface");
								float left = Math.min(renderedQuad[0], renderedQuad[2]);
								float right = Math.max(renderedQuad[0], renderedQuad[2]);
								float top = Math.max(renderedQuad[1], renderedQuad[3]);
								float bottom = Math.min(renderedQuad[1], renderedQuad[3]);
								int x = Math.max(0, Math.min(viewportWidth - 1, Math.round((left + 1f) * .5f * viewportWidth)));
								int y = Math.max(0, Math.min(viewportHeight - 1, Math.round((1f - top) * .5f * viewportHeight)));
								int cropWidth = Math.max(1, Math.min(viewportWidth - x,
										Math.round((right - left) * .5f * viewportWidth)));
								int cropHeight = Math.max(1, Math.min(viewportHeight - y,
										Math.round((top - bottom) * .5f * viewportHeight)));
								cropSize[0] = cropWidth; cropSize[1] = cropHeight;
								IntBuffer buf = IntBuffer.allocate(cropWidth * cropHeight);
								glReadPixels(x, y, cropWidth, cropHeight, GL_RGBA, GL_UNSIGNED_BYTE, buf);
								int error = glGetError();
								if (error != GL_NO_ERROR) {
									emitter.onError(new RuntimeException(GLU.gluErrorString(error)));
								} else {
									emitter.onSuccess(buf.array());
								}
							} catch (Throwable e) {
								emitter.onError(e);
							}
						}, error -> emitter.tryOnError(error));
					}).timeout(3, TimeUnit.SECONDS)
					.subscribeOn(Schedulers.computation())
					.observeOn(Schedulers.computation())
					.map(pixels -> {
						for (int i = 0, len = pixels.length; i < len; i++) {
							int p = pixels[i];
							pixels[i] = (p & 0xff00ff00) | ((p & 0xff0000) >> 16) | ((p & 0xff) << 16);
						}
						return Bitmap.createBitmap(pixels, cropSize[0] * (cropSize[1] - 1), -cropSize[0],
								cropSize[0], cropSize[1], Bitmap.Config.ARGB_8888);
					});
		}
	}

	private class PaintEvent extends Event implements EventFilter {
		final Rect clip = new Rect();

		boolean isPending;

		private int enqueued = 0;

		@Override
		public synchronized void process() {
			if (!visible) {
				return;
			}
			int l, t, r, b;
			synchronized (clip) {
				isPending = false;
				l = clip.left;
				t = clip.top;
				r = clip.right;
				b = clip.bottom;
				clip.setEmpty();
			}
			if (l >= r || t >= b) {
				return;
			}
			if (offscreen == null) {
				offscreen = Image.createImage(width, maxHeight);
			}
			if (offscreen.getWidth() != width || offscreen.getHeight() != height) {
				offscreen.setSize(width, height);
			}
			Graphics g = offscreen.getSingleGraphics();
			g.reset(l, t, r, b);
			try {
				paint(g);
			} catch (Throwable e) {
				Log.e(TAG, "Error in paint()", e);
			}
			synchronized (bufferLock) {
				offscreen.copyTo(offscreenCopy);
			}
			if (surface == null || !surface.isValid()) {
				return;
			}
			requestFlushToScreen();
		}

		@Override
		public void recycle() {
		}

		@Override
		public void enterQueue() {
			enqueued++;
		}

		@Override
		public void leaveQueue() {
			enqueued--;
		}

		/**
		 * The queue should contain no more than two repaint events
		 * <p>
		 * One won't be smooth enough, and if you add more than two,
		 * then how to determine exactly how many of them need to be added?
		 */
		@Override
		public boolean placeableAfter(Event event) {
			return event != this;
		}

		@Override
		public boolean accept(Event event) {
			return event == this;
		}

		private boolean invalidateClip(Canvas canvas, int l, int t, int r, int b) {
			boolean empty = clip.left >= clip.right || clip.top >= clip.bottom;
			if (empty) {
				clip.left = l;
				clip.top = t;
				clip.right = r;
				clip.bottom = b;
			} else {
				if (clip.left > l) clip.left = l;
				if (clip.top > t) clip.top = t;
				if (clip.right < r) clip.right = r;
				if (clip.bottom < b) clip.bottom = b;
			}
			if (clip.left < 0) clip.left = 0;
			if (clip.top < 0) clip.top = 0;
			if (clip.right > width) clip.right = width;
			if (clip.bottom > height) clip.bottom = height;
			return empty;
		}
	}

	private class ViewCallbacks implements View.OnTouchListener, SurfaceHolder.Callback, View.OnKeyListener {
		private final View mView;
		OverlayView overlayView;

		public ViewCallbacks(View view) {
			mView = view;
			overlayView = ContextHolder.getActivity().getControlsOverlay();
		}

		@Override
		public boolean onKey(View v, int keyCode, KeyEvent event) {
			switch (event.getAction()) {
				case KeyEvent.ACTION_DOWN -> {
					return onKeyDown(keyCode, event);
				}
				case KeyEvent.ACTION_UP -> {
					return onKeyUp(keyCode, event);
				}
				case KeyEvent.ACTION_MULTIPLE -> {
					if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
						return onKeyDown(keyCode, event);
					}
					String characters = event.getCharacters();
					for (int i = 0, len = characters.length(); i < len; ) {
						int cp = characters.codePointAt(i);
						postKeyPressed(cp);
						postKeyReleased(cp);
						i += Character.charCount(cp);
					}
					return true;
				}
			}
			return false;
		}

		public boolean onKeyDown(int keyCode, KeyEvent event) {
			keyCode = KeyMapper.convertAndroidKeyCode(keyCode, event);
			if (keyCode == 0) {
				return false;
			}
			if (event.getRepeatCount() == 0) {
				if (overlay == null || !overlay.keyPressed(keyCode)) {
					postKeyPressed(keyCode);
				}
			} else {
				if (overlay == null || !overlay.keyRepeated(keyCode)) {
					postKeyRepeated(keyCode);
				}
			}
			return true;
		}

		public boolean onKeyUp(int keyCode, KeyEvent event) {
			int midpKeyCode = KeyMapper.convertAndroidKeyCode(keyCode, event);
			if (midpKeyCode == 0) {
				return false;
			}
			if (overlay == null || !overlay.keyReleased(midpKeyCode)) {
				postKeyReleased(midpKeyCode);
			}
			return true;
		}

		@Override
		@SuppressLint("ClickableViewAccessibility")
		public boolean onTouch(View v, MotionEvent event) {
			return routePointerEvent(v, event);
		}

		@Override
		public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int newWidth, int newHeight) {
			if (mView != innerView) return;
			// GL buffers may have physical-pixel dimensions. Inline mode 2 draws into the
			// View's Canvas, which also uses local coordinates even when the host rotates
			// or scales its SurfaceView. Never use the Surface extent to size that drawing.
			if (renderer != null || hostViewportOverride && settings.graphicsMode == 2) {
				updateDisplaySize(mView.getWidth(), mView.getHeight());
			} else {
				updateDisplaySize(newWidth, newHeight);
			}
			requestSourceFramePresentation();
		}

		private void updateDisplaySize(int newWidth, int newHeight) {
			if (mView != innerView) return;
			if (newWidth <= 0 || newHeight <= 0) return;
			if (displayWidth == newWidth && displayHeight == newHeight && sizeChangedCalled) return;
			cancelPointerInput();
			if (displayWidth > displayHeight) {
				if (newWidth < newHeight) {
					softBar.closeMenu();
				}
			} else if (newWidth > newHeight) {
				softBar.closeMenu();
			}
			displayWidth = newWidth;
			displayHeight = newHeight;
			if (checkSizeChanged() || !sizeChangedCalled) {
				Display.postEvent(CanvasEvent.getInstance(Canvas.this,
						CanvasEvent.SIZE_CHANGED,
						width,
						height));
				repaintInternal();
				sizeChangedCalled = true;
			}
		}

		public void surfaceCreated(@NonNull SurfaceHolder holder) {
			if (mView != innerView || renderer != null) return;
			onSurfaceAvailable(holder.getSurface());
		}

		void surfaceCreated(Surface output) {
			if (mView != innerView || renderer == null) return;
			onSurfaceAvailable(output);
		}

		private void onSurfaceAvailable(Surface output) {
			if (mView != innerView || output == null || !output.isValid()) return;
			if (renderer != null) renderer.start();
			synchronized (surfaceLock) {
				surfaceGeneration++;
				surface = output;
			}
			requestSourceFramePresentation();
			Display.postEvent(CanvasEvent.getInstance(Canvas.this, CanvasEvent.SHOW_NOTIFY));
			repaintInternal();
			if (settings.showFps) {
				fpsCounter = new FpsCounter(overlayView);
				overlayView.addLayer(fpsCounter);
			}
			overlayView.addLayer(softBar, 0);
			overlayView.setVisibility(true);
			overlay = ContextHolder.getVk();
			if (overlay != null) overlay.setTarget(Canvas.this);
			refreshControlLayout();
		}

		@Override
		public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
			if (renderer == null) surfaceDestroyed();
		}

		void surfaceDestroyed() {
			if (mView != innerView || surface == null) return;
			cancelPointerInput();
			if (renderer != null) renderer.stop();
			synchronized (surfaceLock) {
				surfaceGeneration++;
				surface = null;
			}
			Display.postEvent(CanvasEvent.getInstance(Canvas.this, CanvasEvent.HIDE_NOTIFY));
			if (fpsCounter != null) {
				fpsCounter.stop();
				overlayView.removeLayer(fpsCounter);
				fpsCounter = null;
			}
			overlayView.removeLayer(softBar);
			softBar.closeMenu();
			overlayView.setVisibility(false);
			if (overlay != null) {
				overlay.setTarget(null);
				overlay.cancel();
				overlay = null;
			}
		}
	}
	private void requestSourceFramePresentation() {
		View view = innerView;
		if (view == null) return;
		if (renderer != null || settings.graphicsMode == 2) {
			flushToScreen();
			return;
		}
		if (!(view instanceof SurfaceView)) return;
		SurfaceView softwareView = (SurfaceView) view;
		Surface target = surface;
		long generation = surfaceGeneration;
		if (target == null || !target.isValid()) return;
		sourceFrameRequested = true;
		if (!sourceFramePending.compareAndSet(false, true)) return;
		// Software lockCanvas (including parallelRedraw) must never run on the UI.
		Schedulers.io().scheduleDirect(() -> {
			sourceFrameRequested = false;
			try {
				if (innerView == softwareView && surface == target && surfaceGeneration == generation)
					repaintScreen();
			} finally {
				sourceFramePending.set(false);
				if (sourceFrameRequested || innerView != softwareView || surface != target || surfaceGeneration != generation)
					requestSourceFramePresentation();
			}
		});
	}

	private void requestFlushToScreen() {
		if (fpsLimit <= 0) {
			flushToScreen();
			return;
		}
		// Coalesce only presentation; paint(), flushGraphics(), timers and game logic
		// still run at the MIDlet's own cadence. Keep a final frame pending even
		// if the producer stops immediately after updating its framebuffer.
		synchronized (presentationLimiter) {
			if (presentationPending) return;
			presentationPending = true;
			long delay = presentationLimiter.delayNanos(System.nanoTime(), fpsLimit);
			presentationHandler.postDelayed(presentFrame, (delay + 999999L) / 1000000L);
		}
	}

	private void flushToScreen() {
		if (renderer != null) {
			if (innerView != null) {
				renderer.requestRender();
			}
		} else if (settings.graphicsMode == 2) {
			if (innerView != null) {
				innerView.postInvalidate();
			}
		} else if (!parallelRedraw) {
			repaintScreen();
		} else if (!uiHandler.hasMessages(0)) {
			uiHandler.sendEmptyMessage(0);
		}
	}

	private class SoftBar extends AbstractSoftKeysBar implements Layer {
		private final OverlayView overlayView;
		private final float padding;
		private final int textColor;
		private final int bgColor;
		private final RectF bounds = new RectF();

		private String leftLabel;
		private String rightLabel;
		private float textScale = 1.0f;

		private SoftBar() {
			super(Canvas.this);
			MicroActivity activity = ContextHolder.getActivity();
			this.overlayView = activity.getControlsOverlay();
			DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
			padding = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5, metrics);
			textColor = ContextCompat.getColor(activity, R.color.jlmod_accent);
			bgColor = ContextCompat.getColor(activity, R.color.jlmod_background);
		}

		private void showPopup() {
			PopupWindow popup = prepareMenu(fullscreen ? 0 : 1);
			popup.setWidth(Math.min(displayWidth, displayHeight) / 2);
			popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
			int[] position = new int[2];
			if (innerView != null) innerView.getLocationInWindow(position);
			View window = ContextHolder.getActivity().getWindow().getDecorView();
			int x = Math.max(0, Math.min(window.getWidth() - popup.getWidth(),
					position[0] + (int) bounds.right - popup.getWidth()));
			int y = Math.max(0, Math.min(window.getHeight(),
					window.getHeight() - position[1] - (int) bounds.top));
			popup.showAtLocation(overlayView, Gravity.LEFT | Gravity.BOTTOM, x, y);
		}

		@Override
		protected void onCommandsChanged(List<Command> list) {
			List<Command> commands = this.commands;
			commands.clear();
			commands.addAll(list);
			if (!fullscreen) {
				int size = commands.size();
				switch (size) {
					case 0:
						break;
					case 1:
						leftLabel = commands.get(0).getAndroidLabel();
						rightLabel = null;
						break;
					case 2:
						leftLabel = commands.get(0).getAndroidLabel();
						rightLabel = commands.get(1).getAndroidLabel();
						break;
					default:
						leftLabel = commands.get(0).getAndroidLabel();
						rightLabel = overlayView.getResources().getString(R.string.jlmod_cmd_menu);
				}
			}
			overlayView.postInvalidate();
		}

		private boolean fireLeftSoft() {
			int size = commands.size();
			if (size == 0) {
				return false;
			}
			if (fullscreen) {
				if (size == 1) {
					return false;
				}
				if (listener != null) {
					showPopup();
				}
				return true;
			}
			fireCommandAction(commands.get(0));
			return true;
		}

		private boolean fireRightSoft() {
			int size = commands.size();
			if (size == 0) {
				return false;
			}
			if (fullscreen && listener == null) {
				return false;
			}
			if (fullscreen || size > 2) {
				showPopup();
				return true;
			}
			if (size == 1) {
				return false;
			}
			if (listener != null) {
				fireCommandAction(commands.get(1));
			}
			return true;
		}

		@Override
		public void paint(CanvasWrapper g) {
			if (bounds.isEmpty() || commands.isEmpty()) {
				return;
			}
			g.setFillColor(bgColor);
			g.fillRect(bounds);

			if (leftLabel == null) {
				return;
			}
			g.setTextAlign(Paint.Align.LEFT);
			g.setTextScale(textScale);
			g.setTextColor(textColor);
			float y = bounds.centerY();
			g.drawString(leftLabel, bounds.left + padding * textScale, y);
			if (rightLabel != null) {
				g.setTextAlign(Paint.Align.RIGHT);
				g.drawString(rightLabel, bounds.right - padding * textScale, y);
			}

			g.setTextAlign(Paint.Align.CENTER);
			g.setTextScale(1.0f);
		}

		public void resize() {
			float left;
			float right;
			float bottom;
			VirtualKeyboard vk = ContextHolder.getVk();
			if (!hostViewportOverride && vk != null && vk.isPhone()) {
				float vkTop = displayHeight - vk.getPhoneKeyboardHeight(displayWidth, displayHeight) - 1;
				if (onWidth < displayWidth / 2.0f || onWidth > displayWidth) {
					textScale = 1.0f;
					left = 0;
					right = displayWidth;
					bottom = vkTop;
				} else {
					textScale = (float) onWidth / displayWidth;
					canvasWrapper.setTextScale(textScale);
					left = onX;
					right = onX + onWidth;
					bottom = onY + onHeight;
					if (bottom > vkTop) {
						bottom = vkTop;
					}
				}
			} else {
				float width = onWidth;
				float minSide = Math.min(displayWidth, displayHeight);
				if (width <= minSide) {
					textScale = width / minSide;
					canvasWrapper.setTextScale(textScale);
					left = onX;
				} else {
					left = (onX + onWidth) / 2.0f - minSide / 2.0f;
					if (left + minSide > displayWidth) {
						left = displayWidth / 2.0f - minSide / 2.0f;
					}
					width = minSide;
				}
				bottom = onY + onHeight;
				right = left + width;
				if (bottom > displayHeight) {
					bottom = displayHeight;
				}
			}
			float top = fullscreen ? bottom : bottom - canvasWrapper.getTextHeight();
			bounds.set(left, top, right, bottom);
			canvasWrapper.setTextScale(1.0f);
			overlayView.postInvalidate();
		}
	}
}
