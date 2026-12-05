package com.nokia.ultra;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class TaskSessionTest {
  @Test
  public void retainedTaskTransitionsRemainLiveUntilExplicitExit() {
    TaskSession browser = new TaskSession("browser", TaskSession.Kind.BROWSER, "初始页");
    assertEquals(TaskSession.State.FOREGROUND, browser.state());
    browser.updateTitle("新的网页标题");
    browser.background();
    assertEquals("新的网页标题", browser.title());
    assertEquals(TaskSession.State.BACKGROUND, browser.state());
    assertTrue(browser.isLive());
    browser.foreground();
    assertEquals(TaskSession.State.FOREGROUND, browser.state());
    browser.finish();
    assertFalse(browser.isLive());
  }

  @Test(expected = IllegalStateException.class)
  public void exitedTaskCannotBeResumed() {
    TaskSession task = new TaskSession("sis:1", TaskSession.Kind.SYMBIAN, "游戏");
    task.finish();
    task.foreground();
  }

  @Test
  public void onlyOneSymbianOrJavaRuntimeCanBeLive() {
    TaskSession eka = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "EKA 游戏");
    eka.background();
    assertTrue(TaskPolicy.canStartRuntime("sis:17", Arrays.asList(eka)));
    assertFalse(TaskPolicy.canStartRuntime("java:/installed/app", Arrays.asList(eka)));
    eka.finish();
    assertTrue(TaskPolicy.canStartRuntime("java:/installed/app", Arrays.asList(eka)));
  }
  @Test
  public void surfaceReattachKeepsOneLaunchAcrossBackgroundAndForeground() {
    TaskSession task = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    assertTrue(task.requestLaunch());
    task.background();
    assertFalse(task.requestLaunch());
    task.foreground();
    assertFalse(task.requestLaunch());
    assertTrue(task.isLive());
  }

  @Test
  public void exitedSessionsCannotLaunchAndFreshSameIdSessionsCan() {
    TaskSession old = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    old.finish();
    assertFalse(old.requestLaunch());
    TaskSession fresh = new TaskSession("sis:17", TaskSession.Kind.SYMBIAN, "游戏");
    assertTrue(fresh.requestLaunch());
    TaskSession browser = new TaskSession("browser", TaskSession.Kind.BROWSER, "网页");
    assertFalse(browser.requestLaunch());
  }
}
