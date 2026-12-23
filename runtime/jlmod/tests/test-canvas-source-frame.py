#!/usr/bin/env python3
"""Run extracted production Canvas recovery methods against deterministic Surface fakes.
No Android/EGL rendering is simulated: verifies source selection, dispatch and lock order.
"""
from pathlib import Path
import os
import sys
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class CanvasSourceFrameHostTest {
    private volatile View innerView = new SurfaceView();
    private volatile Surface surface = new Surface();
    private volatile long surfaceGeneration;
    private Renderer renderer;
    private final Object surfaceLock = new Object(), softwareDrawLock = new Object(), bufferLock = new Object();
    private final Object paintEvent = new Object();
    private final AtomicBoolean sourceFramePending = new AtomicBoolean();
    private volatile boolean sourceFrameRequested;
    private final CanvasWrapper canvasWrapper = new CanvasWrapper();
    private final Image offscreenCopy = new Image();
    private final Object virtualScreen = new Object();
    private final Settings settings = new Settings();
    private boolean hostViewportOverride, parallelRedraw, visible;
    CanvasSourceFrameHostTest() { ContextHolder.activity = new MicroActivity(this); }
    private final Handler uiHandler = new Handler();
    private FpsCounter fpsCounter;
    private Overlay overlay;
    private final SoftBar softBar = new SoftBar();
    private int displayWidth = 240, displayHeight = 320, guestQueued, canceled;
    static final String TAG = "Canvas";
    void repaint() { guestQueued++; }
    void repaintInternal() { guestQueued++; }
    void cancelPointerInput() { canceled++; }
    void refreshControlLayout() {}
    int beginLcdContentLayer(android.graphics.Canvas canvas) { return -1; }
    boolean presentationBitmapFilter() { return false; }
    __RESUME__
    __REQUEST__
    __REPAINT__
    __FLUSH__
    class ViewCallbacks {
        final View mView;
        final OverlayView overlayView = new OverlayView();
        ViewCallbacks(View view) { mView = view; }
        void updateDisplaySize(int w, int h) { displayWidth=w; displayHeight=h; }
        __CREATED__
        __TEXTURE_CREATED__
        __AVAILABLE__
        __CHANGED__
        __DESTROYED__
        __SURFACE_DESTROYED__
    }
    static class View {
        int invalidates, focuses;
        boolean focused;
        boolean hasFocus() { return focused; }
        void requestFocus() { focuses++; focused=true; }
        void postInvalidate() { invalidates++; }
        int getWidth() { return 240; }
        int getHeight() { return 320; }
    }
    static class SurfaceView extends View {}
    static class Renderer {
        int requests, starts, stops;
        void requestRender() { requests++; }
        void start() { starts++; }
        void stop() { stops++; }
    }
    static class Surface {
        volatile boolean valid = true;
        final CountDownLatch acquired = new CountDownLatch(1), posting = new CountDownLatch(1);
        volatile CountDownLatch acquireGate, postGate;
        volatile int locks, hardwareLocks, posts, lastPixel;
        volatile Thread lockThread;
        boolean isValid() { return valid; }
        android.graphics.Canvas lockCanvas(Object ignored) {
            lockThread=Thread.currentThread(); locks++; acquired.countDown(); await(acquireGate);
            return new android.graphics.Canvas();
        }
        android.graphics.Canvas lockHardwareCanvas() { hardwareLocks++; return lockCanvas(null); }
        void unlockCanvasAndPost(android.graphics.Canvas canvas) {
            posting.countDown(); await(postGate); posts++; lastPixel=canvas.pixel;
        }
    }
    static class Image { volatile int pixel = 0x12345678; }
    static class CanvasWrapper {
        android.graphics.Canvas canvas;
        void setFilterBitmap(boolean enabled) { if(enabled)throw new AssertionError("raw sampling"); }
        void bind(android.graphics.Canvas target) { canvas=target; }
        void clear(int color) { canvas.pixel=0; }
        void drawImage(Image image, Object bounds) { canvas.pixel=image.pixel; }
    }
    static class Settings { int graphicsMode, screenBackgroundColor, screenPadding; boolean showFps; }
    static class Handler {
        int sends, removes;
        boolean hasMessages(int value) { return false; }
        void sendEmptyMessage(int value) { sends++; }
        void removeMessages(int value) { removes++; }
    }
    static class Looper {
        static final Thread MAIN_THREAD = Thread.currentThread();
        static final Looper MAIN = new Looper();
        static Looper getMainLooper() { return MAIN; }
        static Looper myLooper() { return Thread.currentThread() == MAIN_THREAD ? MAIN : null; }
    }
    static class Schedulers {
        static final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
        static final Schedulers IO = new Schedulers();
        static Schedulers io() { return IO; }
        void scheduleDirect(Runnable task) { tasks.add(task); }
    }
    static class Log { static void w(String tag, String message) { throw new AssertionError(message); } }
    static class Color { static final int BLACK = 0xff000000; }
    static class SkinLayer { static SkinLayer getInstance() { return null; } boolean hasDisplayFrame() { return false; } }
    static class SurfaceHolder { final Surface surface; SurfaceHolder(Surface s) { surface=s; } Surface getSurface() { return surface; } }
    static class Overlay { void setTarget(Object c) {} void cancel() {} }
    static class MicroActivity {
        Object current;
        MicroActivity(Object current) { this.current=current; }
        Object getCurrent() { return current; }
    }
    static class ContextHolder {
        static MicroActivity activity;
        static MicroActivity getActivity() { return activity; }
        static Overlay getVk() { return null; }
    }
    static class OverlayView { void addLayer(Object o) {} void addLayer(Object o,int n) {} void removeLayer(Object o) {} void setVisibility(boolean v) {} }
    static class FpsCounter { FpsCounter(OverlayView v) {} void stop() {} void increment() {} }
    static class SoftBar { void closeMenu() {} }
    static class CanvasEvent {
        static final int SHOW_NOTIFY=1,HIDE_NOTIFY=2;
        static Object getInstance(Object c,int type) { return type; }
    }
    static class Display {
        static int events;
        static void postEvent(Object event) { events++; }
    } // guest queue deliberately never executes
    static int checks;
    static void check(boolean ok,String label) { checks++; if (!ok) throw new AssertionError(label); }
    static void await(CountDownLatch latch) {
        if (latch == null) return;
        try { if (!latch.await(3, TimeUnit.SECONDS)) throw new AssertionError("latch timeout"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
    static Thread worker() {
        Runnable task=Schedulers.tasks.poll();
        check(task != null,"software source task queued");
        Thread thread=new Thread(task,"source-frame-worker"); thread.start(); return thread;
    }
    static void join(Thread thread) throws Exception {
        thread.join(1000); check(!thread.isAlive(),"callback returns without native/guest wait");
    }
    static void drain() throws Exception {
        int budget=10;
        while (!Schedulers.tasks.isEmpty() && budget-- > 0) join(worker());
        check(Schedulers.tasks.isEmpty(),"bounded source work");
    }
    static void restoreWithBlockedGuest(int mode, boolean parallel) throws Exception {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        c.settings.graphicsMode=mode; c.parallelRedraw=parallel;
        CountDownLatch holding=new CountDownLatch(1),release=new CountDownLatch(1);
        Thread guest=new Thread(() -> { synchronized(c) { synchronized(c.paintEvent) { holding.countDown(); await(release); } } });
        guest.start(); await(holding);
        try {
            c.resumeHostPresentation();
            check(Schedulers.tasks.size()==1,"resume queues source independently of guest repaint");
            check(c.surface.locks==0,"restore never locks native Surface on main");
            check(c.guestQueued==1,"guest repaint remains queued");
            for (int i=0;i<100;i++) c.requestSourceFramePresentation();
            check(Schedulers.tasks.size()==1,"duplicate restores coalesce");
            drain();
            check(c.surface.lastPixel==c.offscreenCopy.pixel,"completed source displayed with guest monitor/paint blocked");
            check(c.surface.lockThread != Looper.MAIN_THREAD,"software Surface acquire is off main");
            check(c.surface.hardwareLocks==(mode==3?1:0),"preserves software/hardware backend");
            check(c.uiHandler.sends==0,"parallel redraw cannot route restore back to UI");
            c.repaintScreen(); // an existing main-handler/limiter flush must redirect too
            check(c.surface.locks==1,"legacy UI repaint asynchronously redirects");
            drain();
            check(c.surface.locks==2,"redirected UI repaint completed");
        } finally { release.countDown(); guest.join(1000); }
    }
    static void nativeWaitDoesNotBlockLifecycle(boolean blockPost) throws Exception {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        Surface old=c.surface;
        CountDownLatch gate=new CountDownLatch(1);
        if(blockPost) old.postGate=gate; else old.acquireGate=gate;
        c.requestSourceFramePresentation(); Thread rendering=worker();
        await(blockPost?old.posting:old.acquired);
        try {
            ViewCallbacks callbacks=c.new ViewCallbacks(c.innerView);
            Thread lifecycle=new Thread(() -> callbacks.surfaceDestroyed(new SurfaceHolder(old)),"fake-ui-destroy");
            lifecycle.start(); join(lifecycle);
            check(c.surface==null,"destroy clears native-waiting Surface promptly");
            // SurfaceHolder can reuse the same Java Surface across native generations.
            callbacks.surfaceCreated(new SurfaceHolder(old));
            check(Schedulers.tasks.isEmpty(),"replacement restore coalesces while old task pending");
            old.acquireGate=null; old.postGate=null;
        } finally { gate.countDown(); }
        join(rendering); drain();
        check(old.lastPixel==c.offscreenCopy.pixel,"new generation gets source even with reused Surface identity");
        check(old.locks==2,"one latest-generation retry after native wait");
    }
    static void lastFrameSurvivesCoalescing() throws Exception {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        CountDownLatch gate=new CountDownLatch(1);
        c.surface.postGate=gate;
        c.requestSourceFramePresentation(); Thread rendering=worker(); await(c.surface.posting);
        c.offscreenCopy.pixel=0x55667788;
        for(int i=0;i<100;i++) c.requestSourceFramePresentation();
        check(Schedulers.tasks.isEmpty(),"in-flight repeats do not enqueue unbounded workers");
        c.surface.postGate=null; gate.countDown(); join(rendering); drain();
        check(c.surface.lastPixel==0x55667788,"last source update during native post is not lost");
        check(c.surface.locks==2,"in-flight repeats need only one follow-up frame");
    }
    static void viewAndGlRequests() throws Exception {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        c.settings.graphicsMode=2;
        ViewCallbacks active=c.new ViewCallbacks(c.innerView);
        ViewCallbacks stale=c.new ViewCallbacks(new SurfaceView());
        SurfaceHolder holder=new SurfaceHolder(c.surface);
        stale.surfaceChanged(holder,0,240,320); stale.surfaceCreated(holder);
        check(c.innerView.invalidates==0,"stale callbacks cannot request presentation");
        active.surfaceCreated(holder); active.surfaceChanged(holder,0,240,320); c.resumeHostPresentation();
        check(c.innerView.invalidates==4,"mode2 requests existing source for created/changed/resume");
        check(c.surface.locks==0 && Schedulers.tasks.isEmpty(),"mode2 never locks software Surface");
        c.renderer=new Renderer();
        active.surfaceCreated(holder.getSurface()); active.surfaceChanged(holder,0,240,320); c.resumeHostPresentation();
        check(c.renderer.requests==3,"GL requests existing source for created/changed/resume");
        check(Schedulers.tasks.isEmpty(),"GL restoration does not enter software queue");
    }
    static void stalePendingView() throws Exception {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        Surface old=c.surface;
        c.requestSourceFramePresentation();
        c.innerView=new SurfaceView(); c.surface=new Surface(); c.surfaceGeneration++;
        c.requestSourceFramePresentation();
        drain();
        check(old.locks==0,"queued old View/Surface is never acquired");
        check(c.surface.lastPixel==c.offscreenCopy.pixel,"replacement View source restored");
        c.requestSourceFramePresentation(); c.innerView=null;
        drain();
        check(!c.sourceFramePending.get(),"cleared View releases coalescing state");
    }
    static void resumeForegroundVisibilityAndFocus() {
        CanvasSourceFrameHostTest c=new CanvasSourceFrameHostTest();
        c.settings.graphicsMode=2;
        View view=c.innerView;
        MicroActivity activity=ContextHolder.activity;
        int events=Display.events;

        activity.current=new Object();
        c.resumeHostPresentation();
        check(!c.visible && view.focuses==0 && view.invalidates==0 && c.guestQueued==0,
                "background Canvas cannot restore visibility, focus, source or guest repaint");
        check(Schedulers.tasks.isEmpty(),"background Canvas cannot schedule a software source frame");
        activity.current=c;
        ContextHolder.activity=null;
        c.resumeHostPresentation();
        check(!c.visible && view.focuses==0 && view.invalidates==0 && c.guestQueued==0,
                "missing Activity cannot restore presentation");
        ContextHolder.activity=activity;
        c.innerView=null;
        c.resumeHostPresentation();
        check(!c.visible && view.focuses==0 && view.invalidates==0 && c.guestQueued==0,
                "detached Canvas cannot restore presentation");
        c.innerView=view;

        c.resumeHostPresentation();
        check(c.visible,"foreground surviving valid Surface restores coalesced Canvas visibility");
        check(view.focused && view.focuses==1,"foreground Canvas acquires missing focus");
        check(view.invalidates==2 && c.guestQueued==1,"foreground restore presents source and queues guest repaint");
        check(Display.events==events,"coalesced restore does not synthesize guest show or hide callbacks");
        c.resumeHostPresentation();
        check(view.focuses==1,"already focused Canvas does not request focus again");
        check(view.invalidates==4 && c.guestQueued==2,"already focused Canvas still restores presentation");

        c.visible=false;
        c.surface.valid=false;
        view.focused=false;
        c.resumeHostPresentation();
        check(!c.visible,"invalid Surface does not reopen Canvas visibility gate");
        check(view.focused && view.focuses==2 && c.guestQueued==3,
                "invalid Surface still restores live View focus and queues guest repaint");
        c.surface=null;
        c.resumeHostPresentation();
        check(!c.visible && c.guestQueued==4,"missing Surface does not reopen visibility gate");
        c.visible=true;
        c.resumeHostPresentation();
        check(c.visible,"restore does not hide an already visible Canvas while Surface is absent");
        check(Display.events==events && Schedulers.tasks.isEmpty(),
                "visibility and focus recovery never dispatch guest lifecycle or software work in View mode");
    }
    public static void main(String[] args) throws Exception {
        Looper.getMainLooper();
        restoreWithBlockedGuest(0,false); restoreWithBlockedGuest(0,true);
        restoreWithBlockedGuest(3,false); restoreWithBlockedGuest(3,true);
        nativeWaitDoesNotBlockLifecycle(false); nativeWaitDoesNotBlockLifecycle(true);
        lastFrameSurvivesCoalescing(); viewAndGlRequests(); stalePendingView();
        resumeForegroundVisibilityAndFocus();
        System.out.println("Canvas source-frame recovery: "+checks+" checks passed (host dispatch/locks, no EGL)");
    }
}
'''

source = SOURCE.read_text()
code = HARNESS
for token, signature in {
    '__RESUME__': 'public void resumeHostPresentation()',
    '__REQUEST__': 'private void requestSourceFramePresentation()',
    '__REPAINT__': 'private boolean repaintScreen()',
    '__FLUSH__': 'private void flushToScreen()',
    '__CREATED__': 'public void surfaceCreated(@NonNull SurfaceHolder holder)',
    '__TEXTURE_CREATED__': 'void surfaceCreated(Surface output)',
    '__AVAILABLE__': 'private void onSurfaceAvailable(Surface output)',
    '__CHANGED__': 'public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int newWidth, int newHeight)',
    '__DESTROYED__': 'public void surfaceDestroyed(@NonNull SurfaceHolder holder)',
    '__SURFACE_DESTROYED__': 'void surfaceDestroyed()',
}.items():
    code = code.replace(token, method(source, signature).replace('@NonNull ', '').replace('Canvas.this', 'CanvasSourceFrameHostTest.this'))
java_home = os.environ.get('JAVA_HOME', os.environ.get('NOKIA_TEST_JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64'))
with tempfile.TemporaryDirectory(prefix='nokia-source-frame-') as directory:
    directory = Path(directory)
    harness = directory / 'CanvasSourceFrameHostTest.java'
    harness.write_text(code)
    graphics = directory / 'android/graphics'
    graphics.mkdir(parents=True)
    fake_canvas = graphics / 'Canvas.java'
    fake_canvas.write_text('package android.graphics; public class Canvas { public int pixel; public void clipRect(int a,int b,int c,int d) {} public void restoreToCount(int n) {} }')
    variants = [('current', code, None)]
    if '--verify-old-restoration' in sys.argv:
        variants.extend([
            ('missing resume restoration', code.replace('requestSourceFramePresentation();', '', 1),
             'resume queues source independently of guest repaint'),
            ('native wait under lifecycle monitor', code.replace('synchronized (softwareDrawLock)', 'synchronized (surfaceLock)'),
             'callback returns without native/guest wait'),
        ])
    for label, variant, expected_failure in variants:
        harness.write_text(variant)
        subprocess.run([str(Path(java_home)/'bin/javac'), '-d', str(directory), str(fake_canvas), str(harness)], check=True)
        result = subprocess.run([str(Path(java_home)/'bin/java'), '-cp', str(directory), 'CanvasSourceFrameHostTest'],
                                capture_output=True, text=True, timeout=30)
        if expected_failure:
            assert result.returncode != 0 and expected_failure in result.stderr, (label, result.stdout, result.stderr)
            print('Old restoration baseline rejected as expected: ' + label)
        else:
            assert result.returncode == 0, result.stdout + result.stderr
            print(result.stdout, end='')
