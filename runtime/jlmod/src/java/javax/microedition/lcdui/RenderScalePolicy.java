package javax.microedition.lcdui;

/** Pure allocation policy for raster samples; logical dimensions never change. */
public final class RenderScalePolicy {
	private RenderScalePolicy() {}

	public static int validate(int requested) {
		if (requested < 1 || requested > 4)
			throw new IllegalArgumentException("Render scale must be 1..4");
		return requested;
	}

	/** Use the largest supported integer scale, keeping both axes identical. */
	public static int effectiveScale(int width, int height, int requested, int maxEdge, long maxPixels) {
		validate(requested);
		if (width < 1 || height < 1 || maxEdge < 1 || maxPixels < 1
				|| width > maxEdge || height > maxEdge || (long) width * height > maxPixels)
			throw new IllegalArgumentException("Image size exceeds safety limit");
		for (int scale = requested; scale > 1; scale--) {
			if ((long) width * scale <= maxEdge && (long) height * scale <= maxEdge
					&& (long) width * height <= maxPixels / scale / scale) return scale;
		}
		return 1;
	}
}
