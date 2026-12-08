/* Copyright 2026. Licensed under the Apache License, Version 2.0. */
package javax.microedition.lcdui.graphics;

/** Display-only filter policy. Guest render resolution and reconstruction filter are independent. */
public final class PresentationPolicy {
	public static final int MAX_INTERMEDIATE_PIXELS = 4 * 1024 * 1024;
	public static final int NEAREST = 0, LINEAR = 1, SHARP = 2, CRT = 3,
		SCANLINES = 4, DOT = 5, HQ2X = 6, HQ3X = 7, HQ4X = 8,
		XBR2X = 9, XBR3X = 10, XBR4X = 11;

	/** Filter identifier; retained as an int for existing GL mode consumers. */
	public final int filter;
	/** Legacy name retained for callers. This is the requested guest renderScale, NOT filter scale. */
	public final int upscale;
	/** Largest selected HQX/xBR factor (not their product); legacy single-filter callers use it directly. */
	public final int filterScale;
	/** True when at least one layer requests algorithm-specific integer reconstruction. */
	public final boolean needsScaling;
	/** Canonical setting key, useful to other renderers such as SIS. */
	public final String filterKey;

	private final String[] stages;

	/** Strict canonical chain: one to three existing effects, in the requested order. */
	public static String normalizeFilterChain(String value) {
		if (value == null) throw new IllegalArgumentException("Unknown presentation filter: null");
		String[] parts = value.toLowerCase(java.util.Locale.ROOT).split("\\+", -1);
		if (parts.length < 1 || parts.length > 3) throw new IllegalArgumentException("Filter chain must have 1..3 layers");
		for (int i = 0; i < parts.length; i++) {
			parts[i] = parts[i].trim();
			if (!parts[i].matches("nearest|linear|sharp|crt|scanlines|dot|hq[234]x|xbr[234]x"))
				throw new IllegalArgumentException("Unknown presentation filter: " + parts[i]);
		}
		StringBuilder canonical = new StringBuilder();
		for (String part : parts) { if (canonical.length() != 0) canonical.append('+'); canonical.append(part); }
		return canonical.toString();
	}

	public static boolean isValidFilterChain(String value) {
		try { normalizeFilterChain(value); return true; } catch (IllegalArgumentException e) { return false; }
	}

	/** Preferences may recover invalid or obsolete data without weakening constructor validation. */
	public static String normalizeFilter(String value) {
		try { return normalizeFilterChain(value); } catch (IllegalArgumentException e) { return "nearest"; }
	}

	/** Host 1x mode is a reversible raw-output bypass; saved filter choices remain untouched. */
	public static String effectiveFilter(String requested, int renderScale) {
		String normalized = normalizeFilter(requested);
		return renderScale == 1 ? "nearest" : normalized;
	}

	public String[] filters() { return stages.clone(); }
	public static String[] stages(String value) { return normalizeFilterChain(value).split("\\+"); }
	public static boolean isScreenMask(String key) {
		return "dot".equals(key) || "crt".equals(key) || "scanlines".equals(key);
	}

	public PresentationPolicy(String filter, int renderScale) {
		if (renderScale < 1 || renderScale > 4) throw new IllegalArgumentException("Render scale must be 1..4");
		this.filterKey = normalizeFilterChain(filter);
		this.stages = stages(this.filterKey);
		filter = stages[0];
		if ("nearest".equals(filter)) this.filter = NEAREST;
		else if ("linear".equals(filter)) this.filter = LINEAR;
		else if ("sharp".equals(filter)) this.filter = SHARP;
		else if ("crt".equals(filter)) this.filter = CRT;
		else if ("scanlines".equals(filter)) this.filter = SCANLINES;
		else if ("dot".equals(filter)) this.filter = DOT;
		else if ("hq2x".equals(filter)) this.filter = HQ2X;
		else if ("hq3x".equals(filter)) this.filter = HQ3X;
		else if ("hq4x".equals(filter)) this.filter = HQ4X;
		else if ("xbr2x".equals(filter)) this.filter = XBR2X;
		else if ("xbr3x".equals(filter)) this.filter = XBR3X;
		else if ("xbr4x".equals(filter)) this.filter = XBR4X;
		else throw new IllegalArgumentException("Unknown presentation filter: " + filter);
		this.upscale = renderScale;
		int largest = 1;
		for (String stage : stages) if (stage.startsWith("hq") || stage.startsWith("xbr"))
			largest = Math.max(largest, stage.charAt(stage.length() - 2) - '0');
		this.filterScale = largest;
		this.needsScaling = filterScale > 1;
	}

