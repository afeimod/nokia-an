/* Copyright 2026. Licensed under the Apache License, Version 2.0. */
package javax.microedition.lcdui.graphics;

import static android.opengl.GLES20.*;

import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** GLES2 display reconstruction. All methods, including release(), run on the GL thread. */
public final class PresentationPostProcessor {
	private static final String TAG = "MIDletPresentation";
	private final PresentationPolicy policy;
	private final FloatBuffer quad = ByteBuffer.allocateDirect(16 * 4)
			.order(ByteOrder.nativeOrder()).asFloatBuffer();
	private final int[] ids = new int[1];
	private int presentProgram, reconstructionProgram;
	private int framebuffer, intermediate, hqLookup;
	private int targetWidth, targetHeight, attemptedWidth = -1, attemptedHeight = -1;
	private int intermediateSourceWidth, intermediateSourceHeight;
	private int[] intermediateSize;
	private int maxTextureSize;
	private float displayPixelScaleX = 1f, displayPixelScaleY = 1f;
	private boolean finalLinearSampling;

	// Explicit per-instance opt-in: SIS TextureView keeps identity and inherits the parent matrix.
	private LcdColorMatrix colorMatrix = LcdColorMatrix.IDENTITY;
	private ProgramBindings presentBindings, reconstructionBindings;
	private final ChainPipeline chain;
	private String appliedFilterChain, fallbackReason = "";
	private boolean adaptiveBitmapApplied;

	public PresentationPostProcessor(PresentationPolicy policy) { this(policy, false); }

	/** External OES input is supported only on the first executed pass. */
	public PresentationPostProcessor(PresentationPolicy policy, boolean externalOes) {
		this(policy, externalOes, false);
	}

	/** Opt in only for EKA profiles that can present repeated guest framebuffer pixels. */
	public PresentationPostProcessor(PresentationPolicy policy, boolean externalOes, boolean adaptiveBitmap) {
		if (policy == null) throw new IllegalArgumentException("policy == null");
		this.policy = policy;
		appliedFilterChain = policy.filterKey;
		if (externalOes || policy.filters().length > 1) {
			chain = new ChainPipeline(externalOes, externalOes && adaptiveBitmap);
			return;
		}
		chain = null;
		try {
			if (policy.needsScaling) {
				reconstructionProgram = link(PresentationShaders.fragment(policy.filterKey, false, false));
				presentProgram = link(PresentationShaders.fragment("nearest", false, false));
				if (policy.filterKey.startsWith("hq")) createLookup();
			} else {
				presentProgram = link(PresentationShaders.fragment(policy.filterKey, false, false));
			}
		} catch (RuntimeException e) {
			fallbackReason = "Selected shader unavailable; nearest applied: " + e.getMessage();
			appliedFilterChain = "nearest";
			Log.w(TAG, fallbackReason, e);
			if (presentProgram != 0) glDeleteProgram(presentProgram);
			if (reconstructionProgram != 0) glDeleteProgram(reconstructionProgram);
			presentProgram = reconstructionProgram = 0;
			presentProgram = link(PresentationShaders.fragment("nearest", false, false));
		}
		presentBindings = new ProgramBindings(presentProgram);
		if (reconstructionProgram != 0) reconstructionBindings = new ProgramBindings(reconstructionProgram);
		glGetIntegerv(GL_MAX_TEXTURE_SIZE, ids, 0);
		maxTextureSize = Math.max(1, ids[0]);
	}

	/** Host content scale used to keep CRT structures at a few physical display pixels. */
	public void setDisplayPixelScale(float sx, float sy) {
		displayPixelScaleX = sx > 0 && !Float.isInfinite(sx) && !Float.isNaN(sx) ? sx : 1f;
		displayPixelScaleY = sy > 0 && !Float.isInfinite(sy) && !Float.isNaN(sy) ? sy : 1f;
	}

	public void setFinalLinearSampling(boolean enabled) { finalLinearSampling = enabled; }

	/** GL thread only; use identity for View-composited outputs such as SIS TextureView. */
	public void setColorMatrix(LcdColorMatrix matrix) {
		colorMatrix = matrix == null ? LcdColorMatrix.IDENTITY : matrix;
	}

