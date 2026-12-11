package com.nokia.ultra;

import static org.junit.Assert.*;
import org.junit.Test;

public final class PortableMenuNavigationTest {
  @Test public void commandsPrecedeTwoColumnGameGridWithoutSkippingActions() {
    assertEquals(1, PortableMenuNavigation.move(0, 7, 2, 2, "DOWN"));
    assertEquals(2, PortableMenuNavigation.move(1, 7, 2, 2, "DOWN"));
    assertEquals(1, PortableMenuNavigation.move(2, 7, 2, 2, "UP"));
    assertEquals(1, PortableMenuNavigation.move(3, 7, 2, 2, "UP"));
    assertEquals(5, PortableMenuNavigation.move(3, 7, 2, 2, "DOWN"));
    assertEquals(6, PortableMenuNavigation.move(5, 7, 2, 2, "DOWN"));
    assertEquals(3, PortableMenuNavigation.move(2, 7, 2, 2, "RIGHT"));
  }
  @Test public void singleColumnPagesWrapAtBothEnds() {
    for (int i = 0; i < 8; i++) assertEquals(i + 1, PortableMenuNavigation.move(i, 9, Integer.MAX_VALUE, 1, "DOWN"));
    assertEquals(8, PortableMenuNavigation.move(0, 9, 9, 1, "UP"));
    assertEquals(0, PortableMenuNavigation.move(8, 9, 9, 1, "DOWN"));
    assertEquals(0, PortableMenuNavigation.move(0, 0, 0, 2, "DOWN"));
  }

  @Test public void gridRowsWrapHorizontallyAndVerticalEdgesLoop() {
    assertEquals(2, PortableMenuNavigation.move(3, 7, 2, 2, "RIGHT"));
    assertEquals(3, PortableMenuNavigation.move(2, 7, 2, 2, "LEFT"));
    assertEquals(6, PortableMenuNavigation.move(0, 7, 2, 2, "UP"));
    assertEquals(0, PortableMenuNavigation.move(6, 7, 2, 2, "DOWN"));
  }
}
