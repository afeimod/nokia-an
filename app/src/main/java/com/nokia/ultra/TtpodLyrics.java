package com.nokia.ultra;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded LRC parsing shared by local sidecars and online sources; all public times are ms. */
public final class TtpodLyrics {
  public static final class Line {
    public final long timeMs;
    public final String text;
    public Line(long timeMs, String text) { this.timeMs = Math.max(0, timeMs); this.text = text; }
  }
  private static final Pattern TIME = Pattern.compile("\\[(\\d{1,4}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
  private static final Pattern OFFSET = Pattern.compile("(?i)\\[offset:([+-]?\\d+)\\]");
  private TtpodLyrics() {}

  public static List<Line> parse(String text) {
    if (text == null || text.length() > 1024 * 1024) return Collections.emptyList();
    ArrayList<Line> result = new ArrayList<>();
    Matcher offsetMatcher = OFFSET.matcher(text);
    long offset = 0;
    if (offsetMatcher.find()) {
      try { offset = Long.parseLong(offsetMatcher.group(1)); } catch (NumberFormatException ignored) {}
      offset = Math.max(-86400000, Math.min(86400000, offset));
    }
    for (String row : text.replace("\ufeff", "").split("\\r?\\n")) {
      Matcher matcher = TIME.matcher(row);
      ArrayList<Long> times = new ArrayList<>();
      int end = 0;
      while (matcher.find() && times.size() < 64) {
        int seconds = Integer.parseInt(matcher.group(2));
        if (seconds >= 60) continue;
        String fraction = matcher.group(3);
        long ms = fraction == null ? 0 : Integer.parseInt((fraction + "00").substring(0, 3));
        times.add(Long.parseLong(matcher.group(1)) * 60000 + seconds * 1000L + ms + offset);
        end = matcher.end();
      }
      String lyric = row.substring(end).trim();
      for (long time : times) {
        if (result.size() >= 10000) break;
        result.add(new Line(time, lyric));
      }
      if (result.size() >= 10000) break;
    }
    Collections.sort(result, (first, second) -> Long.compare(first.timeMs, second.timeMs));
    return Collections.unmodifiableList(result);
  }

  /** Last line at or before the position; -1 before the first timestamp. */
  public static int currentLine(List<Line> lines, long positionMs) {
    int low = 0, high = lines.size() - 1, result = -1;
    while (low <= high) {
      int middle = (low + high) >>> 1;
      if (lines.get(middle).timeMs <= positionMs) { result = middle; low = middle + 1; }
      else high = middle - 1;
    }
    return result;
  }
}
