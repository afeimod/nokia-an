#!/usr/bin/env python3
"""Exercise production LCD layout/resume code using a minimal Android measurement cache.

This is a host-side contract regression, not an Android device or Surface/EGL test.
"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA_BIN = Path(os.environ['JAVA_HOME']) / 'bin' if os.environ.get('JAVA_HOME') else None
JAVAC = str(JAVA_BIN / 'javac') if JAVA_BIN else shutil.which('javac')
JAVA = str(JAVA_BIN / 'java') if JAVA_BIN else shutil.which('java')
if not JAVAC or not JAVA:
    raise SystemExit('A JDK is required; set JAVA_HOME or put java/javac on PATH.')


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        if source[end] == '{':
            depth += 1
        elif source[end] == '}':
            depth -= 1
        end += 1
    return source[start:end]


main = (ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java').read_text()
restore = method(main, 'private void restoreLcdGeometry()')
runtime_canvas = (ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/Canvas.java').read_text()
view_draw = method(runtime_canvas, 'public void onDraw(android.graphics.Canvas canvas)')
content_layer = method(runtime_canvas, 'private int beginLcdContentLayer(android.graphics.Canvas canvas)')
runtime_activity = (ROOT / 'runtime/jlmod/src/java/javax/microedition/shell/MicroActivity.java').read_text()
inline_current = method(runtime_activity, 'private void setInlineCurrent(Displayable previous, Displayable next)')
inline_overlay_mode = method(inline_current, 'if (inlineOverlay != null)')
assert 'setHostLcdColorEnabled(next instanceof Canvas)' in inline_overlay_mode
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/graphics/Canvas.java': r'''
package android.graphics;
public class Canvas {
  public final java.util.List<String> events = new java.util.ArrayList<>();
  public int colorDepth, framebufferLayers;
  public int getWidth() { return 240; }
  public int getHeight() { return 320; }
  private final java.util.ArrayList<Integer> savedDepths = new java.util.ArrayList<>();
  public int save() { savedDepths.add(colorDepth); return savedDepths.size(); }
  public int saveLayer(float l, float t, float r, float b, Object paint) {
    int checkpoint = save();
    events.add("framebuffer-begin"); framebufferLayers++; colorDepth++; return checkpoint;
  }
  public void restoreToCount(int checkpoint) {
    if (checkpoint < 1 || checkpoint > savedDepths.size()) throw new AssertionError("bad framebuffer restore");
    int before = colorDepth;
    colorDepth = savedDepths.get(checkpoint - 1);
    while (savedDepths.size() >= checkpoint) savedDepths.remove(savedDepths.size() - 1);
    if (before != colorDepth) events.add("framebuffer-end");
  }
  public void translate(float x, float y) {}
  public void clipRect(int l, int t, int r, int b) {}
  public void clearSurfaceHole() {
    if (colorDepth != 0) throw new AssertionError("Surface CLEAR must not enter a color layer");
    events.add("surface-hole");
  }
}
''',
    'com/nokia/ultra/LcdScreenFilterRenderer.java': r'''
package com.nokia.ultra;
import android.graphics.Canvas;
// Isolate the viewport contract from Android's GPU; the real renderer has separate checks.
public class LcdScreenFilterRenderer {
  public static final int NO_CONTENT_LAYER = -1;
  private LcdScreenFilter filter = LcdScreenFilter.defaults();
  public void setFilter(LcdScreenFilter value) { filter = value; }
  public int beginContent(Canvas canvas, int width, int height) {
    if (filter.hasContentTransform()) {
      canvas.events.add("begin-color"); return ++canvas.colorDepth;
    }
    return NO_CONTENT_LAYER;
  }
  public void endContent(Canvas canvas, int checkpoint) {
    if (checkpoint != NO_CONTENT_LAYER) {
      if (canvas.colorDepth != checkpoint) throw new AssertionError("unbalanced color layer");
      canvas.events.add("end-color"); canvas.colorDepth--;
    }
  }
  public void draw(Canvas canvas, int width, int height) {
    if (filter.isVisible() && width > 0 && height > 0) canvas.events.add("filter");
  }
}
''',
    'android/view/View.java': r'''
package android.view;
public class View {
  public static class MeasureSpec {
    public static final int EXACTLY = 0x40000000;
    public static int makeMeasureSpec(int size, int mode) { return size | mode; }
    public static int getSize(int spec) { return spec & 0x3fffffff; }
  }
  public int measuredWidth, measuredHeight, width, height, measureCalls, layoutCalls;
  public int requiredColorDepth = -1;
  public String drawEvent;
  public boolean throwOnDraw;
  public void draw(android.graphics.Canvas canvas) {
    if (requiredColorDepth >= 0 && canvas.colorDepth != requiredColorDepth)
      throw new AssertionError("unexpected layer depth: " + canvas.colorDepth + " for " + drawEvent);
    if (drawEvent != null) canvas.events.add(drawEvent);
    if (throwOnDraw) throw new IllegalStateException("injected child draw failure");
    onDraw(canvas);
  }
  protected void onDraw(android.graphics.Canvas canvas) {}
  public View() {}
  public View(android.content.Context context, android.util.AttributeSet attrs) {}
  public boolean isInEditMode() { return false; }
  public void postInvalidate() {}
  public void bringToFront() {}
  private int oldWidthSpec, oldHeightSpec;
  private boolean force = true;
  public ViewGroup parent;
  public void forceLayout() { force = true; }
  public void requestLayout() { force = true; if (parent != null) parent.requestLayout(); }
  public void measure(int w, int h) {
    if (force || oldWidthSpec != w || oldHeightSpec != h) {
      measureCalls++; onMeasure(w, h);
    }
    oldWidthSpec = w; oldHeightSpec = h;
  }
  protected void onMeasure(int w, int h) {
    measuredWidth = MeasureSpec.getSize(w); measuredHeight = MeasureSpec.getSize(h);
  }
  public void layout(int l, int t, int r, int b) {
    width = r - l; height = b - t; layoutCalls++; force = false;
    onLayout(l, t, r, b);
  }
  protected void onLayout(int l, int t, int r, int b) {}
  public void invalidate() {}
  public int getMeasuredWidth() { return measuredWidth; }
  public int getMeasuredHeight() { return measuredHeight; }
  public int getWidth() { return width; }
  public int getHeight() { return height; }
}
''',
    'android/view/ViewGroup.java': r'''
package android.view;
import java.util.ArrayList;
public class ViewGroup extends View {
  private final ArrayList<View> children = new ArrayList<>();
  public void addView(View child) { children.add(child); child.parent = this; requestLayout(); }
  public int getChildCount() { return children.size(); }
  public View getChildAt(int i) { return children.get(i); }
  public void removeAllViews() {
    for (View child : children) child.parent = null;
    children.clear(); requestLayout();
  }
  @Override public void draw(android.graphics.Canvas canvas) { dispatchDraw(canvas); }
  protected void dispatchDraw(android.graphics.Canvas canvas) {
    // Existing lifecycle expectations record only the viewport's dispatch entry.
    if (getClass().getName().equals("com.nokia.ultra.LcdViewportLayout")) canvas.events.add("children");
    for (View child : children) drawChild(canvas, child, 0);
  }
  protected boolean drawChild(android.graphics.Canvas canvas, View child, long drawingTime) {
    child.draw(canvas); return true;
  }
  @Override protected void onMeasure(int w, int h) {
    super.onMeasure(w, h);
    for (View child : children) child.measure(w, h);
  }
  @Override protected void onLayout(int l, int t, int r, int b) {
    for (View child : children) child.layout(0, 0, child.measuredWidth, child.measuredHeight);
  }
}
''',
    'android/view/SurfaceView.java': r'''
package android.view;
public class SurfaceView extends View {
  public SurfaceView(android.content.Context context) {}
  @Override public void draw(android.graphics.Canvas canvas) {
    if (canvas.colorDepth != 0) throw new AssertionError("Surface CLEAR hole was enclosed by saveLayer");
    canvas.events.add("surface-hole");
    super.draw(canvas);
  }
}
''',
    'android/opengl/GLSurfaceView.java': r'''
package android.opengl;
public class GLSurfaceView extends android.view.SurfaceView {
  public GLSurfaceView(android.content.Context context) { super(context); }
}
''',
    'android/view/TextureView.java': r'''
package android.view;
public class TextureView extends View {
  public TextureView(android.content.Context context) { drawEvent = "texture"; }
}
''',
    'android/widget/FrameLayout.java': r'''
package android.widget;
import android.content.Context;
import android.view.ViewGroup;
public class FrameLayout extends ViewGroup {
  public FrameLayout(Context context) {}
}
''',
    'com/nokia/ultra/LcdViewModeRegression.java': r'''
package com.nokia.ultra;
import javax.microedition.lcdui.graphics.LcdColorMatrix;
public final class LcdViewModeRegression {
  private static final Settings settings = new Settings();
  private static LcdColorMatrix hostLcdColorMatrix = LcdColorMatrix.IDENTITY;
  private final Object surfaceLock = new Object(), bufferLock = new Object();
  private final Paint lcdContentPaint = new Paint();
  private LcdColorMatrix appliedSurfaceLcdColor;
  private final CanvasWrapper canvasWrapper = new CanvasWrapper();
  private final Image offscreenCopy = new Image();
  private final Object virtualScreen = new Object();
  private final boolean hostViewportOverride = true;
  private final int displayWidth = 240, displayHeight = 320;
  private FpsCounter fpsCounter;
  private static int checks;
  private static final class Settings { int graphicsMode = 2, screenBackgroundColor, screenPadding; }
  private static final class Color { static final int BLACK = 0xff000000; }
  private static final class ColorMatrixColorFilter {
    static int constructions;
    final float[] matrix;
    ColorMatrixColorFilter(float[] matrix) { this.matrix = matrix; constructions++; }
  }
  private static final class Paint {
    ColorMatrixColorFilter filter;
    void setColorFilter(ColorMatrixColorFilter filter) { this.filter = filter; }
  }
  private static final class SkinLayer {
    static SkinLayer getInstance() { return null; }
    boolean hasDisplayFrame() { return false; }
  }
  private static final class FpsCounter { void increment() {} }
  private static final class Image {
    Image getRenderBitmap() { return this; }
    void prepareToDraw() {}
  }
  private static final class CanvasWrapper {
    android.graphics.Canvas canvas;
    int expectedDepth;
    boolean throwOnImage;
    void bind(android.graphics.Canvas canvas) { this.canvas = canvas; }
    void clear(int color) {
      check(canvas.colorDepth == expectedDepth, "background color conversion depth");
      canvas.events.add("framebuffer-clear");
    }
    void drawImage(Image image, Object dst) {
      check(canvas.colorDepth == expectedDepth, "framebuffer must be converted exactly once");
      canvas.events.add("framebuffer-image");
      if (throwOnImage) throw new IllegalStateException("injected framebuffer failure");
    }
  }
  CONTENT_LAYER
  VIEW_DRAW
  private static void check(boolean value, String detail) {
    checks++; if (!value) throw new AssertionError(detail);
  }
  private void run() {
    android.graphics.Canvas canvas = new android.graphics.Canvas();
    LcdColorMatrix amber = LcdColorMatrix.fromAndroid(LcdContentColor.matrix("amber", 100));
    hostLcdColorMatrix = amber; canvasWrapper.expectedDepth = 1;
    canvas.clearSurfaceHole(); onDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("surface-hole", "framebuffer-begin",
        "framebuffer-clear", "framebuffer-image", "framebuffer-end")),
        "mode 2 must wrap only onDraw framebuffer, after SurfaceView.draw CLEAR");
    check(canvas.framebufferLayers == 1 && canvas.colorDepth == 0, "mode 2 applies one color layer");
    check(java.util.Arrays.equals(lcdContentPaint.filter.matrix, amber.toAndroid()), "mode 2 uses shared matrix");
    onDraw(canvas);
    check(ColorMatrixColorFilter.constructions == 1, "mode 2 must cache its color filter");
    hostLcdColorMatrix = LcdColorMatrix.IDENTITY; canvasWrapper.expectedDepth = 0;
    int before = canvas.framebufferLayers; canvas.events.clear(); canvas.clearSurfaceHole(); onDraw(canvas);
    check(canvas.framebufferLayers == before && canvas.colorDepth == 0, "identity must bypass old color paint");
    check(canvas.events.equals(java.util.Arrays.asList("surface-hole", "framebuffer-clear", "framebuffer-image")),
        "identity must retain direct framebuffer draw");
    hostLcdColorMatrix = amber; canvasWrapper.expectedDepth = 1; canvasWrapper.throwOnImage = true;
    boolean failed = false;
    try { onDraw(canvas); } catch (IllegalStateException expected) { failed = true; }
    check(failed && canvas.colorDepth == 0, "failed mode 2 framebuffer must restore layer");
    canvasWrapper.throwOnImage = false;
    settings.graphicsMode = 0; canvas.events.clear(); onDraw(canvas);
    check(canvas.events.isEmpty(), "View onDraw must not duplicate independent Surface output");
    settings.graphicsMode = 2;
    hostLcdColorMatrix = LcdColorMatrix.fromAndroid(LcdContentColor.matrix("grayscale",100));
    onDraw(canvas);
    check(ColorMatrixColorFilter.constructions == 2, "changed settings must rebuild cached paint once");
    check(canvas.colorDepth == 0, "changed settings must balance color layer");
    System.out.println("LCD Java View mode regression: " + checks + " checks passed (CLEAR outside, matrix once, identity reset, cached Paint, exception cleanup)");
  }
  public static void main(String[] args) { new LcdViewModeRegression().run(); }
}
'''.replace('CONTENT_LAYER', content_layer).replace('VIEW_DRAW', view_draw),
    'com/nokia/ultra/LcdLifecycleRegression.java': r'''
package com.nokia.ultra;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
public class LcdLifecycleRegression {
  private final LcdViewportLayout lcd = new LcdViewportLayout(new Context());
  private final ViewGroup shell = new ViewGroup();
  private final FrameLayout page = new FrameLayout(new Context());
  private final View game = new View();
  private int lcdRotation;
  private int checks;
  RESTORE_METHOD
  private void check(boolean condition, String detail) {
    checks++; if (!condition) throw new AssertionError(detail);
  }
  private int exact(int size) { return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY); }
  private void traverse(int width, int height) {
    // Window measures at display size. LCD must own the guest's logical size itself.
    shell.measure(exact(width), exact(height));
    shell.layout(0, 0, width, height);
  }
  private void run() {
    shell.addView(lcd); lcd.addView(page); page.addView(game);
    for (int angle : new int[] {0, 90, 180, 270}) {
      lcdRotation = angle; restoreLcdGeometry(); traverse(1080, 2400);
      int w = LcdDisplayPolicy.width(angle), h = LcdDisplayPolicy.height(angle);
      check(lcd.measuredWidth == w && lcd.measuredHeight == h, "LCD was measured in display pixels");
      check(game.width == w && game.height == h, "retained content has incorrect logical bounds");
      for (int cycle = 0; cycle < 100; cycle++) {
        // Corrupt a retained descendant without changing outer bounds/specs: only forcing
        // the LCD itself leaves this descendant's matching-spec measurement cache intact.
        game.measuredWidth = 1080; game.measuredHeight = 2400;
        int beforeLayouts = lcd.layoutCalls, beforeMeasures = game.measureCalls;
        restoreLcdGeometry(); restoreLcdGeometry(); // resume followed by window focus
        check(lcd.layoutCalls == beforeLayouts, "restore must not layout before window measurement");
        check(game.measureCalls == beforeMeasures, "restore must defer measurement to the window");
        traverse(cycle % 2 == 0 ? 1080 : 720, cycle % 2 == 0 ? 2400 : 1560);
        check(game.measureCalls == beforeMeasures + 1, "retained descendant skipped remeasurement");
        check(game.width == w && game.height == h, "resume enlarged retained page/game");
        check(lcd.getChildAt(0) == page && page.getChildAt(0) == game,
            "resume must preserve the existing page and game objects");
      }
    }
    android.graphics.Canvas canvas = new android.graphics.Canvas();
    int width = lcd.getMeasuredWidth(), height = lcd.getMeasuredHeight();
    lcd.setScreenFilter(LcdScreenFilter.preset("tft"));
    lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "filter")),
        "optical material must draw after every child, not below dialogs/surface holes");
    check(lcd.getChildCount() == 1 && lcd.getChildAt(0) == page,
        "filter must not insert an input-catching child");
    check(lcd.getMeasuredWidth() == width && lcd.getMeasuredHeight() == height,
        "filter settings must not change logical measurement");
    lcd.setScreenFilter(LcdScreenFilter.preset("nokia-lcd")); canvas.events.clear();
    lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("begin-color", "children", "end-color", "filter")),
        "content conversion must enclose children once and restore before optical material");
    lcd.removeAllViews(); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children")),
        "powered-off empty LCD must remain uncoated black");
    lcd.setScreenFilter(LcdScreenFilter.preset("tft"));
    lcd.addView(page); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "filter")),
        "clearing/replacing pages must not discard global filter configuration");
    lcd.setScreenFilter(LcdScreenFilter.defaults()); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children")),
        "reset must preserve the ordinary unfiltered child draw");
    check(canvas.colorDepth == 0, "ordinary content must restore its layer");
    testSurfaceBranches(canvas);
    System.out.println("LCD lifecycle regression: " + checks + " checks passed (4 rotations, 400 resume/focus cycles, Surface hole exclusion, TextureView/overlay color contract)");
  }
  private void testSurfaceBranches(android.graphics.Canvas canvas) {
    lcd.removeAllViews();
    lcd.setScreenFilter(LcdScreenFilter.preset("nokia-lcd"));
    FrameLayout branch = new FrameLayout(new Context());
    FrameLayout nested = new FrameLayout(new Context());
    android.view.SurfaceView surface = new android.view.SurfaceView(new Context());
    android.opengl.GLSurfaceView gl = new android.opengl.GLSurfaceView(new Context());
    nested.addView(gl); branch.addView(nested); branch.addView(surface);
    View mixedBranchLabel = new View(); mixedBranchLabel.requiredColorDepth = 0;
    branch.addView(mixedBranchLabel); // The whole Surface-containing branch must remain layer-free.
    View overlay = new View(); overlay.drawEvent = "overlay"; overlay.requiredColorDepth = 1;
    android.view.TextureView texture = new android.view.TextureView(new Context());
    texture.requiredColorDepth = 1;
    lcd.addView(branch); lcd.addView(overlay); lcd.addView(texture);
    canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "surface-hole", "surface-hole",
        "begin-color", "overlay", "end-color", "begin-color", "texture", "end-color", "filter")),
        "nested Surface/GL branches must bypass every layer while independent siblings convert once");
    check(canvas.colorDepth == 0, "mixed composition must restore every child layer");

    // A child throwing must restore its color layer, and must not leave child filtering enabled.
    overlay.throwOnDraw = true; canvas.events.clear();
    boolean failed = false;
    try { lcd.dispatchDraw(canvas); } catch (IllegalStateException expected) { failed = true; }
    check(failed && canvas.colorDepth == 0, "failed ordinary sibling must restore its own layer");
    overlay.throwOnDraw = false;
    lcd.removeAllViews(); lcd.addView(texture); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("begin-color", "children", "texture", "end-color", "filter")),
        "removing Surface must restore one whole-content layer, without double conversion");

    // Insert/remove a Surface without changing the viewport's direct child identity.
    lcd.removeAllViews(); lcd.addView(branch); branch.removeAllViews(); branch.addView(texture);
    canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("begin-color", "children", "texture", "end-color", "filter")),
        "ordinary nested TextureView must inherit parent color exactly once");
    branch.addView(surface); texture.requiredColorDepth = 0;
    canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "texture", "surface-hole", "filter")),
        "late nested Surface insertion must invalidate whole-layer eligibility immediately");
    check(canvas.colorDepth == 0, "Surface branches must not change layer depth");

    lcd.setScreenFilter(LcdScreenFilter.defaults()); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "texture", "surface-hole")),
        "disabled colors/material must preserve Surface hole and ordinary child drawing");
    branch.removeAllViews(); branch.addView(texture); texture.requiredColorDepth = 1;
    lcd.setScreenFilter(LcdScreenFilter.preset("nokia-lcd")); canvas.events.clear();
    texture.throwOnDraw = true; failed = false;
    try { lcd.dispatchDraw(canvas); } catch (IllegalStateException expected) { failed = true; }
    check(failed && canvas.colorDepth == 0, "whole-content path must restore when a child throws");
    texture.throwOnDraw = false;
  }
  public static void main(String[] args) { new LcdLifecycleRegression().run(); }
}
'''.replace('RESTORE_METHOD', restore),
}


STUBS.update({
    'android/util/AttributeSet.java': 'package android.util; public interface AttributeSet {}',
    'android/graphics/Paint.java': r"""
