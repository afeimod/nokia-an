package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.Rect;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded, palette-preserving reconstruction of stable bitmap regions. Not framebuffer scaling. */
final class BitmapReconstruction {
	// Cached ARGB outputs <= 12 MiB. A single entry <= 6 MiB; temporary arrays are bounded too.
	static final int MAX_CACHED_PIXELS = 3 * 1024 * 1024;
	static final int MAX_ENTRY_PIXELS = 1536 * 1024;
	static final int MAX_ENTRIES = 128;
	private static final LinkedHashMap<Key, Bitmap> cache = new LinkedHashMap<>(16, .75f, true);
	private static int cachedPixels;

	private BitmapReconstruction() {}

	/** Caller holds Image.RENDER_LOCK. null means use the original pixels without a quality claim. */
	static Bitmap region(Bitmap source, Rect region, int factor) {
		if (factor < 2 || factor > 4 || region.left < 0 || region.top < 0
				|| region.width() <= 0 || region.height() <= 0
				|| region.right > source.getWidth() || region.bottom > source.getHeight()) return null;
		long count = (long) region.width() * region.height() * factor * factor;
		if (count > MAX_ENTRY_PIXELS || (long) region.width() * factor > TextureResources.MAX_EDGE
				|| (long) region.height() * factor > TextureResources.MAX_EDGE) return null;
		int generation = source.getGenerationId();
		prune(source, generation);
		Key key = new Key(source, generation, region, factor);
		if (cache.containsKey(key)) return cache.get(key);
		evictFor((int) count);
		try {
			int width = region.width(), height = region.height();
			int[] pixels = new int[width * height];
			source.getPixels(pixels, 0, width, region.left, region.top, width, height);
			int[] rebuilt = reconstruct(pixels, width, height, factor);
			Bitmap result = Bitmap.createBitmap(rebuilt, width * factor, height * factor, Bitmap.Config.ARGB_8888);
			cache.put(key, result);
			cachedPixels += (int) count;
			return result;
		} catch (OutOfMemoryError exhausted) {
			// Preserve the usable native image. A failed key is remembered, avoiding per-draw OOM retries.
			// Retain failed keys for all factors; clearing them here would retry 4x after a 3x failure.
			Iterator<Map.Entry<Key, Bitmap>> entries = cache.entrySet().iterator();
			while (entries.hasNext()) if (entries.next().getValue() != null) entries.remove();
			cachedPixels = 0;
			cache.put(key, null);
			return null;
		}
	}

	private static void prune(Bitmap source, int generation) {
		Iterator<Map.Entry<Key, Bitmap>> entries = cache.entrySet().iterator();
		while (entries.hasNext()) {
			Map.Entry<Key, Bitmap> entry = entries.next();
			Bitmap original = entry.getKey().source.get();
			if (original == null || (original == source && entry.getKey().generation != generation)) {
				cachedPixels -= pixels(entry.getValue());
				entries.remove();
			}
		}
	}

	private static void evictFor(int pixels) {
		Iterator<Map.Entry<Key, Bitmap>> entries = cache.entrySet().iterator();
		while (entries.hasNext() && (cachedPixels + pixels > MAX_CACHED_PIXELS || cache.size() >= MAX_ENTRIES)) {
			cachedPixels -= pixels(entries.next().getValue());
			entries.remove();
		}
		// Do not recycle: Android callers may retain a drawing reference until their draw returns.
	}

	private static int pixels(Bitmap bitmap) {
		return bitmap == null ? 0 : bitmap.getWidth() * bitmap.getHeight();
	}

	static void clear() {
		cache.clear();
		cachedPixels = 0;
	}

	static int cachedPixels() { return cachedPixels; }
	static int cachedEntries() { return cache.size(); }

	private static final class Key {
		final WeakReference<Bitmap> source;
		final int identity, generation, x, y, width, height, factor;
		Key(Bitmap bitmap, int generation, Rect rect, int factor) {
			source = new WeakReference<>(bitmap);
			identity = System.identityHashCode(bitmap);
			this.generation = generation;
			x = rect.left; y = rect.top; width = rect.width(); height = rect.height(); this.factor = factor;
		}
		@Override public int hashCode() {
			int hash = identity * 31 + generation;
			hash = hash * 31 + x; hash = hash * 31 + y; hash = hash * 31 + width;
			return (hash * 31 + height) * 31 + factor;
		}
		@Override public boolean equals(Object other) {
			if (this == other) return true;
			if (!(other instanceof Key)) return false;
			Key key = (Key) other;
			Bitmap bitmap = source.get();
			return bitmap != null && bitmap == key.source.get() && generation == key.generation
					&& x == key.x && y == key.y && width == key.width && height == key.height && factor == key.factor;
		}
	}

	/** Scale2x / Scale3x neighborhood rules; 4x composes two 2x stages. No averaged/new colors. */
	static int[] reconstruct(int[] source, int width, int height, int factor) {
		if (width <= 0 || height <= 0 || (long) width * height > source.length
				|| factor < 2 || factor > 4
				|| (long) width * height * factor * factor > MAX_ENTRY_PIXELS)
			throw new IllegalArgumentException("Reconstruction size exceeds budget");
		if (factor == 4) return reconstruct(reconstruct(source, width, height, 2), width * 2, height * 2, 2);
		int outputWidth = width * factor;
		int[] output = new int[outputWidth * height * factor];
		for (int y = 0; y < height; y++) {
			int previous = Math.max(0, y - 1) * width, row = y * width, next = Math.min(height - 1, y + 1) * width;
			for (int x = 0; x < width; x++) {
				int left = Math.max(0, x - 1), right = Math.min(width - 1, x + 1);
				int a = source[previous + left], b = source[previous + x], c = source[previous + right];
				int d = source[row + left], e = source[row + x], f = source[row + right];
				int g = source[next + left], h = source[next + x], i = source[next + right];
				int offset = y * factor * outputWidth + x * factor;
				boolean edge = !same(b, h) && !same(d, f);
				if (factor == 2) {
					output[offset] = edge && same(d, b) ? d : e;
					output[offset + 1] = edge && same(b, f) ? f : e;
					output[offset + outputWidth] = edge && same(d, h) ? d : e;
					output[offset + outputWidth + 1] = edge && same(h, f) ? f : e;
				} else {
					output[offset] = edge && same(d, b) ? d : e;
					output[offset + 1] = edge && ((same(d, b) && !same(e, c)) || (same(b, f) && !same(e, a))) ? b : e;
					output[offset + 2] = edge && same(b, f) ? f : e;
					output[offset + outputWidth] = edge && ((same(d, b) && !same(e, g)) || (same(d, h) && !same(e, a))) ? d : e;
					output[offset + outputWidth + 1] = e;
					output[offset + outputWidth + 2] = edge && ((same(b, f) && !same(e, i)) || (same(h, f) && !same(e, c))) ? f : e;
					output[offset + outputWidth * 2] = edge && same(d, h) ? d : e;
					output[offset + outputWidth * 2 + 1] = edge && ((same(d, h) && !same(e, i)) || (same(h, f) && !same(e, g))) ? h : e;
					output[offset + outputWidth * 2 + 2] = edge && same(h, f) ? f : e;
				}
			}
		}
		return output;
	}

	private static boolean same(int a, int b) {
		return a == b || ((a | b) >>> 24) == 0;
	}
}
