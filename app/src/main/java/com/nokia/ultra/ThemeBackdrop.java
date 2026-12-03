package com.nokia.ultra;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.File;
import java.util.concurrent.Executor;

/** A silent LCD-only image/video backdrop, independent of application media and guest surfaces. */
final class ThemeBackdrop extends FrameLayout {
  interface Listener {
    void onError(String message);
  }

  private final File source;
  private final boolean video, fit;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());
  private TextureView texture;
  private ImageView image;
  private MediaPlayer player;
  private Surface surface;
  private boolean destroyed, active, prepared, failed;
  private int position, videoWidth, videoHeight;

  ThemeBackdrop(
      Context context,
      File source,
      boolean video,
      boolean fit,
      int dim,
      Executor worker,
      Listener listener) {
    super(context);
    this.source = source;
    this.video = video;
    this.fit = fit;
    this.listener = listener;
    setClipChildren(true);
    setClickable(false);
    setFocusable(false);
    setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    if (video) {
      texture = new TextureView(context);
      addView(texture, new LayoutParams(-1, -1));
      texture.setSurfaceTextureListener(
          new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture value, int width, int height) {
              surface = new Surface(value);
              if (active) prepareVideo();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture value, int width, int height) {
              transformVideo();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture value) {
              releaseVideo();
              if (surface != null) surface.release();
              surface = null;
              return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture value) {}
          });
    } else {
      image = new ImageView(context);
      image.setScaleType(fit ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
      addView(image, new LayoutParams(-1, -1));
      worker.execute(
          () -> {
            Bitmap loaded = null;
            String error = null;
            try {
              BitmapFactory.Options options = new BitmapFactory.Options();
              options.inJustDecodeBounds = true;
              BitmapFactory.decodeFile(source.getAbsolutePath(), options);
              if (options.outWidth <= 0 || options.outHeight <= 0)
                throw new IllegalArgumentException("图片无法解码");
              options.inSampleSize = 1;
              while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1536)
                options.inSampleSize *= 2;
              options.inJustDecodeBounds = false;
              loaded = BitmapFactory.decodeFile(source.getAbsolutePath(), options);
              if (loaded == null) throw new IllegalArgumentException("图片格式不受支持");
            } catch (RuntimeException | OutOfMemoryError failure) {
              error = "背景图片无法读取，请选择较小的 JPEG / PNG / WebP 图片。";
            }
            Bitmap bitmap = loaded;
            String message = error;
            main.post(
                () -> {
                  if (destroyed) {
                    if (bitmap != null) bitmap.recycle();
                  } else if (bitmap != null) image.setImageBitmap(bitmap);
                  else listener.onError(message);
                });
          });
    }
    View shade = new View(context);
    shade.setBackgroundColor(Color.argb(Math.max(0, Math.min(80, dim)) * 255 / 100, 0, 0, 0));
    addView(shade, new LayoutParams(-1, -1));
  }

  void resume() {
    if (destroyed || failed) return;
    active = true;
    if (!video || surface == null) return;
    if (player == null) prepareVideo();
    else if (prepared) {
      try {
        player.start();
      } catch (RuntimeException failure) {
        failVideo();
      }
    }
  }

  void pause() {
    active = false;
    // Free the video decoder before a camera, guest runtime or media page claims resources.
    releaseVideo();
  }

  private void prepareVideo() {
    if (destroyed || !active || surface == null || player != null) return;
    MediaPlayer next = new MediaPlayer();
    player = next;
    prepared = false;
    try {
      next.setDataSource(source.getAbsolutePath());
      next.setSurface(surface);
      next.setVolume(0, 0);
      next.setLooping(true);
      next.setOnVideoSizeChangedListener(
          (current, width, height) -> {
            if (destroyed || current != player) return;
            videoWidth = width;
            videoHeight = height;
            transformVideo();
          });
      next.setOnPreparedListener(
          current -> {
            if (destroyed || current != player) return;
            prepared = true;
            if (position > 0) current.seekTo(position);
            if (active) current.start();
          });
      next.setOnErrorListener(
          (current, what, extra) -> {
            if (!destroyed && current == player) failVideo();
            return true;
          });
      next.prepareAsync();
    } catch (Exception failure) {
      failVideo();
    }
  }

  private void transformVideo() {
    if (texture == null || videoWidth <= 0 || videoHeight <= 0) return;
    int width = texture.getWidth(), height = texture.getHeight();
    if (width <= 0 || height <= 0) return;
    float scale =
        fit
            ? Math.min(width / (float) videoWidth, height / (float) videoHeight)
            : Math.max(width / (float) videoWidth, height / (float) videoHeight);
    Matrix matrix = new Matrix();
    matrix.setScale(
        videoWidth * scale / width, videoHeight * scale / height, width / 2f, height / 2f);
    texture.setTransform(matrix);
  }

  private void failVideo() {
    failed = true;
    releaseVideo();
    listener.onError("背景视频无法播放，请改选本机支持的 MP4 / H.264 视频，或恢复默认背景。");
  }

  private void releaseVideo() {
    MediaPlayer old = player;
    player = null;
    if (old == null) return;
    if (prepared) {
      try {
        position = old.getCurrentPosition();
      } catch (RuntimeException ignored) {
      }
    }
    prepared = false;
    old.setOnPreparedListener(null);
    old.setOnErrorListener(null);
    old.setOnVideoSizeChangedListener(null);
    old.release();
  }

  void destroy() {
    if (destroyed) return;
    destroyed = true;
    active = false;
    main.removeCallbacksAndMessages(null);
    releaseVideo();
    if (surface != null) surface.release();
    surface = null;
    if (image != null) image.setImageDrawable(null);
  }
}