package android.graphics;
public class Paint {
  public ColorMatrixColorFilter filter;
  public void setColorFilter(ColorMatrixColorFilter value) { filter = value; }
}
""",
    'android/graphics/ColorMatrixColorFilter.java': r"""
package android.graphics;
public class ColorMatrixColorFilter {
  public static int constructions;
  public final float[] matrix;
  public ColorMatrixColorFilter(float[] matrix) { this.matrix = matrix; constructions++; }
}
""",
    'javax/microedition/lcdui/Canvas.java': r"""
package javax.microedition.lcdui;
import javax.microedition.lcdui.graphics.LcdColorMatrix;
public class Canvas {
  public static LcdColorMatrix hostLcdColorMatrix = LcdColorMatrix.IDENTITY;
  SNAPSHOT_GETTER
}
""".replace('SNAPSHOT_GETTER', method(runtime_canvas, 'public static LcdColorMatrix getHostLcdColorTransform()')),
    'javax/microedition/lcdui/graphics/CanvasWrapper.java': r"""
package javax.microedition.lcdui.graphics;
public class CanvasWrapper {
  public static int expectedDepth;
  public static boolean throwOnPaint;
  private android.graphics.Canvas canvas;
  public CanvasWrapper(boolean filter) {}
  public void bind(android.graphics.Canvas canvas) { this.canvas = canvas; }
  public void paintMarker() {
    if (canvas.colorDepth != expectedDepth) throw new AssertionError("softkey color depth " + canvas.colorDepth);
    canvas.events.add("softkeys");
    if (throwOnPaint) throw new IllegalStateException("injected softkey paint failure");
  }
}
""",
    'com/nokia/ultra/LcdInlineOverlayRegression.java': r"""
