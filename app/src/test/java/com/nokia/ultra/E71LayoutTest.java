package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.GregorianCalendar;
import org.junit.Test;

public class E71LayoutTest {
  @Test public void fourColumnsAndThreeRowsFillTheViewportAtAnyScale() {
    assertEquals(4, E71Layout.COLUMNS);
    assertEquals(3, E71Layout.ROWS);
    for (int height : new int[] {120, 180, 199, 240, 283, 682}) {
      int title = E71Layout.edge(height, E71Layout.HEADER, E71Layout.HEIGHT);
      int softkeys = E71Layout.edge(height, E71Layout.FOOTER, E71Layout.HEIGHT);
      int body = height - title - softkeys;
      int rows = 0;
      for (int i = 0; i < E71Layout.ROWS; i++) {
        int row = E71Layout.rowHeight(body, i);
        assertTrue(row > 0);
        assertEquals(row, E71Layout.rowHeight(body, i + E71Layout.ROWS));
        rows += row;
        float width = height * 4f / 3 / E71Layout.COLUMNS;
        float icon = E71Layout.iconSize(width, row, true);
        assertTrue(icon > 0 && icon <= width && icon < row);
        assertTrue(row - icon >= row * (1 - E71Layout.CAPTION_START) - .001f);
      }
      assertEquals(body, rows);
    }
  }

  @Test public void standbyDirectionKeysWrapAndRememberTheLastShortcut() {
    assertEquals(5, E71Layout.moveStandby(0, 0, "LEFT"));
    assertEquals(0, E71Layout.moveStandby(5, 5, "RIGHT"));
    assertEquals(6, E71Layout.moveStandby(4, 4, "DOWN"));
    assertEquals(10, E71Layout.moveStandby(4, 4, "UP"));
    assertEquals(7, E71Layout.moveStandby(6, 4, "DOWN"));
    assertEquals(7, E71Layout.moveStandby(7, 4, "LEFT"));
    assertEquals(4, E71Layout.moveStandby(6, 4, "UP"));
    assertEquals(4, E71Layout.moveStandby(10, 4, "DOWN"));
  }

  @Test public void calendarAllocatesOnlyTheWeeksInTheMonth() {
    assertEquals(4, weeksIn(2021, Calendar.FEBRUARY));
    assertEquals(5, weeksIn(2024, Calendar.FEBRUARY));
    assertEquals(6, weeksIn(2024, Calendar.SEPTEMBER));
    assertEquals(5, weeksIn(2026, Calendar.DECEMBER));
  }

  private int weeksIn(int year, int month) {
    Calendar date = new GregorianCalendar(year, month, 1);
    return E71Layout.calendarWeeks((date.get(Calendar.DAY_OF_WEEK) + 5) % 7,
        date.getActualMaximum(Calendar.DAY_OF_MONTH));
  }

  @Test public void standbyCountsOnlyEntriesForTheSelectedDate() {
    String date = "2026-12-28";
    assertTrue(E71Layout.isAgendaEntry(date + "  买菜", date));
    assertTrue(E71Layout.isAgendaEntry(date + "  ", date));
    assertFalse(E71Layout.isAgendaEntry("2026-12-29  买菜", date));
    assertFalse(E71Layout.isAgendaEntry(date + " extra", date));
  }

  @Test public void aLongDialogMessageLeavesRoomForAnAction() {
    for (int lcdHeight : new int[] {120, 180, 240, 283}) {
      int card = lcdHeight - E71Layout.heightPx(lcdHeight, 12);
      int chrome = E71Layout.heightPx(lcdHeight, 22) + 2 * E71Layout.heightPx(lcdHeight, 5);
      int action = E71Layout.heightPx(lcdHeight, 22) + E71Layout.heightPx(lcdHeight, 2);
      int line = E71Layout.heightPx(lcdHeight, 16);
      int shortMessage = E71Layout.messageHeight(card, chrome, action, line, 5);
      int longMessage = E71Layout.messageHeight(card, chrome, action, line, 650);
      assertEquals(line * 2, shortMessage);
      assertTrue(longMessage >= shortMessage);
      assertTrue(card - chrome - longMessage >= action);
    }
  }
}
