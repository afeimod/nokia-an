package com.nokia.ultra;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public class TtpodLyricsTest {
  @Test public void fractionalSecondsAndRepeatedTimestampsRemainAccurate() {
    List<TtpodLyrics.Line> lines=TtpodLyrics.parse("\ufeff[ti:demo]\n[00:12.5][01:02.250]chorus\n[00:01.01]first");
    assertEquals(3,lines.size());
    assertEquals(1010,lines.get(0).timeMs);
    assertEquals(12500,lines.get(1).timeMs);
    assertEquals(62250,lines.get(2).timeMs);
    assertEquals("chorus",lines.get(2).text);
  }
  @Test public void offsetAppliesToEveryTimestampAndClampsNegativePositions() {
    List<TtpodLyrics.Line> lines=TtpodLyrics.parse("[offset:-1500]\n[00:01.00]first\n[00:03.00]second");
    assertEquals(0,lines.get(0).timeMs);
    assertEquals(1500,lines.get(1).timeMs);
  }
  @Test public void seekingBackwardRecomputesTheSynchronizedLine() {
    List<TtpodLyrics.Line> lines=TtpodLyrics.parse("[00:01]one\n[00:02]two\n[00:04]four");
    assertEquals(-1,TtpodLyrics.currentLine(lines,999));
    assertEquals(0,TtpodLyrics.currentLine(lines,1000));
    assertEquals(2,TtpodLyrics.currentLine(lines,5000));
    assertEquals(0,TtpodLyrics.currentLine(lines,1200));
  }
  @Test public void plainTextAndMalformedSecondsAreNotFabricatedTimestamps() {
    assertTrue(TtpodLyrics.parse("plain unsynchronized lyric").isEmpty());
    assertTrue(TtpodLyrics.parse("[00:99]invalid").isEmpty());
    assertTrue(TtpodLyrics.parse(null).isEmpty());
  }
  @Test public void duplicateTimesSelectLastLineAndResultIsImmutable() {
    List<TtpodLyrics.Line> lines=TtpodLyrics.parse("[00:01]a\n[00:01]b");
    assertEquals(1,TtpodLyrics.currentLine(lines,1000));
    try { lines.clear(); fail("immutable result required"); } catch(UnsupportedOperationException expected) {}
  }
}
