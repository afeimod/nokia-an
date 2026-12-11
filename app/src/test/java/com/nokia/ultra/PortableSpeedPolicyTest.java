package com.nokia.ultra;

import static org.junit.Assert.assertEquals;

import com.nokia.ultra.wie.WieSpeedPolicy;
import org.junit.Test;

public final class PortableSpeedPolicyTest {
  @Test public void presetSimulationSpeedsMatchReferenceApkAndBoundSlider() {
    assertEquals(1, WieSpeedPolicy.MIN_TENTHS);
    assertEquals(40, WieSpeedPolicy.MAX_TENTHS);
    assertEquals(10, WieSpeedPolicy.DEFAULT_TENTHS);
    assertEquals(5, WieSpeedPolicy.PRESET_TENTHS[0]);
    assertEquals(10, WieSpeedPolicy.PRESET_TENTHS[1]);
    assertEquals(15, WieSpeedPolicy.PRESET_TENTHS[2]);
    assertEquals(20, WieSpeedPolicy.PRESET_TENTHS[3]);
    assertEquals(30, WieSpeedPolicy.PRESET_TENTHS[4]);
    assertEquals(40, WieSpeedPolicy.PRESET_TENTHS[5]);
    assertEquals(0.5f, WieSpeedPolicy.toSpeed(5), 0f);
    assertEquals(1.0f, WieSpeedPolicy.toSpeed(10), 0f);
    assertEquals(1.5f, WieSpeedPolicy.toSpeed(15), 0f);
    assertEquals(4.0f, WieSpeedPolicy.toSpeed(99), 0f);
    assertEquals(0.1f, WieSpeedPolicy.toSpeed(-99), 0f);
    assertEquals(10, WieSpeedPolicy.fromSpeed(Float.NaN));
  }
}
