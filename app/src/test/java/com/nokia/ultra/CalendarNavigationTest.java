package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;
import org.junit.Test;

public class CalendarNavigationTest {
  private static Calendar date(int year, int month, int day) {
    Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US);
    calendar.clear();
    calendar.set(year, month, day, 12, 0, 0);
    return calendar;
  }

  private static void assertDate(Calendar actual, int year, int month, int day) {
    assertEquals(year, actual.get(Calendar.YEAR));
    assertEquals(month, actual.get(Calendar.MONTH));
    assertEquals(day, actual.get(Calendar.DAY_OF_MONTH));
  }

  @Test
  public void moveCrossesLeapDayMonthEndWeeksAndYearBoundariesWithoutMutatingInput() {
    Calendar leapDay = date(2024, Calendar.FEBRUARY, 29);
    long originalMillis = leapDay.getTimeInMillis();

    Calendar nextDay = CalendarNavigation.move(leapDay, "RIGHT");
    assertNotSame(leapDay, nextDay);
    assertDate(nextDay, 2024, Calendar.MARCH, 1);
    assertEquals(originalMillis, leapDay.getTimeInMillis());

    assertDate(
        CalendarNavigation.move(date(2023, Calendar.MARCH, 1), "LEFT"),
        2023,
        Calendar.FEBRUARY,
        28);
    assertDate(
        CalendarNavigation.move(date(2023, Calendar.DECEMBER, 31), "DOWN"),
        2024,
        Calendar.JANUARY,
        7);
    assertDate(
        CalendarNavigation.move(date(2024, Calendar.JANUARY, 1), "UP"),
        2023,
        Calendar.DECEMBER,
        25);
  }

  @Test
  public void moveRecognizesDirectionsWithoutCaseSensitivityAndUnknownsCloneUnchanged() {
    Calendar selected = date(2025, Calendar.JANUARY, 31);
    Calendar moved = CalendarNavigation.move(selected, "rIgHt");
    assertDate(moved, 2025, Calendar.FEBRUARY, 1);

    Calendar unknown = CalendarNavigation.move(selected, "sideways");
    assertNotSame(selected, unknown);
    assertEquals(selected.getTimeInMillis(), unknown.getTimeInMillis());
    Calendar nullDirection = CalendarNavigation.move(selected, null);
    assertNotSame(selected, nullDirection);
    assertEquals(selected.getTimeInMillis(), nullDirection.getTimeInMillis());
    assertDate(selected, 2025, Calendar.JANUARY, 31);
  }

  @Test
  public void changeMonthClipsAtMonthEndAndHandlesLeapYearAndYearBoundary() {
    Calendar january31LeapYear = date(2024, Calendar.JANUARY, 31);
    Calendar februaryLeapYear = CalendarNavigation.changeMonth(january31LeapYear, 1);
    assertNotSame(january31LeapYear, februaryLeapYear);
    assertDate(februaryLeapYear, 2024, Calendar.FEBRUARY, 29);
    assertDate(january31LeapYear, 2024, Calendar.JANUARY, 31);

    assertDate(
        CalendarNavigation.changeMonth(date(2023, Calendar.JANUARY, 31), 1),
        2023,
        Calendar.FEBRUARY,
        28);
    assertDate(
        CalendarNavigation.changeMonth(date(2024, Calendar.MARCH, 31), -1),
        2024,
        Calendar.FEBRUARY,
        29);
    assertDate(
        CalendarNavigation.changeMonth(date(2023, Calendar.DECEMBER, 31), 1),
        2024,
        Calendar.JANUARY,
        31);
    assertDate(
        CalendarNavigation.changeMonth(date(2024, Calendar.JANUARY, 31), 0),
        2024,
        Calendar.JANUARY,
        31);
  }

  @Test
  public void monthOffsetCountsAcrossYearBoundaries() {
    assertEquals(
        1,
        CalendarNavigation.monthOffset(
            date(2023, Calendar.DECEMBER, 31), date(2024, Calendar.JANUARY, 1)));
    assertEquals(
        -1,
        CalendarNavigation.monthOffset(
            date(2024, Calendar.JANUARY, 1), date(2023, Calendar.DECEMBER, 31)));
    assertEquals(
        26,
        CalendarNavigation.monthOffset(
            date(2022, Calendar.NOVEMBER, 1), date(2025, Calendar.JANUARY, 1)));
  }

  @Test
  public void calendarMethodsRejectNullCalendars() {
    assertThrows(IllegalArgumentException.class, () -> CalendarNavigation.move(null, "LEFT"));
    assertThrows(IllegalArgumentException.class, () -> CalendarNavigation.changeMonth(null, 1));
    assertThrows(
        IllegalArgumentException.class,
        () -> CalendarNavigation.monthOffset(null, date(2024, Calendar.JANUARY, 1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> CalendarNavigation.monthOffset(date(2024, Calendar.JANUARY, 1), null));
  }
}
