package com.nokia.ultra.wie;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Wire codes verified independently against both shipped Rust libraries by verify-key-abi.py. */
public class WieCoreKeyMappingTest {
  private static final String[] TARGETS_BY_WIRE_CODE = {
      "UP", "DOWN", "LEFT", "RIGHT", "OK", "SOFT_LEFT", "SOFT_RIGHT", "CLEAR",
      "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#", "CALL", "END"
  };

  @Test public void everyWireCodeHasOneUniqueHostBitAndSemanticTarget() {
    Set<Integer> codes = new HashSet<>();
    int bits = 0;
    for (WieKey key : WieKey.values()) {
      assertEquals(key.name(), TARGETS_BY_WIRE_CODE[key.nativeCode], key.targetId);
      assertTrue(key.name(), codes.add(key.nativeCode));
      assertEquals(key.name(), 0, bits & key.bits);
      bits |= key.bits;
    }
    assertEquals(22, codes.size());
    assertEquals((1 << 22) - 1, bits);
  }

  @Test public void numericSixIsNumericSixAndThreeFiveNineNeverBecomeDirections() {
    WieCore core = new WieCore();
    List<String> events = new ArrayList<>();
    WieCore.KeySink wire = (code, down) -> events.add(code + ":" + down);
    // Use the existing public host bit positions, not the enum's own bits as expectations.
    for (int bit : new int[] {13, 14, 0, 18}) {
      core.applyInput(1 << bit, wire);
      core.applyInput(0, wire);
    }
    assertEquals(Arrays.asList("14:true", "14:false", "11:true", "11:false",
        "13:true", "13:false", "17:true", "17:false"), events);
  }

  @Test public void allHostBitsReachTheCorrespondingNativeKeyDownAndUp() {
    int[] nativeCodesByHostBit = {13, 9, 5, 4, 0, 1, 2, 3, 8, 10, 20, 21, 6, 14,
        11, 12, 15, 16, 17, 18, 19, 7};
    WieCore core = new WieCore();
    List<String> events = new ArrayList<>();
    WieCore.KeySink wire = (code, down) -> events.add(code + ":" + down);
    for (int bit = 0; bit < nativeCodesByHostBit.length; bit++) {
      events.clear();
      core.applyInput(1 << bit, wire);
      core.applyInput(1 << bit, wire); // Holding a button must not emit repeats.
      core.applyInput(0, wire);
      assertEquals("host bit " + bit, Arrays.asList(nativeCodesByHostBit[bit] + ":true",
          nativeCodesByHostBit[bit] + ":false"), events);
    }
  }

  @Test public void overlappingInputChangesAndReleaseAllEmitOnlyChangedValidButtons() {
    WieCore core = new WieCore();
    List<String> events = new ArrayList<>();
    WieCore.KeySink wire = (code, down) -> events.add(code + ":" + down);
    core.applyInput((1 << 4) | (1 << 13), wire);
    core.applyInput((1 << 4) | (1 << 14) | (1 << 30), wire);
    core.applyInput(0, wire);
    assertEquals(Arrays.asList("0:true", "14:true", "11:true", "14:false",
        "0:false", "11:false"), events);
    events.clear();
    core.applyInput(1 << 31, wire);
    assertTrue(events.isEmpty());
  }
}
