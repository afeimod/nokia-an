package com.nokia.ultra;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class TaskSelectionTest {
  @Test
  public void closingExitedHighlightedTaskNeverRetargetsRemainingApp() {
    TaskSession browser = new TaskSession("browser", TaskSession.Kind.BROWSER, "Browser");
    TaskSession game = new TaskSession("sis:1", TaskSession.Kind.SYMBIAN, "Game");
    List<TaskSession> tiles = Arrays.asList(browser, game);
    Map<String, TaskSession> live = new LinkedHashMap<>();
    live.put(browser.id, browser);
    live.put(game.id, game);
    game.finish();
    live.remove(game.id);
    assertNull(TaskPolicy.selectedTask(tiles, 1, live));
    assertSame(browser, TaskPolicy.selectedTask(tiles, 0, live));
  }

  @Test
  public void sameIdReplacementCannotBeClosedByStaleTile() {
    TaskSession oldBrowser = new TaskSession("browser", TaskSession.Kind.BROWSER, "Old");
    TaskSession replacement = new TaskSession("browser", TaskSession.Kind.BROWSER, "New");
    Map<String, TaskSession> live = Collections.singletonMap("browser", replacement);
    assertNull(TaskPolicy.selectedTask(Collections.singletonList(oldBrowser), 0, live));
    assertTrue(replacement.isLive());
  }

  @Test
  public void backgroundHighlightedSessionCanBeClosed() {
    TaskSession game = new TaskSession("java:game", TaskSession.Kind.JAVA, "Game");
    game.background();
    assertSame(
        game,
        TaskPolicy.selectedTask(
            Collections.singletonList(game), 0, Collections.singletonMap(game.id, game)));
  }

  @Test
  public void invalidSelectionDoesNotClampToAnotherTask() {
    TaskSession browser = new TaskSession("browser", TaskSession.Kind.BROWSER, "Browser");
    List<TaskSession> tiles = Collections.singletonList(browser);
    Map<String, TaskSession> live = Collections.singletonMap(browser.id, browser);
    assertNull(TaskPolicy.selectedTask(tiles, -1, live));
    assertNull(TaskPolicy.selectedTask(tiles, 1, live));
    assertNull(TaskPolicy.selectedTask(null, 0, live));
    assertNull(TaskPolicy.selectedTask(tiles, 0, null));
  }
}
