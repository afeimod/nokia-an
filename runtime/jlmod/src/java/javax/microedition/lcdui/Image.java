/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2018 Nikita Shakarun
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package javax.microedition.lcdui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Paint;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import javax.microedition.lcdui.game.Sprite;


public class Image {
	// One lock also covers cross-image copies and cached Graphics. No per-image lock ordering.
	static final Object RENDER_LOCK = new Object();
	private final boolean mutable;
	private Bitmap bitmap;
	private Graphics graphics;
	private final Rect bounds;
	private boolean isBlackWhiteAlpha;
	private int pixelsPerUnit;
	private int appliedRenderScaleRequest;
	private boolean legacyBitmapAccess;
	private String renderScaleFallbackReason;
	private boolean legacySourceContent;
	private int nativeRenderPins;
	private final Set<Graphics> graphicsRefs = Collections.newSetFromMap(new WeakHashMap<Graphics, Boolean>());

	public Image(Bitmap bitmap, boolean mutable) {
		this(bitmap, mutable, bitmap == null ? 0 : bitmap.getWidth(), bitmap == null ? 0 : bitmap.getHeight(), 1);
		if (mutable) appliedRenderScaleRequest = 0;
	}

	private Image(Bitmap bitmap, boolean mutable, int logicalWidth, int logicalHeight, int pixelsPerUnit) {
		if (bitmap == null) {
			throw new NullPointerException();
		}
		this.mutable = mutable;
		this.bitmap = bitmap;
		this.pixelsPerUnit = Math.max(1, pixelsPerUnit);
		appliedRenderScaleRequest = TextureResources.renderScale();
		if (mutable && pixelsPerUnit < appliedRenderScaleRequest) renderScaleFallbackReason = "allocation-limit";
		bounds = new Rect(0, 0, logicalWidth, logicalHeight);
	}

	/** Legacy direct-pixel access pins this target to 1x. It is unavailable while a native renderer owns it. */
	public Bitmap getBitmap() {
		synchronized (RENDER_LOCK) {
			if (nativeRenderPins != 0) throw new IllegalStateException("Image is bound as a native render target");
			legacyBitmapAccess = true;
			renderScaleFallbackReason = "legacy-bitmap-access";
			if (pixelsPerUnit > 1) replaceBacking(1);
			return bitmap;
		}
	}

