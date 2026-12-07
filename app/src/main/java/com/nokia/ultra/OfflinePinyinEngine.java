package com.nokia.ultra;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offline, Android-independent full-pinyin composition. The dictionary is immutable/shareable;
 * each editor needs its own engine. No networking, workers, or Android input methods are used.
 */
public final class OfflinePinyinEngine {
  public static final String ASSET = "pinyin/dictionary.tsv";
  public static final int MAX_COMPOSITION_LENGTH = 64;
  private static final int MAX_COMPLETION_SCAN = 12000;
  private static final int MAX_CANDIDATES = 2048;

  public static final class Dictionary {
    private final Entry[] entries;
    private Dictionary(Entry[] entries) { this.entries = entries; }
    public int size() { return entries.length; }
  }

  public static final class Candidate {
    public final String text;
    /** Canonical pronunciation, with apostrophes between syllables. */
    public final String pinyin;
    /** Number of original composing characters consumed by selecting this candidate. */
    public final int consumed;
    public final boolean completion;
    private final long frequency;
    private Candidate(Entry entry, int consumed, boolean completion) {
      this.text = entry.text;
      this.pinyin = entry.pinyin;
      this.consumed = consumed;
      this.completion = completion;
      this.frequency = entry.frequency;
    }
  }

  private static final class Entry {
    final String key, pinyin, text;
    final long frequency;
    Entry(String pinyin, String text, long frequency) {
      this.pinyin = pinyin;
      this.key = pinyin.replace("'", "");
      this.text = text;
      this.frequency = frequency;
    }
  }

  private final Dictionary dictionary;
  private final StringBuilder composing = new StringBuilder();
  private List<Candidate> matches = Collections.emptyList();
  private boolean dirty;
  private int page, pageSize = 5;

  public OfflinePinyinEngine(Dictionary dictionary) {
    if (dictionary == null) throw new NullPointerException("dictionary");
    this.dictionary = dictionary;
  }

  /** Loads a dictionary once, preferably off the UI thread. The caller owns the stream. */
  public static Dictionary load(InputStream input) throws IOException {
    if (input == null) throw new NullPointerException("input");
    BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
    ArrayList<Entry> entries = new ArrayList<>();
    String line;
    int lineNumber = 0;
    while ((line = reader.readLine()) != null) {
      lineNumber++;
      if (line.isEmpty() || line.charAt(0) == '#') continue;
      String[] fields = line.split("\t", -1);
      if (fields.length != 3 || !fields[0].matches("[a-zv]+('[a-zv]+)*")
          || fields[1].isEmpty() || fields[1].length() > 48)
        throw new IOException("Invalid pinyin dictionary row " + lineNumber);
      long frequency;
      try { frequency = Long.parseLong(fields[2]); }
      catch (NumberFormatException e) { throw new IOException("Invalid dictionary frequency", e); }
      if (frequency < 0) throw new IOException("Negative dictionary frequency");
      entries.add(new Entry(fields[0], fields[1], frequency));
    }
    if (entries.isEmpty()) throw new IOException("Empty pinyin dictionary");
    Collections.sort(entries, (a, b) -> {
      int order = a.key.compareTo(b.key);
      if (order != 0) return order;
      order = Long.compare(b.frequency, a.frequency);
      if (order != 0) return order;
      return a.text.compareTo(b.text);
    });
    return new Dictionary(entries.toArray(new Entry[0]));
  }

  /** Android InputType constants are deliberately not imported. URI, email, numeric, phone,
   * date/time, password and visible-password fields retain their existing restricted keyboard.
   * An application-specific ASCII-only constraint must additionally be enforced by the caller.
   */
  public static boolean allowsChinese(int inputType) {
    if ((inputType & 0x0f) != 1) return false;
    int variation = inputType & 0x0ff0;
    return variation != 0x10 && variation != 0x20 && variation != 0xd0
        && variation != 0x80 && variation != 0x90 && variation != 0xe0;
  }

  public String composition() { return composing.toString(); }
  public boolean hasComposition() { return composing.length() != 0; }
  public int pageIndex() { return page; }
  public int pageSize() { return pageSize; }

  public void setPageSize(int size) {
    if (size < 1 || size > 20) throw new IllegalArgumentException("page size must be 1..20");
    pageSize = size;
    page = 0;
  }

  /** Appends letters, ü/v/u:, or syllable separators. Invalid strings are rejected atomically. */
  public boolean append(String value) {
    if (value == null || value.isEmpty()) return false;
    String normalized = value.toLowerCase(java.util.Locale.ROOT).replace("u:", "v").replace('ü', 'v');
    if (normalized.length() + composing.length() > MAX_COMPOSITION_LENGTH) return false;
    String combined = composing.toString() + normalized;
    if (!combined.matches("[a-z]+('[a-z]+)*'?") || combined.contains("''")) return false;
    composing.append(normalized);
    changed();
    return true;
  }

  public boolean append(char value) { return append(String.valueOf(value)); }