	/** Input bitmap row zero and output quad top both use v=0, including the FBO pass. */
	public void draw(int sourceTexture, int bitmapWidth, int bitmapHeight,
			int activeWidth, int activeHeight, FloatBuffer vertices, int viewportWidth, int viewportHeight) {
		drawToFramebuffer(sourceTexture, bitmapWidth, bitmapHeight, activeWidth, activeHeight,
				vertices, viewportWidth, viewportHeight, 0);
	}

	/** GL thread only. Output geometry/UV convention is unchanged; caller owns the destination FBO.
	 * Use a bottom-first quad to retain bitmap row zero at texture v=0 for a later presentation pass.
	 * Internal reconstruction, chain passes and fallbacks never sample the destination texture.
	 */
	public void drawToFramebuffer(int sourceTexture, int bitmapWidth, int bitmapHeight,
			int activeWidth, int activeHeight, FloatBuffer vertices, int viewportWidth, int viewportHeight,
			int outputFramebuffer) {
		if (outputFramebuffer < 0) throw new IllegalArgumentException("Negative output framebuffer");
		if (sourceTexture == 0 || bitmapWidth < 1 || bitmapHeight < 1 || activeWidth < 1 || activeHeight < 1
				|| vertices == null || vertices.limit() < 16 || viewportWidth < 1 || viewportHeight < 1) return;
		if (chain != null) {
			chain.setFinalLinearSampling(finalLinearSampling);
			chain.draw(sourceTexture, bitmapWidth, bitmapHeight, activeWidth, activeHeight,
					vertices, null, 0, 0, viewportWidth, viewportHeight, true, outputFramebuffer);
			return;
		}
		// Producers may leave their FloatBuffer cursor at limit after sequential writes;
		// presentation consumes the fixed 16-float record by absolute indices only.

		float extentX = Math.min(1f, (float) activeWidth / bitmapWidth);
		float extentY = Math.min(1f, (float) activeHeight / bitmapHeight);
		glDisable(GL_SCISSOR_TEST);
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, sourceTexture);
		textureFilter(!"linear".equals(policy.filterKey));

