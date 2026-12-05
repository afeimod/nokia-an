package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class BrowserKeyInputTest {
  private static BrowserKeyboard.Key key(String id) {
    BrowserKeyboard.Key result = BrowserKeyboard.find(id);
    assertNotNull("Missing keyboard identity: " + id, result);
    return result;
  }

  private static BrowserKeyInput.Stroke down(BrowserKeyInput input, String source,
      String id, long now) {
    return input.change(source, key(id), true, false, 0, now);
  }

  private static BrowserKeyInput.Stroke up(BrowserKeyInput input, String source, long now) {
    return input.change(source, null, false, false, 0, now);
  }

  private static void assertStroke(BrowserKeyInput.Stroke stroke, String id, boolean down,
      boolean repeat, long downTime, long eventTime) {
    assertNotNull(stroke);
    assertSame(key(id), stroke.key);
    assertEquals(down, stroke.down);
    assertEquals(repeat, stroke.repeat);
    assertEquals(downTime, stroke.downTime);
    assertEquals(eventTime, stroke.eventTime);
  }

  private static void assertBits(int actual, int expectedOn, int expectedOff) {
    assertEquals("Required modifier bits", expectedOn, actual & expectedOn);
    assertEquals("Released modifier bits", 0, actual & expectedOff);
  }

  @Test
  public void everyCatalogueKeyProducesOneMatchingDownAndUpWithOriginalIdentityAndTime() {
    for (BrowserKeyboard.Key target : BrowserKeyboard.keys()) {
      BrowserKeyInput input = new BrowserKeyInput();
      assertTrue(input.isEmpty());
      BrowserKeyInput.Stroke first = input.change("handset:UP", target, true, false, 0, 100);
      assertStroke(first, target.id, true, false, 100, 100);
      assertTrue(input.hasSource("handset:UP"));
      assertFalse(input.isEmpty());
      assertStroke(up(input, "handset:UP", 160), target.id, false, false, 100, 160);
      assertFalse(input.hasSource("handset:UP"));
      assertTrue(input.isEmpty());
      assertNull(target.id, up(input, "handset:UP", 170));
    }
  }

  @Test
  public void unmappedDownAndUnmatchedUpNeverCreateOrReleaseAnotherSource() {
    BrowserKeyInput input = new BrowserKeyInput();
    assertNull(input.change("unmapped", null, true, false, 0, 10));
    assertTrue(input.isEmpty());
    down(input, "held", "KeyA", 20);
    assertNull(input.change("unknown", key("KeyA"), false, false, 0, 30));
    assertNull(input.change("unmapped", null, false, true, 0, 40));
    assertEquals(Arrays.asList("held"), input.sources());
    assertStroke(up(input, "held", 50), "KeyA", false, false, 20, 50);
  }

  @Test
  public void duplicateDownIsIgnoredAndRepeatRetainsTheOriginalPressAcrossRemapping() {
    BrowserKeyInput input = new BrowserKeyInput();
    assertStroke(down(input, "UP", "KeyA", 100), "KeyA", true, false, 100, 100);
    assertNull(down(input, "UP", "KeyB", 200));
    assertStroke(input.change("UP", key("KeyB"), true, true, 0, 300),
        "KeyA", true, true, 100, 300);
    assertStroke(input.change("UP", null, true, true, 0, 400),
        "KeyA", true, true, 100, 400);
    assertStroke(input.change("UP", key("KeyB"), false, true, 0, 500),
        "KeyA", false, false, 100, 500);
    assertTrue(input.isEmpty());
    assertStroke(down(input, "UP", "KeyB", 600), "KeyB", true, false, 600, 600);
  }

  @Test
  public void aFirstObservedRepeatingDownIsStillAnInitialDown() {
    BrowserKeyInput input = new BrowserKeyInput();
    assertStroke(input.change("UP", key("KeyA"), true, true, 0, 100),
        "KeyA", true, false, 100, 100);
    assertStroke(up(input, "UP", 150), "KeyA", false, false, 100, 150);
  }

  @Test
  public void sourceUpIgnoresTheCurrentMappingAndReleasesTheOriginalTarget() {
    BrowserKeyMapping mapping = new BrowserKeyMapping(0);
    BrowserKeyInput input = new BrowserKeyInput();
    assertTrue(mapping.set("UP", "KeyW"));
    down(input, "physical:UP", mapping.targetId("UP"), 100);
    assertTrue(mapping.set("UP", "KeyZ"));
    assertStroke(input.change("physical:UP", mapping.target("UP"), false, false, 0, 200),
        "KeyW", false, false, 100, 200);
    down(input, "physical:UP", mapping.targetId("UP"), 300);
    assertTrue(mapping.set("UP", ""));
    assertStroke(input.change("physical:UP", mapping.target("UP"), false, false, 0, 400),
        "KeyZ", false, false, 300, 400);
    assertTrue(input.isEmpty());
  }

  @Test
  public void overlappingSourcesShareOnePressUntilTheLastUpAndKeepItsFirstDownTime() {
    BrowserKeyInput input = new BrowserKeyInput();
    assertStroke(down(input, "UP", "KeyA", 100), "KeyA", true, false, 100, 100);
    assertNull(down(input, "2", "KeyA", 200));
    assertTrue(input.hasSource("UP"));
    assertTrue(input.hasSource("2"));
    assertEquals(Arrays.asList("UP", "2"), input.sources());
    assertNull(up(input, "UP", 300));
    // Regression: the remaining source must retain the shared Press from t=100,
    // rather than manufacturing a new downTime from its own later press at t=200.
    assertStroke(input.change("2", key("KeyZ"), true, true, 0, 400),
        "KeyA", true, true, 100, 400);
    assertNull(down(input, "OK", "KeyA", 500));
    assertNull(up(input, "2", 600));
    assertStroke(up(input, "OK", 700), "KeyA", false, false, 100, 700);
    assertTrue(input.isEmpty());
    assertStroke(down(input, "UP", "KeyA", 800), "KeyA", true, false, 800, 800);
  }

  @Test
  public void hashAndDigitThreeShareTheirPhysicalPressWithoutAnEarlyUpOrIdentityChange() {
    for (String firstId : new String[] {"Hash", "Digit3"}) {
      String secondId = firstId.equals("Hash") ? "Digit3" : "Hash";
      for (boolean releaseOriginalFirst : new boolean[] {true, false}) {
        BrowserKeyInput input = new BrowserKeyInput();
        int originalMeta = key(firstId).metaState | KeyEvent.META_NUM_LOCK_ON;
        assertEquals("Digit3", key(firstId).code);
        assertEquals(key(firstId).code, key(secondId).code);
        BrowserKeyInput.Stroke initial = down(input, "first", firstId, 100);
        assertStroke(initial, firstId, true, false, 100, 100);
        assertEquals(originalMeta, initial.metaState);
        assertNull("A second source cannot press the same physical key twice",
            down(input, "second", secondId, 200));
        assertEquals(Arrays.asList("first", "second"), input.sources());
        BrowserKeyInput.Stroke repeated =
            input.change("second", key(secondId), true, true, 0, 250);
        assertStroke(repeated, firstId, true, true, 100, 250);
        assertEquals(originalMeta, repeated.metaState);
        String releasedFirst = releaseOriginalFirst ? "first" : "second";
        String releasedLast = releaseOriginalFirst ? "second" : "first";
        assertNull("The remaining source must keep the physical key held",
            up(input, releasedFirst, 300));
        assertTrue(input.hasSource(releasedLast));
        BrowserKeyInput.Stroke remaining =
            input.change(releasedLast, key("KeyZ"), true, true, 0, 400);
        assertStroke(remaining, firstId, true, true, 100, 400);
        assertEquals("The first down owns the implicit Shift state", originalMeta,
            remaining.metaState);
        assertEquals(originalMeta, down(input, "probe", "KeyA", 450).metaState);
        up(input, "probe", 460);
        BrowserKeyInput.Stroke lastUp = up(input, releasedLast, 500);
        assertStroke(lastUp, firstId, false, false, 100, 500);
        assertEquals(originalMeta, lastUp.metaState);
        assertTrue(input.isEmpty());
        BrowserKeyInput.Stroke fresh = down(input, "fresh", secondId, 600);
        assertStroke(fresh, secondId, true, false, 600, 600);
        assertEquals("The next physical press adopts its own identity and modifiers",
            key(secondId).metaState | KeyEvent.META_NUM_LOCK_ON, fresh.metaState);
        up(input, "fresh", 650);
      }
    }
  }

  @Test
  public void locationsWithTheSameDomKeyAndLegacyCodeRemainIndependent() {
    BrowserKeyInput input = new BrowserKeyInput();
    assertStroke(down(input, "OK", "Enter", 100), "Enter", true, false, 100, 100);
    assertStroke(down(input, "2", "NumpadEnter", 200), "NumpadEnter", true, false, 200, 200);
    assertStroke(up(input, "OK", 300), "Enter", false, false, 100, 300);
    assertTrue(input.hasSource("2"));
    assertStroke(up(input, "2", 400), "NumpadEnter", false, false, 200, 400);
  }

  @Test
  public void leftAndRightShiftControlAltAndMetaAreTrackedIndependently() {
    String[] names = {"Shift", "Control", "Alt", "Meta"};
    int[] generic = {KeyEvent.META_SHIFT_ON, KeyEvent.META_CTRL_ON,
        KeyEvent.META_ALT_ON, KeyEvent.META_META_ON};
    int[] left = {KeyEvent.META_SHIFT_LEFT_ON, KeyEvent.META_CTRL_LEFT_ON,
        KeyEvent.META_ALT_LEFT_ON, KeyEvent.META_META_LEFT_ON};
    int[] right = {KeyEvent.META_SHIFT_RIGHT_ON, KeyEvent.META_CTRL_RIGHT_ON,
        KeyEvent.META_ALT_RIGHT_ON, KeyEvent.META_META_RIGHT_ON};
    for (int i = 0; i < names.length; i++) {
      BrowserKeyInput input = new BrowserKeyInput();
      assertBits(down(input, "left", names[i] + "Left", 100).metaState,
          generic[i] | left[i], right[i]);
      assertBits(down(input, "right", names[i] + "Right", 200).metaState,
          generic[i] | left[i] | right[i], 0);
      assertBits(down(input, "letter", "KeyA", 300).metaState,
          generic[i] | left[i] | right[i], 0);
      assertBits(up(input, "letter", 350).metaState,
          generic[i] | left[i] | right[i], 0);
      assertBits(up(input, "left", 400).metaState, generic[i] | right[i], left[i]);
      assertBits(down(input, "letter", "KeyA", 450).metaState,
          generic[i] | right[i], left[i]);
      up(input, "letter", 500);
      assertBits(up(input, "right", 600).metaState, 0, generic[i] | left[i] | right[i]);
      assertTrue(input.isEmpty());
    }
  }

  @Test
  public void sharedModifierStaysActiveUntilItsLastSourceIsReleased() {
    BrowserKeyInput input = new BrowserKeyInput();
    int shift = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
    down(input, "UP", "ShiftLeft", 100);
    assertNull(down(input, "2", "ShiftLeft", 200));
    assertNull(up(input, "UP", 300));
    assertBits(down(input, "letter", "KeyA", 400).metaState, shift, 0);
    up(input, "letter", 500);
    BrowserKeyInput.Stroke released = up(input, "2", 600);
    assertStroke(released, "ShiftLeft", false, false, 100, 600);
    assertBits(released.metaState, 0, shift);
  }

  @Test
  public void externalAndTargetModifiersAreCombinedWithoutLeakingIntoLaterStrokes() {
    BrowserKeyInput input = new BrowserKeyInput();
    int control = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_RIGHT_ON;
    int shift = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
    int alt = KeyEvent.META_ALT_ON | KeyEvent.META_ALT_RIGHT_ON;
    down(input, "modifier", "ControlRight", 100);
    BrowserKeyInput.Stroke hash = input.change("hash", key("Hash"), true, false, alt, 200);
    assertBits(hash.metaState, control | shift | alt | KeyEvent.META_NUM_LOCK_ON, 0);
    assertBits(down(input, "letter", "KeyA", 300).metaState, control | shift, alt);
    up(input, "letter", 350);
    assertBits(up(input, "hash", 400).metaState, control | shift, alt);
    assertBits(down(input, "letter", "KeyA", 450).metaState, control, shift | alt);
    up(input, "letter", 500);
    up(input, "modifier", 600);
    assertBits(down(input, "plain", "KeyA", 700).metaState, KeyEvent.META_NUM_LOCK_ON,
        control | shift | alt);
  }

  @Test
  public void capsNumAndScrollLocksToggleOnlyForANewLogicalPress() {
    String[] ids = {"CapsLock", "NumLock", "ScrollLock"};
    int[] masks = {KeyEvent.META_CAPS_LOCK_ON, KeyEvent.META_NUM_LOCK_ON,
        KeyEvent.META_SCROLL_LOCK_ON};
    for (int i = 0; i < ids.length; i++) {
      BrowserKeyInput input = new BrowserKeyInput();
      int initial = i == 1 ? masks[i] : 0;
      int toggled = initial == 0 ? masks[i] : 0;
      BrowserKeyInput.Stroke plain = down(input, "probe", "KeyA", 10);
      assertEquals(initial, plain.metaState & masks[i]);
      up(input, "probe", 20);
      assertEquals(toggled, down(input, "lock", ids[i], 100).metaState & masks[i]);
      assertNull(down(input, "lock", ids[i], 150));
      assertEquals(toggled,
          input.change("lock", key(ids[i]), true, true, 0, 200).metaState & masks[i]);
      assertNull(down(input, "duplicate-lock", ids[i], 250));
      assertNull(up(input, "lock", 300));
      assertEquals(toggled, up(input, "duplicate-lock", 400).metaState & masks[i]);
      assertEquals(toggled, down(input, "probe", "KeyA", 450).metaState & masks[i]);
      up(input, "probe", 500);
      assertEquals(initial, down(input, "lock", ids[i], 600).metaState & masks[i]);
      assertEquals(initial, up(input, "lock", 700).metaState & masks[i]);
    }
  }

  @Test
  public void heldFnAndLatchedFnLockBothContributeFunctionMetaWithoutRepeatingTheToggle() {
    BrowserKeyInput input = new BrowserKeyInput();
    int function = KeyEvent.META_FUNCTION_ON;
    BrowserKeyInput.Stroke fn = down(input, "fn", "Fn", 100);
    assertBits(fn.metaState, function, 0);
    assertFalse(fn.fnLock);
    assertBits(down(input, "letter", "KeyA", 150).metaState, function, 0);
    up(input, "letter", 200);
    BrowserKeyInput.Stroke fnUp = up(input, "fn", 250);
    assertBits(fnUp.metaState, 0, function);
    assertFalse(fnUp.fnLock);
    BrowserKeyInput.Stroke locked = down(input, "lock", "FnLock", 300);
    assertTrue(locked.fnLock);
    assertBits(locked.metaState, function, 0);
    assertNull(down(input, "lock", "FnLock", 350));
    assertTrue(input.change("lock", key("FnLock"), true, true, 0, 400).fnLock);
    assertNull(down(input, "duplicate-lock", "FnLock", 450));
    assertNull(up(input, "lock", 500));
    assertTrue(up(input, "duplicate-lock", 550).fnLock);
    BrowserKeyInput.Stroke letter = down(input, "letter", "KeyA", 600);
    assertTrue(letter.fnLock);
    assertBits(letter.metaState, function, 0);
    up(input, "letter", 650);
    down(input, "fn", "Fn", 700);
    BrowserKeyInput.Stroke unlocked = down(input, "lock", "FnLock", 750);
    assertFalse(unlocked.fnLock);
    assertBits(unlocked.metaState, function, 0);
    up(input, "lock", 800);
    BrowserKeyInput.Stroke released = up(input, "fn", 850);
    assertFalse(released.fnLock);
    assertBits(released.metaState, 0, function);
  }

  @Test
  public void sourcesReturnsADefensiveSnapshotSafeForReleasingAllHeldInputs() {
    BrowserKeyInput input = new BrowserKeyInput();
    down(input, "UP", "ShiftLeft", 100);
    down(input, "2", "KeyA", 200);
    down(input, "OK", "KeyA", 300);
    List<String> snapshot = input.sources();
    assertEquals(Arrays.asList("UP", "2", "OK"), snapshot);
    snapshot.clear();
    assertEquals(Arrays.asList("UP", "2", "OK"), input.sources());
    int releases = 0;
    for (String source : input.sources()) {
      BrowserKeyInput.Stroke released = input.change(source, key("KeyZ"), false, false, 0, 400);
      if (released != null) {
        releases++;
        assertFalse(released.down);
        assertFalse(released.repeat);
      }
    }
    assertEquals("One keyup per distinct held target", 2, releases);
    assertTrue(input.isEmpty());
    assertTrue(input.sources().isEmpty());
    assertBits(down(input, "new", "KeyB", 500).metaState, KeyEvent.META_NUM_LOCK_ON,
        KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON);
  }

  @Test
  public void clearForgetsAllSourcesAndTheNextDownStartsANewPress() {
    BrowserKeyInput input = new BrowserKeyInput();
    down(input, "UP", "KeyA", 100);
    down(input, "2", "KeyA", 200);
    down(input, "modifier", "ShiftLeft", 250);
    input.clear();
    assertTrue(input.isEmpty());
    assertTrue(input.sources().isEmpty());
    assertNull(up(input, "UP", 300));
    assertNull(up(input, "2", 350));
    assertNull(up(input, "modifier", 400));
    BrowserKeyInput.Stroke next = down(input, "UP", "KeyA", 500);
    assertStroke(next, "KeyA", true, false, 500, 500);
    assertBits(next.metaState, KeyEvent.META_NUM_LOCK_ON,
        KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON);
  }
}