  /** Returns false only when the composition is empty; then the caller may erase editor text. */
  public boolean backspace() {
    if (!hasComposition()) return false;
    composing.deleteCharAt(composing.length() - 1);
    changed();
    return true;
  }

  /** Clears only uncommitted composition (field changes, cancel, keyboard mode changes). */
  public void clear() {
    composing.setLength(0);
    changed();
  }

  private void changed() { page = 0; dirty = true; }

  public int candidateCount() { prepare(); return matches.size(); }
  public int pageCount() { prepare(); return (matches.size() + pageSize - 1) / pageSize; }
  public boolean hasPreviousPage() { return page > 0; }
  public boolean hasNextPage() { return page + 1 < pageCount(); }
  public boolean previousPage() {
    if (!hasPreviousPage()) return false;
    page--;
    return true;
  }
  public boolean nextPage() {
    if (!hasNextPage()) return false;
    page++;
    return true;
  }

  /** Current page. No candidate is automatically committed when a page changes. */
  public List<Candidate> candidates() {
    prepare();
    int start = Math.min(page * pageSize, matches.size());
    return Collections.unmodifiableList(matches.subList(start, Math.min(start + pageSize, matches.size())));
  }

  /** Selects a zero-based candidate on the current page; returns only the text to insert.
   * Remaining pinyin stays composing so arbitrary names/sentences can be entered in segments.
   * Invalid/stale indexes return an empty string without changing the composition.
   */
  public String select(int indexOnPage) {
    List<Candidate> visible = candidates();
    if (indexOnPage < 0 || indexOnPage >= visible.size()) return "";
    Candidate chosen = visible.get(indexOnPage);
    composing.delete(0, chosen.consumed);
    while (composing.length() > 0 && composing.charAt(0) == '\'') composing.deleteCharAt(0);
    changed();
    return chosen.text;
  }

  private int lowerBound(String key) {
    int low = 0, high = dictionary.entries.length;
    while (low < high) {
      int mid = (low + high) >>> 1;
      if (dictionary.entries[mid].key.compareTo(key) < 0) low = mid + 1;
      else high = mid;
    }
    return low;
  }

  private void prepare() {
    if (!dirty) return;
    dirty = false;
    if (!hasComposition()) { matches = Collections.emptyList(); return; }
    String raw = composition();
    String key = raw.replace("'", "");
    ArrayList<Candidate> found = new ArrayList<>();
    // Every exact dictionary prefix remains selectable, including single-character surname entries.
    for (int length = key.length(); length > 0; length--) {
      String prefix = key.substring(0, length);
      for (int i = lowerBound(prefix); i < dictionary.entries.length; i++) {
        Entry entry = dictionary.entries[i];
        if (!entry.key.equals(prefix)) break;
        int consumed = rawOffset(raw, length);
        if (compatibleBoundaries(raw.substring(0, consumed), entry.pinyin))
          found.add(new Candidate(entry, consumed, false));
      }
    }
    // Incomplete final syllables can be completed without a separate alphabet mode.
    int scanned = 0;
    for (int i = lowerBound(key); i < dictionary.entries.length && scanned < MAX_COMPLETION_SCAN; i++, scanned++) {
      Entry entry = dictionary.entries[i];
      if (!entry.key.startsWith(key)) break;
      if (entry.key.length() <= key.length() || entry.key.length() > key.length() + 6) continue;
      if (compatibleBoundaries(raw, entry.pinyin)) found.add(new Candidate(entry, raw.length(), true));
    }
    Collections.sort(found, new Comparator<Candidate>() {
      @Override public int compare(Candidate a, Candidate b) {
        int order = Integer.compare(b.consumed, a.consumed);
        if (order != 0) return order;
        if (a.completion != b.completion) return a.completion ? 1 : -1;
        order = Long.compare(b.frequency, a.frequency);
        if (order != 0) return order;
        return a.text.compareTo(b.text);
      }
    });
    ArrayList<Candidate> unique = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (Candidate candidate : found) {
      if (seen.add(candidate.text + "\t" + candidate.consumed)) unique.add(candidate);
      if (unique.size() == MAX_CANDIDATES) break;
    }
    matches = unique;
  }

  private static int rawOffset(String raw, int letters) {
    int count = 0, offset = 0;
    while (offset < raw.length() && count < letters) {
      if (raw.charAt(offset) != '\'') count++;
      offset++;
    }
    return offset;
  }

  private static boolean compatibleBoundaries(String raw, String pronunciation) {
    if (raw.indexOf('\'') < 0) return true;
    Set<Integer> boundaries = new HashSet<>();
    int letters = 0;
    for (int i = 0; i < pronunciation.length(); i++) {
      if (pronunciation.charAt(i) == '\'') boundaries.add(letters);
      else letters++;
    }
    boundaries.add(letters); // A trailing separator can also terminate a complete syllable/word.
    letters = 0;
    for (int i = 0; i < raw.length(); i++) {
      if (raw.charAt(i) == '\'') {
        if (!boundaries.contains(letters)) return false;
      } else letters++;
    }
    return true;
  }
}
