package com.nokia.ultra;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * LCD content conversion plus static optical glass. All methods run on the LCD's UI draw thread.
 * Integration in the parent's dispatchDraw:
 * <pre>
 * int checkpoint = renderer.beginContent(canvas, getWidth(), getHeight());
 * try { super.dispatchDraw(canvas); }
 * finally { renderer.endContent(canvas, checkpoint); }
 * renderer.draw(canvas, getWidth(), getHeight());
 * </pre>
 * The content layer actually transforms RGB pixels, including ordinary child views and the
 * WebView/TextureView content composited into this Canvas. It works with hardware Canvas; do not
 * force a software layer or change View.layerType. ORIGINAL/disabled/zero-strength create no layer.
 * A separate SurfaceView surface is NOT part of the parent's Canvas: its Canvas/GL final pass must
 * consume filter.contentColorMatrix() separately. Apply the matrix exactly once per content path.
 * Hardware-composed/protected video overlays may also bypass this Canvas and need device checks.
 *
 * No screen readback, full-screen Java bitmap, timer, input view or per-frame Java allocation.
 * Non-original content styles require a bounded Canvas saveLayer (GPU intermediate composition).
 * Textures/gradients/ColorFilter are cached until configuration/size changes. Maximum surface work
 * is twelve rectangle draws with tiny tiles (largest 32x32); frost is texture, not a scene blur.
 */
public final class LcdScreenFilterRenderer {
  public static final int NO_CONTENT_LAYER = -1;
  private LcdScreenFilter filter = LcdScreenFilter.defaults();
  private Paint solidPaint, gridPaint, scanlinePaint, vignettePaint, glarePaint, frostPaint, noisePaint;
  private Paint glassTopPaint, glassBottomPaint, glassLeftPaint, glassRightPaint, contentPaint;
  private Bitmap gridTile, scanlineTile, frostTile, noiseTile;
  private ColorMatrixColorFilter contentColorFilter;
  private LcdScreenFilter cachedFilter, cachedContentFilter;
  private int cachedWidth, cachedHeight, backlightColor, warmthColor;
  private float glassEdge;

  public LcdScreenFilter getFilter() { return filter; }

  /** null resets to disabled. An equal immutable configuration keeps all cached resources. */
  public void setFilter(LcdScreenFilter filter) {
    LcdScreenFilter next = filter == null ? LcdScreenFilter.defaults() : filter;
    if (this.filter.equals(next)) return;
    this.filter = next;
    invalidateCache();
  }

  /**
   * Opens a color-converting content layer. Caller must pair with endContent in a finally block.
   * This method never creates a layer for disabled, zero-strength or original-color configurations.
   */
  public int beginContent(Canvas canvas, int width, int height) {
    if (canvas == null || width <= 0 || height <= 0 || !filter.hasContentTransform())
      return NO_CONTENT_LAYER;
    ensureContentPaint();
    return canvas.saveLayer(0, 0, width, height, contentPaint);
  }

  public void endContent(Canvas canvas, int checkpoint) {
    if (canvas != null && checkpoint != NO_CONTENT_LAYER) canvas.restoreToCount(checkpoint);
  }

  /** Cached immutable ColorFilter for an independent Canvas/Paint pipeline; null means identity. */
  public ColorFilter getContentColorFilter() {
    if (!filter.hasContentTransform()) return null;
    ensureContentPaint();
    return contentColorFilter;
  }

  private void ensureContentPaint() {
    if (cachedContentFilter == filter) return;
    if (contentPaint == null) contentPaint = new Paint();
    contentColorFilter = new ColorMatrixColorFilter(filter.contentColorMatrix());
    contentPaint.setColorFilter(contentColorFilter);
    cachedContentFilter = filter;
  }

