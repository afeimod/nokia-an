package com.nokia.ultra;

import java.util.Calendar;
import java.util.Locale;

/** Pure-Java date navigation helpers backed by {@link Calendar}. */
public final class CalendarNavigation {
  private CalendarNavigation() {}

  /**
   * Moves by one day horizontally or one week vertically, returning a clone of {@code selected}.
   * Unknown (including {@code null}) directions leave the clone unchanged.
   *
   * @throws IllegalArgumentException if {@code selected} is null
   */
  public static Calendar move(Calendar selected, String direction) {
    Calendar result = cloneOf(selected);
    String key = direction == null ? "" : direction.toUpperCase(Locale.ROOT);
    int days;
    switch (key) {
      case "LEFT":
        days = -1;
        break;
      case "RIGHT":
        days = 1;
        break;
      case "UP":
        days = -7;
        break;
      case "DOWN":
        days = 7;
        break;
      default:
        return result;
    }
    result.add(Calendar.DAY_OF_MONTH, days);
    return result;
  }

  /**
   * Changes the month by {@code delta}, retaining the day where possible and otherwise clipping it
   * to the target month's final day. The input calendar is never modified.
   *
   * @throws IllegalArgumentException if {@code selected} is null
   */
  public static Calendar changeMonth(Calendar selected, int delta) {
    Calendar result = cloneOf(selected);
    result.add(Calendar.MONTH, delta);
    return result;
  }

  /** Returns the selected month relative to today's month, in calendar months. */
  public static int monthOffset(Calendar today, Calendar selected) {
    requireCalendar(today, "today");
    requireCalendar(selected, "selected");
    return (selected.get(Calendar.YEAR) - today.get(Calendar.YEAR)) * 12
        + selected.get(Calendar.MONTH)
        - today.get(Calendar.MONTH);
  }

  private static Calendar cloneOf(Calendar calendar) {
    requireCalendar(calendar, "selected");
    return (Calendar) calendar.clone();
  }

  private static void requireCalendar(Calendar calendar, String name) {
    if (calendar == null) {
      throw new IllegalArgumentException(name + " must not be null");
    }
  }
}