		boolean scaled = false;
		if (policy.needsScaling && reconstructionProgram != 0 && ensureIntermediate(activeWidth, activeHeight)) {
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, sourceTexture); // allocation may have changed active binding
			textureFilter(true); // every algorithm tap is an exact source texel
			glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
			glViewport(0, 0, targetWidth, targetHeight);
			fullQuad(extentX, extentY);
			bind(reconstructionBindings, bitmapWidth, bitmapHeight, extentX, extentY, true, false);
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
			if (glGetError() == GL_NO_ERROR) scaled = true;
			else {
				fallbackReason = "Filter pass GL failure; selected rule applied directly to output";
				Log.w(TAG, fallbackReason);
				deleteIntermediate();
			}
		}

		glBindFramebuffer(GL_FRAMEBUFFER, outputFramebuffer);
		glViewport(0, 0, viewportWidth, viewportHeight);
		int outputTexture = scaled ? intermediate : sourceTexture;
		int outputWidth = scaled ? targetWidth : bitmapWidth;
		int outputHeight = scaled ? targetHeight : bitmapHeight;
		float outputExtentX = scaled ? 1f : extentX, outputExtentY = scaled ? 1f : extentY;
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, outputTexture);
		quad.clear();
		for (int i = 0; i < 4; i++) {
			quad.put(vertices.get(i * 4)).put(vertices.get(i * 4 + 1));
			quad.put(i >= 2 ? outputExtentX : 0).put((i & 1) != 0 ? outputExtentY : 0);
		}
		ProgramBindings outputProgram = scaled ? presentBindings : policy.needsScaling && reconstructionProgram != 0
				? reconstructionBindings : presentBindings;
		bind(outputProgram, outputWidth, outputHeight, outputExtentX, outputExtentY,
				!scaled && policy.needsScaling, true);
		float fitWidth = Math.abs(vertices.get(8) - vertices.get(0)) * .5f * viewportWidth;
		float fitHeight = Math.abs(vertices.get(5) - vertices.get(1)) * .5f * viewportHeight;
		boolean linear = !scaled && (finalLinearSampling || "linear".equals(policy.filterKey));
		boolean resolve = outputProgram == presentBindings && bindResolve(outputProgram,
				scaled ? targetWidth : activeWidth, scaled ? targetHeight : activeHeight,
				Math.round(fitWidth), Math.round(fitHeight), linear);
		textureFilter(!linear && !resolve);
		glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
		// The renderer uploads into this texture on the next frame.
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, sourceTexture);
	}

	/** Locations belong to a linked program and never change during its lifetime. */
	private static final class ProgramBindings {
		final int id, position, uv, image, size, extent, pixelScale, origin, matrix, lookup, resolveSpan;
		final LcdColorUniforms color;
		ProgramBindings(int program) {
			id = program;
			position = glGetAttribLocation(program, "a_position");
			uv = glGetAttribLocation(program, "a_texcoord0");
			image = glGetUniformLocation(program, "image");
			size = glGetUniformLocation(program, "size");
			extent = glGetUniformLocation(program, "extent");
			resolveSpan = glGetUniformLocation(program, "resolveSpan");
			pixelScale = glGetUniformLocation(program, "displayPixelScale");
			origin = glGetUniformLocation(program, "displayPixelOrigin");
			matrix = glGetUniformLocation(program, "matrix");
			lookup = glGetUniformLocation(program, "hqLut");
			color = new LcdColorUniforms(program);
		}
	}

	/** Minify only the active image into the fitted output, excluding padding and LCD bars. */
	private boolean bindResolve(ProgramBindings program, int width, int height,
			int fitWidth, int fitHeight, boolean linear) {
		if (program.resolveSpan < 0) return false;
		boolean reduce = policy.upscale > 1 && (width > fitWidth || height > fitHeight);
		float unchanged = linear ? 1f : 0f;
		glUniform2f(program.resolveSpan,
				reduce && width > fitWidth ? (float) width / Math.max(1, fitWidth) : unchanged,
				reduce && height > fitHeight ? (float) height / Math.max(1, fitHeight) : unchanged);
		return reduce;
	}

	private void fullQuad(float extentX, float extentY) {
		quad.clear();
		quad.put(-1).put(-1).put(0).put(0).put(-1).put(1).put(0).put(extentY)
				.put(1).put(-1).put(extentX).put(0).put(1).put(1).put(extentX).put(extentY);
	}

	private void attributes(ProgramBindings program) {
		quad.position(0);
		glVertexAttribPointer(program.position, 2, GL_FLOAT, false, 16, quad);
		glEnableVertexAttribArray(program.position);
		quad.position(2);
		glVertexAttribPointer(program.uv, 2, GL_FLOAT, false, 16, quad);
		glEnableVertexAttribArray(program.uv);
	}

	private void bind(ProgramBindings program, int width, int height, float extentX, float extentY, boolean bindHqx, boolean output) {
		glUseProgram(program.id);
		program.color.bind(output ? colorMatrix : LcdColorMatrix.IDENTITY);
		attributes(program);
		glUniform1i(program.image, 0);
		glUniform2f(program.size, width, height);
		glUniform2f(program.extent, extentX, extentY);
		glUniform2f(program.pixelScale, displayPixelScaleX, displayPixelScaleY);
		if (bindHqx && hqLookup != 0) {
			glActiveTexture(GL_TEXTURE0 + 1);
			glBindTexture(GL_TEXTURE_2D, hqLookup);
			glUniform1i(program.lookup, 1);
			glActiveTexture(GL_TEXTURE0);
		}
	}

	private void createLookup() {
		int factor = policy.filterScale;
		ByteBuffer pixels = PresentationShaders.lookupRgba(policy.filterKey);
		glGenTextures(1, ids, 0); hqLookup = ids[0];
		glActiveTexture(GL_TEXTURE0 + 1);
		glBindTexture(GL_TEXTURE_2D, hqLookup);
		textureFilter(true);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, PresentationShaders.lookupWidth(),
				PresentationShaders.lookupHeight(policy.filterKey), 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
		if (glGetError() != GL_NO_ERROR) {
			Log.w(TAG, "HQX lookup table upload failed");
			ids[0] = hqLookup; glDeleteTextures(1, ids, 0); hqLookup = 0;
			throw new IllegalStateException("HQX LUT upload failed (scale " + factor + ")");
		}
		glActiveTexture(GL_TEXTURE0);
	}

	private boolean ensureIntermediate(int width, int height) {
		if (intermediateSize == null || intermediateSourceWidth != width || intermediateSourceHeight != height) {
			intermediateSize = PresentationPolicy.exactIntermediateSize(width, height, policy.filterScale, maxTextureSize);
			intermediateSourceWidth = width; intermediateSourceHeight = height;
		}
		int[] size = intermediateSize;
		if (size[0] == 0) {
			fallbackReason = "Exact filter enlargement exceeds texture/4MP limit; selected rule applied directly";
			return false;
		}
		if (framebuffer != 0 && targetWidth == size[0] && targetHeight == size[1]) return true;
		if (attemptedWidth == size[0] && attemptedHeight == size[1]) return false;
		deleteIntermediate();
		attemptedWidth = size[0]; attemptedHeight = size[1];
		glGenTextures(1, ids, 0); intermediate = ids[0];
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, intermediate);
		textureFilter(true);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, size[0], size[1], 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
		int allocationError = glGetError();
		glGenFramebuffers(1, ids, 0); framebuffer = ids[0];
		glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
		glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, intermediate, 0);
		boolean complete = framebuffer != 0 && intermediate != 0 && allocationError == GL_NO_ERROR
				&& glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
		int attachmentError = glGetError();
		glBindFramebuffer(GL_FRAMEBUFFER, 0);
		if (complete && attachmentError == GL_NO_ERROR) {
			fallbackReason = "";
			targetWidth = size[0]; targetHeight = size[1];
			return true;
		}
		deleteIntermediate();
		fallbackReason = "Exact-size filter framebuffer unavailable; selected rule applied directly";
		Log.w(TAG, fallbackReason);
		return false;
	}

	private static void textureFilter(boolean nearest) {
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, nearest ? GL_NEAREST : GL_LINEAR);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, nearest ? GL_NEAREST : GL_LINEAR);
	}

	private void deleteIntermediate() {
		if (framebuffer != 0) { ids[0] = framebuffer; glDeleteFramebuffers(1, ids, 0); framebuffer = 0; }
		if (intermediate != 0) { ids[0] = intermediate; glDeleteTextures(1, ids, 0); intermediate = 0; }
		targetWidth = targetHeight = 0;
	}

	public void release() {
		presentBindings = reconstructionBindings = null;
		if (chain != null) { chain.release(); return; }
		deleteIntermediate();
		if (presentProgram != 0) glDeleteProgram(presentProgram);
		if (reconstructionProgram != 0) glDeleteProgram(reconstructionProgram);
		if (hqLookup != 0) { ids[0] = hqLookup; glDeleteTextures(1, ids, 0); hqLookup = 0; }
		presentProgram = reconstructionProgram = 0;
	}

	public String getAppliedFilterChain() { return appliedFilterChain; }
	public boolean isAdaptiveBitmapApplied() { return adaptiveBitmapApplied; }
	public String getFallbackReason() { return fallbackReason; }

	/** Physical fitted viewport; SurfaceTexture matrix is consumed exactly once, by pass zero. */
	public void drawExternal(int sourceTexture, int width, int height, float[] textureMatrix,
			int viewportX, int viewportY, int viewportWidth, int viewportHeight) {
		if (chain == null || !chain.external) throw new IllegalStateException("Not an external pipeline");
		if (textureMatrix == null || textureMatrix.length < 16) throw new IllegalArgumentException("Texture matrix");
		drawExternal(sourceTexture, width, height, textureMatrix, viewportX, viewportY,
				viewportWidth, viewportHeight, true);
	}

	/** False is an explicit promise that updateTexImage has not consumed another producer buffer. */
	public void drawExternal(int sourceTexture, int width, int height, float[] textureMatrix,
			int viewportX, int viewportY, int viewportWidth, int viewportHeight, boolean sourceChanged) {
		if (chain == null || !chain.external) throw new IllegalStateException("Not an external pipeline");
		if (textureMatrix == null || textureMatrix.length < 16) throw new IllegalArgumentException("Texture matrix");
		chain.draw(sourceTexture, width, height, width, height, null, textureMatrix,
				viewportX, viewportY, viewportWidth, viewportHeight, sourceChanged, 0);
	}

	private final class ChainPipeline {
		private static final int EXTERNAL_OES = 0x8D65;
		final boolean external, adaptiveBitmap;
		final java.util.Map<String, Effect> effects = new java.util.LinkedHashMap<>();
		final int[] textures = new int[2], fbos = new int[2], widths = new int[2], heights = new int[2];
		final String[] requested = policy.filters();
		String compileReason = "", failedAllocation = "";
		PresentationRenderPlan cachedPlan, retainedPlan;
		Effect[] passEffects;
		String actualChain;
		boolean retainedValid, finalLinearSampling;
		int retainedSource, retainedBitmapWidth, retainedBitmapHeight, retainedX, retainedY;
		final float[] retainedMatrix = new float[16];
		int cachedSourceWidth, cachedSourceHeight, cachedOutputWidth, cachedOutputHeight;
		String allocationKey = "";
		int limit;

		ChainPipeline(boolean external, boolean adaptiveBitmap) {
			this.external = external;
			this.adaptiveBitmap = adaptiveBitmap;
			try {
				String[] filters = policy.filters();
				for (int i = 0; i < filters.length; i++) effect(filters[i], external && !adaptiveBitmap && i == 0);
				effect("nearest", false);
				glGetIntegerv(GL_MAX_TEXTURE_SIZE, ids, 0); limit = Math.max(1, ids[0]);
			} catch (RuntimeException | OutOfMemoryError error) { release(); throw error; }
		}

		Effect effect(String key, boolean oes) {
			return effect(key, oes, false);
		}

		Effect effect(String key, boolean oes, boolean adaptive) {
			String id = key + (adaptive ? ":adaptive" : oes ? ":oes" : ":2d");
			Effect found = effects.get(id);
			if (found != null) return found;
			try { found = new Effect(key, oes, adaptive); }
			catch (RuntimeException | OutOfMemoryError error) {
				drainErrors();
				compileReason = "Requested layer " + key + " unavailable; nearest applied: " + error.getMessage();
				Log.w(TAG, compileReason);
				found = new Effect("nearest", oes, false);
			}
			effects.put(id, found);
			return found;
		}

		void setFinalLinearSampling(boolean enabled) { finalLinearSampling = enabled; }

		void draw(int sourceTexture, int bitmapWidth, int bitmapHeight, int activeWidth, int activeHeight,
				FloatBuffer vertices, float[] matrix, int x, int y, int outputWidth, int outputHeight,
				boolean sourceChanged, int outputFramebuffer) {
			if (sourceTexture == 0 || bitmapWidth < 1 || bitmapHeight < 1 || activeWidth < 1
					|| activeHeight < 1 || outputWidth < 1 || outputHeight < 1) return;
			int fittedWidth = outputWidth, fittedHeight = outputHeight;
			float physicalOriginX = x, physicalOriginY = y;
			if (!external) {
				// Use the fitted quad's physical rectangle, not the letterboxed full window.
				float minX = 1, maxX = -1, minY = 1, maxY = -1;
				for (int i = 0; i < 4; i++) {
					minX = Math.min(minX, vertices.get(i * 4)); maxX = Math.max(maxX, vertices.get(i * 4));
					minY = Math.min(minY, vertices.get(i * 4 + 1)); maxY = Math.max(maxY, vertices.get(i * 4 + 1));
				}
				fittedWidth = Math.max(1, Math.round((maxX - minX) * .5f * outputWidth));
				fittedHeight = Math.max(1, Math.round((maxY - minY) * .5f * outputHeight));
				physicalOriginX = (minX + 1f) * .5f * outputWidth;
				physicalOriginY = (minY + 1f) * .5f * outputHeight;
			}
			if (cachedPlan == null || cachedSourceWidth != activeWidth || cachedSourceHeight != activeHeight
					|| cachedOutputWidth != fittedWidth || cachedOutputHeight != fittedHeight) {
				cachedPlan = PresentationRenderPlan.create(policy, activeWidth, activeHeight, fittedWidth, fittedHeight, limit, adaptiveBitmap);
				cachedSourceWidth = activeWidth; cachedSourceHeight = activeHeight;
				cachedOutputWidth = fittedWidth; cachedOutputHeight = fittedHeight;
				allocationKey = java.util.Arrays.toString(cachedPlan.slotWidths) + java.util.Arrays.toString(cachedPlan.slotHeights);
				passEffects = new Effect[cachedPlan.passes.length];
				StringBuilder actual = new StringBuilder();
				int firstFilter = cachedPlan.passes[0].adaptiveBitmap ? 1 : 0;
				for (int i = 0; i < passEffects.length; i++) {
					PresentationRenderPlan.Pass pass = cachedPlan.passes[i];
					passEffects[i] = effect(pass.filter, external && i == 0, pass.adaptiveBitmap);
					if (pass.adaptiveBitmap || i - firstFilter >= requested.length) continue;
					if (i > firstFilter) actual.append('+');
					actual.append(passEffects[i].key);
				}
				actualChain = actual.toString();
			}
			PresentationRenderPlan plan = cachedPlan;
			adaptiveBitmapApplied = false;
			boolean allocated = !allocationKey.equals(failedAllocation) && allocate(plan);
			if (!allocated) failedAllocation = allocationKey;
			fallbackReason = appendReason(compileReason, plan.fallbackReason);
			appliedFilterChain = plan.appliedFilterChain;
			if (!allocated) {
				retainedValid = false;
				String last = requested[requested.length - 1];
				fallbackReason = appendReason(fallbackReason, "Framebuffer allocation failed; only " + last + " applied directly");
				appliedFilterChain = last;
				Effect effect = effect(last, external);
				drawPass(effect, sourceTexture, external ? EXTERNAL_OES : GL_TEXTURE_2D,
						bitmapWidth, bitmapHeight, (float) activeWidth / bitmapWidth,
						(float) activeHeight / bitmapHeight, matrix, outputFramebuffer, x, y, outputWidth, outputHeight,
						vertices, true, 0, 0);
				appliedFilterChain = effect.key;
				fallbackReason = appendReason(fallbackReason, compileReason);
				finish(sourceTexture); return;
			}
			int texture = sourceTexture, width = bitmapWidth, height = bitmapHeight;
			float extentX = Math.min(1f, (float) activeWidth / bitmapWidth);
			float extentY = Math.min(1f, (float) activeHeight / bitmapHeight);
			// Retained OES frames keep the last intermediate result. The output pass still runs
			// after a host expose/swap; no extra full-size cache or producer buffer is needed.
			boolean reuse = external && !sourceChanged && retainedValid && retainedPlan == plan
					&& retainedSource == sourceTexture && retainedBitmapWidth == bitmapWidth
					&& retainedBitmapHeight == bitmapHeight && retainedX == x && retainedY == y
					&& java.util.Arrays.equals(retainedMatrix, matrix);
			retainedValid = false;
			int firstPass = reuse ? plan.passes.length - 1 : 0;
			if (reuse && firstPass > 0) {
				int slot = (firstPass - 1) & 1;
				texture = textures[slot]; width = widths[slot]; height = heights[slot];
				extentX = (float) plan.passes[firstPass - 1].width / width;
				extentY = (float) plan.passes[firstPass - 1].height / height;
			}
			for (int i = firstPass; i < plan.passes.length; i++) {
				PresentationRenderPlan.Pass pass = plan.passes[i];
				Effect effect = passEffects[i];
				int slot = i & 1;
				drawPass(effect, texture, external && i == 0 ? EXTERNAL_OES : GL_TEXTURE_2D,
						width, height, extentX, extentY, i == 0 ? matrix : null,
						pass.output ? outputFramebuffer : fbos[slot], pass.output ? x : 0, pass.output ? y : 0,
						pass.output ? outputWidth : pass.width, pass.output ? outputHeight : pass.height,
						vertices, pass.output, pass.physical && !pass.output ? physicalOriginX : 0,
						pass.physical && !pass.output ? physicalOriginY : 0);
				int error = glGetError();
				if (error != GL_NO_ERROR) {
					fallbackReason = appendReason(fallbackReason, "Layer " + pass.filter + " GL error 0x" + Integer.toHexString(error) + "; nearest original frame applied");
					Effect nearest = effect("nearest", external);
					drawPass(nearest, sourceTexture, external ? EXTERNAL_OES : GL_TEXTURE_2D,
							bitmapWidth, bitmapHeight, (float) activeWidth / bitmapWidth,
							(float) activeHeight / bitmapHeight, matrix, outputFramebuffer, x, y, outputWidth, outputHeight,
							vertices, true, 0, 0);
					appliedFilterChain = "nearest"; finish(sourceTexture); return;
				}
				if (!pass.output) {
					texture = textures[slot]; width = widths[slot]; height = heights[slot];
					extentX = (float) pass.width / width; extentY = (float) pass.height / height;
				}
			}
			appliedFilterChain = actualChain;
			adaptiveBitmapApplied = passEffects[0].adaptive;
			fallbackReason = appendReason(compileReason, fallbackReason);
			if (external) {
				retainedValid = true; retainedPlan = plan; retainedSource = sourceTexture;
				retainedBitmapWidth = bitmapWidth; retainedBitmapHeight = bitmapHeight;
				retainedX = x; retainedY = y;
				System.arraycopy(matrix, 0, retainedMatrix, 0, 16);
			}
			finish(sourceTexture);
		}

		void finish(int sourceTexture) {
			glBindFramebuffer(GL_FRAMEBUFFER, 0); glActiveTexture(GL_TEXTURE0);
			glBindTexture(external ? EXTERNAL_OES : GL_TEXTURE_2D, sourceTexture);
		}

		void drawPass(Effect effect, int texture, int target, int width, int height,
				float extentX, float extentY, float[] matrix, int framebuffer, int x, int y,
				int passWidth, int passHeight, FloatBuffer vertices, boolean output,
				float originX, float originY) {
			glDisable(GL_SCISSOR_TEST); glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
			glViewport(x, y, passWidth, passHeight);
			glActiveTexture(GL_TEXTURE0); glBindTexture(target, texture);
			ProgramBindings program = effect.bindings;
			glUseProgram(effect.id);
			boolean linear = output && finalLinearSampling || "linear".equals(effect.key);
			boolean resolve = bindResolve(program, Math.round(width * extentX), Math.round(height * extentY),
					output ? cachedOutputWidth : passWidth, output ? cachedOutputHeight : passHeight, linear);
			int sampling = linear || resolve ? GL_LINEAR : GL_NEAREST;
			glTexParameteri(target, GL_TEXTURE_MIN_FILTER, sampling);
			glTexParameteri(target, GL_TEXTURE_MAG_FILTER, sampling);
			quad.clear();
			if (output && !external) {
				for (int i = 0; i < 4; i++) quad.put(vertices.get(i * 4)).put(vertices.get(i * 4 + 1))
						.put(i >= 2 ? extentX : 0).put((i & 1) != 0 ? extentY : 0);
			} else fullQuad(extentX, extentY);
			program.color.bind(output ? colorMatrix : LcdColorMatrix.IDENTITY);
			attributes(program);
			glUniform1i(program.image, 0);
			int grid = effect.adaptive ? policy.upscale : 1;
			glUniform2f(program.size, width / grid, height / grid);
			glUniform2f(program.extent, extentX, extentY);
			// Java's top-UV-zero final quad mirrors the FBO's bottom-UV-zero storage.
			// Map intermediate mask coordinates to their eventual physical screen pixel,
			// without changing image UVs or reflecting the OES producer matrix again.
			boolean mirrorMaskY = !external && !output && vertices.get(1) > vertices.get(5);
			float pixelScaleY = external ? 1f : displayPixelScaleY;
			glUniform2f(program.pixelScale, external ? 1f : displayPixelScaleX,
					mirrorMaskY ? -pixelScaleY : pixelScaleY);
			glUniform2f(program.origin, originX,
					mirrorMaskY ? -originY - passHeight : originY);
			if (effect.oes) glUniformMatrix4fv(program.matrix, 1, false, matrix, 0);
			if (effect.lookup != 0) {
				glActiveTexture(GL_TEXTURE0 + 1); glBindTexture(GL_TEXTURE_2D, effect.lookup);
				glUniform1i(program.lookup, 1); glActiveTexture(GL_TEXTURE0);
			}
			glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
		}

		boolean allocate(PresentationRenderPlan plan) {
			boolean same = true;
			for (int i = 0; i < 2; i++) same &= widths[i] == plan.slotWidths[i] && heights[i] == plan.slotHeights[i];
			if (same) return true;
			retainedValid = false;
			drainErrors();
			// Drop changed storage first so switching the larger slot cannot transiently
			// keep both old and new allocations above the combined pixel budget.
			for (int i = 0; i < 2; i++) {
				if (widths[i] != plan.slotWidths[i] || heights[i] != plan.slotHeights[i]) deleteTarget(i);
			}
			for (int i = 0; i < 2; i++) {
				if (widths[i] == plan.slotWidths[i] && heights[i] == plan.slotHeights[i]) continue;
				if (plan.slotWidths[i] == 0) continue;
				glGenTextures(1, ids, 0); textures[i] = ids[0];
				glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, textures[i]); textureFilter(true);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
				glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
				glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, plan.slotWidths[i], plan.slotHeights[i], 0, GL_RGBA, GL_UNSIGNED_BYTE, null);
				int error = glGetError();
				glGenFramebuffers(1, ids, 0); fbos[i] = ids[0]; glBindFramebuffer(GL_FRAMEBUFFER, fbos[i]);
				glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[i], 0);
				if (error != GL_NO_ERROR || textures[i] == 0 || fbos[i] == 0
						|| glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE || glGetError() != GL_NO_ERROR) {
					deleteTargets(); drainErrors(); return false;
				}
				widths[i] = plan.slotWidths[i]; heights[i] = plan.slotHeights[i];
			}
			glBindFramebuffer(GL_FRAMEBUFFER, 0); return true;
		}

		void deleteTarget(int i) {
			if (fbos[i] != 0) { ids[0] = fbos[i]; glDeleteFramebuffers(1, ids, 0); }
			if (textures[i] != 0) { ids[0] = textures[i]; glDeleteTextures(1, ids, 0); }
			fbos[i] = textures[i] = widths[i] = heights[i] = 0;
		}
		void deleteTargets() {
			retainedValid = false;
			for (int i = 0; i < 2; i++) deleteTarget(i);
		}
		void release() { deleteTargets(); for (Effect effect : effects.values()) effect.delete(); effects.clear(); }

		final class Effect {
			final String key;
			final boolean oes, adaptive;
			int id, lookup;
			ProgramBindings bindings;
			Effect(String key, boolean oes, boolean adaptive) {
				this.key = key; this.oes = oes; this.adaptive = adaptive;
				try {
					id = link(PresentationShaders.fragment(key, oes, oes, adaptive));
					bindings = new ProgramBindings(id);
					if (key.startsWith("hq")) {
						glGenTextures(1, ids, 0); lookup = ids[0];
						glActiveTexture(GL_TEXTURE0 + 1); glBindTexture(GL_TEXTURE_2D, lookup); textureFilter(true);
						glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
						glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
						glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, PresentationShaders.lookupWidth(),
								PresentationShaders.lookupHeight(key), 0, GL_RGBA, GL_UNSIGNED_BYTE, PresentationShaders.lookupRgba(key));
						if (lookup == 0 || glGetError() != GL_NO_ERROR) throw new IllegalStateException("HQX lookup upload failed");
						glActiveTexture(GL_TEXTURE0);
					}
				} catch (RuntimeException | OutOfMemoryError error) { delete(); throw error; }
			}
			void delete() {
				if (id != 0) { glDeleteProgram(id); id = 0; }
				if (lookup != 0) { ids[0] = lookup; glDeleteTextures(1, ids, 0); lookup = 0; }
			}
		}
	}

	private static String appendReason(String first, String second) {
		return first.isEmpty() ? second : second.isEmpty() || first.contains(second) ? first : first + "; " + second;
	}
	private static void drainErrors() { for (int i = 0; i < 16 && glGetError() != GL_NO_ERROR; i++) { } }

	private static int compile(int type, String source) {
		int shader = glCreateShader(type);
		glShaderSource(shader, source); glCompileShader(shader);
		int[] status = new int[1];
		glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0);
		if (status[0] == 0) {
			String log = glGetShaderInfoLog(shader); glDeleteShader(shader);
			throw new IllegalStateException("Presentation shader: " + log);
		}
		return shader;
	}

	private static int link(String fragment) {
		int vertex = 0, pixel = 0, program = 0;
		try {
			vertex = compile(GL_VERTEX_SHADER, PresentationShaders.vertex()); pixel = compile(GL_FRAGMENT_SHADER, LcdColorMatrix.wrapFragment(fragment));
			program = glCreateProgram(); glAttachShader(program, vertex); glAttachShader(program, pixel);
			glLinkProgram(program);
			int[] status = new int[1]; glGetProgramiv(program, GL_LINK_STATUS, status, 0);
			if (status[0] == 0) throw new IllegalStateException("Presentation program: " + glGetProgramInfoLog(program));
			return program;
		} catch (RuntimeException e) {
			if (program != 0) glDeleteProgram(program);
			throw e;
		} finally {
			if (vertex != 0) glDeleteShader(vertex);
			if (pixel != 0) glDeleteShader(pixel);
		}
	}
}
