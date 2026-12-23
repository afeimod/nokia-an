package com.nokia.ultra;

import android.view.MotionEvent;
import android.view.View;
import com.github.eka2l1.emu.Emulator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Pointer ownership in the actual TextureView coordinate space, after Android undoes LCD rotation. */
final class SisTouchInput implements View.OnTouchListener {
  private final Map<Integer, int[]> held = new LinkedHashMap<>();
  private int sourceWidth = 1, sourceHeight = 1, renderScale = 1;
  private int viewWidth, viewHeight;
  private SisPresentationMath.TouchViewport viewport;
  private float[] bounds;
  private boolean enabled, gesture;

  void configure(int sourceWidth, int sourceHeight, int renderScale, boolean enabled) {
    int normalizedScale = SisPresentationMath.clampUpscale(renderScale);
    if (this.sourceWidth != sourceWidth || this.sourceHeight != sourceHeight
        || this.renderScale != normalizedScale || this.enabled != enabled) {
      cancel();
      viewport = null;
    }
    this.sourceWidth = Math.max(1, sourceWidth); this.sourceHeight = Math.max(1, sourceHeight);
    this.renderScale = normalizedScale;
    this.enabled = enabled;
  }

  /** Stop dispatch before the producer and EKA's presentation scale are updated together. */
  void disable() {
    cancel();
    viewport = null;
    enabled = false;
  }

  void cancel() {
    for (Map.Entry<Integer, int[]> entry : held.entrySet()) {
      int[] point = entry.getValue();
      Emulator.touchScreen(point[0], point[1], 0, 2, entry.getKey());
    }
    held.clear(); gesture = false;
  }

  private boolean updateViewport(View view) {
    SisPresentationMath.TouchViewport current = view instanceof SisPresentationView
        ? ((SisPresentationView) view).getTouchViewport() : null;
    if (current == null || current.sourceWidth != sourceWidth || current.sourceHeight != sourceHeight
        || view.getWidth() <= 0 || view.getHeight() <= 0) {
      cancel();
      viewport = null;
      return false;
    }
    if (viewport == null || !current.sameGeometry(viewport)
        || viewWidth != view.getWidth() || viewHeight != view.getHeight()) {
      cancel();
      viewport = current;
      viewWidth = view.getWidth(); viewHeight = view.getHeight();
      bounds = current.localBounds(viewWidth, viewHeight);
    }
    return true;
  }

  private void send(MotionEvent event, int index, int action) {
    int id = event.getPointerId(index);
    // EKA converts producer pixels through its native presentation scale, exactly once.
    int x = viewport.sourceX(event.getX(index), bounds);
    int y = viewport.sourceY(event.getY(index), bounds);
    float pressure = event.getPressure(index);
    int z = action == 2 || !Float.isFinite(pressure) ? 0
        : (int) (Math.max(0, Math.min(1, pressure)) * (double) Integer.MAX_VALUE);
    Emulator.touchScreen(x, y, z, action, id);
    if (action == 2) held.remove(id); else held.put(id, new int[] {x, y});
  }

  private boolean inside(MotionEvent event, int index) {
    float x = event.getX(index), y = event.getY(index);
    return x >= bounds[0] && y >= bounds[1]
        && x < bounds[0] + bounds[2] && y < bounds[1] + bounds[3];
  }

  @Override public boolean onTouch(View view, MotionEvent event) {
    int action = event.getActionMasked(), index = event.getActionIndex();
    if (!enabled) { cancel(); return false; }
    // A resize has no valid hit region until its frame has really been swapped to this View.
    if (!updateViewport(view)) return true;
    if (action == MotionEvent.ACTION_DOWN) {
      cancel();
      gesture = true;
      if (inside(event, index)) send(event, index, 0);
      return true;
    }
    if (!gesture) return false;
    if (action == MotionEvent.ACTION_POINTER_DOWN) {
      if (inside(event, index)) send(event, index, 0);
    } else if (action == MotionEvent.ACTION_MOVE) {
      for (int i = 0; i < event.getPointerCount(); i++)
        if (held.containsKey(event.getPointerId(i))) send(event, i, 1);
    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
      if (held.containsKey(event.getPointerId(index))) send(event, index, 2);
      if (action == MotionEvent.ACTION_UP) gesture = false;
    } else if (action == MotionEvent.ACTION_CANCEL) cancel();
    return true;
  }
}
