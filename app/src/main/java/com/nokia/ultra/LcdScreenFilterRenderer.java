package com.nokia.ultra;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Static source-over screen material, drawn by the LCD parent's dispatchDraw after its children.
 * It never reads underlying pixels or changes a SurfaceView/TextureView's own render pipeline.
 * All sizes are logical LCD pixels: no density-derived scaling, hardware layer, animation or readback.
 * Call on the same UI thread as dispatchDraw. A steady frame uses at most six rectangle draws.
 */
public final class LcdScreenFilterRenderer {
  private LcdScreenFilter filter = LcdScreenFilter.defaults();
  // Lazily allocated: constructing/disabling the renderer does not allocate drawing resources.
  private Paint solidPaint, gridPaint, scanlinePaint, vignettePaint, glarePaint;
  private Bitmap gridTile, scanlineTile;
  private LcdScreenFilter cachedFilter;
  private int cachedWidth, cachedHeight;

  public LcdScreenFilter getFilter() { return filter; }

  /** null resets to disabled. Do not retain mutable Android paint objects outside this renderer. */
  public void setFilter(LcdScreenFilter filter) {
    LcdScreenFilter next = filter == null ? LcdScreenFilter.defaults() : filter;
    if (this.filter.equals(next)) return;
    this.filter = next;
    // Defer all allocations until an actually visible draw; release obsolete tile references now.
    invalidateCache();
  }

  public void draw(Canvas canvas, int width, int height) {
    LcdScreenFilter current = filter;
    if (canvas == null || width <= 0 || height <= 0 || !current.isVisible()) return;
    ensureCache(current, width, height);
    int save = canvas.save();
    try {
      canvas.clipRect(0, 0, width, height);
      int alpha = current.alpha(LcdScreenFilter.Control.BACKLIGHT);
      if (alpha != 0) {
        solidPaint.setColor((alpha << 24) | 0x00fff9e8);
        canvas.drawRect(0, 0, width, height, solidPaint);
      }
      alpha = current.alpha(LcdScreenFilter.Control.WARMTH);
      if (alpha != 0) {
        // A stronger warm coating gradually approaches STN-like olive. The color depends
        // only on controls, not preset metadata, so editing a preset causes no color jump.
        int tint = current.warmth < 0 ? 0x007aa9ff
            : ((255 - current.warmth * 65 / 100) << 16)
                | ((209 - current.warmth * 10 / 100) << 8) | (139 - current.warmth * 35 / 100);
        solidPaint.setColor((alpha << 24) | tint);
        canvas.drawRect(0, 0, width, height, solidPaint);
      }
      if (gridTile != null) canvas.drawRect(0, 0, width, height, gridPaint);
      if (scanlineTile != null) canvas.drawRect(0, 0, width, height, scanlinePaint);
      if (current.alpha(LcdScreenFilter.Control.VIGNETTE) != 0)
        canvas.drawRect(0, 0, width, height, vignettePaint);
      if (current.alpha(LcdScreenFilter.Control.GLARE) != 0)
        canvas.drawRect(0, 0, width, height, glarePaint);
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
      vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      glarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    }
    // A pure size/rotation change does not recreate periodic tiles.
    if (cachedFilter != current) {
      clearTiles();
      int period = current.texturePeriod();
      int alpha = current.alpha(LcdScreenFilter.Control.PIXEL_GRID);
      if (alpha != 0) {
        // At most 12x12 ARGB pixels; no fullscreen bitmap or device-density expansion.
        int[] pixels = new int[period * period];
        for (int y = 0; y < period; y++) {
          for (int x = 0; x < period; x++) pixels[y * period + x] = current.gridArgb(x, y);
        }
        gridTile = Bitmap.createBitmap(pixels, period, period, Bitmap.Config.ARGB_8888);
        gridTile.setDensity(Bitmap.DENSITY_NONE);
        gridPaint.setShader(new BitmapShader(gridTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
      }
      alpha = current.alpha(LcdScreenFilter.Control.SCANLINES);
      if (alpha != 0) {
        int[] pixels = new int[period];
        pixels[period - 1] = alpha << 24;
        scanlineTile = Bitmap.createBitmap(pixels, 1, period, Bitmap.Config.ARGB_8888);
        scanlineTile.setDensity(Bitmap.DENSITY_NONE);
        scanlinePaint.setShader(new BitmapShader(scanlineTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
      }
    }
    int vignetteAlpha = current.alpha(LcdScreenFilter.Control.VIGNETTE);
    if (vignetteAlpha != 0) {
      // Radius is normalized to the LCD rectangle: changing orientation invalidates this shader.
      // An oval is unnecessary here; a gentle corner falloff avoids expensive offscreen layers.
      float radius = (float) Math.hypot(width, height) * .5f;
      vignettePaint.setShader(new RadialGradient(width * .5f, height * .5f, radius,
          new int[] {Color.TRANSPARENT, Color.TRANSPARENT, vignetteAlpha << 24},
          new float[] {0f, .52f, 1f}, Shader.TileMode.CLAMP));
    } else vignettePaint.setShader(null);
    int glareAlpha = current.alpha(LcdScreenFilter.Control.GLARE);
    if (glareAlpha != 0) {
      glarePaint.setShader(new LinearGradient(0, 0, width * .8f, height,
          new int[] {(glareAlpha << 24) | 0x00ffffff,
              ((glareAlpha / 3) << 24) | 0x00ffffff, Color.TRANSPARENT, Color.TRANSPARENT},
          new float[] {0f, .26f, .52f, 1f}, Shader.TileMode.CLAMP));
    } else glarePaint.setShader(null);
    cachedFilter = current;
    cachedWidth = width;
    cachedHeight = height;
  }

  /** Clear caches on detach if desired; no bitmap recycling races with hardware display lists. */
  public void clearCache() { invalidateCache(); }

  private void invalidateCache() {
    cachedFilter = null;
    cachedWidth = cachedHeight = 0;
    clearTiles();
    if (vignettePaint != null) vignettePaint.setShader(null);
    if (glarePaint != null) glarePaint.setShader(null);
  }

  private void clearTiles() {
    if (gridPaint != null) gridPaint.setShader(null);
    if (scanlinePaint != null) scanlinePaint.setShader(null);
    gridTile = scanlineTile = null;
  }
}
