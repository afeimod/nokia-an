#!/usr/bin/env python3
"""Execute production SIS presentation and input callbacks with deterministic host doubles.

Checks queue/lifetime contracts only; this does not simulate Android compositor or GPU drivers.
"""
from pathlib import Path
import os
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA_HOME = os.environ.get('JAVA_HOME')
JAVAC = str(Path(JAVA_HOME) / 'bin/javac') if JAVA_HOME else shutil.which('javac')
JAVA = str(Path(JAVA_HOME) / 'bin/java') if JAVA_HOME else shutil.which('java')
if not JAVAC or not JAVA:
    raise SystemExit('A JDK is required.')


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        if source[end] == '{':
            depth += 1
        elif source[end] == '}':
            depth -= 1
        end += 1
    return source[start:end]


view = (ROOT / 'app/src/main/java/com/nokia/ultra/SisPresentationView.java').read_text()
wrapper = (ROOT / 'app/src/main/java/com/github/eka2l1/emu/Emulator.java').read_text()
stubs = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/os/Looper.java': '''package android.os;
public class Looper {
  static final Looper MAIN = new Looper(); static Looper current = MAIN;
  public static Looper getMainLooper() { return MAIN; }
  public static Looper myLooper() { return current; }
}''',
    'android/os/Handler.java': '''package android.os;
public class Handler {
  static record Task(Looper loop, Runnable body) {}
  static final java.util.ArrayDeque<Task> tasks = new java.util.ArrayDeque<>();
  final Looper loop;
  public Handler(Looper loop) { this.loop = loop; }
  public boolean post(Runnable task) { tasks.add(new Task(loop, task)); return true; }
  public static void drain() {
    int limit = 1000;
    while (!tasks.isEmpty()) {
      if (--limit == 0) throw new AssertionError("unbounded redraw queue");
      Task task = tasks.remove(); Looper.current = task.loop;
      try { task.body.run(); } finally { Looper.current = Looper.MAIN; }
    }
  }
  public static void assertRender() {
    if (Looper.myLooper() == Looper.MAIN) throw new AssertionError("GL on UI thread");
  }
}''',
    'android/os/HandlerThread.java': '''package android.os;
public class HandlerThread {
  final Looper loop = new Looper(); public HandlerThread(String name) {}
  public void start() {} public Looper getLooper() { return loop; }
  public boolean quitSafely() { return true; }
}''',
    'android/graphics/SurfaceTexture.java': '''package android.graphics;
public class SurfaceTexture {
  public interface OnFrameAvailableListener { void onFrameAvailable(SurfaceTexture texture); }
  public int width = 1, height = 1, updates, releases;
  OnFrameAvailableListener listener; android.os.Handler handler;
  public SurfaceTexture(int texture) {}
  public void setDefaultBufferSize(int w, int h) { width = w; height = h; }
  public void setOnFrameAvailableListener(OnFrameAvailableListener value, android.os.Handler h) {
    listener = value; handler = h;
  }
  public void setOnFrameAvailableListener(OnFrameAvailableListener value) { listener = value; }
  public void fire() { handler.post(() -> { if (listener != null) listener.onFrameAvailable(this); }); }
  public void updateTexImage() { android.os.Handler.assertRender(); updates++; }
  public void getTransformMatrix(float[] out) { out[0] = 1; }
  public void release() { releases++; }
}''',
    'android/view/Surface.java': '''package android.view;
public class Surface {
  public final android.graphics.SurfaceTexture texture;
  public int releases;
  public Surface(android.graphics.SurfaceTexture t) { texture = t; }
  public void release() { releases++; }
}''',
    'android/view/TextureView.java': '''package android.view;
public class TextureView {
  public static final int VISIBLE = 0;
  public interface SurfaceTextureListener {
    void onSurfaceTextureAvailable(android.graphics.SurfaceTexture t, int w, int h);
    void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture t, int w, int h);
    boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture t);
    void onSurfaceTextureUpdated(android.graphics.SurfaceTexture t);
  }
  public SurfaceTextureListener callbacks; public int width = 240, height = 320, invalidates;
  public TextureView(android.content.Context c) { onWindowVisibilityChanged(VISIBLE); }
  public void setOpaque(boolean value) {}
  public void setSurfaceTextureListener(SurfaceTextureListener value) { callbacks = value; }
  public int getWidth() { return width; } public int getHeight() { return height; }
  public void invalidate() { invalidates++; }
  public void onWindowFocusChanged(boolean focused) {}
  protected void onWindowVisibilityChanged(int visibility) {}
}''',
    'android/opengl/EGLConfig.java': 'package android.opengl; public class EGLConfig {}',
    'android/opengl/EGLContext.java': 'package android.opengl; public class EGLContext {}',
    'android/opengl/EGLDisplay.java': 'package android.opengl; public class EGLDisplay {}',
    'android/opengl/EGLSurface.java': '''package android.opengl; public class EGLSurface {
  android.graphics.SurfaceTexture texture;
  EGLSurface() {} EGLSurface(android.view.Surface s) { texture = s.texture; }
}''',
    'android/opengl/GLES11Ext.java': '''package android.opengl;
