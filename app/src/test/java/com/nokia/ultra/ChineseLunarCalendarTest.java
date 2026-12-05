package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.TimeZone;
import org.junit.Test;

public class ChineseLunarCalendarTest {
  private static ChineseLunarCalendar.LunarDate lunar(int year, int month, int day) {
    return ChineseLunarCalendar.fromGregorian(year, month, day);
  }

  @Test
  public void newYearAndEveCrossGregorianYearCorrectly() {
    ChineseLunarCalendar.LunarDate eve = lunar(2024, 2, 9);
    assertEquals(2023, eve.year);
    assertEquals(12, eve.month);
    assertEquals(30, eve.day);
    assertEquals("除夕", eve.festival);

    ChineseLunarCalendar.LunarDate newYear = lunar(2024, 2, 10);
    assertEquals(2024, newYear.year);
    assertEquals(1, newYear.month);
    assertEquals(1, newYear.day);
    assertFalse(newYear.leap);
    assertEquals("春节", newYear.festival);
    assertEquals("初一", newYear.dayLabel);
    assertEquals("农历二〇二四年正月初一", newYear.fullText);
  }

  @Test
  public void festivalsUseLunarDatesAndExcludeLeapMonthDuplicates() {
    assertEquals("元宵节", lunar(2024, 2, 24).festival);
    assertEquals("端午节", lunar(2024, 6, 10).festival);
    ChineseLunarCalendar.LunarDate midAutumn = lunar(2024, 9, 17);
    assertEquals(8, midAutumn.month);
    assertEquals(15, midAutumn.day);
    assertEquals("中秋节", midAutumn.festival);
    assertEquals("重阳节", lunar(2024, 10, 11).festival);

    ChineseLunarCalendar.LunarDate leapMidMonth = lunar(2023, 4, 5);
    assertEquals(2, leapMidMonth.month);
    assertTrue(leapMidMonth.leap);
    assertEquals("", leapMidMonth.festival);
  }

  @Test
  public void leapMonthKeepsItsNumberAndHasLeapPrefix() {
    assertEquals(2, ChineseLunarCalendar.leapMonthForYear(2023));
    ChineseLunarCalendar.LunarDate leapStart = lunar(2023, 3, 22);
    assertEquals(2023, leapStart.year);
    assertEquals(2, leapStart.month);
    assertEquals(1, leapStart.day);
    assertTrue(leapStart.leap);
    assertEquals("农历二〇二三年闰二月初一", leapStart.fullText);

    ChineseLunarCalendar.LunarDate regularStart = lunar(2023, 2, 20);
    assertEquals(2, regularStart.month);
    assertFalse(regularStart.leap);
  }

  @Test
  public void supportedBoundaryIncludesFirstAndLastSolarDatesOnly() {
    ChineseLunarCalendar.LunarDate first = lunar(1900, 1, 31);
    assertEquals(1900, first.year);
    assertEquals(1, first.month);
    assertEquals(1, first.day);

    ChineseLunarCalendar.LunarDate last = lunar(2100, 2, 8);
    assertEquals(2099, last.year);
    assertEquals(12, last.month);
    assertEquals(30, last.day);
    assertThrows(IllegalArgumentException.class, () -> lunar(1900, 1, 30));
    assertThrows(IllegalArgumentException.class, () -> lunar(2100, 2, 9));
  }

  @Test
  public void conversionIsIndependentOfDefaultTimezoneAndDaylightSaving() {
    TimeZone original = TimeZone.getDefault();
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
      ChineseLunarCalendar.LunarDate pacific = lunar(2024, 3, 10);
      TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Apia"));
      ChineseLunarCalendar.LunarDate apia = lunar(2024, 3, 10);
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
      ChineseLunarCalendar.LunarDate shanghai = lunar(2024, 3, 10);

      assertEquals(pacific.year, apia.year);
      assertEquals(pacific.month, apia.month);
      assertEquals(pacific.day, apia.day);
      assertEquals(pacific.fullText, apia.fullText);
      assertEquals(pacific.fullText, shanghai.fullText);
    } finally {
      TimeZone.setDefault(original);
    }
  }

  @Test
  public void validatesGregorianDatesAndLunarYearQueryRange() {
    assertThrows(IllegalArgumentException.class, () -> lunar(2023, 2, 29));
    assertThrows(IllegalArgumentException.class, () -> lunar(2024, 13, 1));
    assertThrows(IllegalArgumentException.class,
        () -> ChineseLunarCalendar.leapMonthForYear(1899));
    assertThrows(IllegalArgumentException.class,
        () -> ChineseLunarCalendar.leapMonthForYear(2100));
    assertEquals(0, ChineseLunarCalendar.leapMonthForYear(2024));
  }
}
