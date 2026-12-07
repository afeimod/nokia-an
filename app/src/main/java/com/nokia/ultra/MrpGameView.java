package com.nokia.ultra;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import java.io.File;

/** Actual MRP framebuffer, composite filters and host-only HD presentation inside the LCD. */
public final class MrpGameView extends FrameLayout {
  public interface Listener {
    default void onStarted() {}
    default void onExit() {}
    default void onError(String message) {}
    default void onDialog(String title, String message, int type) {}
    default void onTextInput(String title, String initial, int type, int maxLength) {}
    default void onHideDialog() {}
  }

  public static final int GUEST_WIDTH = 240;
  public static final int GUEST_HEIGHT = 320;
  private final MrpRuntime runtime;
  private final MrpPresentationView presentation;
  private boolean released;
  private boolean hostPaused;
  private int touchPointer = -1;
  private int touchX, touchY;
  private float displayScaleX = 1f, displayScaleY = 1f;

  public MrpGameView(Context context, Listener listener) {
    super(context);
    setFocusable(true);
    runtime = new MrpRuntime(context, listener == null ? new Listener() {} : listener);
    GameGraphicsSettings settings = new GameGraphicsSettings(context);
    presentation = new MrpPresentationView(context, runtime, settings.getMrpFilter(), settings.getMrpUpscale());
    presentation.setStretchToFill(settings.isMrpStretch());
    addView(presentation, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    presentation.setRunning(true);
  }

  public void updateGraphics(String filter, int upscale) { presentation.updateGraphics(filter, upscale); }
  public void setStretchToFill(boolean stretch) {
    // Pair a press in the previous coordinate space before switching geometry.
    if (touchPointer != -1) runtime.mouse(3, touchX, touchY);
    touchPointer = -1;
    presentation.setStretchToFill(stretch);
  }
  public String getGraphicsStatus() { return presentation.getGraphicsStatus(); }
  public void setDisplayPixelScale(float x, float y) {
    float nextX = SisPresentationMath.validScale(x), nextY = SisPresentationMath.validScale(y);
    if (displayScaleX == nextX && displayScaleY == nextY) return;
    // Ancestor LCD transforms change fit geometry even without a local View resize.
    if (touchPointer != -1) runtime.mouse(3, touchX, touchY);
    touchPointer = -1;
    displayScaleX = nextX;
    displayScaleY = nextY;
    presentation.setDisplayPixelScale(nextX, nextY);
  }

  public void start(File packageFile, File saveRoot) { runtime.start(packageFile, saveRoot); }
  public boolean keyDown(int androidKey) { return runtime.key(androidKey, true); }
  public boolean keyUp(int androidKey) { return runtime.key(androidKey, false); }
  public void releaseAllKeys() {
    runtime.releaseAllKeys();
    if (touchPointer != -1) runtime.mouse(3, touchX, touchY);
    touchPointer = -1;
  }
  public void onHostPause() {
    hostPaused = true;
    presentation.setRunning(false);
    releaseAllKeys();
    runtime.pause();
  }
  public void onHostResume() {
    if (released) return;
    hostPaused = false;
    runtime.resume();
    // Reassert output geometry and re-upload the retained completed frame after editor/IME.
    presentation.setRunning(true);
  }
  public void setMuted(boolean muted) { runtime.setMuted(muted); }
  public void replyDialog(boolean accepted, String text) { runtime.replyDialog(accepted, text); }
  public void release() {
    if (released) return;
    releaseAllKeys();
    released = true;
    presentation.release();
    runtime.close();
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    if (!released) presentation.setRunning(!hostPaused);
  }
  @Override protected void onDetachedFromWindow() {
    presentation.setRunning(false);
    releaseAllKeys();
    super.onDetachedFromWindow();
  }
  private int guestX(float x) {
    int[] fit = presentation.viewport();
    return MrpPresentationPolicy.guestCoordinate(x, fit[0], fit[2], GUEST_WIDTH);
  }
  private int guestY(float y) {
    int[] fit = presentation.viewport();
    return MrpPresentationPolicy.guestCoordinate(y, fit[1], fit[3], GUEST_HEIGHT);
  }
  @Override public boolean onTouchEvent(MotionEvent event) {
    if (released || hostPaused) return false;
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      int[] viewport = presentation.viewport();
      if (event.getX() < viewport[0] || event.getY() < viewport[1]
          || event.getX() >= viewport[0] + viewport[2]
          || event.getY() >= viewport[1] + viewport[3]) return false;
      touchPointer = event.getPointerId(0);
      touchX = guestX(event.getX()); touchY = guestY(event.getY());
      runtime.mouse(2, touchX, touchY);
      return true;
    }
    if (touchPointer == -1) return true;
    int index = event.findPointerIndex(touchPointer);
    if (index >= 0) { touchX = guestX(event.getX(index)); touchY = guestY(event.getY(index)); }
    if (action == MotionEvent.ACTION_CANCEL || index < 0 || action == MotionEvent.ACTION_UP
        || (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == touchPointer)) {
      runtime.mouse(3, touchX, touchY); touchPointer = -1;
      if (action == MotionEvent.ACTION_UP) performClick();
    } else if (action == MotionEvent.ACTION_MOVE) runtime.mouse(12, touchX, touchY);
    return true;
  }
  @Override public boolean performClick() { super.performClick(); return true; }
}