	/** Detectable compatibility fallback; sampling requests never silently re-upgrade native targets. */
	public String getRenderScaleFallbackReason() {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			return renderScaleFallbackReason != null ? renderScaleFallbackReason
					: legacySourceContent ? "legacy-source-1x" : null;
		}
	}

	void noteRenderSource(Image source) {
		if (source.legacyBitmapAccess || source.legacySourceContent) legacySourceContent = true;
	}

	void pinNativeRenderTarget() {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			nativeRenderPins++;
		}
	}

	void unpinNativeRenderTarget() {
		synchronized (RENDER_LOCK) {
			if (nativeRenderPins <= 0) throw new IllegalStateException("Native render target is not pinned");
			nativeRenderPins--;
		}
	}

	void ensureRenderScale() {
		synchronized (RENDER_LOCK) {
			int requested = TextureResources.renderScale();
			if (!mutable || legacyBitmapAccess || nativeRenderPins != 0 || appliedRenderScaleRequest == requested) return;
			appliedRenderScaleRequest = requested;
			int scale = RenderScalePolicy.effectiveScale(bounds.right, bounds.bottom, requested,
					TextureResources.MAX_EDGE, TextureResources.MAX_PIXELS);
			boolean allocationFailed = false;
			while (scale != pixelsPerUnit) {
				try { replaceBacking(scale); break; }
				catch (OutOfMemoryError exhausted) {
					allocationFailed = true;
					if (scale == 1) break;
					scale--;
				}
			}
			// Keep a usable target and do not retry the same failed request every draw.
			renderScaleFallbackReason = allocationFailed ? "allocation-failed"
					: pixelsPerUnit < requested ? "allocation-limit" : null;
		}
	}

	private void replaceBacking(int scale) {
		Graphics[] references = graphicsRefs.toArray(new Graphics[0]);
		Bitmap replacement = Bitmap.createBitmap(bounds.right * scale, bounds.bottom * scale,
				Bitmap.Config.ARGB_8888);
		Canvas target = new Canvas(replacement);
		target.drawBitmap(bitmap, new Rect(0, 0, bounds.right * pixelsPerUnit, bounds.bottom * pixelsPerUnit),
				new Rect(0, 0, bounds.right * scale, bounds.bottom * scale), null);
		bitmap = replacement;
		pixelsPerUnit = scale;
		for (Graphics g : references) {
			if (g != null) g.rebindImage();
		}
		// Previous bitmaps may still be referenced by an upload/snapshot. Let GC reclaim them.
	}

	public int getPixelsPerUnit() {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			return pixelsPerUnit;
		}
	}

	public Rect getPhysicalBounds() {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			return new Rect(0, 0, bounds.right * pixelsPerUnit, bounds.bottom * pixelsPerUnit);
		}
	}

	/** Physical backing bitmap used by the renderer only. */
	public Bitmap getRenderBitmap() {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			return bitmap;
		}
	}

	/** Raster scaling never invents bitmap detail. Explicit display filters run after rendering. */
	Bitmap bitmapForDrawing(Rect source, int targetPpu) {
		ensureRenderScale();
		return bitmap;
	}

	/** Renderer copy with one consistent backing/bounds snapshot throughout a scale change. */
	public void drawTo(Canvas target, RectF destination, Paint paint) {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			bitmap.prepareToDraw();
			target.drawBitmap(bitmap, new Rect(0, 0, bounds.right * pixelsPerUnit,
					bounds.bottom * pixelsPerUnit), destination, paint);
		}
	}

	public static Image createImage(int width, int height) {
		synchronized (RENDER_LOCK) {
			return createImage(width, height, Color.WHITE);
		}
	}

	public static Image createImage(int width, int height, int argb) {
		synchronized (RENDER_LOCK) {
			if (width <= 0 || height <= 0 || width > TextureResources.MAX_EDGE || height > TextureResources.MAX_EDGE
					|| (long) width * height > TextureResources.MAX_PIXELS) {
				throw new IllegalArgumentException("Invalid image size");
			}
			int scale = RenderScalePolicy.effectiveScale(width, height, TextureResources.renderScale(),
					TextureResources.MAX_EDGE, TextureResources.MAX_PIXELS);
			Bitmap bitmap;
			boolean allocationFailed = false;
			for (;;) {
				try { bitmap = Bitmap.createBitmap(width * scale, height * scale, Bitmap.Config.ARGB_8888); break; }
				catch (OutOfMemoryError exhausted) { if (scale == 1) throw exhausted; allocationFailed = true; scale--; }
			}
			if (argb != 0) bitmap.eraseColor(argb);
			Image result = new Image(bitmap, true, width, height, scale);
			if (allocationFailed) result.renderScaleFallbackReason = "allocation-failed";
			return result;
		}
	}

	public static Image createImage(String resname) throws IOException {
		TextureResources.LoadedResource loaded = TextureResources.loadNamedResource(resname);
		return new Image(loaded.bitmap, false, loaded.logicalWidth, loaded.logicalHeight, loaded.pixelsPerUnit);
	}

	public static Image createImage(InputStream stream) throws IOException {
		if (stream == null) throw new NullPointerException("stream");
		byte[] encoded = readBounded(stream, TextureResources.MAX_RESOURCE_BYTES);
		TextureResources.LoadedResource loaded = TextureResources.loadEncodedResource(encoded, "runtime-stream");
		return new Image(loaded.bitmap, false, loaded.logicalWidth, loaded.logicalHeight, loaded.pixelsPerUnit);
	}

	public static Image createImage(byte[] imageData, int imageOffset, int imageLength) {
		synchronized (RENDER_LOCK) {
			if (imageData == null || imageOffset < 0 || imageLength < 0 || imageLength > TextureResources.MAX_RESOURCE_BYTES
					|| imageOffset > imageData.length - imageLength)
				throw new IllegalArgumentException("Invalid image range");
			try {
				byte[] encoded = new byte[imageLength];
				System.arraycopy(imageData, imageOffset, encoded, 0, imageLength);
				TextureResources.LoadedResource loaded = TextureResources.loadEncodedResource(encoded, "runtime-bytes");
				return new Image(loaded.bitmap, false, loaded.logicalWidth, loaded.logicalHeight, loaded.pixelsPerUnit);
			} catch (IOException e) {
				throw new IllegalArgumentException("Can't decode image", e);
			}
		}
	}

	private static byte[] readBounded(InputStream stream, int maxBytes) throws IOException {
		java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream(Math.min(maxBytes, 65536));
		byte[] buffer = new byte[8192];
		int total = 0;
		int count;
		while ((count = stream.read(buffer)) != -1) {
			if (count == 0) {
				int one = stream.read();
				if (one == -1) break;
				if (++total > maxBytes) throw new IOException("Image stream exceeds safety limit");
				output.write(one);
				continue;
			}
			total += count;
			if (total > maxBytes) throw new IOException("Image stream exceeds safety limit");
			output.write(buffer, 0, count);
		}
		return output.toByteArray();
	}

	public static Image createImage(Image image, int x, int y, int width, int height, int transform) {
		synchronized (RENDER_LOCK) {
			image.ensureRenderScale();
			int scale = image.pixelsPerUnit;
			Matrix m = transform == 0 ? null : Sprite.transformMatrix(transform,
					width * scale / 2.0f, height * scale / 2.0f);
			Bitmap cropped = Bitmap.createBitmap(image.bitmap, x * scale, y * scale,
					width * scale, height * scale, m, false);
			boolean swapped = (transform & 0x4) != 0;
			int resultWidth = swapped ? height : width;
			int resultHeight = swapped ? width : height;
			return new Image(cropped, false, resultWidth, resultHeight, scale);
		}
	}

	public static Image createImage(Image source) {
		synchronized (RENDER_LOCK) {
			source.ensureRenderScale();
			if (!source.isMutable()) {
				return source;
			}
			return new Image(source.bitmap.copy(Bitmap.Config.ARGB_8888, false), false,
					source.getWidth(), source.getHeight(), source.pixelsPerUnit);
		}
	}

	public static Image createRGBImage(int[] rgb, int width, int height, boolean processAlpha) {
		if (!processAlpha) {
			final int length = width * height;
			int[] tmp = new int[length];
			for (int i = 0; i < length; i++) {
				tmp[i] = rgb[i] | 0xFF000000;
			}
			rgb = tmp;
		}
		return new Image(Bitmap.createBitmap(rgb, width, height, Bitmap.Config.ARGB_8888), false);
	}

	public Graphics getGraphics() {
		synchronized (RENDER_LOCK) {
			Graphics g = new Graphics(this);
			graphicsRefs.add(g);
			return g;
		}
	}

	void rebindGraphics(Graphics g) {
		synchronized (RENDER_LOCK) {
			if (g != null) graphicsRefs.add(g);
		}
	}

	public boolean isMutable() {
		return mutable;
	}

	public int getWidth() {
		synchronized (RENDER_LOCK) {
			return bounds.right;
		}
	}

	public int getHeight() {
		synchronized (RENDER_LOCK) {
			return bounds.bottom;
		}
	}

	public void getRGB(int[] rgbData, int offset, int scanlength, int x, int y, int width, int height) {
		synchronized (RENDER_LOCK) {
			ensureRenderScale();
			if (pixelsPerUnit == 1) {
				bitmap.getPixels(rgbData, offset, scanlength, x, y, width, height);
				return;
			}
			int physicalWidth = bounds.right * pixelsPerUnit;
			int physicalHeight = bounds.bottom * pixelsPerUnit;
			Bitmap active = bitmap;
			if (active.getWidth() != physicalWidth || active.getHeight() != physicalHeight) {
				active = Bitmap.createBitmap(active, 0, 0, physicalWidth, physicalHeight);
			}
			Bitmap logical = Bitmap.createScaledBitmap(active, getWidth(), getHeight(), true);
			try {
				logical.getPixels(rgbData, offset, scanlength, x, y, width, height);
			} finally {
				logical.recycle();
				if (active != bitmap) active.recycle();
			}
		}
	}

	void copyTo(Image dst) {
		synchronized (RENDER_LOCK) {
			if (dst == null) return;
			ensureRenderScale();
			dst.getSingleGraphics().drawImage(this, 0, 0, 0);
		}
	}

	void copyTo(Image dst, int x, int y) {
		synchronized (RENDER_LOCK) {
			if (dst == null) return;
			ensureRenderScale();
			dst.getSingleGraphics().drawImage(this, x, y, 0);
		}
	}

	public Graphics getSingleGraphics() {
		synchronized (RENDER_LOCK) {
			if (graphics == null) {
				graphics = getGraphics();
			}
			return graphics;
		}
	}

	void setSize(int width, int height) {
		synchronized (RENDER_LOCK) {
			if (nativeRenderPins != 0) throw new IllegalStateException("Image is bound as a native render target");
			if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image size");
			ensureRenderScale();
			int oldWidth = getWidth();
			int oldHeight = getHeight();
			int oldPpu = pixelsPerUnit;
			int newPpu = legacyBitmapAccess ? 1 : RenderScalePolicy.effectiveScale(width, height,
					TextureResources.renderScale(), TextureResources.MAX_EDGE, TextureResources.MAX_PIXELS);
			// A softbar resize must not immediately retry a just-failed high-resolution allocation.
			if ("allocation-failed".equals(renderScaleFallbackReason)) newPpu = Math.min(newPpu, oldPpu);
			long physicalWidth = (long) width * newPpu;
			long physicalHeight = (long) height * newPpu;
			if (physicalWidth > TextureResources.MAX_EDGE || physicalHeight > TextureResources.MAX_EDGE
					|| physicalWidth * physicalHeight > TextureResources.MAX_PIXELS) {
				throw new IllegalArgumentException("Image size exceeds safety limit");
			}
			if (newPpu != oldPpu || width > bitmap.getWidth() / oldPpu || height > bitmap.getHeight() / oldPpu) {
				Bitmap old = bitmap;
				Bitmap replacement = Bitmap.createBitmap((int) physicalWidth, (int) physicalHeight, Bitmap.Config.ARGB_8888);
				int copyWidth = Math.min(oldWidth, width);
				int copyHeight = Math.min(oldHeight, height);
				if (copyWidth > 0 && copyHeight > 0) {
					Canvas c = new Canvas(replacement);
					c.drawBitmap(old,
							new Rect(0, 0, copyWidth * oldPpu, copyHeight * oldPpu),
							new Rect(0, 0, copyWidth * newPpu, copyHeight * newPpu), null);
				}
				bitmap = replacement;
			}
			pixelsPerUnit = newPpu;
			bounds.right = width;
			bounds.bottom = height;
			for (Graphics g : graphicsRefs.toArray(new Graphics[0])) {
				if (g != null) g.resizeImageBounds(width, height);
			}
		}
	}

	public Rect getBounds() {
		return bounds;
	}

	public boolean isBlackWhiteAlpha() {
		return isBlackWhiteAlpha;
	}

	public void setBlackWhiteAlpha(boolean blackWhiteAlpha) {
		isBlackWhiteAlpha = blackWhiteAlpha;
	}
}
