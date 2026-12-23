package com.nokia.ultra;

/** Sends the host LCD color transform to independently composed Java SurfaceView pixels. */
public final class LcdRuntimeColorBridge {
  private LcdRuntimeColorBridge() {}

  /**
   * Call when loading/changing LCD appearance, before launch as well as during a running game.
   * Null clears the runtime transform. The runtime copies the array and refreshes a static frame.
   * SIS TextureView, Ruffle/WebView and ordinary Android UI are handled by the viewport layer.
   * Java's TextureView presenter also inherits that viewport layer; the bridge is consumed
   * only by legacy independent SurfaceView/Canvas drawing paths. Their CLEAR hole remains
   * outside every color layer, so those paths still require the runtime transform.
   */
  public static void apply(LcdScreenFilter filter) {
    javax.microedition.lcdui.Canvas.setHostLcdColorMatrix(
        filter == null ? null : filter.contentColorMatrix());
  }
}
