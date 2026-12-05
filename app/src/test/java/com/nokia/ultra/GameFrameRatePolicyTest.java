package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;
import javax.microedition.lcdui.PresentationFrameLimiter;

public class GameFrameRatePolicyTest {
  @Test public void nativeAndUnlimitedRemainDistinct() {
    assertEquals("native", GameFrameRatePolicy.normalize(null));
    assertEquals("native", GameFrameRatePolicy.normalize("corrupt"));
    assertEquals(-1, GameFrameRatePolicy.javaPresentationLimit("native"));
    assertEquals(0, GameFrameRatePolicy.javaPresentationLimit("unlimited"));
    assertEquals(-1, GameFrameRatePolicy.sisRefreshRate("native"));
    assertEquals(255, GameFrameRatePolicy.sisRefreshRate("unlimited"));
    for (String mode : new String[] {"30", "60"}) {
      assertEquals(Integer.parseInt(mode), GameFrameRatePolicy.javaPresentationLimit(mode));
      assertEquals(Integer.parseInt(mode), GameFrameRatePolicy.sisRefreshRate(mode));
    }
  }

  @Test public void thirtyAndSixtyUseMonotonicFractionalFrameIntervals() {
    for (int fps : new int[] {30, 60}) {
      PresentationFrameLimiter limiter = new PresentationFrameLimiter();
      assertEquals(0, limiter.delayNanos(100, fps));
      limiter.presented(100);
      long period = (1_000_000_000L + fps - 1) / fps;
      assertEquals(period - 1, limiter.delayNanos(101, fps));
      assertEquals(1, limiter.delayNanos(100 + period - 1, fps));
      assertEquals(0, limiter.delayNanos(100 + period, fps));
      // A slow game isn't forced to generate frames or sped up to reach the cap.
      assertEquals(0, limiter.delayNanos(1_000_000_100L, fps));
      assertEquals(0, limiter.delayNanos(101, 0));
      limiter.reset();
      assertEquals(0, limiter.delayNanos(101, fps));
    }
  }

  @Test public void latePresentationDoesNotCreateCatchupBursts() {
    PresentationFrameLimiter limiter = new PresentationFrameLimiter();
    limiter.presented(2_000_000_000L);
    assertEquals(33_333_334L, limiter.delayNanos(2_000_000_000L, 30));
    assertEquals(33_333_333L, limiter.delayNanos(2_000_000_001L, 30));
  }
}