public class GLES11Ext { public static final int GL_TEXTURE_EXTERNAL_OES = 1; }''',
    'javax/microedition/lcdui/graphics/PresentationPolicy.java': (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/PresentationPolicy.java').read_text(),
    'javax/microedition/lcdui/graphics/PresentationPostProcessor.java': '''package javax.microedition.lcdui.graphics;
public class PresentationPostProcessor {
  public static int draws, changedDraws, creations;
  public static int[] viewport;
  public static boolean adaptiveBitmap;
  public PresentationPostProcessor(PresentationPolicy p, boolean external, boolean adaptive) { creations++;adaptiveBitmap=adaptive; }
  public void drawExternal(int t, int w, int h, float[] matrix, int x, int y, int vw, int vh, boolean sourceChanged) {
    android.os.Handler.assertRender();
    if (sourceChanged) changedDraws++;
    if (matrix[0] != 1) throw new AssertionError("missing retained producer frame");
    viewport = new int[]{x, y, vw, vh};
    draws++;
  }
  public String getFallbackReason() { return ""; }
  public boolean isAdaptiveBitmapApplied(){return false;} public String getAppliedFilterChain() { return "none"; }
  public void release() {}
}''',
    'com/nokia/ultra/GameGraphicsPolicy.java': (ROOT / 'app/src/main/java/com/nokia/ultra/GameGraphicsPolicy.java').read_text(),
}
for name in ['AnyThread', 'UiThread', 'WorkerThread']:
    stubs[f'androidx/annotation/{name}.java'] = f'package androidx.annotation; public @interface {name} {{}}'
stubs['android/annotation/SuppressLint.java'] = 'package android.annotation; public @interface SuppressLint { String[] value(); }'
egl_constants = sorted(set(re.findall(r'EGL14\.(EGL_[A-Z0-9_]+)', view)) - {'EGL_NO_DISPLAY', 'EGL_NO_CONTEXT', 'EGL_NO_SURFACE'})
stubs['android/opengl/EGL14.java'] = '''package android.opengl;
public class EGL14 {
  public static final EGLDisplay EGL_NO_DISPLAY = new EGLDisplay();
  public static final EGLContext EGL_NO_CONTEXT = new EGLContext();
  public static final EGLSurface EGL_NO_SURFACE = new EGLSurface();
  public static int swaps;
''' + '\n'.join(f'  public static final int {name} = {i};' for i, name in enumerate(egl_constants, 1)) + '''
  public static EGLDisplay eglGetDisplay(int id) { android.os.Handler.assertRender(); return new EGLDisplay(); }
  public static boolean eglInitialize(EGLDisplay d, int[] a, int x, int[] b, int y) { return true; }
  public static boolean eglChooseConfig(EGLDisplay d, int[] a, int x, EGLConfig[] c, int y, int n, int[] count, int z) {
    c[0] = new EGLConfig(); count[0] = 1; return true;
  }
  public static EGLContext eglCreateContext(EGLDisplay d, EGLConfig c, EGLContext old, int[] a, int x) { return new EGLContext(); }
  public static EGLSurface eglCreateWindowSurface(EGLDisplay d, EGLConfig c, Object s, int[] a, int x) { return new EGLSurface((android.view.Surface)s); }
  public static boolean eglMakeCurrent(EGLDisplay d, EGLSurface a, EGLSurface b, EGLContext c) { android.os.Handler.assertRender(); return true; }
  public static boolean eglSwapInterval(EGLDisplay d, int n) { return true; }
  public static boolean eglQuerySurface(EGLDisplay d, EGLSurface s, int attr, int[] out, int x) {
    out[x] = attr == EGL_WIDTH ? s.texture.width : s.texture.height; return true;
  }
  public static boolean eglSwapBuffers(EGLDisplay d, EGLSurface s) { android.os.Handler.assertRender(); swaps++; return true; }
  public static boolean eglDestroySurface(EGLDisplay d, EGLSurface s) { return true; }
  public static boolean eglDestroyContext(EGLDisplay d, EGLContext c) { return true; }
  public static boolean eglTerminate(EGLDisplay d) { return true; }
  public static boolean eglReleaseThread() { return true; }
  public static int eglGetError() { return 0; }
}'''
gl_constants = sorted(set(re.findall(r'GLES20\.(GL_[A-Z0-9_]+)', view)))
stubs['android/opengl/GLES20.java'] = '''package android.opengl; public class GLES20 {
''' + '\n'.join(f'  public static final int {name} = {i};' for i, name in enumerate(gl_constants, 1)) + '''
  public static void glDisable(int a) {}
  public static void glGenTextures(int n, int[] out, int x) { out[x] = 1; }
  public static void glBindTexture(int a, int b) {}
  public static void glBindFramebuffer(int a, int b) {}
  public static void glViewport(int x, int y, int w, int h) {}
  public static void glClearColor(float a, float b, float c, float d) {}
  public static void glClear(int a) {}
  public static int glGetError() { return GL_NO_ERROR; }
  public static void glDeleteTextures(int n, int[] a, int x) {}
  public static void glTexParameteri(int a, int b, int c) {}
}'''
# Execute verbatim callback bodies and their production queue fields without loading a JNI library.
fields_start = wrapper.index('  public static volatile Host host;')
fields_end = wrapper.index('  private static boolean initialized;', fields_start)
callbacks = ['public static void setInputCompletionExecutor(', 'public static void invalidatePendingInput()',
             'public static boolean isInputRequestCurrent(',
             'public static void showInputDialog(', 'public static void closeInputDialog()', 'public static void exitInstance()']
stubs['InputHarness.java'] = '''import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
public class InputHarness {
''' + method(wrapper, 'public interface Host') + '\n' + wrapper[fields_start:fields_end] + '\n' + '\n'.join(method(wrapper, x) for x in callbacks) + '''
  static int submissions;
  static volatile Thread submittedBy;
  static CountDownLatch firstSubmission = new CountDownLatch(1);
  static void submitInput(String text) { submissions++; submittedBy = Thread.currentThread(); firstSubmission.countDown(); }
  static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
  public static void main(String[] args) throws Exception {
    Thread caller = Thread.currentThread();
    showInputDialog("orphan", 10);
    check(firstSubmission.await(3, TimeUnit.SECONDS), "orphan completion did not run");
    check(submittedBy != null && submittedBy != caller, "orphan completion must not re-enter guest callback thread");
    java.util.ArrayDeque<Runnable> work = new java.util.ArrayDeque<>();
    setInputCompletionExecutor(work::add);
    int baseline = submissions;
    showInputDialog("old", 10); closeInputDialog(); work.remove().run();
    check(submissions == baseline, "closed request was submitted");
    showInputDialog("old", 10); invalidatePendingInput(); work.remove().run();
    check(submissions == baseline, "previous session was submitted");
    showInputDialog("old", 10); showInputDialog("new", 10);
    work.remove().run(); check(submissions == baseline, "superseded request was submitted");
    work.remove().run(); check(submissions == baseline + 1, "current orphan not completed");
    showInputDialog("old", 10); exitInstance(); work.remove().run();
    check(submissions == baseline + 1, "exited request was submitted");
    final int[] hosted = {0};
    Host owner = new Host() {
      public void input(String text, int max) { hosted[0]++; }
      public void question(long id, String text, String yes, String no) {}
      public void dismissInput() { hosted[0]++; } public void dismissQuestion(long id) {}
      public void exited() {} public boolean openWeb(String url) { return false; }
      public void prepareAudioRecord() {}
    };
    showInputDialog("orphan", 10); host = owner; work.remove().run();
    check(submissions == baseline + 1, "fallback crossed host ownership");
    showInputDialog("hosted", 10); closeInputDialog();
    check(hosted[0] == 2 && work.isEmpty(), "host forwarding changed");
    final long[] request = {0}, dismissedRequest = {0};
    final int[] presentations = {0};
    final String[] values = {null};
    Host layered = new Host() {
      public void input(String text, int max) { throw new AssertionError("legacy callback bypassed token protocol"); }
      public void showGuestInput(long id, String text, int max) {
        request[0] = id; values[0] = text; presentations[0]++;
        check(max == 20, "guest limit lost");
        check(isInputRequestCurrent(id), "presentation token not current");
      }
      public void question(long id, String text, String yes, String no) {}
      public void dismissInput() { throw new AssertionError("legacy close bypassed token protocol"); }
      public void dismissGuestInput(long id) {
        dismissedRequest[0] = id;
        check(!isInputRequestCurrent(id), "closed request still current during dismissal");
      }
      public void dismissQuestion(long id) {}
      public void exited() {} public boolean openWeb(String url) { return false; }
      public void prepareAudioRecord() {}
    };
    host = layered;
    showInputDialog("guest field", 20);
    long firstRequest = request[0];
    check(firstRequest > 0 && presentations[0] == 1 && values[0].equals("guest field"), "guest editor presentation lost");
    check(submissions == baseline + 1 && work.isEmpty(), "showing guest editor must not complete guest input");
    check(!isInputRequestCurrent(0) && !isInputRequestCurrent(-1), "invalid token accepted");
    // Host keyboard edits are retained by the host's guest-editor field until its own completion.
    String draft = "中文回填";
    check(isInputRequestCurrent(firstRequest) && submissions == baseline + 1, "draft committed guest request");
    showInputDialog(draft, 20);
    check(!isInputRequestCurrent(firstRequest) && isInputRequestCurrent(request[0]), "new guest editor did not supersede old token");
    long secondRequest = request[0];
    closeInputDialog();
    check(dismissedRequest[0] == secondRequest && !isInputRequestCurrent(request[0]), "native close lost request identity");
    long delayedClose = dismissedRequest[0];
    showInputDialog("replacement after close", 20);
    check(delayedClose != request[0] && isInputRequestCurrent(request[0]), "old close must not identify replacement editor");
    showInputDialog("session", 20); invalidatePendingInput();
    check(!isInputRequestCurrent(request[0]), "session reset left guest editor token active");
    host = null;
    setInputCompletionExecutor(task -> { throw new RejectedExecutionException("closed"); });
    showInputDialog("late after teardown", 10);
    check(submissions == baseline + 1, "shutdown fallback re-entered guest callback");
    System.out.println("SIS input: asynchronous cancellation, close/exit/session invalidation, supersession and host ownership passed");
  }
}'''
stubs['com/nokia/ultra/SisInputReturnHarness.java'] = '''package com.nokia.ultra;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.view.Surface;
import android.opengl.EGL14;
import javax.microedition.lcdui.graphics.PresentationPostProcessor;
public class SisInputReturnHarness {
  static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
  static class Listener implements SisPresentationView.Listener {
    int ready, destroyed;
    public void onSurfaceReady(Surface s) { ready++; }
    public void onSurfaceSizeChanged() {}
    public void onSurfaceDestroyed() { destroyed++; }
    public void onRenderError(String message) { throw new AssertionError(message); }
  }
  public static void main(String[] args) {
    Listener listener = new Listener();
    SisPresentationView view = new SisPresentationView(new android.content.Context(), "none", 1, listener);
    view.setSourceSize(240, 320);
    view.requestPresentationRedraw(); // no session yet
    SurfaceTexture output = new SurfaceTexture(0);
    view.callbacks.onSurfaceTextureAvailable(output, 240, 320); Handler.drain();
    check(listener.ready == 1, "producer not published");
    Surface producerSurface = view.getInputSurface();
    SurfaceTexture producer = view.getInputSurfaceTexture();
    check(PresentationPostProcessor.draws == 0, "uninitialized producer sampled");
    producer.fire(); Handler.drain();
    int frames = producer.updates, draws = PresentationPostProcessor.draws;
    int changed = PresentationPostProcessor.changedDraws;
    check(changed == 1, "one changed-buffer notification per updateTexImage");
    check(frames == 1 && draws > 0, "initial guest frame missing");
    output.setDefaultBufferSize(9, 9); // TextureView/IME changed the backing, then restored layout
    view.requestPresentationRedraw();
    check(PresentationPostProcessor.draws == draws, "UI performed immediate GL draw");
    Handler.drain();
    check(PresentationPostProcessor.draws > draws && producer.updates == frames, "static cached frame not restored");
    check(output.width == 240 && output.height == 320, "output geometry not reasserted");
    check(PresentationPostProcessor.changedDraws == changed, "retained restore reran source filters");
    int programs = PresentationPostProcessor.creations;
    // Exercise the real renderer cache and retained-frame queue with nonmatching axes.
    view.width = 800; view.height = 400;
    view.requestPresentationRedraw(); Handler.drain();
    check(java.util.Arrays.equals(PresentationPostProcessor.viewport, new int[]{250, 0, 300, 400}), "landscape fit viewport");
    for (int repeat = 0; repeat < 5; repeat++) {
      draws = PresentationPostProcessor.draws;
      view.setStretchToFill(true);
      check(PresentationPostProcessor.draws == draws, "UI stretch performed GL draw");
      Handler.drain();
      check(java.util.Arrays.equals(PresentationPostProcessor.viewport, new int[]{0, 0, 800, 400}), "stretch cache did not invalidate");
      check(producer.updates == frames && producer.width == 240 && producer.height == 320,
          "stretch sampled or resized producer");
      check(PresentationPostProcessor.creations == programs && PresentationPostProcessor.changedDraws == changed,
          "stretch rebuilt filters or reran source effects");
      view.setStretchToFill(false); Handler.drain();
      check(java.util.Arrays.equals(PresentationPostProcessor.viewport, new int[]{250, 0, 300, 400}), "fit cache did not invalidate");
    }
    view.setStretchToFill(true); Handler.drain();
    for (int scale = 1; scale <= 4; scale++) { view.updateGraphics("none", scale); Handler.drain(); }
    check(PresentationPostProcessor.creations == programs+3, "each new scale needs its own resolve policy");
    programs=PresentationPostProcessor.creations;
    view.updateGraphics("linear", 4); Handler.drain();
    check(PresentationPostProcessor.creations == programs + 1, "filter change did not rebuild");
    check(view.getInputSurface() == producerSurface && producer.releases == 0 && listener.ready == 1,
        "input return replaced producer/session");
    draws = PresentationPostProcessor.draws;
    view.onWindowFocusChanged(true); view.onWindowVisibilityChanged(0); Handler.drain();
    check(PresentationPostProcessor.draws > draws && producer.updates == frames, "window restore lost retained frame");
    for(int scale:new int[]{2,3,4,1,4}) {
      view.updateGraphics("nearest",scale,true);Handler.drain();
      check(PresentationPostProcessor.adaptiveBitmap==(scale>1),"live automatic reconstruction follows multiplier");
    }
    view.requestPresentationRedraw();
    check(!view.callbacks.onSurfaceTextureDestroyed(output), "output ownership incorrectly handed to framework");
    SurfaceTexture replacement = new SurfaceTexture(0);
    view.callbacks.onSurfaceTextureAvailable(replacement, 240, 320);
    draws = PresentationPostProcessor.draws; Handler.drain();
    check(PresentationPostProcessor.draws == draws && producer.releases == 1,
        "queued restore sampled destroyed or replacement producer before first frame");
    check(output.releases == 1 && listener.ready == 2, "output/session lifetime mismatch");
    view.getInputSurfaceTexture().fire(); Handler.drain();
    check(java.util.Arrays.equals(PresentationPostProcessor.viewport, new int[]{0, 0, 800, 400}),
        "stretch choice lost after session recreation");
    check(view.getInputSurfaceTexture().width == 240 && view.getInputSurfaceTexture().height == 320,
        "recreated producer inherited output geometry");
    check(PresentationPostProcessor.adaptiveBitmap,"recreated session retains automatic reconstruction");
    Surface next = view.getInputSurface();
    view.requestPresentationRedraw(); view.release(); Handler.drain();
    int swaps = EGL14.swaps;
    view.requestPresentationRedraw(); view.onWindowFocusChanged(true); Handler.drain();
    check(EGL14.swaps == swaps && next.releases == 1 && view.getInputSurface() == null,
        "released renderer resurrected");
    check(listener.destroyed == 2, "unexpected producer detach/reattach");
    System.out.println("SIS view: static retained frame, IME backing geometry, render-thread dispatch, focus/visibility, stale session and release passed");
  }
}'''
with tempfile.TemporaryDirectory(prefix='sis-input-return-') as temporary:
    root = Path(temporary)
    stubs['com/nokia/ultra/SisPresentationView.java'] = view
    stubs['com/nokia/ultra/SisPresentationMath.java'] = (ROOT / 'app/src/main/java/com/nokia/ultra/SisPresentationMath.java').read_text()
    for relative, content in stubs.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
    subprocess.run([JAVAC, '-d', str(root / 'classes'), *[str(root / name) for name in stubs]], check=True)
    for harness in ['com.nokia.ultra.SisInputReturnHarness', 'InputHarness']:
        subprocess.run([JAVA, '-cp', str(root / 'classes'), harness], check=True)
