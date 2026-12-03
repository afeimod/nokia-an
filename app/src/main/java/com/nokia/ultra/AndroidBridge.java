package com.nokia.ultra;

/** Pure calculator engine retained for the in-LCD calculator. */
public final class AndroidBridge {
  private AndroidBridge() {}

  static final class Expression {
    final String source;
    int pos;

    Expression(String s) {
      source = s.replace(" ", "").replace('×', '*').replace('÷', '/');
    }

    static double evaluate(String s) {
      if (s == null || s.length() > 512) throw new IllegalArgumentException("算式不能超过 512 个字符。");
      Expression e = new Expression(s);
      double v = e.sum();
      if (e.pos != e.source.length() || Double.isNaN(v) || Double.isInfinite(v))
        throw new IllegalArgumentException("请输入有效算式，除数不能为零。");
      return v;
    }

    boolean take(char ch) {
      if (pos < source.length() && source.charAt(pos) == ch) {
        pos++;
        return true;
      }
      return false;
    }

    double sum() {
      double v = product();
      while (true) {
        if (take('+')) v += product();
        else if (take('-')) v -= product();
        else return v;
      }
    }

    double product() {
      double v = value();
      while (true) {
        if (take('*')) v *= value();
        else if (take('/')) {
          double b = value();
          if (b == 0) throw new IllegalArgumentException("除数不能为零。");
          v /= b;
        } else return v;
      }
    }

    double value() {
      if (take('+')) return value();
      if (take('-')) return -value();
      if (take('(')) {
        double v = sum();
        if (!take(')')) throw new IllegalArgumentException("缺少右括号。");
        return v;
      }
      int begin = pos;
      while (pos < source.length()
          && (Character.isDigit(source.charAt(pos)) || source.charAt(pos) == '.')) pos++;
      try {
        return Double.parseDouble(source.substring(begin, pos));
      } catch (Exception e) {
        throw new IllegalArgumentException("请输入数字和 + - * / 括号。");
      }
    }
  }
}
