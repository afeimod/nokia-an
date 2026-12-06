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
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/graphics/Canvas.java': r'''
package android.graphics;
public class Canvas {
  public final java.util.List<String> events = new java.util.ArrayList<>();
}
''',
    'com/nokia/ultra/LcdScreenFilterRenderer.java': r'''
package com.nokia.ultra;
import android.graphics.Canvas;
// Isolate the viewport contract from Android's GPU; the real renderer has separate checks.
public class LcdScreenFilterRenderer {
  private LcdScreenFilter filter = LcdScreenFilter.defaults();
  public void setFilter(LcdScreenFilter value) { filter = value; }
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
  protected void dispatchDraw(android.graphics.Canvas canvas) { canvas.events.add("children"); }
  @Override protected void onMeasure(int w, int h) {
    super.onMeasure(w, h);
    for (View child : children) child.measure(w, h);
  }
  @Override protected void onLayout(int l, int t, int r, int b) {
    for (View child : children) child.layout(0, 0, child.measuredWidth, child.measuredHeight);
  }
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
    lcd.removeAllViews(); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children")),
        "powered-off empty LCD must remain uncoated black");
    lcd.addView(page); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children", "filter")),
        "clearing/replacing pages must not discard global filter configuration");
    lcd.setScreenFilter(LcdScreenFilter.defaults()); canvas.events.clear(); lcd.dispatchDraw(canvas);
    check(canvas.events.equals(java.util.Arrays.asList("children")),
        "reset must preserve the ordinary unfiltered child draw");
    System.out.println("LCD lifecycle regression: " + checks + " checks passed (4 rotations, 400 resume/focus cycles, global optical overlay contract)");
  }
  public static void main(String[] args) { new LcdLifecycleRegression().run(); }
}
'''.replace('RESTORE_METHOD', restore),
}

with tempfile.TemporaryDirectory(prefix='nokia-lcd-lifecycle-') as output:
    output = Path(output)
    sources = []
    for name, content in STUBS.items():
        target = output / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content)
        sources.append(str(target))
    sources += [str(ROOT / 'app/src/main/java/com/nokia/ultra' / name)
                for name in ['LcdDisplayPolicy.java', 'LcdScreenFilter.java', 'LcdViewportLayout.java']]
    subprocess.run([JAVAC, '-encoding', 'UTF-8', '-d', str(output), *sources], check=True)
    subprocess.run([JAVA, '-cp', str(output), 'com.nokia.ultra.LcdLifecycleRegression'], check=True)
