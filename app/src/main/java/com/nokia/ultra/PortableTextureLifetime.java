package com.nokia.ultra;

/** Transfers a TextureView output only after both UI ownership and EGL usage have ended. */
final class PortableTextureLifetime {
  private final Runnable release;
  private boolean releaseRequested, disposed, released;

  PortableTextureLifetime(Runnable release) { this.release = release; }

  synchronized void requestRelease() {
    releaseRequested = true;
    releaseIfReady();
  }

  synchronized void eglDisposed() {
    disposed = true;
    releaseIfReady();
  }

  private void releaseIfReady() {
    if (releaseRequested && disposed && !released) {
      released = true;
      release.run();
    }
  }
}
