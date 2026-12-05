package com.nokia.ultra;

import static org.junit.Assert.*;

import org.junit.Test;

public class TaskPolicyTest {
  @Test
  public void menuHoldBoundaryConsumesLongReleaseWithoutShortAction() {
    assertFalse(TaskPolicy.isLongMenuPress(TaskPolicy.MENU_HOLD_MILLIS - 1));
    assertTrue(TaskPolicy.isLongMenuPress(TaskPolicy.MENU_HOLD_MILLIS));
    assertTrue(TaskPolicy.shouldRunShortMenuAction(80, false));
    assertFalse(TaskPolicy.shouldRunShortMenuAction(TaskPolicy.MENU_HOLD_MILLIS, false));
    assertFalse(TaskPolicy.shouldRunShortMenuAction(80, true));
  }

  @Test
  public void selectionWrapsForDirectionalTaskbarNavigation() {
    assertEquals(2, TaskPolicy.moveSelection(0, 3, -1));
    assertEquals(0, TaskPolicy.moveSelection(2, 3, 1));
    assertEquals(1, TaskPolicy.moveSelection(-1, 3, 1));
    assertEquals(-1, TaskPolicy.moveSelection(0, 0, 1));
  }
  @Test
  public void nativeCallbacksRequireTheExactTaskAndGeneration() {
    assertTrue(TaskPolicy.acceptsSessionCallback("sis:17", 7, "sis:17", 7));
    assertFalse(TaskPolicy.acceptsSessionCallback("sis:17", 6, "sis:17", 7));
    assertFalse(TaskPolicy.acceptsSessionCallback("sis:16", 7, "sis:17", 7));
    assertFalse(TaskPolicy.acceptsSessionCallback("", 7, "", 7));
    assertFalse(TaskPolicy.acceptsSessionCallback(null, 7, "sis:17", 7));
  }

  @Test
  public void inputCannotCrossReplacementSessionsEvenWhenIdsMatch() {
    TaskSession owner = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    TaskSession replacement = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    long generation = owner.inputGeneration();
    assertTrue(TaskPolicy.canDeliverInput(owner, owner, generation));
    assertFalse(TaskPolicy.canDeliverInput(owner, replacement, generation));
    assertFalse(TaskPolicy.canDeliverInput(owner, null, generation));
    owner.finish();
    assertFalse(TaskPolicy.canDeliverInput(owner, owner, generation));
  }

  @Test
  public void overlayAndBackgroundInvalidatePendingKeyUpsBeforeAQuickReturn() {
    TaskSession owner = new TaskSession("browser", TaskSession.Kind.BROWSER, "网页");
    long original = owner.inputGeneration();
    owner.releaseInput();
    assertFalse(TaskPolicy.canDeliverInput(owner, owner, original));
    long beforeSwitch = owner.inputGeneration();
    owner.background();
    assertFalse(TaskPolicy.canDeliverInput(owner, owner, beforeSwitch));
    owner.foreground();
    assertFalse(TaskPolicy.canDeliverInput(owner, owner, beforeSwitch));
    assertTrue(TaskPolicy.canDeliverInput(owner, owner, owner.inputGeneration()));
  }

  @Test
  public void backgroundEnginesDoNotClaimBuiltinOrBrowserInputAndSounds() {
    TaskSession nativeTask = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    TaskSession browser = new TaskSession("browser", TaskSession.Kind.BROWSER, "网页");
    assertTrue(TaskPolicy.isRuntimeForeground(nativeTask, true, false));
    nativeTask.background();
    assertFalse(TaskPolicy.isRuntimeForeground(nativeTask, true, false));
    assertFalse(TaskPolicy.isRuntimeForeground(browser, true, false));
    assertFalse(TaskPolicy.isRuntimeForeground(null, true, false));
    nativeTask.foreground();
    assertFalse(TaskPolicy.isRuntimeForeground(nativeTask, false, true));
  }

  @Test
  public void runtimeAdmissionChecksEveryLiveEngine() {
    TaskSession nativeTask = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    TaskSession other = new TaskSession("java:game", TaskSession.Kind.JAVA, "Java");
    assertFalse(TaskPolicy.canStartRuntime("sis:17", java.util.Arrays.asList(nativeTask, other)));
    other.finish();
    assertTrue(TaskPolicy.canStartRuntime("sis:17", java.util.Arrays.asList(nativeTask, other)));
  }
}
