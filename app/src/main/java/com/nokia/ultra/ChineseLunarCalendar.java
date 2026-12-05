package com.nokia.ultra;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Chinese lunisolar calendar conversion for Gregorian dates from 1900-01-31 through 2100-02-08.
 *
 * <p>The numeric year-info table records public calendar facts using the encoding documented by
 * python-lunardate (lidaobing/python-lunardate, YEAR_INFOS). That project identifies its data
 * lineage with the lunar project by Fung F. Lee and Ricky Yeung. The referenced repositories are
 * GPL-3.0 and GPL-2.0 respectively; this file copies no conversion implementation, only the
 * factual year-info encoding, and independently implements the offset/month walk and presentation.
 * The table encodes leap month in the low nibble and ordinary month lengths in bits 4..15; bit 16
 * encodes leap-month length.
 */
public final class ChineseLunarCalendar {
  public static final int FIRST_LUNAR_YEAR = 1900;
  public static final int LAST_LUNAR_YEAR = 2099;
  public static final int FIRST_SOLAR_YEAR = 1900;
  public static final int LAST_SOLAR_YEAR = 2100;

  // Encoding source: https://github.com/lidaobing/python-lunardate/blob/master/lunardate.py
  // YEAR_INFOS, which documents its upstream lunar-project lineage.
  private static final int[] YEAR_INFO = {
      0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
      0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
      0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
      0x06566, 0x0d4a0, 0x0ea50, 0x16a95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
      0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
      0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
      0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
      0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
      0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
      0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x05ac0, 0x0ab60, 0x096d5, 0x092e0,
      0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
      0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
      0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
      0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
      0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
      0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06aa0, 0x1a6c4, 0x0aae0,
      0x092e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
      0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
      0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
      0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252
  };

  private static final String[] MONTH_NAMES = {
      "正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月"
  };
  private static final String[] DAY_NAMES = {
      "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
      "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
      "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
  };
  private static final String[] DIGITS = {"〇", "一", "二", "三", "四", "五", "六", "七", "八", "九"};
  private static final long START_UTC = utcMillis(1900, 1, 31);
  private static final int[] YEAR_DAYS = createYearDays();
  private static final long SUPPORTED_DAYS = sum(YEAR_DAYS);
  private static final String[] FESTIVALS = {
      "1:1:春节", "1:15:元宵节", "5:5:端午节", "7:7:七夕", "7:15:中元节",
      "8:15:中秋节", "9:9:重阳节", "12:8:腊八节", "12:23:小年"
  };

  private ChineseLunarCalendar() {}

  /** Converts a Gregorian civil date; month is 1..12. Dates outside 1900-01-31..2100-02-08 fail. */
  public static LunarDate fromGregorian(int year, int month, int day) {
    long date = utcMillis(year, month, day);
    long offsetMillis = date - START_UTC;
    if (offsetMillis < 0 || offsetMillis % 86_400_000L != 0) {
      throw new IllegalArgumentException("Gregorian date outside supported range");
    }
    long offset = offsetMillis / 86_400_000L;
    if (offset >= SUPPORTED_DAYS) {
      throw new IllegalArgumentException("Gregorian date outside supported range (1900-01-31..2100-02-08)");
    }
    int yearIndex = 0;
    while (offset >= YEAR_DAYS[yearIndex]) offset -= YEAR_DAYS[yearIndex++];
    int lunarYear = FIRST_LUNAR_YEAR + yearIndex;
    int info = YEAR_INFO[yearIndex];
    int leapMonth = info & 0xf;
    for (int monthNumber = 1; monthNumber <= 12; monthNumber++) {
      int days = monthDays(info, monthNumber, false);
      if (offset < days) return new LunarDate(lunarYear, monthNumber, (int) offset + 1, false);
      offset -= days;
      if (leapMonth == monthNumber) {
        days = monthDays(info, monthNumber, true);
        if (offset < days) return new LunarDate(lunarYear, monthNumber, (int) offset + 1, true);
        offset -= days;
      }
    }
    throw new IllegalStateException("Lunar year table is inconsistent");
  }

