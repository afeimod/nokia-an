package javax.microedition.lcdui.graphics;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.annotation.NonNull;

import javax.microedition.lcdui.keyboard.DelKeyWorkaround;

import java.util.concurrent.atomic.AtomicBoolean;


/**
 * TextureView window adapter for an existing GLES2 renderer. EGL ownership and all renderer
 * callbacks are confined to one thread; the view owns the output SurfaceTexture lifetime.
 */
public final class TextureEglView extends TextureView implements TextureView.SurfaceTextureListener {
	public interface Renderer {
		void onSurfaceCreated();
		void onSurfaceChanged(int width, int height);
		void onDrawFrame();
	}

	public interface Listener {
		void onSurfaceCreated(Surface surface);
		void onSurfaceDestroyed(Surface surface);
	}

	public interface FailureListener { void onFailure(Throwable failure); }

	private final HandlerThread thread;
	private final Handler gl;
	private final Handler ui = new Handler(Looper.getMainLooper());
	private final Listener listener;
	private InputConnection inputConnection;
	private final AtomicBoolean released = new AtomicBoolean();
	private volatile Renderer renderer;
	private volatile Session current;
	private volatile Session outputSession;
	private long nextGeneration;
	private volatile boolean paused;
	private volatile float[] displayScale = {1f, 1f};

	public TextureEglView(@NonNull Context context, Listener listener) {
		super(context);
		this.listener = listener;
		setOpaque(false);
		setSurfaceTextureListener(this);
		thread = new HandlerThread("MIDlet-Texture-EGL");
		thread.start();
		gl = new Handler(thread.getLooper());
	}

	public void setRenderer(Renderer renderer) { this.renderer = renderer; }

