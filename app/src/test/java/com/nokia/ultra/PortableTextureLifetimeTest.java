package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class PortableTextureLifetimeTest {
  @Test public void destroyedTextureWaitsForEglCleanup() {
    AtomicInteger releases = new AtomicInteger();
    PortableTextureLifetime lifetime = new PortableTextureLifetime(releases::incrementAndGet);
    lifetime.requestRelease();
    lifetime.requestRelease();
    assertEquals(0, releases.get());
    lifetime.eglDisposed();
    lifetime.eglDisposed();
    assertEquals(1, releases.get());
  }

  @Test public void explicitStopRetainsTextureUntilLaterViewDestruction() {
    AtomicInteger releases = new AtomicInteger();
    PortableTextureLifetime lifetime = new PortableTextureLifetime(releases::incrementAndGet);
    lifetime.eglDisposed();
    assertEquals(0, releases.get());
    lifetime.requestRelease();
    lifetime.requestRelease();
    assertEquals(1, releases.get());
  }

  @Test public void concurrentUiAndEglCleanupReleaseExactlyOnce() throws Exception {
    AtomicInteger releases = new AtomicInteger();
    PortableTextureLifetime lifetime = new PortableTextureLifetime(releases::incrementAndGet);
    CountDownLatch start = new CountDownLatch(1);
    Thread ui = new Thread(() -> { await(start); lifetime.requestRelease(); });
    Thread egl = new Thread(() -> { await(start); lifetime.eglDisposed(); });
    ui.start(); egl.start(); start.countDown();
    ui.join(2000); egl.join(2000);
    assertEquals(1, releases.get());
  }

  private static void await(CountDownLatch latch) {
    try { latch.await(); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
  }
}
