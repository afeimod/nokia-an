/* Copyright 2026. Licensed under the Apache License, Version 2.0. */
package javax.microedition.lcdui.graphics;

import java.util.ArrayList;
import java.util.List;

/** Pure host-independent plan; every requested effect has its own actual pass. */
public final class PresentationRenderPlan {
	public static final class Pass {
		public final String filter;
		public final int width, height;
		public final boolean output, physical;
		Pass(String filter, int width, int height, boolean output, boolean physical) {
			this.filter = filter; this.width = width; this.height = height;
			this.output = output; this.physical = physical;
		}
	}
	public final Pass[] passes;
	/** Required allocation per ping-pong slot; their sum is bounded, not each separately. */
	public final int[] slotWidths, slotHeights;
	public final String appliedFilterChain, fallbackReason;
	private PresentationRenderPlan(List<Pass> passes, int[] widths, int[] heights,
			String applied, String reason) {
		this.passes = passes.toArray(new Pass[0]); slotWidths = widths; slotHeights = heights;
		appliedFilterChain = applied; fallbackReason = reason;
	}

	public static PresentationRenderPlan create(PresentationPolicy policy, int sourceWidth,
			int sourceHeight, int outputWidth, int outputHeight, int maxTextureSize) {
		if (sourceWidth < 1 || sourceHeight < 1 || outputWidth < 1 || outputHeight < 1 || maxTextureSize < 1)
			throw new IllegalArgumentException("Invalid filter chain dimensions");
		String[] filters = policy.filters();
		List<Pass> passes = new ArrayList<>();
		int width = sourceWidth, height = sourceHeight;
		boolean physical = false;
		String reason = "";
		for (int i = 0; i < filters.length; i++) {
			String key = filters[i];
			int factor = PresentationShaders.filterScale(key);
			physical |= PresentationPolicy.isScreenMask(key);
			int w = width, h = height;
			if (physical) {
				w = outputWidth; h = outputHeight;
				if (factor > 1) reason = append(reason, key + " after screen mask runs at physical size (no integer enlargement)");
			} else if ("linear".equals(key) && i < filters.length - 1) {
				// Bilinear sampling at source texel centers is an exact copy. Execute an
				// intermediate linear layer at its presentation size so it interpolates once.
				w = outputWidth; h = outputHeight;
			} else if (factor > 1) {
				long wantedWidth = (long) width * factor, wantedHeight = (long) height * factor;
				if (wantedWidth <= (long) sourceWidth * 4 && wantedHeight <= (long) sourceHeight * 4
						&& wantedWidth <= maxTextureSize && wantedHeight <= maxTextureSize
						&& wantedWidth * wantedHeight <= PresentationPolicy.MAX_INTERMEDIATE_PIXELS) {
					w = (int) wantedWidth; h = (int) wantedHeight;
				} else reason = append(reason, key + " uses direct rule: cumulative 4x/texture/memory limit");
			}
			boolean last = i == filters.length - 1;
			boolean output = last && (physical || w == width && h == height
					|| factor == 1 && !"linear".equals(key));
			passes.add(new Pass(key, output ? outputWidth : w, output ? outputHeight : h, output, physical));
			width = w; height = h;
		}
		if (!passes.get(passes.size() - 1).output)
			passes.add(new Pass("nearest", outputWidth, outputHeight, true, physical));
		int[] widths = new int[2], heights = new int[2];
		for (int i = 0; i < passes.size(); i++) {
			Pass pass = passes.get(i);
			if (pass.output) continue;
			int slot = i & 1;
			// Reallocation per pass is avoided: a slot stores the largest rectangle used.
			widths[slot] = Math.max(widths[slot], pass.width);
			heights[slot] = Math.max(heights[slot], pass.height);
		}
		long total = (long) widths[0] * heights[0] + (long) widths[1] * heights[1];
		if (widths[0] > maxTextureSize || widths[1] > maxTextureSize
				|| heights[0] > maxTextureSize || heights[1] > maxTextureSize
				|| total > PresentationPolicy.MAX_INTERMEDIATE_PIXELS) {
			String last = filters[filters.length - 1];
			List<Pass> fallback = new ArrayList<>();
			fallback.add(new Pass(last, outputWidth, outputHeight, true, PresentationPolicy.isScreenMask(last)));
			return new PresentationRenderPlan(fallback, new int[2], new int[2], last,
					append(reason, "chain exceeds combined 4MP/texture budget; only " + last + " applied directly"));
		}
		return new PresentationRenderPlan(passes, widths, heights, policy.filterKey, reason);
	}

	private static String append(String current, String next) { return current.isEmpty() ? next : current + "; " + next; }
}
