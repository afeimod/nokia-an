#!/usr/bin/env python3
"""Run the complete production TextureEglView against deterministic host Android/EGL fakes.

No source extraction, Android SDK, device, wall-clock sleeps, or real worker threads are
used. Queued loopers let each test choose the GL/UI interleaving. EGL fakes check
thread ownership and resource validity; renderer callbacks and capture reads expose
observable behavior and teardown ordering.

Run with JAVA_HOME pointing to JDK 21 (or with JDK 21's java/javac on PATH).
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import textwrap

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "src/java/javax/microedition/lcdui/graphics/TextureEglView.java"

FAKES = {
    "android/content/Context.java": """
        package android.content;
        public class Context {}
    """,
    "androidx/annotation/NonNull.java": """
        package androidx.annotation;
        public @interface NonNull {}
    """,
    "android/view/inputmethod/EditorInfo.java": """
        package android.view.inputmethod;
        public class EditorInfo {}
    """,
    "android/view/inputmethod/InputConnection.java": """
        package android.view.inputmethod;
        public interface InputConnection {}
    """,
    "javax/microedition/lcdui/keyboard/DelKeyWorkaround.java": """
        package javax.microedition.lcdui.keyboard;
        import android.view.View;
        import android.view.inputmethod.InputConnection;
        public class DelKeyWorkaround implements InputConnection {
            public DelKeyWorkaround(View view, boolean fullEditor) {}
        }
    """,
    "android/view/View.java": """
        package android.view;
        import android.content.Context;
        import android.view.inputmethod.EditorInfo;
        import android.view.inputmethod.InputConnection;
        public class View {
            public static final int VISIBLE = 0;
            private int width = 320, height = 240;
            public View(Context context) {}
            protected void onVisibilityChanged(View changed, int visibility) {}
            public boolean requestFocus() { return true; }
            public InputConnection onCreateInputConnection(EditorInfo attrs) { return null; }
            public int getWidth() { return width; }
            public int getHeight() { return height; }
            public void hostSize(int w, int h) { width = w; height = h; }
        }
    """,
    "android/view/TextureView.java": """
        package android.view;
        import android.content.Context;
        import android.graphics.SurfaceTexture;
        public class TextureView extends View {
            public interface SurfaceTextureListener {
                void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height);
                void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height);
                boolean onSurfaceTextureDestroyed(SurfaceTexture texture);
                void onSurfaceTextureUpdated(SurfaceTexture texture);
            }
            public TextureView(Context context) { super(context); }
            public void setOpaque(boolean opaque) {}
            public void setSurfaceTextureListener(SurfaceTextureListener listener) {}
        }
    """,
    "host/Trace.java": """
        package host;
        import java.util.ArrayList;
        import java.util.List;
        import android.os.Looper;
        public final class Trace {
            public static final List<String> events = new ArrayList<>();
            public static void add(String event) { events.add(event); }
            public static void gl() {
                if (!Looper.myLooper().name.equals("MIDlet-Texture-EGL"))
                    throw new AssertionError("GL operation on " + Looper.myLooper().name);
            }
            public static void ui() {
                if (Looper.myLooper() != Looper.getMainLooper())
                    throw new AssertionError("UI callback on GL looper");
            }
        }
    """,
    "android/os/Looper.java": """
        package android.os;
        import java.util.ArrayDeque;
        public final class Looper {
            private static final Looper MAIN = new Looper("main");
            private static Looper running = MAIN;
            public final String name;
            private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
            private boolean stopped;
            public Looper(String name) { this.name = name; }
            public static Looper getMainLooper() { return MAIN; }
            public static Looper myLooper() { return running; }
            public boolean post(Runnable action) {
                if (stopped) return false;
                queue.addLast(action);
                return true;
            }
            public int pending() { return queue.size(); }
            public boolean step() {
                Runnable action = queue.pollFirst();
                if (action == null) return false;
                Looper before = running;
                running = this;
                try { action.run(); } finally { running = before; }
                return true;
            }
            public void drain() {
                int budget = 1000;
                while (step()) if (--budget == 0) throw new AssertionError("Non-quiescent queue");
            }
            public void quitSafely() { stopped = true; }
            public boolean isStopped() { return stopped; }
        }
    """,
    "android/os/Handler.java": """
        package android.os;
        public class Handler {
            private final Looper looper;
            public Handler(Looper looper) { this.looper = looper; }
            public boolean post(Runnable action) { return looper.post(action); }
        }
    """,
    "android/os/HandlerThread.java": """
        package android.os;
        import host.Trace;
        public class HandlerThread {
            public static HandlerThread latest;
            private final Looper looper;
            public int quits;
            public HandlerThread(String name) { looper = new Looper(name); latest = this; }
            public void start() {}
            public Looper getLooper() { return looper; }
            public boolean quitSafely() {
                Trace.gl();
                quits++;
                Trace.add("thread.quit");
                looper.quitSafely();
                return true;
            }
        }
    """,
    "android/graphics/SurfaceTexture.java": """
        package android.graphics;
        import host.Trace;
        public class SurfaceTexture {
            public final int id;
            public int releases;
            public int width,height;
            public void setDefaultBufferSize(int w,int h){Trace.gl();width=w;height=h;}
            public SurfaceTexture(int id) { this.id = id; }
            public void release() {
                if (++releases != 1) throw new AssertionError("Texture double release " + id);
                Trace.add("texture.release:" + id);
            }
        }
    """,
    "android/view/Surface.java": """
        package android.view;
        import android.graphics.SurfaceTexture;
        import host.Trace;
        public class Surface {
            public final SurfaceTexture texture;
            public int releases;
            public Surface(SurfaceTexture texture) {
                Trace.gl();
                if (texture.releases != 0) throw new AssertionError("Released output");
                this.texture = texture;
                Trace.add("surface.create:" + texture.id);
            }
            public void release() {
                Trace.gl();
                if (++releases != 1) throw new AssertionError("Surface double release");
                Trace.add("surface.release:" + texture.id);
            }
            public boolean isValid() { return releases == 0 && texture.releases == 0; }
        }
    """,
    "android/util/Log.java": """
        package android.util;
        public class Log {
            public static int e(String tag, String message, Throwable failure) { return 0; }
            public static int w(String tag, String message, Throwable failure) { return 0; }
        }
    """,
    "android/opengl/EGLConfig.java": """
        package android.opengl;
        public class EGLConfig {}
    """,
    "android/opengl/EGLDisplay.java": """
        package android.opengl;
        public class EGLDisplay { public boolean live; }
    """,
    "android/opengl/EGLContext.java": """
        package android.opengl;
        public class EGLContext { public boolean live; public int output; }
    """,
    "android/opengl/EGLSurface.java": """
        package android.opengl;
        import android.view.Surface;
        public class EGLSurface { public boolean live; public Surface output; }
    """,
    "android/opengl/EGL14.java": """
        package android.opengl;
        import android.view.Surface;
        import host.Trace;
        public final class EGL14 {
            public static final int EGL_DEFAULT_DISPLAY = 0, EGL_RENDERABLE_TYPE = 1,
                EGL_OPENGL_ES2_BIT = 2, EGL_SURFACE_TYPE = 3, EGL_WINDOW_BIT = 4,
                EGL_RED_SIZE = 5, EGL_GREEN_SIZE = 6, EGL_BLUE_SIZE = 7,
                EGL_ALPHA_SIZE = 8, EGL_DEPTH_SIZE = 9, EGL_STENCIL_SIZE = 10,
                EGL_NONE = 11, EGL_CONTEXT_CLIENT_VERSION = 12;
            public static final EGLDisplay EGL_NO_DISPLAY = new EGLDisplay();
            public static final EGLContext EGL_NO_CONTEXT = new EGLContext();
            public static final EGLSurface EGL_NO_SURFACE = new EGLSurface();
            public static EGLSurface current = EGL_NO_SURFACE;
            public static boolean failNextInitialize, failNextMakeCurrent, failNextSwap;
            private static void require(boolean value) {
                Trace.gl();
                if (!value) throw new AssertionError("Invalid EGL resource use");
            }
            public static EGLDisplay eglGetDisplay(int display) {
                Trace.gl(); Trace.add("egl.getDisplay");
                EGLDisplay result = new EGLDisplay(); result.live = true; return result;
            }
            public static boolean eglInitialize(EGLDisplay display, int[] major, int a, int[] minor, int b) {
                require(display.live);
                if (failNextInitialize) { failNextInitialize = false; return false; }
                major[a] = 1; minor[b] = 4; return true;
            }
            public static boolean eglChooseConfig(EGLDisplay display, int[] attrs, int a,
                    EGLConfig[] configs, int b, int count, int[] found, int c) {
                require(display.live); configs[b] = new EGLConfig(); found[c] = 1; return true;
            }
            public static EGLContext eglCreateContext(EGLDisplay display, EGLConfig config,
                    EGLContext shared, int[] attrs, int offset) {
                require(display.live);
                EGLContext context = new EGLContext(); context.live = true; return context;
            }
            public static EGLSurface eglCreateWindowSurface(EGLDisplay display, EGLConfig config,
                    Object nativeWindow, int[] attrs, int offset) {
                Surface output = (Surface) nativeWindow;
                require(display.live && output.isValid());
                Trace.add("egl.window.create:" + output.texture.id);
                EGLSurface surface = new EGLSurface(); surface.live = true; surface.output = output;
                return surface;
            }
            public static boolean eglMakeCurrent(EGLDisplay display, EGLSurface draw,
                    EGLSurface read, EGLContext context) {
                require(display.live && draw == read);
                if (draw == EGL_NO_SURFACE) {
                    require(context == EGL_NO_CONTEXT); current = draw; return true;
                }
                require(draw.live && draw.output.isValid() && context.live);
                if (failNextMakeCurrent) { failNextMakeCurrent = false; return false; }
                current = draw; context.output = draw.output.texture.id;
                Trace.add("egl.current:" + draw.output.texture.id); return true;
            }
            public static boolean eglSwapInterval(EGLDisplay display, int interval) {
                require(display.live); return true;
            }
            public static final int EGL_WIDTH=0x3057,EGL_HEIGHT=0x3056;
            public static boolean eglQuerySurface(EGLDisplay display,EGLSurface surface,int attr,int[] v,int offset){
                require(display.live && surface.live && current==surface);
                v[offset]=attr==EGL_WIDTH?surface.output.texture.width:surface.output.texture.height;
                return true;
            }
            public static boolean eglSwapBuffers(EGLDisplay display, EGLSurface surface) {
                require(display.live && surface.live && current == surface && surface.output.isValid());
                Trace.add("egl.swap:" + surface.output.texture.id);
                if (failNextSwap) { failNextSwap = false; return false; }
                return true;
            }
            public static boolean eglDestroySurface(EGLDisplay display, EGLSurface surface) {
                require(display.live && surface.live && current != surface);
                Trace.add("egl.window.destroy:" + surface.output.texture.id);
                surface.live = false; return true;
            }
            public static boolean eglDestroyContext(EGLDisplay display, EGLContext context) {
                require(display.live && context.live);
                Trace.add("egl.context.destroy:" + context.output);
                context.live = false; return true;
            }
            public static boolean eglTerminate(EGLDisplay display) {
                require(display.live); display.live = false; Trace.add("egl.terminate"); return true;
            }
            public static boolean eglReleaseThread() { Trace.gl(); Trace.add("egl.releaseThread"); return true; }
            public static int eglGetError() { Trace.gl(); return 0x3001; }
            public static int output() {
                require(current != EGL_NO_SURFACE && current.live && current.output.isValid());
                return current.output.texture.id;
            }
        }
    """,
}

HARNESS = r"""
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import host.Trace;
import java.util.ArrayList;
import java.util.List;
import javax.microedition.lcdui.graphics.TextureEglView;

