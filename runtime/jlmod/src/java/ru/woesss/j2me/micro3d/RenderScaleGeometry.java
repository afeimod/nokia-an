package ru.woesss.j2me.micro3d;

/** Integer logical-to-physical target conversion shared by Micro3D GL paths. */
final class RenderScaleGeometry {
	private RenderScaleGeometry() {}

	static int scale(int value, int pixelsPerUnit) {
		if (pixelsPerUnit < 1) throw new IllegalArgumentException("pixelsPerUnit must be positive");
		long scaled = (long) value * pixelsPerUnit;
		if (scaled < Integer.MIN_VALUE || scaled > Integer.MAX_VALUE) {
			throw new ArithmeticException("Scaled coordinate exceeds integer range");
		}
		return (int) scaled;
	}

	/** Returns left, top, right, bottom in physical pixels. */
	static int[] scaleRect(int left, int top, int right, int bottom, int pixelsPerUnit) {
		return new int[]{scale(left, pixelsPerUnit), scale(top, pixelsPerUnit),
				scale(right, pixelsPerUnit), scale(bottom, pixelsPerUnit)};
	}
}
