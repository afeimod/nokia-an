#!/usr/bin/env python3
"""Run production MainActivity pinyin methods with small Android host doubles.

This tests editing/composition behavior, not device rendering. Methods are extracted
unchanged on each run so regressions in production, rather than copied logic, fail.
"""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / 'app/src/main/java/com/nokia/ultra/MainActivity.java'
ENGINE = ROOT / 'app/src/main/java/com/nokia/ultra/OfflinePinyinEngine.java'
METHODS = ('preloadPinyinDictionary', 'ensurePinyinEngine', 'hasPendingPinyin',
           'readyToSubmitText', 'choosePinyinCandidate', 'keyboardText', 'insert',
           'erase', 'typeDigit')


def extract(source, name):
    match = re.search(r'  private [^\n]+\b' + name + r'\([^\n]*\)\s*\{', source)
    if not match:
        raise AssertionError('Production method missing: ' + name)
    # Balance braces while excluding Java strings, chars, and comments.
    start = match.start()
    opening = source.index('{', match.start(), match.end())
    tokens = re.compile(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*.*?\*/|[{}]', re.S)
    depth = 0
    for token in tokens.finditer(source, opening):
        if token.group() == '{':
            depth += 1
        elif token.group() == '}':
            depth -= 1
            if depth == 0:
                return source[start:token.end()]
    raise AssertionError('Unbalanced production method: ' + name)


HARNESS = r'''
package com.nokia.ultra;
import java.io.*;
import java.util.*;

public class HostPinyin {
  static int checks;
  static void check(boolean ok, String message) {
    checks++; if (!ok) throw new AssertionError(message);
  }
  static void equal(Object expected, Object actual, String message) {
    check(expected.equals(actual), message + " expected=" + expected + " actual=" + actual);
  }
  interface InputFilter {
    CharSequence filter(CharSequence text, int start, int end, Editable dest, int dstart, int dend);
  }
  static class Editable implements CharSequence {
    final EditText owner;
    final StringBuilder value = new StringBuilder();
    Editable(EditText owner) { this.owner = owner; }
    public int length() { return value.length(); }
    public char charAt(int i) { return value.charAt(i); }
    public CharSequence subSequence(int a, int b) { return value.substring(a, b); }
    public String toString() { return value.toString(); }
    void replace(int start, int end, String text) {
      CharSequence accepted = text;
      for (InputFilter filter : owner.filters) {
        CharSequence filtered = filter.filter(accepted, 0, accepted.length(), this, start, end);
        if (filtered != null) accepted = filtered;
      }
      value.replace(start, end, accepted.toString());
      owner.a = owner.b = start + accepted.length();
    }
    void delete(int start, int end) { replace(start, end, ""); }
  }
  static class EditText {
    int a, b;
    final Editable value = new Editable(this);
    InputFilter[] filters = new InputFilter[0];
    Editable getText() { return value; }
    int getSelectionStart() { return a; }
    int getSelectionEnd() { return b; }
    InputFilter[] getFilters() { return filters; }
    void requestFocus() {}
    void set(String text) { value.value.setLength(0); value.value.append(text); a = b = text.length(); }
  }
  static class Toast {
    static final int LENGTH_SHORT = 0;
    static Toast makeText(Object owner, String text, int length) { return new Toast(); }
    void show() {}
  }
  static class SystemClock {
    static long now = 10000;
    static long uptimeMillis() { return now; }
  }
  static class Queue {
    final List<Runnable> tasks = new ArrayList<>();
    boolean shutdown;
    boolean isShutdown() { return shutdown; }
    void execute(Runnable action) { tasks.add(action); }
    void post(Runnable action) { tasks.add(action); }
    void drain() { while (!tasks.isEmpty()) tasks.remove(0).run(); }
  }
  static class Assets {
    String path;
    boolean fail;
    InputStream open(String ignored) throws IOException {
      if (fail) throw new IOException("test missing asset");
      return new FileInputStream(path);
    }
  }
  OfflinePinyinEngine.Dictionary pinyinDictionary;
  OfflinePinyinEngine pinyin;
  boolean pinyinLoading, calculatorKeyboard, destroyed;
  String pinyinError = "", inputMode = "中文", lastDigit = "";
  long lastTap;
  int tapIndex, renders;
  Object keyboard = new Object();
  EditText editing = new EditText();
  final Queue imageWorker = new Queue(), handler = new Queue();
  final Assets assets = new Assets();
  Assets getAssets() { return assets; }
  boolean isDestroyed() { return destroyed; }
  void renderKeyboard(boolean calc) { renders++; }

  // Production methods inserted verbatim here.
__METHODS__

  static HostPinyin ready(OfflinePinyinEngine.Dictionary dictionary) {
    HostPinyin host = new HostPinyin();
    host.pinyinDictionary = dictionary;
    check(host.ensurePinyinEngine(), "Engine becomes ready");
    equal(4, host.pinyin.pageSize(), "UI uses four candidates");
    return host;
  }
  void type(String text) { for (int i = 0; i < text.length(); i++) keyboardText(text.substring(i, i + 1)); }
  void choose(String text) {
    for (int page = 0; page < pinyin.pageCount(); page++) {
      List<OfflinePinyinEngine.Candidate> candidates = pinyin.candidates();
      for (int i = 0; i < candidates.size(); i++) {
        if (text.equals(candidates.get(i).text)) { choosePinyinCandidate(i); return; }
      }
      pinyin.nextPage();
    }
    throw new AssertionError("Candidate missing: " + text);
  }
  static InputFilter maxLength(final int limit) {
    return (text, start, end, dest, dstart, dend) -> {
      int keep = limit - (dest.length() - (dend - dstart));
      if (keep <= 0) return "";
      return end - start > keep ? text.subSequence(start, start + keep) : null;
    };
  }
  public static void main(String[] args) throws Exception {
    OfflinePinyinEngine.Dictionary dictionary;
    try (InputStream input = new FileInputStream(args[0])) { dictionary = OfflinePinyinEngine.load(input); }
    HostPinyin h = ready(dictionary);
    h.type("nihaozhongguo");
    h.choose("你好");
    equal("你好", h.editing.getText().toString(), "Commit selected prefix");
    equal("zhongguo", h.pinyin.composition(), "Preserve unconsumed pinyin");
    check(!h.readyToSubmitText(), "Pending composition blocks confirmation");
    h.choose("中国");
    equal("你好中国", h.editing.getText().toString(), "Commit continuous phrase tail");
    check(h.readyToSubmitText(), "Resolved composition permits confirmation");

    h = ready(dictionary);
    h.type("wangxiaoming"); h.choose("王小明");
    h.type("zhangsanfeng"); h.choose("张三丰");
    equal("王小明张三丰", h.editing.getText().toString(), "Continuous Chinese names");
    check(!h.hasPendingPinyin(), "Names consume precisely their composition");

    h = ready(dictionary);
    h.type("nihao");
    h.editing.filters = new InputFilter[] {maxLength(1)};
    h.choose("你好");
    equal("nihao", h.pinyin.composition(), "Truncating filter cannot consume pinyin");
    equal("", h.editing.getText().toString(), "Rejected candidate is not partly inserted");
    h.editing.filters = new InputFilter[] {(text, a, b, dest, c, d) -> ""};
    h.choose("你好");
    equal("nihao", h.pinyin.composition(), "Rejecting filter retains pinyin");
    h.editing.filters = new InputFilter[] {maxLength(2)};
    h.editing.set("ab"); h.editing.a = 2; h.editing.b = 0;
    h.choose("你好");
    equal("你好", h.editing.getText().toString(), "Reverse selection is replaced under length filter");
    check(!h.hasPendingPinyin(), "Successful replacement consumes composition");

    h.type("ni"); h.erase();
    equal("n", h.pinyin.composition(), "Backspace removes composing letter first");
    equal("你好", h.editing.getText().toString(), "Composition erase preserves committed text");
    h.erase(); h.editing.a = 2; h.editing.b = 0; h.erase();
    equal("", h.editing.getText().toString(), "Backspace deletes reversed selection");
    h.editing.filters = new InputFilter[0];
    h.type("ni"); h.keyboardText("\n");
    equal("ni", h.pinyin.composition(), "Newline cannot bypass candidate confirmation");
    h.keyboardText(" ");
    equal("你", h.editing.getText().toString(), "Space selects first candidate");
    h.keyboardText(" ");
    equal("你 ", h.editing.getText().toString(), "Space without composition inserts normally");
    h.type("ni"); String before = h.pinyin.composition();
    h.choosePinyinCandidate(-1); h.choosePinyinCandidate(99);
    equal(before, h.pinyin.composition(), "Invalid candidate indices preserve composition");

    h = ready(dictionary);
    h.typeDigit("6"); equal("m", h.pinyin.composition(), "Handset starts multi-tap pinyin");
    SystemClock.now += 100; h.typeDigit("6");
    equal("n", h.pinyin.composition(), "Rapid repeat replaces previous letter");
    SystemClock.now += 800; h.typeDigit("4");
    SystemClock.now += 100; h.typeDigit("4");
    SystemClock.now += 100; h.typeDigit("4");
    equal("ni", h.pinyin.composition(), "Multi-tap spells ni");
    h.typeDigit("#"); equal(1, h.pinyin.pageIndex(), "Handset next candidate page");
    h.typeDigit("*"); equal(0, h.pinyin.pageIndex(), "Handset previous candidate page");
    h.typeDigit("0"); equal("你", h.editing.getText().toString(), "Handset zero selects candidate");
    h.typeDigit("0"); equal("你 ", h.editing.getText().toString(), "Handset zero inserts space when idle");
    h.type("ni"); h.typeDigit("1");
    equal("ni'", h.pinyin.composition(), "Handset one adds syllable separator");
    String firstWithSeparator = h.pinyin.candidates().get(0).text;
    h.typeDigit("0"); equal("你 " + firstWithSeparator, h.editing.getText().toString(), "Trailing separator commits first displayed candidate");
    check(!h.hasPendingPinyin(), "Trailing separator commit clears composition");

    h = new HostPinyin(); h.assets.path = args[0];
    h.keyboardText("n"); h.typeDigit("6"); h.choosePinyinCandidate(0); h.erase();
    check(h.pinyinLoading, "Input starts asynchronous load");
    equal(1, h.imageWorker.tasks.size(), "Concurrent input queues only one load");
    equal("", h.editing.getText().toString(), "Loading cannot leak raw pinyin to editor");
    h.imageWorker.drain();
    check(h.pinyinLoading, "Load waits for UI callback");
    h.handler.drain();
    check(!h.pinyinLoading && h.pinyinDictionary != null, "UI callback publishes dictionary");
    h.type("ni"); h.choose("你");
    equal("你", h.editing.getText().toString(), "Input recovers after dictionary load");

    h = new HostPinyin(); h.assets.fail = true; h.ensurePinyinEngine();
    h.imageWorker.drain(); h.handler.drain();
    check(!h.pinyinLoading && !h.pinyinError.isEmpty(), "Asset failure exposes retryable error");
    equal("", h.editing.getText().toString(), "Asset failure preserves editor");
    h = new HostPinyin(); h.assets.path = args[0]; h.destroyed = true;
    h.ensurePinyinEngine(); h.imageWorker.drain(); h.handler.drain();
    equal(0, h.renders, "Destroyed activity does not render load callback");
    h = new HostPinyin(); h.imageWorker.shutdown = true;
    check(!h.ensurePinyinEngine() && !h.pinyinLoading, "Shutdown worker safely declines loading");
    System.out.println("PASS: " + checks + " production-method pinyin integration checks");
  }
}
'''


def main():
    source = MAIN.read_text()
    java = HARNESS.replace('__METHODS__', '\n\n'.join(extract(source, name) for name in METHODS))
    javac = shutil.which('javac')
    if not javac:
        javac = str(Path(os.environ.get('JAVA_HOME', '/tmp/eka-jdk-forward-test/usr/lib/jvm/java-21-openjdk-arm64')) / 'bin/javac')
    java_bin = str(Path(javac).with_name('java'))
    with tempfile.TemporaryDirectory(prefix='nokia-host-pinyin-') as directory:
        harness = Path(directory) / 'HostPinyin.java'
        harness.write_text(java)
        subprocess.run([javac, '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-d', directory,
                        str(ENGINE), str(harness)], check=True, timeout=30)
        subprocess.run([java_bin, '-Xmx192m', '-cp', directory, 'com.nokia.ultra.HostPinyin',
                        str(ROOT / 'app/src/main/assets/pinyin/dictionary.tsv')], check=True, timeout=40)
    print('Extracted unchanged production methods: ' + ', '.join(METHODS))
    print('MainActivity SHA-256: ' + hashlib.sha256(source.encode()).hexdigest())


if __name__ == '__main__':
    main()