	private static int filterScaleFor(int filter) {
		switch (filter) {
			case HQ2X: case XBR2X: return 2;
			case HQ3X: case XBR3X: return 3;
			case HQ4X: case XBR4X: return 4;
			default: return 1;
		}
	}

	/** Preserve aspect while respecting device and memory limits. */
	public static int[] intermediateSize(int width, int height, int scale, int maxTextureSize) {
		if (width < 1 || height < 1 || scale < 1 || scale > 4 || maxTextureSize < 1)
			throw new IllegalArgumentException("Invalid presentation dimensions");
		double w = (double) width * scale, h = (double) height * scale;
		double factor = Math.min(1.0, Math.min(maxTextureSize / w, maxTextureSize / h));
		factor = Math.min(factor, Math.sqrt(MAX_INTERMEDIATE_PIXELS / (w * h)));
		return new int[]{Math.max(1, (int) Math.floor(w * factor)),
				Math.max(1, (int) Math.floor(h * factor))};
	}

	/** Exact integer filter output dimensions, or {0,0} rather than a mislabeled fractional factor. */
	public static int[] exactIntermediateSize(int width, int height, int scale, int maxTextureSize) {
		if (width < 1 || height < 1 || scale < 1 || scale > 4 || maxTextureSize < 1)
			throw new IllegalArgumentException("Invalid presentation dimensions");
		long w = (long) width * scale, h = (long) height * scale;
		if (w > maxTextureSize || h > maxTextureSize || w > MAX_INTERMEDIATE_PIXELS / h)
			return new int[]{0, 0};
		return new int[]{(int) w, (int) h};
	}

	/** Presentation extent only: stretch never changes the guest's logical raster. */
	public static int[] layoutInHostPixels(int width, int height, int availableWidth,
			int availableHeight, float sx, float sy, boolean stretch) {
		int[] fit = fitInHostPixels(width, height, availableWidth, availableHeight, sx, sy);
		return stretch && fit[0] > 0 && fit[1] > 0
				? new int[]{availableWidth, availableHeight} : fit;
	}

	/** Fit in final pixel space of a nonuniformly transformed host LCD. */
	public static int[] fitInHostPixels(int width, int height, int availableWidth,
			int availableHeight, float sx, float sy) {
		if (!(sx > 0) || !(sy > 0) || Float.isInfinite(sx) || Float.isInfinite(sy)
				|| Float.isNaN(sx) || Float.isNaN(sy))
			throw new IllegalArgumentException("Host pixel scales must be positive and finite");
		if (width < 1 || height < 1 || availableWidth < 1 || availableHeight < 1)
			return new int[]{0, 0};
		double scale = Math.min((double) availableWidth * sx / width,
				(double) availableHeight * sy / height);
		return new int[]{Math.min(availableWidth, Math.max(1, (int) Math.floor(width * scale / sx + .001))),
				Math.min(availableHeight, Math.max(1, (int) Math.floor(height * scale / sy + .001)))};
	}

	public static int[] fit(int width, int height, int availableWidth, int availableHeight) {
		if (width < 1 || height < 1 || availableWidth < 1 || availableHeight < 1)
			return new int[]{0, 0};
		double scale = Math.min((double) availableWidth / width, (double) availableHeight / height);
		return new int[]{Math.max(1, (int) Math.floor(width * scale)),
				Math.max(1, (int) Math.floor(height * scale))};
	}
}
