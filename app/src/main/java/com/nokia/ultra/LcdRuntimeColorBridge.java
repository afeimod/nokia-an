package com.nokia.ultra;

/** Sends the host LCD color transform to independently composed Java SurfaceView pixels. */
public final class LcdRuntimeColorBridge {
  private LcdRuntimeColorBridge() {}

  /**
   * Call when loading/changing LCD appearance, before launch as well as during a running game.
   * Null clears the runtime transform. The runtime copies the array and refreshes a static frame.
   * SIS TextureView, Ruffle/WebView and ordinary Android UI are handled by the viewport layer.
   * Java's View drawing mode wraps only its own onDraw framebuffer; its SurfaceView CLEAR hole
   * remains outside every color layer, just like the other SurfaceView game branches.
   */
  public static void apply(LcdScreenFilter filter) {
    javax.microedition.lcdui.Canvas.setHostLcdColorMatrix(
        filter == null ? null : filter.contentColorMatrix());
  }
}