  /** Draw only the material after the converted content has been restored. */
  public void draw(Canvas canvas, int width, int height) {
    LcdScreenFilter current = filter;
    if (canvas == null || width <= 0 || height <= 0 || !current.isOverlayVisible()) return;
    ensureCache(current, width, height);
    int save = canvas.save();
    try {
      canvas.clipRect(0, 0, width, height);
      if (current.alpha(LcdScreenFilter.Control.BACKLIGHT) != 0) {
        solidPaint.setColor(backlightColor);
        canvas.drawRect(0, 0, width, height, solidPaint);
      }
      if (current.alpha(LcdScreenFilter.Control.WARMTH) != 0) {
        solidPaint.setColor(warmthColor);
        canvas.drawRect(0, 0, width, height, solidPaint);
      }
      if (gridTile != null) canvas.drawRect(0, 0, width, height, gridPaint);
      if (scanlineTile != null) canvas.drawRect(0, 0, width, height, scanlinePaint);
      if (frostTile != null) canvas.drawRect(0, 0, width, height, frostPaint);
      if (noiseTile != null) canvas.drawRect(0, 0, width, height, noisePaint);
      if (current.alpha(LcdScreenFilter.Control.VIGNETTE) != 0)
        canvas.drawRect(0, 0, width, height, vignettePaint);
      if (current.alpha(LcdScreenFilter.Control.GLARE) != 0)
        canvas.drawRect(0, 0, width, height, glarePaint);
      if (current.alpha(LcdScreenFilter.Control.GLASS_THICKNESS) != 0) {
        canvas.drawRect(0, 0, width, glassEdge, glassTopPaint);
        canvas.drawRect(0, height - glassEdge, width, height, glassBottomPaint);
        canvas.drawRect(0, 0, glassEdge, height, glassLeftPaint);
        canvas.drawRect(width - glassEdge, 0, width, height, glassRightPaint);
      }
    } finally {
      canvas.restoreToCount(save);
    }
  }

