package com.nokia.ultra;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class PortableGraphicsOutputTest {
  @Test public void hdScaleControlsFinalBackingBufferWithoutOverscalingItsLogicalTexture() {
    assertArrayEquals(new int[]{352,416}, PortablePresentation.outputSize(352,416,1,4096));
    assertArrayEquals(new int[]{704,832}, PortablePresentation.outputSize(352,416,2,4096));
    assertArrayEquals(new int[]{1056,1248}, PortablePresentation.outputSize(352,416,3,4096));
    assertArrayEquals(new int[]{1408,1664}, PortablePresentation.outputSize(352,416,4,4096));
  }

  @Test public void backingBufferHonorsGpuAndEightMegapixelCaps() {
    int[] capped=PortablePresentation.outputSize(352,416,4,1024);
    assertEquals(866,capped[0]);
    assertEquals(1024,capped[1]);
    int[] fourMp=PortablePresentation.outputSize(2048,2048,4,8192);
    org.junit.Assert.assertTrue((long)fourMp[0]*fourMp[1]<=javax.microedition.lcdui.graphics.PresentationPolicy.MAX_INTERMEDIATE_PIXELS);
  }
}