	@Override protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
		super.onVisibilityChanged(changedView, visibility);
		if (visibility == VISIBLE) requestFocus();
	}

	@Override public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
		if (inputConnection == null) inputConnection = new DelKeyWorkaround(this, false);
		return inputConnection;
	}

	/** Called on the UI thread. Changing a parent transform need not resize the local View. */
	public void setDisplayPixelScale(float x, float y) {
		float[] previous = displayScale;
		if (previous[0] == x && previous[1] == y) return;
		displayScale = new float[] {x, y};
		Session session = current;
		if (session != null) session.requestResize();
	}

	public void requestRender() {
		Session session = current;
		if (session != null && !paused && !released.get()) session.requestDraw();
	}

	/** Read the rendered back buffer before swapping; report lifecycle failures explicitly. */
	public void captureFrame(Runnable capture, FailureListener failure) {
		Session requested = current;
		if (released.get() || requested == null || paused) {
			failure.onFailure(new IllegalStateException("Presentation surface unavailable"));
			return;
		}
		if (!gl.post(() -> {
			try {
				if (!requested.isCurrent() || paused) throw new IllegalStateException("Presentation surface replaced");
				if (!requested.initialized) requested.initialize();
				if (!requested.isCurrent() || !requested.initialized
						|| !EGL14.eglMakeCurrent(requested.display, requested.window, requested.window, requested.context))
					throw new IllegalStateException("Presentation context unavailable");
				Renderer target = renderer;
				requested.updateViewport(target);
				target.onDrawFrame();
				capture.run();
				if (!EGL14.eglSwapBuffers(requested.display, requested.window)) throw requested.eglFailure("capture swap");
			} catch (RuntimeException | Error error) { failure.onFailure(error); }
		})) failure.onFailure(new IllegalStateException("Presentation thread stopped"));
	}

	public boolean ownsSurface(Surface surface) {
		Session session = current;
		return session != null && session.surface == surface && !released.get() && !session.failed;
	}

	public void onPause() {
		paused = true;
	}

	public void onResume() {
		paused = false;
		Session session = outputSession;
		if (session != null && session.failed && !released.get()) gl.post(() -> session.recover(true));
		else if (session != null && !released.get()) session.requestResize();
	}

	/** Ends this Canvas's adapter lifetime. Safe from any thread and idempotent. */
	public void release() {
		if (!released.compareAndSet(false, true)) return;
		Session session = current != null ? current : outputSession;
		current = null;
		if (listener != null && session != null) notifyDestroyed(session);
		gl.post(() -> {
			if (session != null) session.dispose(true);
			thread.quitSafely();
		});
	}

	@Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
		if (released.get()) { texture.release(); return; }
		Session previous = outputSession;
		if (previous != null && previous.output == texture) {
			current = previous;
			previous.resize(width, height);
			return;
		}
		if (previous != null) gl.post(() -> previous.dispose(true));
		Session session = new Session(++nextGeneration, texture, Math.max(1, width), Math.max(1, height));
		outputSession = session;
		current = session;
		gl.post(session::initialize);
	}

	@Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
		Session session = current;
		if (session != null && session.output == texture) {
			// A native-window size callback must never feed physical pixels back into layout.
			session.resize(getWidth() > 0 ? getWidth() : width, getHeight() > 0 ? getHeight() : height);
		}
	}

	@Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
		Session session = outputSession;
		if (session == null || session.output != texture) return true;
		outputSession = null;
		boolean notify = current == session;
		if (notify) current = null;
		if (notify) notifyDestroyed(session);
		// The EGL window still references this SurfaceTexture. The GL owner releases it after
		// destroying the EGLSurface; returning false transfers that release responsibility here.
		gl.post(() -> session.dispose(true));
		return false;
	}

	@Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }

	private void notifyDestroyed(Session session) {
		Surface destroyed = session.surface;
		if (listener != null && destroyed != null) ui.post(() -> listener.onSurfaceDestroyed(destroyed));
	}

	private final class Session {
		final long generation;
		final SurfaceTexture output;
		final AtomicBoolean drawQueued = new AtomicBoolean();
		volatile int width, height;
		final AtomicBoolean resizePending = new AtomicBoolean(true);
		final int[] actual = new int[2];
		int requestedWidth, requestedHeight;
		EGLDisplay display = EGL14.EGL_NO_DISPLAY;
		EGLContext context = EGL14.EGL_NO_CONTEXT;
		EGLSurface window = EGL14.EGL_NO_SURFACE;
		volatile Surface surface;
		volatile boolean failed;
		boolean initialized, disposed, outputReleased;
		int recoveryAttempts;

		Session(long generation, SurfaceTexture output, int width, int height) {
			this.generation = generation;
			this.output = output;
			this.width = Math.max(1, width);
			this.height = Math.max(1, height);
		}

		boolean isCurrent() { return !released.get() && current == this && !disposed && !failed; }

		void resize(int width, int height) {
			this.width = Math.max(1, width);
			this.height = Math.max(1, height);
			requestResize();
		}

		void requestResize() {
			resizePending.set(true);
			requestDraw();
		}

		void resizeOutput() {
			float[] axes = displayScale;
			requestedWidth = Math.max(1, Math.round(width * axes[0]));
			requestedHeight = Math.max(1, Math.round(height * axes[1]));
			output.setDefaultBufferSize(requestedWidth, requestedHeight);
		}

		void updateViewport(Renderer target) {
			boolean resized = resizePending.getAndSet(false);
			if (resized) resizeOutput();
			require(EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, actual, 0)
					&& EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, actual, 1), "output size");
			target.onSurfaceChanged(actual[0], actual[1]);
			// Android may latch the new backing only after swap. Redraw a static frame once.
			if (resized && (actual[0] != requestedWidth || actual[1] != requestedHeight)) requestDraw();
		}

		void requestDraw() {
			if (!drawQueued.compareAndSet(false, true)) return;
			gl.post(() -> {
				drawQueued.set(false);
				if (!isCurrent() || paused) return;
				try {
					if (!initialized) initialize();
					if (!isCurrent() || !EGL14.eglMakeCurrent(display, window, window, context))
						throw eglFailure("make current");
					Renderer target = renderer;
					if (target == null) return;
					updateViewport(target);
					target.onDrawFrame();
					if (!EGL14.eglSwapBuffers(display, window)) throw eglFailure("swap buffers");
				} catch (RuntimeException | Error failure) {
					fail("Presentation failed", failure);
				}
			});
		}

		void initialize() {
			if (!isCurrent() || initialized) return;
			try {
				display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
				int[] versions = new int[2];
				require(display != EGL14.EGL_NO_DISPLAY
						&& EGL14.eglInitialize(display, versions, 0, versions, 1), "initialize");
				int[] attributes = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
						EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
						EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
						EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
						EGL14.EGL_NONE};
				EGLConfig[] configs = new EGLConfig[1];
				int[] count = new int[1];
				require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
						&& count[0] > 0, "choose config");
				context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
						new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
				require(context != EGL14.EGL_NO_CONTEXT, "create context");
				resizeOutput();
				surface = new Surface(output);
				window = EGL14.eglCreateWindowSurface(display, configs[0], surface,
						new int[] {EGL14.EGL_NONE}, 0);
				require(window != EGL14.EGL_NO_SURFACE, "create window");
				require(EGL14.eglMakeCurrent(display, window, window, context), "make current");
				EGL14.eglSwapInterval(display, 1);
				Renderer target = renderer;
				if (target == null) throw new IllegalStateException("Renderer is not configured");
				target.onSurfaceCreated();
				updateViewport(target);
				initialized = true;
				Surface createdSurface = surface;
				if (listener != null) ui.post(() -> {
					if (isCurrent() && surface == createdSurface) listener.onSurfaceCreated(createdSurface);
				});
				requestDraw();
			} catch (RuntimeException | Error failure) {
				fail("EGL initialization failed", failure);
			}
		}

		private void fail(String message, Throwable error) {
			failed = true;
			android.util.Log.e("MIDlet-Texture-EGL", message, error);
			notifyDestroyed(this);
			dispose(false);
			// One immediate context rebuild handles context loss without an unbounded retry loop.
			if (recoveryAttempts++ == 0) gl.post(() -> recover(false));
		}

		void recover(boolean resume) {
			if (released.get() || outputSession != this || outputReleased || !failed) return;
			if (resume) recoveryAttempts = 0;
			failed = disposed = initialized = false;
			current = this;
			initialize();
		}

		void dispose(boolean releaseOutput) {
			if (disposed) {
				if (releaseOutput) releaseOutputTexture();
				return;
			}
			disposed = true;
			try {
				if (initialized && display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT
						&& window != EGL14.EGL_NO_SURFACE
						&& EGL14.eglMakeCurrent(display, window, window, context)) {
					Renderer target = renderer;
					if (target instanceof ReleasableRenderer) ((ReleasableRenderer) target).onSurfaceDestroyed();
				}
			} catch (RuntimeException error) {
				android.util.Log.w("MIDlet-Texture-EGL", "Renderer teardown failed", error);
			} finally {
				if (display != EGL14.EGL_NO_DISPLAY) {
					EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
					if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
					if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
					EGL14.eglTerminate(display);
				}
				EGL14.eglReleaseThread();
				if (surface != null) surface.release();
				surface = null; window = EGL14.EGL_NO_SURFACE;
				context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY;
				if (releaseOutput) releaseOutputTexture();
			}
		}

		private void releaseOutputTexture() {
			if (outputReleased) return;
			output.release();
			outputReleased = true;
		}

		IllegalStateException eglFailure(String operation) {
			return new IllegalStateException("Texture EGL " + operation + " failed: 0x"
					+ Integer.toHexString(EGL14.eglGetError()));
		}
	}

	/** Optional hook for renderers that must free context-owned GL objects before EGL teardown. */
	public interface ReleasableRenderer extends Renderer { void onSurfaceDestroyed(); }

	private static void require(boolean success, String operation) {
		if (!success) throw new IllegalStateException("Texture EGL " + operation + " failed: 0x"
				+ Integer.toHexString(EGL14.eglGetError()));
	}
}
