package javax.microedition.m3g;

public final class M3gRenderScalePolicyTest {
  private static int checks;
  private static void check(boolean expected, boolean actual) {
    checks++;
    if (expected != actual) throw new AssertionError("check " + checks);
  }
  private static void check(int expected, int actual) {
    checks++;
    if (expected != actual) throw new AssertionError("check " + checks + ": expected " + expected + " got " + actual);
  }
  public static void main(String[] args) {
    for (int scale = 1; scale <= 8; scale++) {
      check(17 * scale, M3gRenderScalePolicy.scale(17, scale));
      check(320, M3gRenderScalePolicy.logicalViewportDimension(320 * scale, scale));
    }
    check(true, M3gRenderScalePolicy.fitsNativeTarget(4096, 4096));
    check(false, M3gRenderScalePolicy.fitsNativeTarget(4097, 1));
    check(false, M3gRenderScalePolicy.fitsNativeTarget(1, 4097));
    try { M3gRenderScalePolicy.scale(Integer.MAX_VALUE, 8); throw new AssertionError("overflow accepted"); }
    catch (ArithmeticException expected) { checks++; }
    try { M3gRenderScalePolicy.scale(1, 9); throw new AssertionError("scale accepted"); }
    catch (IllegalArgumentException expected) { checks++; }
    try { M3gRenderScalePolicy.logicalViewportDimension(31, 2); throw new AssertionError("unaligned viewport accepted"); }
    catch (IllegalArgumentException expected) { checks++; }
    System.out.println("M3gRenderScalePolicyTest: " + checks + " checks passed");
  }
}