package com.nokia.ultra;
import android.content.Context;
import android.view.View;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.graphics.CanvasWrapper;
import javax.microedition.lcdui.graphics.LcdColorMatrix;
import javax.microedition.lcdui.overlay.OverlayView;
public final class LcdInlineOverlayRegression {
  private final OverlayView inlineOverlay = new OverlayView(new Context(), null);
  private int checks;
  private void next(Object next) { INLINE_OVERLAY_MODE }
  private void check(boolean value, String detail) {
    checks++; if (!value) throw new AssertionError(detail);
  }
  private void run() {
    LcdViewportLayout lcd = new LcdViewportLayout(new Context());
    lcd.setScreenFilter(LcdScreenFilter.preset("nokia-lcd"));
    FrameLayout container = new FrameLayout(new Context());
    SurfaceView surface = new SurfaceView(new Context());
    inlineOverlay.addLayer(g -> g.paintMarker());
    inlineOverlay.setVisibility(true);
    container.addView(surface); container.addView(inlineOverlay); lcd.addView(container);
    int widthSpec = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
    int heightSpec = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY);
    lcd.measure(widthSpec, heightSpec); lcd.layout(0, 0, 240, 320);
    Canvas.hostLcdColorMatrix = LcdColorMatrix.fromAndroid(LcdContentColor.matrix("nokia",100));
    android.graphics.Canvas canvas = new android.graphics.Canvas();
    CanvasWrapper.expectedDepth = 1;
    next(new Canvas()); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "surface-hole", "framebuffer-begin",
        "softkeys", "framebuffer-end", "filter")), "Canvas softkeys require a local layer outside Surface holes");
    check(canvas.framebufferLayers == 1 && canvas.colorDepth == 0, "Canvas softkeys matrix exactly once");
    check(android.graphics.ColorMatrixColorFilter.constructions == 1, "overlay caches matrix Paint");
    canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(android.graphics.ColorMatrixColorFilter.constructions == 1, "unchanged overlay frame must reuse Paint");

    // Both Form and TextBox are non-Canvas Displayables. Their parent is responsible for color.
    container.removeAllViews(); container.addView(new View()); container.addView(inlineOverlay);
    for (int ordinaryPage = 0; ordinaryPage < 2; ordinaryPage++) {
      next(new Object()); canvas.events.clear(); int before = canvas.framebufferLayers;
      lcd.dispatchDraw(canvas);
      check(canvas.events.equals(java.util.Arrays.asList("begin-color", "children", "softkeys", "end-color", "filter")),
          "Form/TextBox softkeys must inherit one parent layer");
      check(canvas.framebufferLayers == before && canvas.colorDepth == 0, "Form/TextBox must disable local color");
    }
    container.removeAllViews(); container.addView(surface); container.addView(inlineOverlay);
    next(new Canvas()); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.contains("framebuffer-begin") && canvas.colorDepth == 0, "returning to Canvas restores local overlay color");

    Canvas.hostLcdColorMatrix = LcdColorMatrix.IDENTITY;
    lcd.setScreenFilter(LcdScreenFilter.defaults()); CanvasWrapper.expectedDepth = 0;
    canvas.events.clear(); int before = canvas.framebufferLayers; lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "surface-hole", "softkeys")),
        "disabled style must bypass stale local overlay Paint");
    check(canvas.framebufferLayers == before && canvas.colorDepth == 0, "identity overlay must not allocate a layer");

    Canvas.hostLcdColorMatrix = LcdColorMatrix.fromAndroid(LcdContentColor.matrix("amber",75));
    lcd.setScreenFilter(LcdScreenFilter.preset("amber-lcd")); CanvasWrapper.expectedDepth = 1;
    CanvasWrapper.throwOnPaint = true; boolean failed = false;
    try { lcd.dispatchDraw(canvas); } catch (IllegalStateException expected) { failed = true; }
    check(failed && canvas.colorDepth == 0, "Canvas overlay exceptions must restore local layer");
    container.removeAllViews(); container.addView(inlineOverlay); next(null); failed = false;
    try { lcd.dispatchDraw(canvas); } catch (IllegalStateException expected) { failed = true; }
    check(failed && canvas.colorDepth == 0, "ordinary overlay exceptions must restore parent layer");
    CanvasWrapper.throwOnPaint = false;
    System.out.println("LCD inline overlay regression: " + checks + " checks passed (Canvas/Form/TextBox transitions, one matrix, identity reset, cached Paint, exception cleanup)");
  }
  public static void main(String[] args) { new LcdInlineOverlayRegression().run(); }
}
""".replace('INLINE_OVERLAY_MODE', inline_overlay_mode),
})

with tempfile.TemporaryDirectory(prefix='nokia-lcd-lifecycle-') as output:
    output = Path(output)
    sources = []
    for name, content in STUBS.items():
        target = output / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content)
        sources.append(str(target))
    sources += [str(ROOT / 'app/src/main/java/com/nokia/ultra' / name)
                for name in ['LcdDisplayPolicy.java', 'LcdContentColor.java', 'LcdScreenFilter.java', 'LcdViewportLayout.java']]
    sources.append(str(ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/graphics/LcdColorMatrix.java'))
    sources += [str(ROOT / 'runtime/jlmod/src/java/javax/microedition/lcdui/overlay' / name)
                for name in ['OverlayView.java', 'Layer.java']]
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-d', str(output), *sources], check=True)
    subprocess.run([JAVA, '-cp', str(output), 'com.nokia.ultra.LcdLifecycleRegression'], check=True)
    subprocess.run([JAVA, '-cp', str(output), 'com.nokia.ultra.LcdViewModeRegression'], check=True)

    subprocess.run([JAVA, '-cp', str(output), 'com.nokia.ultra.LcdInlineOverlayRegression'], check=True)