  private void ensureCache(LcdScreenFilter current, int width, int height) {
    if (cachedFilter == current && cachedWidth == width && cachedHeight == height) return;
    if (solidPaint == null) {
      solidPaint = new Paint();
      gridPaint = new Paint();
      scanlinePaint = new Paint();
      frostPaint = new Paint();
      noisePaint = new Paint();
      vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      glarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      glassTopPaint = new Paint(); glassBottomPaint = new Paint();
      glassLeftPaint = new Paint(); glassRightPaint = new Paint();
    }
    if (cachedFilter != current) {
      clearTiles();
      int period = current.texturePeriod();
      if (current.alpha(LcdScreenFilter.Control.PIXEL_GRID) != 0) {
        int[] pixels = new int[period * period];
        for (int y = 0; y < period; y++)
          for (int x = 0; x < period; x++) pixels[y * period + x] = current.gridArgb(x, y);
        gridTile = tile(pixels, period, period, gridPaint);
      }
      int alpha = current.alpha(LcdScreenFilter.Control.SCANLINES);
      if (alpha != 0) {
        int[] pixels = new int[period];
        pixels[period - 1] = (alpha << 24) | current.opticalRgb(0);
        scanlineTile = tile(pixels, 1, period, scanlinePaint);
      }
      if (current.alpha(LcdScreenFilter.Control.FROST) != 0) {
        int size = current.frostPeriod();
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++)
          for (int x = 0; x < size; x++) pixels[y * size + x] = current.frostArgb(x, y);
        frostTile = tile(pixels, size, size, frostPaint);
      }
      if (current.alpha(LcdScreenFilter.Control.NOISE) != 0) {
        int size = current.noisePeriod();
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++)
          for (int x = 0; x < size; x++) pixels[y * size + x] = current.noiseArgb(x, y);
        noiseTile = tile(pixels, size, size, noisePaint);
      }
      backlightColor = (current.alpha(LcdScreenFilter.Control.BACKLIGHT) << 24)
          | current.opticalRgb(0xfff9e8);
      int tint = current.warmth < 0 ? 0x7aa9ff
          : ((255 - current.warmth * 65 / 100) << 16)
              | ((209 - current.warmth * 10 / 100) << 8) | (139 - current.warmth * 35 / 100);
      warmthColor = (current.alpha(LcdScreenFilter.Control.WARMTH) << 24) | current.opticalRgb(tint);
    }
    int dark = current.opticalRgb(0), light = current.opticalRgb(0xffffff);
    int vignetteAlpha = current.alpha(LcdScreenFilter.Control.VIGNETTE);
    if (vignetteAlpha != 0) {
      float radius = (float) Math.hypot(width, height) * .5f;
      vignettePaint.setShader(new RadialGradient(width * .5f, height * .5f, radius,
          new int[] {Color.TRANSPARENT, Color.TRANSPARENT, (vignetteAlpha << 24) | dark},
          new float[] {0f, .52f, 1f}, Shader.TileMode.CLAMP));
    } else vignettePaint.setShader(null);
    int glareAlpha = current.alpha(LcdScreenFilter.Control.GLARE);
    if (glareAlpha != 0) {
      glarePaint.setShader(new LinearGradient(0, 0, width * .8f, height,
          new int[] {(glareAlpha << 24) | light, ((glareAlpha / 3) << 24) | light,
              Color.TRANSPARENT, Color.TRANSPARENT},
          new float[] {0f, .26f, .52f, 1f}, Shader.TileMode.CLAMP));
    } else glarePaint.setShader(null);
    int glassAlpha = current.alpha(LcdScreenFilter.Control.GLASS_THICKNESS);
    if (glassAlpha != 0) {
      glassEdge = Math.min(current.glassEdgePixels(), Math.min(width, height) * .25f);
      int highlight = (glassAlpha << 24) | light, shadow = (glassAlpha << 24) | dark;
      // Bright upper/left lip, recessed lower/right edge: thickness, not a fullscreen tint.
      glassTopPaint.setShader(new LinearGradient(0, 0, 0, glassEdge,
          highlight, Color.TRANSPARENT, Shader.TileMode.CLAMP));
      glassLeftPaint.setShader(new LinearGradient(0, 0, glassEdge, 0,
          highlight, Color.TRANSPARENT, Shader.TileMode.CLAMP));
      glassBottomPaint.setShader(new LinearGradient(0, height - glassEdge, 0, height,
          Color.TRANSPARENT, shadow, Shader.TileMode.CLAMP));
      glassRightPaint.setShader(new LinearGradient(width - glassEdge, 0, width, 0,
          Color.TRANSPARENT, shadow, Shader.TileMode.CLAMP));
    } else clearGlassShaders();
    cachedFilter = current;
    cachedWidth = width;
    cachedHeight = height;
  }

  private static Bitmap tile(int[] pixels, int width, int height, Paint paint) {
    Bitmap bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    bitmap.setDensity(Bitmap.DENSITY_NONE);
    paint.setShader(new BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
    return bitmap;
  }

  /** Optional detach hook. Do not recycle bitmaps still referenced by hardware display lists. */
  public void clearCache() { invalidateCache(); }

  private void invalidateCache() {
    cachedFilter = cachedContentFilter = null;
    contentColorFilter = null;
    if (contentPaint != null) contentPaint.setColorFilter(null);
    cachedWidth = cachedHeight = 0;
    clearTiles();
    if (vignettePaint != null) vignettePaint.setShader(null);
    if (glarePaint != null) glarePaint.setShader(null);
    clearGlassShaders();
  }

  private void clearGlassShaders() {
    if (glassTopPaint == null) return;
    glassTopPaint.setShader(null); glassBottomPaint.setShader(null);
    glassLeftPaint.setShader(null); glassRightPaint.setShader(null);
  }

  private void clearTiles() {
    if (gridPaint != null) gridPaint.setShader(null);
    if (scanlinePaint != null) scanlinePaint.setShader(null);
    if (frostPaint != null) frostPaint.setShader(null);
    if (noisePaint != null) noisePaint.setShader(null);
    gridTile = scanlineTile = frostTile = noiseTile = null;
  }
}
