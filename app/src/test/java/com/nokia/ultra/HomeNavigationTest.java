package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.junit.Test;

public class HomeNavigationTest {
  @Test
  public void horizontalMovesWrapOnlyWithinShortcuts() {
    for (int selected = 0; selected < 6; selected++) {
      assertEquals((selected + 5) % 6, HomeNavigation.move(selected, 3, "LEFT"));
      assertEquals((selected + 1) % 6, HomeNavigation.move(selected, 3, "RIGHT"));
    }
    for (int selected = 6; selected <= 7; selected++) {
      assertEquals(selected, HomeNavigation.move(selected, 3, "LEFT"));
      assertEquals(selected, HomeNavigation.move(selected, 3, "RIGHT"));
    }
  }

  @Test
  public void downVisitsCalendarThenHelpThenRememberedShortcut() {
    for (int shortcut = 0; shortcut < 6; shortcut++) {
      assertEquals(6, HomeNavigation.move(shortcut, shortcut, "DOWN"));
      assertEquals(7, HomeNavigation.move(6, shortcut, "DOWN"));
      assertEquals(shortcut, HomeNavigation.move(7, shortcut, "DOWN"));
    }
  }

  @Test
  public void upVisitsHelpThenCalendarThenRememberedShortcut() {
    for (int shortcut = 0; shortcut < 6; shortcut++) {
      assertEquals(7, HomeNavigation.move(shortcut, shortcut, "UP"));
      assertEquals(6, HomeNavigation.move(7, shortcut, "UP"));
      assertEquals(shortcut, HomeNavigation.move(6, shortcut, "UP"));
    }
  }

  @Test
  public void directionsAcceptUpperLowerAndMixedCaseIndependentlyOfLocale() {
    Locale original = Locale.getDefault();
    try {
      Locale.setDefault(new Locale("tr", "TR"));
      assertEquals(5, HomeNavigation.move(0, 2, "left"));
      assertEquals(0, HomeNavigation.move(5, 2, "right"));
      assertEquals(6, HomeNavigation.move(2, 2, "DoWn"));
      assertEquals(7, HomeNavigation.move(2, 2, "up"));
    } finally {
      Locale.setDefault(original);
    }
  }

  @Test
  public void unknownAndNullDirectionsKeepSelection() {
    for (int selected = 0; selected <= 7; selected++) {
      assertEquals(selected, HomeNavigation.move(selected, 3, "FIRE"));
      assertEquals(selected, HomeNavigation.move(selected, 3, ""));
      assertEquals(selected, HomeNavigation.move(selected, 3, null));
    }
  }

  @Test
  public void invalidIndicesClampBeforeNavigationWithoutOverflow() {
    assertEquals(0, HomeNavigation.move(Integer.MIN_VALUE, 3, null));
    assertEquals(7, HomeNavigation.move(Integer.MAX_VALUE, 3, null));
    assertEquals(5, HomeNavigation.move(-1, 3, "LEFT"));
    assertEquals(1, HomeNavigation.move(Integer.MIN_VALUE, 3, "RIGHT"));
    assertEquals(6, HomeNavigation.move(-1, 3, "DOWN"));
    assertEquals(7, HomeNavigation.move(-1, 3, "UP"));
    assertEquals(7, HomeNavigation.move(8, 3, "RIGHT"));
    assertEquals(3, HomeNavigation.move(8, 3, "DOWN"));
    assertEquals(6, HomeNavigation.move(Integer.MAX_VALUE, 3, "UP"));
    assertEquals(0, HomeNavigation.move(7, Integer.MIN_VALUE, "DOWN"));
    assertEquals(5, HomeNavigation.move(7, Integer.MAX_VALUE, "DOWN"));
    assertEquals(0, HomeNavigation.move(6, -1, "UP"));
    assertEquals(5, HomeNavigation.move(6, 6, "UP"));
  }

  @Test
  public void allMovesReturnValidHomeIndicesEvenForInvalidInputs() {
    int[] indices = {Integer.MIN_VALUE, -1, 0, 1, 5, 6, 7, 8, Integer.MAX_VALUE};
    String[] directions = {"LEFT", "RIGHT", "UP", "DOWN", "unknown", null};
    for (int selected : indices) {
      for (int remembered : indices) {
        for (String direction : directions) {
          int result = HomeNavigation.move(selected, remembered, direction);
          assertTrue(result >= 0 && result <= 7);
        }
      }
    }
  }
}
