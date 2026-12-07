package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public class QdShellPolicyTest {
  @Test public void menuAndStandbyAreIndependentFromCatalogue() {
    QdShellPolicy p = new QdShellPolicy();
    assertFalse(p.menu);
    p.setCount(8); p.select(1); p.showMenu();
    assertTrue(p.menu); assertEquals(1,p.selected);
    p.showStandby(); assertFalse(p.menu); assertEquals(1,p.selected);
  }

  @Test public void gridMovementWrapsActualEntriesWithoutInventingNinthItem() {
    QdShellPolicy p = new QdShellPolicy(); p.setCount(8);
    p.move(-1,0); assertEquals(7,p.selected);
    p.move(1,0); assertEquals(0,p.selected);
    p.select(2); p.move(0,-1); assertEquals(7,p.selected);
    p.move(0,1); assertEquals(1,p.selected);
    p.select(2); p.move(0,1); assertEquals(5,p.selected);
  }

  @Test public void scrollingRevealsFocusAndClampsAfterCatalogueShrink() {
    QdShellPolicy p = new QdShellPolicy(); p.setCount(23);
    for(int i=0;i<150;i++) {
      p.move(0,1);
      assertTrue(p.selected>=0&&p.selected<23);
      assertTrue(p.selected/3>=p.firstRow&&p.selected/3<p.firstRow+3);
    }
    p.select(22); assertEquals(5,p.firstRow); assertTrue(p.canScrollUp());
    assertFalse(p.canScrollDown());
    p.setCount(4); assertEquals(3,p.selected); assertEquals(0,p.firstRow);
    p.setCount(0); p.move(0,-1); p.scroll(8);
    assertEquals(0,p.selected); assertEquals(0,p.firstRow); assertEquals(0,p.rowCount());
  }

  @Test public void hitTestingUsesVisibleRowsAndExcludesChromeGutterAndEmptyCells() {
    QdShellPolicy p = new QdShellPolicy(); p.setCount(8);
    assertEquals(-1,p.hit(20,45)); p.showMenu();
    assertEquals(0,p.hit(0,44)); assertEquals(1,p.hit(70,44));
    assertEquals(7,p.hit(70,190)); assertEquals(-1,p.hit(140,190));
    assertEquals(-1,p.hit(174,50)); assertEquals(-1,p.hit(20,191));
    assertEquals(-1,p.hit(-1,50)); assertEquals(-1,p.hit(176,50));
    p.setCount(23); p.select(22); assertEquals(15,p.hit(20,45));
  }

  @Test public void unknownStatusStaysUnknownRatherThanBecomingFullBars() {
    assertEquals(-1,QdShellPolicy.bars(-1)); assertEquals(-1,QdShellPolicy.bars(-42));
    assertEquals(0,QdShellPolicy.bars(0)); assertEquals(4,QdShellPolicy.bars(4));
    assertEquals(7,QdShellPolicy.bars(99));
  }
}
