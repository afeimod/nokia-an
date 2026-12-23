import javax.microedition.lcdui.graphics.PresentationPolicy;

/** Run with javac/java; verifies allocation and layout without an Android runtime. */
public final class PresentationPolicyTest {
	private static int checks;
	private static void check(boolean condition) {
		checks++;
		if (!condition) throw new AssertionError("check " + checks);
	}
	private static void rejected(Runnable action) {
		try { action.run(); throw new AssertionError("Expected invalid setting to be rejected"); }
		catch (IllegalArgumentException expected) { checks++; }
	}
	public static void main(String[] args) {
		check("nearest".equals(PresentationPolicy.normalizeFilter(null)));
		check("nearest".equals(PresentationPolicy.normalizeFilter("unknown")));
		for (boolean stretch : new boolean[]{false, true}) {
			int[] extent = PresentationPolicy.layoutInHostPixels(240, 320, 800, 400, .5f, 2f, stretch);
			check(extent[0] == 800);
			check(extent[1] == (stretch ? 400 : 266));
		}
		String[] filters = {"nearest", "linear", "sharp", "crt"};
		for (int filter = 0; filter < filters.length; filter++) {
			for (int scale = 1; scale <= 8; scale++) {
				PresentationPolicy policy = new PresentationPolicy(filters[filter], scale);
				check(policy.filter == filter && policy.upscale == scale);
				int[] size = PresentationPolicy.intermediateSize(240, 320, scale, 4096);
				check(size[0] == 240 * scale && size[1] == 320 * scale);
			}
		}
		rejected(() -> new PresentationPolicy("bad", 1));
		rejected(() -> new PresentationPolicy(null, 1));
		rejected(() -> new PresentationPolicy("linear", 0));
		rejected(() -> new PresentationPolicy("linear", 9));
		rejected(() -> PresentationPolicy.intermediateSize(0, 1, 1, 4096));
		rejected(() -> PresentationPolicy.intermediateSize(1, 1, 4, 0));
		int[] fit = PresentationPolicy.fit(240, 320, 1080, 1920);
		check(fit[0] == 1080 && fit[1] == 1440);
		fit = PresentationPolicy.fit(240, 320, 1920, 1080);
		check(fit[0] == 810 && fit[1] == 1080);
		fit = PresentationPolicy.fit(240, 300, 1080, 1800);
		check(fit[0] == 1080 && fit[1] == 1350); // a host softbar does not stretch the guest
		fit = PresentationPolicy.fitInHostPixels(240, 320, 352, 416, 240f / 352, 320f / 416);
		check(fit[0] == 352 && fit[1] == 416); // already compensated host viewport: no second bars
		fit = PresentationPolicy.fitInHostPixels(320, 240, 416, 352, 320f / 416, 240f / 352);
		check(fit[0] == 416 && fit[1] == 352); // landscape, opposite nonuniform axes
		fit = PresentationPolicy.fitInHostPixels(240, 320, 1000, 1000, .5f, .25f);
		check(fit[0] == 375 && fit[1] == 1000);
		check(Math.abs((fit[0] * .5) / (fit[1] * .25) - .75) < .00001);
		fit = PresentationPolicy.fitInHostPixels(320, 240, 1000, 1000, .5f, .25f);
		check(fit[0] == 666 && fit[1] == 1000);
		check(Math.abs((fit[0] * .5) / (fit[1] * .25) - 320.0 / 240) < .002);
		fit = PresentationPolicy.fitInHostPixels(240, 300, 352, 390, 240f / 352, 300f / 390);
		check(fit[0] == 352 && fit[1] == 390); // only available content excludes the existing softbar
		fit = PresentationPolicy.fitInHostPixels(240, 320, 1080, 1920, 2.5f, 2.5f);
		check(fit[0] == 1080 && fit[1] == 1440);
		// Every LCD orientation fits guest pixels in its local axes. Rotation belongs
		// to the parent View, never a transposed Canvas or independent Surface buffer.
		for (int[] guest : new int[][]{{240,320}, {320,240}, {360,640}, {640,360}}) {
			for (int[] viewport : new int[][]{{360,640}, {640,360}, {352,416}, {416,352}}) {
				for (float[] axes : new float[][]{{1f,1f}, {.7f,1.2f}, {1.2f,.7f}}) {
					int[] fitted = PresentationPolicy.layoutInHostPixels(guest[0], guest[1],
							viewport[0], viewport[1], axes[0], axes[1], false);
					check(fitted[0] > 0 && fitted[0] <= viewport[0]);
					check(fitted[1] > 0 && fitted[1] <= viewport[1]);
					double ideal = Math.min(viewport[0] * (double) axes[0] / guest[0],
							viewport[1] * (double) axes[1] / guest[1]);
					// Integer local-pixel rounding loses at most one local pixel per axis.
					check(Math.abs(fitted[0] * axes[0] - guest[0] * ideal) <= axes[0] + .001);
					check(Math.abs(fitted[1] * axes[1] - guest[1] * ideal) <= axes[1] + .001);
				}
			}
		}
		rejected(() -> PresentationPolicy.fitInHostPixels(240, 320, 352, 416, 0, 1));
		rejected(() -> PresentationPolicy.fitInHostPixels(240, 320, 352, 416, 1, -1));
		rejected(() -> PresentationPolicy.fitInHostPixels(240, 320, 352, 416, Float.NaN, 1));
		rejected(() -> PresentationPolicy.fitInHostPixels(240, 320, 352, 416, 1, Float.POSITIVE_INFINITY));
		for (int width : new int[]{1, 176, 240, 1080, 4096, Integer.MAX_VALUE}) {
			for (int height : new int[]{1, 208, 320, 1920, 4096, Integer.MAX_VALUE}) {
				for (int cap : new int[]{1, 512, 1024, 2048, 4096, 16384}) {
					int[] size = PresentationPolicy.intermediateSize(width, height, 8, cap);
					check(size[0] >= 1 && size[1] >= 1 && size[0] <= cap && size[1] <= cap);
					check((long) size[0] * size[1] <= PresentationPolicy.MAX_INTERMEDIATE_PIXELS);
				}
			}
		}
		String[] allFilters = {"nearest","linear","sharp","crt","scanlines","dot",
			"hq2x","hq3x","hq4x","xbr2x","xbr3x","xbr4x"};
		int[] factors = {1,1,1,1,1,1,2,3,4,2,3,4};
		for (int i=0;i<allFilters.length;i++) for(int renderScale=1;renderScale<=8;renderScale++) {
			PresentationPolicy p=new PresentationPolicy(allFilters[i],renderScale);
			check(p.filter==i && p.upscale==renderScale && p.filterScale==factors[i]);
			check(p.needsScaling==(factors[i]>1));
			int[] exact=PresentationPolicy.exactIntermediateSize(240,320,p.filterScale,4096);
			check(exact[0]==240*factors[i] && exact[1]==320*factors[i]);
		}
		int[] noExact=PresentationPolicy.exactIntermediateSize(240,320,4,512);
		check(noExact[0]==0 && noExact[1]==0);
		noExact=PresentationPolicy.exactIntermediateSize(1000,1000,4,4096);
		check(noExact[0]==0 && noExact[1]==0);
		rejected(() -> PresentationPolicy.exactIntermediateSize(0,1,2,4096));
		rejected(() -> PresentationPolicy.exactIntermediateSize(1,1,9,4096));
		rejected(() -> PresentationPolicy.exactIntermediateSize(1,1,1,0));
		System.out.println("PresentationPolicyTest: " + checks + " checks passed");
	}
}