  public static int leapMonthForYear(int lunarYear) {
    if (lunarYear < FIRST_LUNAR_YEAR || lunarYear > LAST_LUNAR_YEAR) {
      throw new IllegalArgumentException("Lunar year outside 1900..2099");
    }
    return YEAR_INFO[lunarYear - FIRST_LUNAR_YEAR] & 0xf;
  }

  private static int monthDays(int info, int month, boolean leap) {
    return leap ? (((info >>> 16) & 1) == 1 ? 30 : 29)
        : (((info >>> (16 - month)) & 1) == 1 ? 30 : 29);
  }

  private static int[] createYearDays() {
    int[] result = new int[YEAR_INFO.length];
    for (int i = 0; i < YEAR_INFO.length; i++) {
      int yearDays = 29 * (12 + ((YEAR_INFO[i] & 0xf) == 0 ? 0 : 1));
      for (int month = 1; month <= 12; month++) {
        if (monthDays(YEAR_INFO[i], month, false) == 30) yearDays++;
      }
      if ((YEAR_INFO[i] & 0xf) != 0 && monthDays(YEAR_INFO[i], 1, true) == 30) yearDays++;
      result[i] = yearDays;
    }
    return result;
  }

  private static long sum(int[] values) {
    long total = 0;
    for (int value : values) total += value;
    return total;
  }

  private static long utcMillis(int year, int month, int day) {
    if (month < 1 || month > 12 || day < 1 || day > 31) {
      throw new IllegalArgumentException("Invalid Gregorian date");
    }
    GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
    calendar.setLenient(false);
    calendar.clear();
    calendar.set(year, month - 1, day, 0, 0, 0);
    try {
      return calendar.getTimeInMillis();
    } catch (IllegalArgumentException invalid) {
      throw new IllegalArgumentException("Invalid Gregorian date", invalid);
    }
  }

  private static String chineseYear(int year) {
    String value = String.valueOf(year);
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) out.append(DIGITS[value.charAt(i) - '0']);
    return out.toString();
  }

  /** Immutable converted date. */
  public static final class LunarDate {
    public final int year;
    public final int month;
    public final int day;
    public final boolean leap;
    public final String fullText;
    public final String dayLabel;
    public final String festival;

    private LunarDate(int year, int month, int day, boolean leap) {
      this.year = year;
      this.month = month;
      this.day = day;
      this.leap = leap;
      this.dayLabel = DAY_NAMES[day - 1];
      this.fullText = "农历" + chineseYear(year) + "年" + (leap ? "闰" : "")
          + MONTH_NAMES[month - 1] + dayLabel;
      this.festival = festivalFor(month, day, leap, year);
    }

    public int getYear() { return year; }
    public int getMonth() { return month; }
    public int getDay() { return day; }
    public boolean isLeapMonth() { return leap; }
    public String getFullText() { return fullText; }
    public String fullText() { return fullText; }
    public String getDayLabel() { return dayLabel; }
    public String dayLabel() { return dayLabel; }
    /** Compact calendar cell label: festival name if present, otherwise the lunar day. */
    public String shortLabel() { return festival.isEmpty() ? dayLabel : festival; }
    public String getFestival() { return festival; }

    private static String festivalFor(int month, int day, boolean leap, int year) {
      if (!leap) {
        for (String item : FESTIVALS) {
          String[] fields = item.split(":");
          if (Integer.parseInt(fields[0]) == month && Integer.parseInt(fields[1]) == day) {
            return fields[2];
          }
        }
      }
      int leapMonth = YEAR_INFO[year - FIRST_LUNAR_YEAR] & 0xf;
      boolean lastLunarMonth = month == 12 && (leap ? leapMonth == 12 : leapMonth != 12);
      if (lastLunarMonth && day == monthDays(YEAR_INFO[year - FIRST_LUNAR_YEAR], 12, leap)) {
        return "除夕";
      }
      return "";
    }

    @Override public String toString() { return fullText; }
  }
}
