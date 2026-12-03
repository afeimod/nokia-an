package com.nokia.ultra;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Camera preview and shutter remain children of the LCD. No camera activity is launched. */
@SuppressWarnings("deprecation")
final class CameraPanel extends FrameLayout implements TextureView.SurfaceTextureListener {
  interface Listener {
    void saved(File file);

    void error(String message);
  }

  private final TextureView preview;
  private final Listener listener;
  private Camera camera;
  private int cameraId;
  private boolean taking;
  private final File directory;

  CameraPanel(Activity context, File dir, Listener l) {
    super(context);
    directory = dir;
    listener = l;
    setBackgroundColor(Color.BLACK);
    preview = new TextureView(context);
    addView(preview, new LayoutParams(-1, -1));
    preview.setSurfaceTextureListener(this);
    setContentDescription("内屏相机取景器");
  }

  public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
    open(texture);
  }

  public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
    transform();
  }

  public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
    close();
    return true;
  }

  public void onSurfaceTextureUpdated(SurfaceTexture s) {}

  private int previewRotation = 90;

  private void open(SurfaceTexture texture) {
    try {
      camera = Camera.open(cameraId);
      Camera.CameraInfo info = new Camera.CameraInfo();
      Camera.getCameraInfo(cameraId, info);
      previewRotation =
          info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
              ? (360 - info.orientation) % 360
              : info.orientation;
      Camera.Parameters params = camera.getParameters();
      Camera.Size best = null;
      for (Camera.Size s : params.getSupportedPreviewSizes())
        if (s.width <= 1280
            && (best == null
                || Math.abs(s.width / (float) s.height - 4f / 3)
                    < Math.abs(best.width / (float) best.height - 4f / 3)
                || Math.abs(s.width / (float) s.height - best.width / (float) best.height) < .01f
                    && s.width > best.width)) best = s;
      if (best == null)
        best = params.getSupportedPreviewSizes().get(params.getSupportedPreviewSizes().size() - 1);
      params.setPreviewSize(best.width, best.height);
      List<String> focus = params.getSupportedFocusModes();
      if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
        params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
      params.setRotation(info.orientation);
      camera.setParameters(params);
      camera.setDisplayOrientation(previewRotation);
      camera.setPreviewTexture(texture);
      camera.startPreview();
      transform();
    } catch (Exception e) {
      close();
      listener.error("无法打开相机：" + e.getMessage());
    }
  }

  private void transform() {
    if (camera == null) return;
    Camera.Size s = camera.getParameters().getPreviewSize();
    float vw = preview.getWidth(), vh = preview.getHeight();
    if (vw <= 0 || vh <= 0) return;
    float physicalRatio =
        previewRotation % 180 == 0 ? s.width / (float) s.height : s.height / (float) s.width;
    float ratio = physicalRatio / ((612f / 352f) / (808f / 416f));
    float width = Math.min(vw, vh * ratio), height = width / ratio;
    Matrix m = new Matrix();
    m.setScale(width / vw, height / vh, vw / 2, vh / 2);
    preview.setTransform(m);
  }

  void switchLens() {
    if (Camera.getNumberOfCameras() < 2) {
      listener.error("设备只有一个摄像头。");
      return;
    }
    close();
    cameraId = (cameraId + 1) % Camera.getNumberOfCameras();
    if (preview.isAvailable()) open(preview.getSurfaceTexture());
  }

  void capture() {
    if (camera == null || taking) return;
    taking = true;
    try {
      camera.takePicture(
          null,
          null,
          (data, c) -> {
            File file = new File(directory, "IMG_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream out = new FileOutputStream(file)) {
              out.write(data);
              listener.saved(file);
            } catch (IOException e) {
              listener.error("照片保存失败：" + e.getMessage());
            }
            taking = false;
            try {
              c.startPreview();
            } catch (Exception ignored) {
            }
          });
    } catch (Exception e) {
      taking = false;
      listener.error("拍摄失败：" + e.getMessage());
    }
  }

  void resume() {
    if (camera == null && preview.isAvailable()) open(preview.getSurfaceTexture());
  }

  void close() {
    if (camera != null) {
      try {
        camera.stopPreview();
      } catch (Exception ignored) {
      }
      camera.release();
      camera = null;
    }
    taking = false;
  }
}