public final class TextureEglLifecycleTest {
    private static int checks, scenarios;
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message + "\nEvents: " + Trace.events);
    }
    private static long count(String event) {
        return Trace.events.stream().filter(event::equals).count();
    }
    private static void before(String first, String second) {
        int a = Trace.events.indexOf(first), b = Trace.events.indexOf(second);
        check(a >= 0 && b > a, first + " must precede " + second);
    }
    private static void scenario(String name, Runnable test) {
        Trace.events.clear();
        check(Looper.getMainLooper().pending() == 0, "Previous scenario left UI work");
        EGL14.failNextInitialize = EGL14.failNextMakeCurrent = EGL14.failNextSwap = false;
        test.run();
        check(Looper.getMainLooper().pending() == 0, "Scenario left UI work");
        scenarios++;
        System.out.println("PASS " + name);
    }
    private static final class Fixture implements TextureEglView.Listener, TextureEglView.ReleasableRenderer {
        final List<Surface> created = new ArrayList<>(), destroyed = new ArrayList<>();
        final TextureEglView view = new TextureEglView(new Context(), this);
        final HandlerThread thread = HandlerThread.latest;
        final Looper gl = thread.getLooper();
        int draws, rendererCreates, rendererDestroys, width, height;
        Fixture() { view.setRenderer(this); }
        SurfaceTexture available(int id) {
            SurfaceTexture texture = new SurfaceTexture(id);
            view.onSurfaceTextureAvailable(texture, 320, 240);
            return texture;
        }
        SurfaceTexture ready(int id) {
            SurfaceTexture texture = available(id);
            gl.drain(); ui();
            check(created.size() == 1 && draws == 1, "Initial frame and creation callback");
            return texture;
        }
        void ui() { Looper.getMainLooper().drain(); }
        void close() {
            view.release(); gl.drain(); ui();
            check(thread.quits == 1 && gl.isStopped(), "GL thread stops exactly once");
            check(gl.pending() == 0, "GL queue is empty after release");
        }
        public void onSurfaceCreated(Surface surface) {
            Trace.ui(); created.add(surface); Trace.add("listener.create:" + surface.texture.id);
        }
        public void onSurfaceDestroyed(Surface surface) {
            Trace.ui(); destroyed.add(surface); Trace.add("listener.destroy:" + surface.texture.id);
        }
        public void onSurfaceCreated() {
            Trace.gl(); rendererCreates++; Trace.add("renderer.create:" + EGL14.output());
        }
        public void onSurfaceChanged(int width, int height) {
            Trace.gl(); this.width = width; this.height = height;
            Trace.add("renderer.resize:" + EGL14.output());
        }
        public void onDrawFrame() {
            Trace.gl(); draws++; Trace.add("renderer.draw:" + EGL14.output());
        }
        public void onSurfaceDestroyed() {
            Trace.gl(); rendererDestroys++; Trace.add("renderer.destroy:" + EGL14.output());
        }
    }
    private static final class Capture {
        int reads;
        final List<Throwable> failures = new ArrayList<>();
        void request(Fixture f) {
            f.view.captureFrame(() -> {
                Trace.gl(); reads++; Trace.add("capture.read:" + EGL14.output());
            }, failures::add);
        }
        void unavailable(String reason) {
            check(reads == 0, reason + ": must not read");
            check(failures.size() == 1 && failures.get(0) instanceof IllegalStateException,
                reason + ": explicit single failure callback");
        }
    }
    private static void physicalOutput() {
        Fixture f = new Fixture();
        f.view.setDisplayPixelScale(2f,1.5f);
        SurfaceTexture output=f.ready(1);
        check(f.width==640 && f.height==360,"initial backing follows both host axes");
        f.view.onSurfaceTextureSizeChanged(output,640,360);f.gl.drain();
        check(f.width==640 && f.height==360,"physical resize callback does not double scale");
        f.view.setDisplayPixelScale(3f,2.5f);f.gl.drain();
        check(f.width==960 && f.height==600,"axis-only change repaints the output");
        f.view.onPause();f.view.hostSize(240,320);f.view.onSurfaceTextureSizeChanged(output,240,320);
        f.gl.drain();f.view.onResume();f.gl.drain();
        check(f.width==720 && f.height==800,"resume uses new local bounds");
        f.close();
    }
    private static void staleQueuedDraws() {
        Fixture f = new Fixture();
        SurfaceTexture old = f.ready(1);
        Surface oldSurface = f.created.get(0);
        Trace.events.clear();
        f.view.requestRender();
        check(f.gl.pending() == 1, "Old draw really is queued");
        check(!f.view.onSurfaceTextureDestroyed(old), "View retains texture until GL teardown");
        check(!f.view.ownsSurface(oldSurface), "Destroyed session immediately loses ownership");
        SurfaceTexture replacement = f.available(2);
        check(f.gl.step(), "Run stale queued draw first");
        check(count("renderer.draw:1") == 0 && count("egl.swap:1") == 0,
            "Stale session must neither draw nor swap");
        f.gl.drain(); f.ui();
        check(count("renderer.draw:2") == 1, "Replacement gets initial frame");
        check(f.destroyed.size() == 1 && f.destroyed.get(0) == oldSurface,
            "Delayed old destruction callback carries exact old Surface identity");
        check(f.view.ownsSurface(f.created.get(1)), "Delayed old callback cannot revoke replacement");
        check(old.releases == 1 && replacement.releases == 0, "Only old output released");
        f.close();
    }
    private static void staleInitAndUi() {
        Fixture f = new Fixture();
        SurfaceTexture old = f.available(1);
        SurfaceTexture active = f.available(2);
        f.gl.drain(); f.ui();
        check(count("renderer.create:1") == 0 && count("renderer.draw:1") == 0,
            "Replaced queued initialization must not create renderer or draw");
        check(f.created.size() == 1 && f.created.get(0).texture == active,
            "Only replacement becomes visible to listener");
        check(old.releases == 1, "Uninitialized stale texture still released");
        f.close();

        Fixture delayed = new Fixture();
        SurfaceTexture output = delayed.available(3);
        check(delayed.gl.step(), "Initialize before UI callback");
        check(Looper.getMainLooper().pending() > 0, "Creation callback queued on UI");
        delayed.view.onSurfaceTextureDestroyed(output);
        delayed.ui();
        check(delayed.created.isEmpty(), "Stale UI creation callback suppressed");
        check(delayed.destroyed.size() == 1 && delayed.destroyed.get(0).texture == output,
            "Destruction callback preserves identity when creation notification is stale");
        delayed.gl.drain();
        check(delayed.draws == 0, "Initial queued draw suppressed after destruction");
        delayed.close();
    }
    private static void idempotentRelease() {
        Fixture f = new Fixture();
        SurfaceTexture output = f.ready(1);
        Surface surface = f.created.get(0);
        Trace.events.clear();
        f.view.requestRender();
        f.view.release(); f.view.release();
        check(!f.view.ownsSurface(surface), "Release immediately clears surface ownership");
        check(output.releases == 0, "Texture release waits for GL teardown");
        check(!f.view.onSurfaceTextureDestroyed(output), "Destruction after release remains view-owned");
        f.view.release();
        f.gl.drain(); f.ui();
        check(count("renderer.draw:1") == 0, "Pending draw cannot execute after release");
        check(f.rendererDestroys == 1 && surface.releases == 1 && output.releases == 1,
            "Repeated release plus destruction tears down resources once");
        check(f.destroyed.size() == 1 && f.destroyed.get(0) == surface,
            "Release emits one destruction notification with original Surface");
        check(f.thread.quits == 1, "Repeated release stops worker once");
        before("renderer.destroy:1", "egl.window.destroy:1");
        before("egl.window.destroy:1", "egl.context.destroy:1");
        before("egl.context.destroy:1", "surface.release:1");
        before("surface.release:1", "texture.release:1");
        SurfaceTexture late = new SurfaceTexture(2);
        f.view.onSurfaceTextureAvailable(late, 20, 20);
        check(late.releases == 1 && f.gl.pending() == 0, "Late output after release is released immediately");
    }
    private static void destroyThenReleaseBeforeInit() {
        Fixture f = new Fixture();
        SurfaceTexture output = f.available(1);
        check(!f.view.onSurfaceTextureDestroyed(output), "Uninitialized output ownership transferred");
        f.view.release(); f.view.release();
        f.gl.drain(); f.ui();
        check(output.releases == 1, "Destroy/release before init releases texture once");
        check(f.rendererCreates == 0 && f.draws == 0 && f.created.isEmpty(),
            "Canceled initialization does not enter renderer or publish output");
        check(f.thread.quits == 1, "Canceled view worker stops");
    }
    private static void sequentialReplacement() {
        Fixture f = new Fixture();
        SurfaceTexture old = f.ready(1);
        Surface oldSurface = f.created.get(0);
        Trace.events.clear();
        SurfaceTexture active = f.available(2);
        check(old.releases == 0, "Replacement teardown is queued, not performed on UI");
        check(!f.view.ownsSurface(oldSurface), "Replacement immediately invalidates old owner");
        check(f.gl.step(), "Run old teardown as first replacement task");
        check(old.releases == 1 && f.rendererCreates == 1,
            "Entire old teardown completes before replacement initialization");
        f.gl.drain(); f.ui();
        before("renderer.destroy:1", "egl.window.destroy:1");
        before("egl.window.destroy:1", "egl.context.destroy:1");
        before("egl.context.destroy:1", "egl.terminate");
        before("egl.terminate", "surface.release:1");
        before("surface.release:1", "texture.release:1");
        before("texture.release:1", "egl.getDisplay");
        before("texture.release:1", "renderer.create:2");
        check(f.view.onSurfaceTextureDestroyed(old), "Late old callback cannot take replacement ownership");
        f.view.onSurfaceTextureSizeChanged(old, 99, 99);
        f.gl.drain();
        check(f.view.ownsSurface(f.created.get(1)) && active.releases == 0,
            "Stale destroy and resize callbacks leave replacement intact");
        f.close();
    }
    private static void screenshotOrdering() {
        Fixture f = new Fixture();
        f.ready(1);
        Trace.events.clear();
        Capture capture = new Capture(); capture.request(f);
        check(capture.reads == 0 && capture.failures.isEmpty(), "Screenshot is queued on GL");
        f.gl.drain();
        check(capture.reads == 1 && capture.failures.isEmpty(), "Available capture succeeds exactly once");
        check(count("renderer.draw:1") == 1 && count("egl.swap:1") == 1,
            "Screenshot renders a fresh frame and swaps once");
        before("renderer.resize:1", "renderer.draw:1");
        before("renderer.draw:1", "capture.read:1");
        before("capture.read:1", "egl.swap:1");
        f.close();
    }
    private static void screenshotUnavailable() {
        Fixture f = new Fixture();
        Capture absent = new Capture(); absent.request(f); absent.unavailable("No surface");
        check(f.gl.pending() == 0, "Unavailable screenshot does not queue GL work");
        SurfaceTexture output = f.ready(1);
        f.view.onPause();
        Capture paused = new Capture(); paused.request(f); paused.unavailable("Paused surface");
        check(f.gl.pending() == 0, "Paused screenshot does not queue GL work");
        f.view.onResume(); f.gl.drain();
        Capture stale = new Capture(); stale.request(f);
        f.view.onSurfaceTextureDestroyed(output);
        f.available(2);
        f.gl.drain(); f.ui();
        stale.unavailable("Replaced queued screenshot");
        Capture released = new Capture();
        f.view.release(); released.request(f); released.unavailable("Released view");
        f.gl.drain(); f.ui();
        check(f.thread.quits == 1, "Screenshot failures do not prevent worker shutdown");
    }
    private static void screenshotExecutionFailures() {
        Fixture f = new Fixture(); f.ready(1);
        Trace.events.clear();
        EGL14.failNextMakeCurrent = true;
        Capture context = new Capture(); context.request(f); f.gl.drain();
        context.unavailable("Lost current context");
        check(count("renderer.draw:1") == 0 && count("egl.swap:1") == 0,
            "Cannot draw or swap without current context");
        RuntimeException readError = new RuntimeException("readback failed");
        List<Throwable> errors = new ArrayList<>();
        f.view.captureFrame(() -> { throw readError; }, errors::add); f.gl.drain();
        check(errors.size() == 1 && errors.get(0) == readError, "Capture read error reaches failure callback unchanged");
        check(count("egl.swap:1") == 0, "Failed readback cannot swap");
        Trace.events.clear();
        EGL14.failNextSwap = true;
        Capture swap = new Capture(); swap.request(f); f.gl.drain();
        check(swap.reads == 1 && swap.failures.size() == 1,
            "Swap failure reported even when readback ran");
        before("capture.read:1", "egl.swap:1");
        f.close();
    }
    private static void failedInitializationCleanup() {
        Fixture f = new Fixture();
        EGL14.failNextInitialize = true;
        SurfaceTexture output = f.available(1);
        check(f.gl.step(), "Run failing initialization before any recovery task");
        f.ui();
        check(f.rendererCreates == 0 && f.draws == 0 && f.created.isEmpty(),
            "Failed EGL initialization publishes and draws nothing");
        check(output.releases == 0, "Failed EGL initialization retains framework output until destruction");
        f.view.onSurfaceTextureDestroyed(output);
        f.close();
        check(output.releases == 1, "Failed initialization output eventually released once");
    }
    private static void pauseResizeAndCoalescing() {
        Fixture f = new Fixture(); SurfaceTexture output = f.ready(1);
        Trace.events.clear();
        f.view.requestRender(); f.view.requestRender(); f.view.requestRender();
        check(f.gl.pending() == 1, "Repeated render requests coalesce");
        f.view.onPause(); f.gl.drain();
        check(count("renderer.draw:1") == 0, "Pause suppresses previously queued draw");
        f.view.requestRender();
        check(f.gl.pending() == 0, "Paused render request queues nothing");
        f.view.hostSize(640, 480);
        f.view.onSurfaceTextureSizeChanged(output, 640, 480);
        f.gl.drain();
        check(count("renderer.draw:1") == 0, "Paused resize cannot draw");
        f.view.onResume(); f.gl.drain();
        check(count("renderer.draw:1") == 1 && f.width == 640 && f.height == 480,
            "Resume draws latest output dimensions");
        f.view.onSurfaceTextureAvailable(output, 800, 600); f.gl.drain(); f.ui();
        check(f.rendererCreates == 1 && output.releases == 0,
            "Repeated availability for same output does not recreate EGL or release texture");
        check(f.width == 800 && f.height == 600, "Repeated availability resizes active renderer");
        f.close();
    }
    public static void main(String[] args) {
        scenario("stale queued draw and delayed Surface identity", TextureEglLifecycleTest::staleQueuedDraws);
        scenario("stale initialization and queued UI creation", TextureEglLifecycleTest::staleInitAndUi);
        scenario("idempotent release and once-only texture ownership", TextureEglLifecycleTest::idempotentRelease);
        scenario("destroy and release before initialization", TextureEglLifecycleTest::destroyThenReleaseBeforeInit);
        scenario("sequential old teardown before replacement initialization", TextureEglLifecycleTest::sequentialReplacement);
        scenario("screenshot draw/read/swap ordering", TextureEglLifecycleTest::screenshotOrdering);
        scenario("explicit unavailable screenshot failures", TextureEglLifecycleTest::screenshotUnavailable);
        scenario("screenshot EGL and readback failures", TextureEglLifecycleTest::screenshotExecutionFailures);
        scenario("failed initialization cleanup", TextureEglLifecycleTest::failedInitializationCleanup);
        scenario("physical output backing", TextureEglLifecycleTest::physicalOutput);
        scenario("pause, resize and draw coalescing", TextureEglLifecycleTest::pauseResizeAndCoalescing);
        System.out.println("TextureEglView production lifecycle: " + scenarios + " scenarios, "
            + checks + " checks passed (queued host Android/EGL fakes)");
    }
}
"""


def main():
    java_home = os.environ.get("JAVA_HOME")
    javac = str(Path(java_home) / "bin/javac") if java_home else shutil.which("javac")
    java = str(Path(java_home) / "bin/java") if java_home else shutil.which("java")
    if not javac or not java:
        raise SystemExit("JDK 21 required: set JAVA_HOME or put java and javac on PATH")
    version = subprocess.run([javac, "-version"], check=True, capture_output=True, text=True)
    if not version.stdout.strip().startswith("javac 21."):
        raise SystemExit("JDK 21 required; got " + version.stdout.strip())
    print(version.stdout.strip(), flush=True)
    with tempfile.TemporaryDirectory(prefix="nokia-texture-egl-lifecycle-") as temporary:
        directory = Path(temporary)
        sources = []
        for name, content in FAKES.items():
            path = directory / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(textwrap.dedent(content), encoding="utf-8")
            sources.append(str(path))
        harness = directory / "TextureEglLifecycleTest.java"
        harness.write_text(HARNESS, encoding="utf-8")
        classes = directory / "classes"
        # Pass production source straight to javac: no copied implementation or method extraction.
        subprocess.run([javac, "--release", "21", "-d", str(classes),
                        *sources, str(SOURCE), str(harness)], check=True)
        subprocess.run([java, "-ea", "-cp", str(classes), "TextureEglLifecycleTest"], check=True)


if __name__ == "__main__":
    main()
