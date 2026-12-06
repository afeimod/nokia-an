import javax.microedition.lcdui.RenderScalePolicy;

/** Pure allocation checks; runnable with javac/java without Android. */
public final class RenderScalePolicyTest {
	private static int checks;
	private static void check(boolean condition) {
		checks++;
		if (!condition) throw new AssertionError("check " + checks);
	}
	private static void rejected(Runnable action) {
		try { action.run(); throw new AssertionError("Expected rejection"); }
		catch (IllegalArgumentException expected) { checks++; }
	}
	public static void main(String[] args) {
		for (int scale = 1; scale <= 4; scale++)
			check(RenderScalePolicy.effectiveScale(240, 320, scale, 8192, 16L * 1024 * 1024) == scale);
		check(RenderScalePolicy.effectiveScale(2048, 2048, 4, 8192, 16L * 1024 * 1024) == 2);
		check(RenderScalePolicy.effectiveScale(4096, 4096, 4, 8192, 16L * 1024 * 1024) == 1);
		check(RenderScalePolicy.effectiveScale(3000, 1000, 4, 8192, 16L * 1024 * 1024) == 2);
		check(RenderScalePolicy.effectiveScale(240, 320, 4, 700, 16L * 1024 * 1024) == 2);
		for (int width : new int[]{1, 176, 240, 1080, 2048, 4096, 8192}) {
			for (int height : new int[]{1, 208, 320, 1920, 2048}) {
				for (int requested = 1; requested <= 4; requested++) {
					int effective = RenderScalePolicy.effectiveScale(width, height, requested, 8192, 16L * 1024 * 1024);
					check(effective >= 1 && effective <= requested);
					check((long) width * effective <= 8192 && (long) height * effective <= 8192);
					check((long) width * height * effective * effective <= 16L * 1024 * 1024);
				}
			}
		}
		rejected(() -> RenderScalePolicy.validate(0));
		rejected(() -> RenderScalePolicy.validate(5));
		rejected(() -> RenderScalePolicy.effectiveScale(0, 320, 4, 8192, 100));
		rejected(() -> RenderScalePolicy.effectiveScale(Integer.MAX_VALUE, Integer.MAX_VALUE, 4, 8192, Long.MAX_VALUE));
		rejected(() -> RenderScalePolicy.effectiveScale(8, 8, 1, 8192, 63));
		System.out.println("RenderScalePolicyTest: " + checks + " checks passed");
	}
}
