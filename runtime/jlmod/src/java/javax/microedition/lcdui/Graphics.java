/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2020 Nikita Shakarun
 * Copyright 2019-2023 Yury Kharchenko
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

import static javax.microedition.lcdui.game.Sprite.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;

import com.jblend.graphics.j3d.Effect3D;
import com.jblend.graphics.j3d.Figure;
import com.jblend.graphics.j3d.FigureLayout;
import com.jblend.graphics.j3d.Texture;

public class Graphics implements
		com.vodafone.v10.graphics.j3d.Graphics3D,
		com.motorola.graphics.j3d.Graphics3D,
		com.jblend.graphics.j3d.Graphics3D {
	public static final int HCENTER = 1;
	public static final int VCENTER = 2;
	public static final int LEFT = 4;
	public static final int RIGHT = 8;
	public static final int TOP = 16;
	public static final int BOTTOM = 32;
	public static final int BASELINE = 64;

	public static final int SOLID = 0;
	public static final int DOTTED = 1;

	private Canvas canvas;
	private final Image image;
	private Bitmap boundBitmap;
	private int boundPpu;

	private final Paint drawPaint = new Paint();
	private final Paint fillPaint = new Paint();

	private int translateX;
	private int translateY;

	private final Rect clip = new Rect();
	private final Rect rect = new Rect();
	private final RectF rectF = new RectF();
	private final Path path = new Path();

	private final DashPathEffect dashPathEffect = new DashPathEffect(new float[]{5, 5}, 0);
	private int stroke = SOLID;

	private Font font = Font.getDefaultFont();

	Graphics(Image image) {
		this.image = image;
		boundBitmap = image.getRenderBitmap();
		boundPpu = image.getPixelsPerUnit();
		canvas = new Canvas(boundBitmap);
		canvas.scale(boundPpu, boundPpu);
		drawPaint.setStrokeWidth(boundPpu > 1 ? 1f : 0f);
		canvas.clipRect(0, 0, image.getWidth(), image.getHeight());
		clip.set(0, 0, image.getWidth(), image.getHeight());
		drawPaint.setStyle(Paint.Style.STROKE);
		fillPaint.setStyle(Paint.Style.FILL);
		drawPaint.setAntiAlias(false);
		fillPaint.setAntiAlias(false);
	}

	/** Rebind an existing Graphics after Image's physical backing changes. */
	void rebindImage() {
		synchronized (Image.RENDER_LOCK) {
			boundBitmap = image.getRenderBitmap();
			boundPpu = image.getPixelsPerUnit();
			// setMatrix(null) only resets the matrix. On older Android releases setBitmap
			// also retains the previous clip, so an empty/partial clip could survive every
			// reset and blank subsequent frames. A fresh software Canvas has full bounds.
			canvas = new Canvas(boundBitmap);
			canvas.scale(boundPpu, boundPpu);
			drawPaint.setStrokeWidth(boundPpu > 1 ? 1f : 0f);
			canvas.clipRect(0, 0, image.getWidth(), image.getHeight());
			canvas.translate(translateX, translateY);
			canvas.clipRect(clip);
		}
	}

	void resizeImageBounds(int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			clip.set(0, 0, width, height);
			rebindImage();
		}
	}

	public void reset(float cl, float ct, float cr, float cb) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			setColor(0);
			setFont(Font.getDefaultFont());
			setStrokeStyle(SOLID);
			translateX = 0;
			translateY = 0;
			clip.set(Math.round(cl), Math.round(ct), Math.round(cr), Math.round(cb));
			rebindImage();
		}
	}

	public Canvas getCanvas() {
		synchronized (Image.RENDER_LOCK) {
			// Raw Canvas users bypass our migration lock. Keep their target stable at logical pixels.
			image.getBitmap();
			return canvas;
		}
	}

	/** Pins backing and Canvas dimensions for a native renderer that supports physical pixels. */
	public NativeRenderTarget beginNativeRenderTarget() {
		synchronized (Image.RENDER_LOCK) {
			image.pinNativeRenderTarget();
			return new NativeRenderTarget(image, canvas, image.getRenderBitmap(), image.getWidth(),
					image.getHeight(), image.getPixelsPerUnit());
		}
	}

	public static final class NativeRenderTarget implements AutoCloseable {
		public final Canvas canvas;
		public final Bitmap bitmap;
		public final int width, height, pixelsPerUnit;
		private final Image image;
		private boolean closed;

		private NativeRenderTarget(Image image, Canvas canvas, Bitmap bitmap, int width, int height, int pixelsPerUnit) {
			this.image = image;
			this.canvas = canvas;
			this.bitmap = bitmap;
			this.width = width;
			this.height = height;
			this.pixelsPerUnit = pixelsPerUnit;
		}

		@Override public void close() {
			synchronized (Image.RENDER_LOCK) {
				if (!closed) {
					closed = true;
					image.unpinNativeRenderTarget();
				}
			}
		}
	}

	public void fillPolygon(int[] xPoints, int xOffset, int[] yPoints, int yOffset, int nPoints) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (nPoints > 0) {
				Path path = computePath(xPoints, xOffset, yPoints, yOffset, nPoints);
				canvas.drawPath(path, fillPaint);
			}
		}
	}

	public void drawPolygon(int[] xPoints, int xOffset, int[] yPoints, int yOffset, int nPoints) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (nPoints > 0) {
				Path path = computePath(xPoints, xOffset, yPoints, yOffset, nPoints);
				canvas.drawPath(path, drawPaint);
			}
		}
	}

	private Path computePath(int[] xPoints, int xOffset, int[] yPoints, int yOffset, int nPoints) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			path.reset();
			path.moveTo((float) xPoints[xOffset], (float) yPoints[yOffset]);
			for (int i = 1; i < nPoints; i++) {
				path.lineTo((float) xPoints[xOffset + i], (float) yPoints[yOffset + i]);
			}
			path.close();
			return path;
		}
	}

	public void setColor(int color) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			setColorAlpha(color | 0xFF000000);
		}
	}

	public void setColorAlpha(int color) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			drawPaint.setColor(color);
			fillPaint.setColor(color);
		}
	}

	public void setColor(int r, int g, int b) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			drawPaint.setARGB(255, r, g, b);
			fillPaint.setARGB(255, r, g, b);
		}
	}

	public void setGrayScale(int value) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			setColor(value, value, value);
		}
	}

	public int getGrayScale() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			int argb = drawPaint.getColor();
			int r = argb >> 16 & 0xFF;
			int g = argb >> 8 & 0xFF;
			int b = argb & 0xFF;
			return 0x4CB2 * r + 0x9691 * g + 0x1D3E * b >> 16;
		}
	}

	public int getRedComponent() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return (drawPaint.getColor() >> 16) & 0xFF;
		}
	}

	public int getGreenComponent() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return (drawPaint.getColor() >> 8) & 0xFF;
		}
	}

	public int getBlueComponent() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return drawPaint.getColor() & 0xFF;
		}
	}

	public int getColor() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return drawPaint.getColor();
		}
	}

	public int getDisplayColor(int color) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return color;
		}
	}

	public void setStrokeStyle(int stroke) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			this.stroke = stroke;

			if (stroke == DOTTED) {
				drawPaint.setPathEffect(dashPathEffect);
			} else {
				drawPaint.setPathEffect(null);
			}
		}
	}

	public int getStrokeStyle() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return stroke;
		}
	}

	public void setFont(Font font) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			this.font = font == null ? Font.getDefaultFont() : font;
		}
	}

	public Font getFont() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return font;
		}
	}

	public void setClip(int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			clip.set(x, y, x + width, y + height);
			rebindImage();
		}
	}

	public void clipRect(int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			Rect requested = new Rect(x, y, x + width, y + height);
			// Rect.intersect leaves its receiver unchanged on an empty intersection.
			// Persist emptiness too, otherwise rebindImage resurrects the previous clip.
			if (!clip.intersect(requested)) clip.set(0, 0, 0, 0);
			canvas.clipRect(x, y, x + width, y + height);
		}
	}

	public int getClipX() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return clip.left;
		}
	}

	public int getClipY() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return clip.top;
		}
	}

	public int getClipWidth() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return clip.width();
		}
	}

	public int getClipHeight() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return clip.height();
		}
	}

	public void translate(int dx, int dy) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			translateX += dx;
			translateY += dy;

			canvas.translate(dx, dy);
			canvas.getClipBounds(clip);
		}
	}

	public int getTranslateX() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return translateX;
		}
	}

	public int getTranslateY() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			return translateY;
		}
	}

	public void drawLine(int x1, int y1, int x2, int y2) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (x2 >= x1) {
				x2++;
			} else {
				x1++;
			}

			if (y2 >= y1) {
				y2++;
			} else {
				y1++;
			}

			canvas.drawLine(x1, y1, x2, y2, drawPaint);
		}
	}

	public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width < 0 || height < 0) return;
			rectF.set(x, y, x + width, y + height);
			canvas.drawArc(rectF, -startAngle, -arcAngle, false, drawPaint);
		}
	}

	public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width <= 0 || height <= 0) return;
			rectF.set(x, y, x + width, y + height);
			canvas.drawArc(rectF, -startAngle, -arcAngle, true, fillPaint);
		}
	}

	public void drawRect(int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width < 0 || height < 0) return;
			canvas.drawRect(x, y, x + width, y + height, drawPaint);
		}
	}

	public void fillRect(int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width <= 0 || height <= 0) return;
			canvas.drawRect(x, y, x + width, y + height, fillPaint);
		}
	}

	public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width < 0 || height < 0) return;
			rectF.set(x, y, x + width, y + height);
			canvas.drawRoundRect(rectF, arcWidth * 0.5f, arcHeight * 0.5f, drawPaint);
		}
	}

	public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width < 0 || height < 0) return;
			rectF.set(x, y, x + width, y + height);
			canvas.drawRoundRect(rectF, arcWidth * 0.5f, arcHeight * 0.5f, fillPaint);
		}
	}

	public void fillTriangle(int x1, int y1, int x2, int y2, int x3, int y3) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			fillPolygon(new int[]{x1, x2, x3}, 0, new int[]{y1, y2, y3}, 0, 3);
		}
	}

	public void drawChar(char character, int x, int y, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			drawChars(new char[]{character}, 0, 1, x, y, anchor);
		}
	}

	public void drawChars(char[] data, int offset, int length, int x, int y, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			Paint paint = font.paint;
			if ((anchor & Graphics.RIGHT) != 0) {
				paint.setTextAlign(Paint.Align.RIGHT);
			} else if ((anchor & Graphics.HCENTER) != 0) {
				paint.setTextAlign(Paint.Align.CENTER);
			} else {
				paint.setTextAlign(Paint.Align.LEFT);
			}

			float ly;
			if ((anchor & Graphics.BOTTOM) != 0) {
				ly = y - font.descent;
			} else if ((anchor & Graphics.VCENTER) != 0) {
				ly = y - (font.descent + font.ascent) / 2.0f;
			} else if ((anchor & Graphics.BASELINE) != 0) {
				ly = y;
			} else {
				ly = y - font.ascent;
			}

			paint.setColor(fillPaint.getColor());
			canvas.drawText(data, offset, length, x, ly, paint);
		}
	}

	public void drawString(String text, int x, int y, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			Paint paint = font.paint;
			if ((anchor & Graphics.RIGHT) != 0) {
				paint.setTextAlign(Paint.Align.RIGHT);
			} else if ((anchor & Graphics.HCENTER) != 0) {
				paint.setTextAlign(Paint.Align.CENTER);
			} else {
				paint.setTextAlign(Paint.Align.LEFT);
			}

			float ly;
			if ((anchor & Graphics.BOTTOM) != 0) {
				ly = y - font.descent;
			} else if ((anchor & Graphics.VCENTER) != 0) {
				ly = y - (font.descent + font.ascent) / 2.0f;
			} else if ((anchor & Graphics.BASELINE) != 0) {
				ly = y;
			} else {
				ly = y - font.ascent;
			}

			paint.setColor(fillPaint.getColor());
			canvas.drawText(text, x, ly, paint);
		}
	}

	public void drawImage(Image image, int x, int y, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			this.image.ensureRenderScale();
			this.image.noteRenderSource(image);
			float lx;
			if ((anchor & Graphics.RIGHT) != 0) {
				lx = x - image.getWidth();
			} else if ((anchor & Graphics.HCENTER) != 0) {
				lx = x - image.getWidth() / 2.0f;
			} else {
				lx = x;
			}

			float ly;
			if ((anchor & Graphics.BOTTOM) != 0) {
				ly = y - image.getHeight();
			} else if ((anchor & Graphics.VCENTER) != 0) {
				ly = y - image.getHeight() / 2.0f;
			} else {
				ly = y;
			}

			Rect src = image.getPhysicalBounds();
			RectF dst = new RectF(lx, ly, lx + image.getWidth(), ly + image.getHeight());
			Bitmap drawing = image.bitmapForDrawing(src, boundPpu);
			canvas.drawBitmap(drawing, src, dst, null);
		}
	}

	public void drawSubstring(String str, int offset, int len, int x, int y, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			Paint paint = font.paint;
			if ((anchor & Graphics.RIGHT) != 0) {
				paint.setTextAlign(Paint.Align.RIGHT);
			} else if ((anchor & Graphics.HCENTER) != 0) {
				paint.setTextAlign(Paint.Align.CENTER);
			} else {
				paint.setTextAlign(Paint.Align.LEFT);
			}

			float ly;
			if ((anchor & Graphics.BOTTOM) != 0) {
				ly = y - font.descent;
			} else if ((anchor & Graphics.VCENTER) != 0) {
				ly = y - (font.descent + font.ascent) / 2.0f;
			} else if ((anchor & Graphics.BASELINE) != 0) {
				ly = y;
			} else {
				ly = y - font.ascent;
			}

			paint.setColor(fillPaint.getColor());
			canvas.drawText(str, offset, offset + len, x, ly, paint);
		}
	}

	public void drawRegion(Image image, int x_src, int y_src, int width, int height,
						   int transform, int x_dst, int y_dst, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			this.image.ensureRenderScale();
			this.image.noteRenderSource(image);
			if (width <= 0 || height <= 0) return;

			Rect srcR = rect;
			RectF dstR = rectF;
			float dx;
			float dy;
			srcR.set(x_src * image.getPixelsPerUnit(), y_src * image.getPixelsPerUnit(),
					(x_src + width) * image.getPixelsPerUnit(), (y_src + height) * image.getPixelsPerUnit());

			Bitmap drawing = image.bitmapForDrawing(srcR, boundPpu);
			Matrix matrix = new Matrix();
			switch (transform) {
				case TRANS_NONE: {
					if ((anchor & Graphics.RIGHT) != 0) {
						dx = x_dst - width;
					} else if ((anchor & Graphics.HCENTER) != 0) {
						dx = x_dst - width / 2.0f;
					} else {
						dx = x_dst;
					}
					if ((anchor & Graphics.BOTTOM) != 0) {
						dy = y_dst - height;
					} else if ((anchor & Graphics.VCENTER) != 0) {
						dy = y_dst - height / 2.0f;
					} else {
						dy = y_dst;
					}

					dstR.set(dx, dy, dx + width, dy + height);
					canvas.drawBitmap(drawing, srcR, dstR, null);
					return;
				}
				case TRANS_ROT90:
					matrix.preRotate(90);
					break;
				case TRANS_ROT180:
					matrix.preRotate(180);
					break;
				case TRANS_ROT270:
					matrix.preRotate(270);
					break;
				case TRANS_MIRROR:
					matrix.preScale(-1, 1);
					break;
				case TRANS_MIRROR_ROT90:
					matrix.preRotate(90);
					matrix.preScale(-1, 1);
					break;
				case TRANS_MIRROR_ROT180:
					matrix.preRotate(180);
					matrix.preScale(-1, 1);
					break;
				case TRANS_MIRROR_ROT270:
					matrix.preRotate(270);
					matrix.preScale(-1, 1);
					break;
				default:
					throw new IllegalArgumentException("Illegal transform=" + transform);
			}

			dstR.set(0, 0, width, height);
			matrix.mapRect(dstR);

			if ((anchor & Graphics.RIGHT) != 0) {
				dx = x_dst - dstR.width();
			} else if ((anchor & Graphics.HCENTER) != 0) {
				dx = x_dst - dstR.width() / 2.0f;
			} else {
				dx = x_dst;
			}
			if ((anchor & Graphics.BOTTOM) != 0) {
				dy = y_dst - dstR.height();
			} else if ((anchor & Graphics.VCENTER) != 0) {
				dy = y_dst - dstR.height() / 2.0f;
			} else {
				dy = y_dst;
			}

			matrix.postTranslate(Math.round(dx - dstR.left), Math.round(dy - dstR.top));
			dstR.set(0, 0, width, height);

			canvas.save();
			canvas.concat(matrix);
			try {
				canvas.drawBitmap(drawing, srcR, dstR, null);
			} finally {
				canvas.restore();
			}
		}
	}

	public void drawRGB(int[] rgbData, int offset, int scanlength, int x, int y, int width, int height, boolean processAlpha) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (rgbData == null) {
				throw new NullPointerException();
			}
			if (width == 0 || height == 0) {
				return;
			}
			if (offset < 0 || offset > rgbData.length) {
				throw new ArrayIndexOutOfBoundsException();
			}
			if (width < 0 || height < 0) {
				// TODO: 21.03.2021 This situation has not been verified and the correctness of such arguments is unknown.
				Log.w(getClass().getSimpleName(), "drawRGB: width=" + width + ", height=" + height);
			}
			if (scanlength > 0) {
				if (offset + scanlength * (height - 1) + width > rgbData.length) {
					throw new ArrayIndexOutOfBoundsException();
				}
			} else {
				if (offset + width > rgbData.length || offset + scanlength * (height - 1) < 0) {
					throw new ArrayIndexOutOfBoundsException();
				}
			}

			// copy pixels to a new array and apply processAlpha flag here,
			// to avoid Android restrictions
			int[] pixels = new int[height * width];
			int alphaCorrection = processAlpha ? Color.TRANSPARENT : Color.BLACK;
			for (int i = 0; i < height; i++) {
				int s = offset + i * scanlength;
				int d = i * width;
				for (int j = 0; j < width; j++) {
					int pixel = rgbData[s++];
					pixels[d + j] = alphaCorrection | pixel;
				}
			}
			// Use deprecated method due to performance issues
			canvas.drawBitmap(pixels, 0, width, x, y, width, height, true, null);
		}
	}

	public void copyArea(int x_src, int y_src, int width, int height,
						 int x_dest, int y_dest, int anchor) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (width <= 0 || height <= 0) return;
			final int ppu = image.getPixelsPerUnit();
			final int physicalWidth = width * ppu;
			final int physicalHeight = height * ppu;
			final Bitmap backing = image.getRenderBitmap();
			// Both source and destination coordinates use the translated MIDP origin.
			// Canvas applies translation to the destination, but bitmap cropping is physical.
			final Bitmap snapshot = Bitmap.createBitmap(backing,
					(x_src + translateX) * ppu, (y_src + translateY) * ppu,
					physicalWidth, physicalHeight);
			float dx;
			if ((anchor & Graphics.RIGHT) != 0) {
				dx = x_dest - width;
			} else if ((anchor & Graphics.HCENTER) != 0) {
				dx = x_dest - width / 2.0f;
			} else {
				dx = x_dest;
			}
			float dy;
			if ((anchor & Graphics.BOTTOM) != 0) {
				dy = y_dest - height;
			} else if ((anchor & Graphics.VCENTER) != 0) {
				dy = y_dest - height / 2.0f;
			} else {
				dy = y_dest;
			}
			canvas.drawBitmap(snapshot, new Rect(0, 0, physicalWidth, physicalHeight),
					new RectF(dx, dy, dx + width, dy + height), null);
			if (snapshot != backing) snapshot.recycle();
		}
	}

	public void getPixels(int[] pixels, int offset, int stride,
						  int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			int w = Math.min(width, image.getWidth() - x);
			int h = Math.min(height, image.getHeight() - y);
			image.getRGB(pixels, offset, stride, x, y, w, h);
		}
	}

	public Bitmap getBitmap() {
		synchronized (Image.RENDER_LOCK) {
			return image.getBitmap();
		}
	}

	public String getRenderScaleFallbackReason() {
		synchronized (Image.RENDER_LOCK) {
			return image.getRenderScaleFallbackReason();
		}
	}

	void flush(Image source, int x, int y, int width, int height) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			if (source == null || width <= 0 || height <= 0) return;
			image.noteRenderSource(source);
			int ppu = source.getPixelsPerUnit();
			Rect src = new Rect(x * ppu, y * ppu, (x + width) * ppu, (y + height) * ppu);
			RectF dst = new RectF(x, y, x + width, y + height);
			canvas.drawBitmap(source.getRenderBitmap(), src, dst, null);
		}
	}

	@Override
	public synchronized void drawFigure(com.vodafone.v10.graphics.j3d.Figure figure,
										int x, int y,
										com.vodafone.v10.graphics.j3d.FigureLayout layout,
										com.vodafone.v10.graphics.j3d.Effect3D effect) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.vodafone.v10.graphics.j3d.RenderProxy.drawFigure(this, figure, x, y, layout, effect);
		}
	}

	@Override
	public synchronized void drawFigure(com.motorola.graphics.j3d.Figure figure,
										int x, int y,
										com.motorola.graphics.j3d.FigureLayout layout,
										com.motorola.graphics.j3d.Effect3D effect) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.motorola.graphics.j3d.RenderProxy.drawFigure(this, figure, x, y, layout, effect);
		}
	}

	@Override
	public void drawCommandList(Texture[] textures, int x, int y, FigureLayout layout, Effect3D effect, int[] commandlist) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.drawCommandList(this, textures, x, y, layout, effect, commandlist);
		}
	}

	@Override
	public void drawCommandList(Texture texture, int x, int y, FigureLayout layout, Effect3D effect, int[] commandlist) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.drawCommandList(this, texture, x, y, layout, effect, commandlist);
		}
	}

	@Override
	public void drawFigure(com.jblend.graphics.j3d.Figure figure,
										int x, int y,
										com.jblend.graphics.j3d.FigureLayout layout,
										com.jblend.graphics.j3d.Effect3D effect) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.drawFigure(this, figure, x, y, layout, effect);
		}
	}

	@Override
	public void flush() {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.flush(this);
		}
	}

	@Override
	public void renderFigure(Figure figure, int x, int y, FigureLayout layout, Effect3D effect) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.renderFigure(this, figure, x, y, layout, effect);
		}
	}

	@Override
	public void renderPrimitives(Texture texture, int x, int y, FigureLayout layout, Effect3D effect, int command, int numPrimitives, int[] vertexCoords, int[] normals, int[] textureCoords, int[] colors) {
		synchronized (Image.RENDER_LOCK) {
			image.ensureRenderScale();
			com.jblend.graphics.j3d.RenderProxy.renderPrimitives(this, texture, x, y, layout, effect, command, numPrimitives, vertexCoords, normals, textureCoords, colors);
		}
	}
}
