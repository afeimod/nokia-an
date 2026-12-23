#!/usr/bin/env python3
"""Exercise actual Java Canvas Surface callbacks with retained/replaced View identities.
Host fakes model event delivery and GLSurfaceView pause/resume, not Android EGL.
"""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'src/java/javax/microedition/lcdui/Canvas.java'

def method(source, signature):
    assert source.count(signature) == 1, signature
    start = source.index(signature)
    opening = source.index('{', start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

HARNESS = r'''
public final class CanvasSurfaceLifecycle {
    private View innerView;
    private final Renderer renderer = new Renderer();
    private final Object surfaceLock = new Object();
    private Surface surface;
    private long surfaceGeneration;
    void requestSourceFramePresentation() {}
    private Overlay overlay;
    private FpsCounter fpsCounter;
    private final SoftBar softBar = new SoftBar();
    private final Settings settings = new Settings();
    private int canceled, repaints, layouts;
    void cancelPointerInput() { canceled++; }
    void repaintInternal() { repaints++; }
    void refreshControlLayout() { layouts++; }
    class ViewCallbacks {
        final View mView;
        final OverlayView overlayView = new OverlayView();
        ViewCallbacks(View v) { mView = v; }
        __AVAILABLE__
        __CREATED__
        __CREATED_GL__
        __DESTROYED_HOLDER__
        __DESTROYED__
    }
    static class View {
        int pauses, resumes;
        void onPause() { pauses++; }
        void onResume() { resumes++; }
    }
    static class Renderer {
        View mView;
        boolean contextReady = true;
        __STOP__
        __START__
    }
    static class Settings { boolean showFps; }
    static class Surface { boolean isValid() { return true; } }
    static class SurfaceHolder { final Surface surface = new Surface(); Surface getSurface() { return surface; } }
    static class Overlay { void setTarget(Object c) {} void cancel() {} }
    static class ContextHolder { static Overlay getVk() { return null; } }
    static class OverlayView {
        int changes;
        void addLayer(Object o) { changes++; }
        void addLayer(Object o, int at) { changes++; }
        void removeLayer(Object o) { changes++; }
        void setVisibility(boolean value) { changes++; }
    }
    static class FpsCounter {
        FpsCounter(OverlayView v) {}
        void stop() {}
    }
    static class SoftBar { void closeMenu() {} }
    static class CanvasEvent {
        static final int SHOW_NOTIFY = 1, HIDE_NOTIFY = 2;
        static Object getInstance(Object canvas, int event) { return event; }
    }
    static class Display {
        static int events;
        static void postEvent(Object event) { events++; }
    }
    private static int checks;
    static void check(boolean value) {
        checks++;
        if (!value) throw new AssertionError("check " + checks);
    }
    public static void main(String[] args) {
        CanvasSurfaceLifecycle canvas = new CanvasSurfaceLifecycle();
        for (int i=0; i<100; i++) {
            View oldView = new View(), current = new View();
            ViewCallbacks old = canvas.new ViewCallbacks(oldView);
            ViewCallbacks active = canvas.new ViewCallbacks(current);
            canvas.innerView = current;
            canvas.renderer.mView = current;
            SurfaceHolder holder = new SurfaceHolder();
            Surface output = new Surface();
            int events = Display.events, canceled = canvas.canceled;
            old.surfaceCreated(holder);
            check(current.resumes == 0 && canvas.surface == null);
            old.surfaceDestroyed(holder);
            check(current.pauses == 0 && Display.events == events && canvas.canceled == canceled);
            check(old.overlayView.changes == 0);
            active.surfaceCreated(holder); // GL output must not accept SurfaceHolder callbacks
            check(current.resumes == 0 && canvas.surface == null);
            active.surfaceCreated(output);
            check(current.resumes == 1 && canvas.surface == output);
            old.surfaceDestroyed();
            check(current.pauses == 0 && canvas.surface == output);
            active.surfaceDestroyed(holder);
            check(current.pauses == 0 && canvas.surface == output);
            active.surfaceDestroyed();
            check(current.pauses == 1 && canvas.surface == null);
            check(canvas.renderer.contextReady); // only GL thread owns this flag
            active.surfaceCreated(output);
            check(current.resumes == 2 && canvas.surface == output);
            active.surfaceDestroyed();
            check(current.pauses == 2 && canvas.surface == null);
        }
        System.out.println("Canvas Surface lifecycle: " + checks + " checks passed (host callbacks, no EGL)");
    }
}
'''

source = SOURCE.read_text()
code = HARNESS
for token, signature in {
    '__AVAILABLE__': 'private void onSurfaceAvailable(Surface output)',
    '__CREATED__': 'public void surfaceCreated(@NonNull SurfaceHolder holder)',
    '__CREATED_GL__': 'void surfaceCreated(Surface output)',
    '__DESTROYED_HOLDER__': 'public void surfaceDestroyed(@NonNull SurfaceHolder holder)',
    '__DESTROYED__': 'void surfaceDestroyed()',
    '__STOP__': 'public void stop()',
    '__START__': 'public void start()',
}.items():
    code = code.replace(token, method(source, signature).replace('@NonNull ', '').replace('Canvas.this', 'CanvasSurfaceLifecycle.this'))
java_home = os.environ.get('JAVA_HOME')
assert java_home, 'set JAVA_HOME to a JDK'
with tempfile.TemporaryDirectory(prefix='nokia-surface-lifecycle-') as directory:
    directory = Path(directory)
    harness = directory / 'CanvasSurfaceLifecycle.java'
    harness.write_text(code)
    subprocess.run([str(Path(java_home)/'bin/javac'), '-d', str(directory), str(harness)], check=True)
    subprocess.run([str(Path(java_home)/'bin/java'), '-cp', str(directory), 'CanvasSurfaceLifecycle'], check=True)
