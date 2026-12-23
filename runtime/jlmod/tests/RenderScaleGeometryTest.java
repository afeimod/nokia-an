package ru.woesss.j2me.micro3d;

/** Host-only checks for logical to physical Micro3D target mapping. */
public final class RenderScaleGeometryTest {
	private static int checks;

	private static void check(boolean value) {
		checks++;
		if (!value) throw new AssertionError("check " + checks);
	}

	private static void rejects(Runnable action) {
		try {
			action.run();
			throw new AssertionError("Expected scaled coordinate overflow");
		} catch (ArithmeticException expected) {
			checks++;
		}
	}

	public static void main(String[] args) {
		for (int ppu = 1; ppu <= 8; ppu++) {
			int[] full = RenderScaleGeometry.scaleRect(0, 0, 240, 320, ppu);
			check(full[0] == 0 && full[1] == 0);
			check(full[2] == 240 * ppu && full[3] == 320 * ppu);
			int[] clip = RenderScaleGeometry.scaleRect(7, 11, 19, 23, ppu);
			check(clip[0] == 7 * ppu && clip[1] == 11 * ppu);
			check(clip[2] - clip[0] == 12 * ppu && clip[3] - clip[1] == 12 * ppu);
		}
		rejects(() -> RenderScaleGeometry.scale(Integer.MAX_VALUE, 2));
		rejects(() -> RenderScaleGeometry.scale(Integer.MIN_VALUE, 2));
		try {
			RenderScaleGeometry.scale(1, 0);
			throw new AssertionError("Expected invalid scale rejection");
		} catch (IllegalArgumentException expected) {
			checks++;
		}
		System.out.println("RenderScaleGeometryTest: " + checks + " checks passed");
	}
}
