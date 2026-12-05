package com.nokia.ultra;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.WorkerThread;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** A real camera and S60-style controls contained entirely inside the LCD. */
@SuppressWarnings("deprecation")
final class CameraPanel extends FrameLayout implements TextureView.SurfaceTextureListener {
  interface Listener {
    void saved(File file);

    void error(String message);
  }

  private static final int INK = 0xffecf4ff;
  private static final int BLUE = 0xff173b65;
  private final Activity activity;
  private final File directory;
  private final Listener listener;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final TextureView preview;
  private final FrameLayout finder;
  private final GridView grid;
  private final TextView modeLabel, lensButton, status, countdown;
  private final List<Integer> lenses = new ArrayList<>();
  private volatile Session session;
  private volatile int viewWidth = 1, viewHeight = 1, lcdRotation;
  private volatile int sizeMultiplier = 1, jpegQuality = 90;
  private volatile String selectedFlash = Camera.Parameters.FLASH_MODE_AUTO;
  private volatile String selectedWhiteBalance = Camera.Parameters.WHITE_BALANCE_AUTO;
  private Capabilities capabilities = Capabilities.EMPTY;
  private boolean active = true, taking, gridEnabled, reopenWhenReleased;
  private volatile boolean saving;
  private int lensIndex,
      timerSeconds,
      countdownSeconds,
      timerGeneration,
      reviewGeneration,
      savedCount,
      releasing;
  private FrameLayout overlay;
  private final List<TextView> overlayChoices = new ArrayList<>();
  private final List<Runnable> overlayActions = new ArrayList<>();
  private final List<Integer> overlayColors = new ArrayList<>();
  private int overlaySelection;
  private boolean optionsShowing;
  private File lastSaved;
  private Bitmap reviewBitmap;
  private ImageView reviewImage;
  private String message = "正在打开相机…";
  private final ViewTreeObserver.OnPreDrawListener geometryObserver =
      () -> {
        updateGeometry();
        return true;
      };

  private static final class Session {
    final HandlerThread thread = new HandlerThread("lcd-camera");
    final Handler handler;
    Camera camera;
    final int id;
    boolean previewing, capturing, front;
    int sensor, previewRotation, pictureRotation, width, height;
    CameraCapturePolicy.Size previewSize, pictureSize;

    Session(int id) {
      this.id = id;
      thread.start();
      handler = new Handler(thread.getLooper());
    }
  }

  private static final class Capabilities {
    static final Capabilities EMPTY =
        new Capabilities(Collections.emptyList(), Collections.emptyList());
    final List<String> flash, whiteBalance;

    Capabilities(List<String> flash, List<String> whiteBalance) {
      this.flash = flash;
      this.whiteBalance = whiteBalance;
    }
  }

  private static final class Capture {
    final int width, height, multiplier, quality, rotation, lcdRotation;
    final boolean front;
    final CameraCapturePolicy.Size preview, picture;

    Capture(Session s, int multiplier, int quality, int lcdRotation) {
      width = s.width;
      height = s.height;
      this.lcdRotation = lcdRotation;
      this.multiplier = multiplier;
      this.quality = quality;
      rotation = s.pictureRotation;
      front = s.front;
      preview = CameraCapturePolicy.oriented(s.previewSize, s.previewRotation);
      picture = s.pictureSize;
    }
  }

  CameraPanel(Activity context, File dir, Listener l) {
    super(context);
    activity = context;
    directory = dir;
    listener = l;
    setBackgroundColor(Color.BLACK);
    setContentDescription("内屏相机：点按取景或按确认键拍照，选项可设置闪光灯、白平衡与自拍");
    try {
      int back = -1, front = -1;
      for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(i, info);
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK && back < 0) back = i;
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT && front < 0) front = i;
      }
      if (back >= 0) lenses.add(back);
      if (front >= 0) lenses.add(front);
    } catch (RuntimeException ignored) {
      // Main owns the permission request; opening below reports failures without requesting again.
    }

    LinearLayout column = new LinearLayout(context);
    column.setOrientation(LinearLayout.VERTICAL);
    addView(column, new LayoutParams(-1, -1));
    LinearLayout toolbar = new LinearLayout(context);
    toolbar.setGravity(Gravity.CENTER_VERTICAL);
    toolbar.setBackgroundColor(BLUE);
    modeLabel = label("拍照", 16);
    modeLabel.setPadding(8, 0, 0, 0);
    toolbar.addView(modeLabel, new LinearLayout.LayoutParams(0, -1, 1));
    TextView options = button("选项", this::showOptions);
    toolbar.addView(options, new LinearLayout.LayoutParams(64, -1));
    lensButton = button("↻ 镜头", this::switchLens);
    lensButton.setEnabled(lenses.size() > 1);
    lensButton.setAlpha(lenses.size() > 1 ? 1f : .42f);
    lensButton.setContentDescription(lenses.size() > 1 ? "切换前后摄像头" : "此设备没有可切换的前后摄像头");
    toolbar.addView(lensButton, new LinearLayout.LayoutParams(76, -1));
    column.addView(toolbar, new LinearLayout.LayoutParams(-1, 32));

    finder = new FrameLayout(context);
    finder.setClipChildren(true);
    column.addView(finder, new LinearLayout.LayoutParams(-1, 0, 1));
    preview = new TextureView(context);
    finder.addView(preview, new LayoutParams(-1, -1));
    preview.setSurfaceTextureListener(this);
    preview.setOnClickListener(v -> capture());
    grid = new GridView(context);
    finder.addView(grid, new LayoutParams(-1, -1));
    countdown = label("", 44);
    countdown.setGravity(Gravity.CENTER);
    countdown.setShadowLayer(3, 0, 1, Color.BLACK);
    countdown.setVisibility(GONE);
    finder.addView(countdown, new LayoutParams(-1, -1));
    finder.addOnLayoutChangeListener(
        (v, left, top, right, bottom, ol, ot, or, ob) -> updateGeometry());

    LinearLayout bottom = new LinearLayout(context);
    bottom.setBackgroundColor(0xff101f32);
    status = label(message, 13);
    status.setPadding(6, 0, 0, 0);
    bottom.addView(status, new LinearLayout.LayoutParams(0, -1, 1));
    bottom.addView(button("查看", this::showReview), new LinearLayout.LayoutParams(52, -1));
    column.addView(bottom, new LinearLayout.LayoutParams(-1, 28));
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    getViewTreeObserver().addOnPreDrawListener(geometryObserver);
  }

  @Override
  protected void onDetachedFromWindow() {
    getViewTreeObserver().removeOnPreDrawListener(geometryObserver);
    close();
    super.onDetachedFromWindow();
  }

  private void updateGeometry() {
    if (finder == null || finder.getWidth() < 1 || finder.getHeight() < 1) return;
    // Do not include TextureView's own correction matrix: that would feed it back into itself.
    double[] scales = axisScales(finder);
    double sx = scales[0], sy = scales[1];
    if (!(sx > 0) || !(sy > 0)) return;
    CameraCapturePolicy.Size visible =
        CameraCapturePolicy.viewportSize(finder.getWidth(), finder.getHeight(), sx, sy);
    if (visible.width != viewWidth || visible.height != viewHeight) {
      viewWidth = visible.width;
      viewHeight = visible.height;
      transform(session);
      fitReview();
      requestConfiguration();
      updateStatus();
    }
  }

  private static double[] axisScales(View view) {
    Matrix global = new Matrix();
    View current = view;
    while (current != null) {
      global.postConcat(current.getMatrix());
      ViewParent parent = current.getParent();
      current = parent instanceof View ? (View) parent : null;
    }
    float[] axes = {1, 0, 0, 1};
    global.mapVectors(axes);
    return new double[] {Math.hypot(axes[0], axes[1]), Math.hypot(axes[2], axes[3])};
  }

  private void fitReview() {
    if (reviewImage == null
        || reviewBitmap == null
        || reviewImage.getWidth() < 1
        || reviewImage.getHeight() < 1) return;
    double[] axes = axisScales(reviewImage);
    if (!(axes[0] > 0) || !(axes[1] > 0)) return;
    CameraCapturePolicy.Size local =
        CameraCapturePolicy.oriented(
            new CameraCapturePolicy.Size(reviewBitmap.getWidth(), reviewBitmap.getHeight()),
            -lcdRotation);
    double ratio = local.width * axes[1] / (local.height * axes[0]);
    double width = Math.min(reviewImage.getWidth(), reviewImage.getHeight() * ratio);
    double height = width / ratio;
    float left = (float) (reviewImage.getWidth() - width) / 2,
        top = (float) (reviewImage.getHeight() - height) / 2;
    float[] src = {0, 0, reviewBitmap.getWidth(), 0, 0, reviewBitmap.getHeight()},
        dest = new float[6];
    for (int i = 0; i < 3; i++) {
      float[] point = CameraCapturePolicy.rotatePoint(-lcdRotation, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
      dest[i * 2] = left + point[0] * (float) width;
      dest[i * 2 + 1] = top + point[1] * (float) height;
    }
    Matrix matrix = new Matrix();
    matrix.setPolyToPoly(src, 0, dest, 0, 3);
    reviewImage.setImageMatrix(matrix);
  }

  /** Main passes clockwise LCD content rotation, not Activity/sensor orientation. */
  void setDisplayRotation(int degrees) {
    int value = CameraCapturePolicy.rotation(degrees);
    if (lcdRotation == value) return;
    lcdRotation = value;
    cancelTimer();
    hideOverlay();
    requestConfiguration();
  }

  private int displayDegrees() {
    int system = activity.getWindowManager().getDefaultDisplay().getRotation();
    int degrees =
        system == Surface.ROTATION_90
            ? 90
            : system == Surface.ROTATION_180 ? 180 : system == Surface.ROTATION_270 ? 270 : 0;
    return CameraCapturePolicy.rotation(degrees + lcdRotation);
  }

  @Override
  public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
    open(texture);
  }

  @Override
  public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
    transform(session);
  }

  @Override
  public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
    cancelTimer();
    releaseSession();
    return true;
  }

  @Override
  public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

  private void open(SurfaceTexture texture) {
    if (!active || session != null || texture == null) return;
    if (releasing > 0) {
      reopenWhenReleased = true;
      return;
    }
    reopenWhenReleased = false;
    if (lenses.isEmpty()) {
      fail("设备未提供可用摄像头。");
      return;
    }
    final Session s = new Session(lenses.get(lensIndex));
    session = s;
    final int display = displayDegrees();
    s.handler.post(
        () -> {
          if (session != s) return;
          try {
            s.camera = Camera.open(s.id);
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(s.id, info);
            s.front = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            s.sensor = info.orientation;
            s.camera.setErrorCallback(
                (error, camera) ->
                    ui.post(
                        () -> {
                          if (session == s) {
                            releaseSession();
                            fail("相机已断开（" + error + "），请离开后重试。");
                          }
                        }));
            configure(s, display);
            s.camera.setPreviewTexture(texture);
            s.camera.startPreview();
            s.previewing = true;
            ui.post(
                () -> {
                  if (session == s) {
                    message = "";
                    modeLabel.setText(s.front ? "拍照 · 前摄" : "拍照 · 主摄");
                    transform(s);
                    updateStatus();
                  }
                });
          } catch (Exception error) {
            ui.post(
                () -> {
                  if (session == s) {
                    releaseSession();
                    fail("无法打开相机：" + readable(error));
                  }
                });
          }
        });
  }

  private static List<CameraCapturePolicy.Size> sizes(List<Camera.Size> source) {
    List<CameraCapturePolicy.Size> values = new ArrayList<>();
    if (source != null)
      for (Camera.Size size : source)
        if (size.width > 0 && size.height > 0)
          values.add(new CameraCapturePolicy.Size(size.width, size.height));
    return values;
  }

  private void configure(Session s, int display) {
    if (session != s || s.camera == null || s.capturing) return;
    Camera.Parameters params = s.camera.getParameters();
    s.previewRotation = CameraCapturePolicy.previewRotation(s.sensor, s.front, display);
    s.pictureRotation = CameraCapturePolicy.pictureRotation(s.sensor, s.front, display);
    s.width = Math.max(1, viewWidth);
    s.height = Math.max(1, viewHeight);
    CameraCapturePolicy.Size target =
        CameraCapturePolicy.outputSize(s.width, s.height, sizeMultiplier);
    List<CameraCapturePolicy.Size> pictures = sizes(params.getSupportedPictureSizes());
    s.previewSize =
        CameraCapturePolicy.choosePreview(
            sizes(params.getSupportedPreviewSizes()),
            pictures,
            s.previewRotation,
            s.width,
            s.height);
    s.pictureSize =
        CameraCapturePolicy.choosePicture(pictures, s.previewSize, s.pictureRotation, target);
    if (s.previewing) {
      s.camera.stopPreview();
      s.previewing = false;
    }
    params.setPreviewSize(s.previewSize.width, s.previewSize.height);
    params.setPictureSize(s.pictureSize.width, s.pictureSize.height);
    params.setPictureFormat(android.graphics.ImageFormat.JPEG);
    params.setRotation(s.pictureRotation);
    params.setJpegQuality(95);
    List<String> focus = params.getSupportedFocusModes();
    if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
      params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
    List<String> flash = new ArrayList<>();
    List<String> supportedFlash = params.getSupportedFlashModes();
    for (String value : new String[] {"auto", "on", "off"})
      if (supportedFlash != null && supportedFlash.contains(value)) flash.add(value);
    String actualFlash =
        flash.contains(selectedFlash)
            ? selectedFlash
            : flash.contains("off") ? "off" : flash.isEmpty() ? "off" : flash.get(0);
    if (!flash.isEmpty()) params.setFlashMode(actualFlash);
    List<String> white = new ArrayList<>();
    List<String> supportedWhite = params.getSupportedWhiteBalance();
    for (String value :
        new String[] {
          "auto",
          "daylight",
          "cloudy-daylight",
          "incandescent",
          "fluorescent",
          "warm-fluorescent",
          "twilight",
          "shade"
        }) if (supportedWhite != null && supportedWhite.contains(value)) white.add(value);
    String actualWhite =
        white.contains(selectedWhiteBalance)
            ? selectedWhiteBalance
            : white.isEmpty() ? "auto" : white.get(0);
    if (!white.isEmpty()) params.setWhiteBalance(actualWhite);
    s.camera.setParameters(params);
    // Read back driver-negotiated sizes rather than assuming that every driver honors the request.
    Camera.Parameters applied = s.camera.getParameters();
    Camera.Size ps = applied.getPreviewSize(), js = applied.getPictureSize();
    s.previewSize = new CameraCapturePolicy.Size(ps.width, ps.height);
    s.pictureSize = new CameraCapturePolicy.Size(js.width, js.height);
    s.camera.setDisplayOrientation(s.previewRotation);
    Capabilities cap = new Capabilities(flash, white);
    ui.post(
        () -> {
          if (session == s) {
            capabilities = cap;
            selectedFlash = actualFlash;
            selectedWhiteBalance = actualWhite;
            transform(s);
            updateStatus();
          }
        });
  }

  private void requestConfiguration() {
    Session s = session;
    if (s == null) return;
    final int display = displayDegrees();
    s.handler.post(
        () -> {
          if (session != s || s.camera == null || s.capturing) return;
          try {
            configure(s, display);
            s.camera.startPreview();
            s.previewing = true;
          } catch (Exception error) {
            ui.post(
                () -> {
                  if (session == s) fail("相机设置未能应用：" + readable(error));
                });
          }
        });
  }

  private void transform(Session s) {
    if (s == null
        || s != session
        || s.previewSize == null
        || preview.getWidth() < 1
        || preview.getHeight() < 1) return;
    float[] scale =
        CameraCapturePolicy.previewScale(s.previewSize, s.previewRotation, viewWidth, viewHeight);
    Matrix matrix = new Matrix();
    matrix.setScale(scale[0], scale[1], preview.getWidth() / 2f, preview.getHeight() / 2f);
    // Replace the transform on every layout/resume; never compound an earlier scale.
    preview.setTransform(matrix);
  }

  void switchLens() {
    if (taking || saving) return;
    if (lenses.size() < 2) {
      fail("此设备没有可切换的前后摄像头。");
      return;
    }
    cancelTimer();
    hideOverlay();
    releaseSession();
    lensIndex = (lensIndex + 1) % lenses.size();
    capabilities = Capabilities.EMPTY;
    message = "正在切换镜头…";
    updateStatus();
    if (active && preview.isAvailable()) open(preview.getSurfaceTexture());
  }

  void capture() {
    if (overlay != null) {
      hideOverlay();
      return;
    }
    if (countdown.getVisibility() == VISIBLE) {
      cancelTimer();
      return;
    }
    if (!active || session == null || taking || saving) return;
    if (timerSeconds > 0) {
      countdownSeconds = timerSeconds;
      final int token = ++timerGeneration;
      countdown.setVisibility(VISIBLE);
      tick(token);
    } else takeNow();
  }

  private void tick(int token) {
    if (!active || token != timerGeneration) return;
    if (countdownSeconds <= 0) {
      countdown.setVisibility(GONE);
      takeNow();
      return;
    }
    countdown.setText(String.valueOf(countdownSeconds));
    message = "自拍倒计时 · 再按拍摄取消";
    updateStatus();
    countdownSeconds--;
    ui.postDelayed(() -> tick(token), 1000);
  }

  private void cancelTimer() {
    timerGeneration++;
    countdownSeconds = 0;
    countdown.setVisibility(GONE);
    if (message.startsWith("自拍")) message = "";
    updateStatus();
  }

  private void takeNow() {
    Session s = session;
    if (!active || s == null || taking || saving) return;
    taking = true;
    final int captureLcdRotation = lcdRotation,
        captureMultiplier = sizeMultiplier,
        captureQuality = jpegQuality;
    message = "正在拍摄…";
    updateStatus();
    s.handler.post(
        () -> {
          if (session != s || s.camera == null || !s.previewing || s.capturing) {
            ui.post(
                () -> {
                  if (session == s) {
                    taking = false;
                    message = "相机尚未就绪";
                    updateStatus();
                  }
                });
            return;
          }
          try {
            s.capturing = true;
            Capture request = new Capture(s, captureMultiplier, captureQuality, captureLcdRotation);
            s.camera.takePicture(
                null,
                null,
                (data, camera) -> {
                  s.capturing = false;
                  s.previewing = false;
                  if (session != s) return;
                  saving = true;
                  ui.post(
                      () -> {
                        if (session == s) {
                          message = "正在裁剪保存…";
                          updateStatus();
                        }
                      });
                  try {
                    camera.startPreview();
                    s.previewing = true;
                  } catch (RuntimeException ignored) {
                    /* close/resume opens a fresh camera session. */
                  }
                  Thread writer =
                      new Thread(
                          () -> {
                            File file = null;
                            String error = null;
                            try {
                              file = saveJpeg(data, request);
                            } catch (Exception | OutOfMemoryError failure) {
                              error = "照片保存失败：" + readable(failure);
                            }
                            File saved = file;
                            String problem = error;
                            ui.post(
                                () -> {
                                  saving = false;
                                  taking = false;
                                  if (saved != null) {
                                    lastSaved = saved;
                                    savedCount++;
                                  }
                                  if (session != s || !active) return;
                                  message = "";
                                  updateStatus();
                                  if (saved != null) listener.saved(saved);
                                  else fail(problem);
                                  requestConfiguration();
                                });
                          },
                          "lcd-camera-jpeg");
                  writer.setDaemon(true);
                  writer.start();
                });
          } catch (Exception error) {
            s.capturing = false;
            ui.post(
                () -> {
                  if (session == s) {
                    taking = false;
                    fail("拍摄失败：" + readable(error));
                  }
                });
          }
        });
  }

  // Invoked only by the lcd-camera-jpeg writer thread, not the View's UI thread.
  @WorkerThread
  private File saveJpeg(byte[] data, Capture request) throws IOException {
    if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建照片目录");
    File source = File.createTempFile(".camera-source-", ".jpg", directory);
    File result = null;
    BitmapRegionDecoder decoder = null;
    Bitmap decoded = null, output = null;
    try {
      try (FileOutputStream stream = new FileOutputStream(source)) {
        stream.write(data);
      }
      ExifInterface exif = new ExifInterface(source.getAbsolutePath());
      int orientation =
          exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
      if (orientation < 1 || orientation > 8) orientation = 1;
      decoder = BitmapRegionDecoder.newInstance(source.getAbsolutePath(), false);
      if (decoder == null) throw new IOException("无法读取相机 JPEG");
      int encodedWidth = decoder.getWidth(), encodedHeight = decoder.getHeight();
      // Some HALs leave a requested quarter-turn in neither pixels nor EXIF. Detect that case.
      if (orientation == 1
          && request.rotation % 180 == 90
          && encodedWidth == request.picture.width
          && encodedHeight == request.picture.height
          && encodedWidth != encodedHeight) orientation = request.rotation == 90 ? 6 : 8;
      int uprightWidth = CameraCapturePolicy.swapsAxes(orientation) ? encodedHeight : encodedWidth;
      int uprightHeight = CameraCapturePolicy.swapsAxes(orientation) ? encodedWidth : encodedHeight;
      CameraCapturePolicy.Size target =
          CameraCapturePolicy.outputSize(request.width, request.height, request.multiplier);
      CameraCapturePolicy.Crop uprightCrop =
          CameraCapturePolicy.visibleCrop(uprightWidth, uprightHeight, request.preview, target);
      target = CameraCapturePolicy.limitToSource(target, uprightCrop);
      CameraCapturePolicy.Crop crop =
          CameraCapturePolicy.encodedCrop(uprightCrop, encodedWidth, encodedHeight, orientation);
      BitmapFactory.Options options = new BitmapFactory.Options();
      int rawTargetWidth =
          CameraCapturePolicy.swapsAxes(orientation) ? target.height : target.width;
      int rawTargetHeight =
          CameraCapturePolicy.swapsAxes(orientation) ? target.width : target.height;
      options.inSampleSize =
          CameraCapturePolicy.sampleSize(crop.width, crop.height, rawTargetWidth, rawTargetHeight);
      options.inPreferredConfig = Bitmap.Config.ARGB_8888;
      decoded =
          decoder.decodeRegion(
              new Rect(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height),
              options);
      if (decoded == null) throw new IOException("JPEG 裁剪失败");
      CameraCapturePolicy.Size savedSize =
          CameraCapturePolicy.oriented(target, request.lcdRotation);
      output = Bitmap.createBitmap(savedSize.width, savedSize.height, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(output);
      float[] src = {0, 0, decoded.getWidth(), 0, 0, decoded.getHeight()};
      float[] dest = new float[6];
      for (int i = 0; i < 3; i++) {
        float[] point = CameraCapturePolicy.exifPoint(orientation, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
        // Files use the actual displayed orientation, independent of rotated LCD coordinates.
        point =
            CameraCapturePolicy.rotatePoint(
                request.lcdRotation, request.front ? 1 - point[0] : point[0], point[1]);
        dest[i * 2] = point[0] * savedSize.width;
        dest[i * 2 + 1] = point[1] * savedSize.height;
      }
      Matrix matrix = new Matrix();
      matrix.setPolyToPoly(src, 0, dest, 0, 3);
      canvas.drawBitmap(
          decoded, matrix, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
      result = File.createTempFile(".camera-result-", ".jpg", directory);
      try (FileOutputStream stream = new FileOutputStream(result)) {
        if (!output.compress(Bitmap.CompressFormat.JPEG, request.quality, stream))
          throw new IOException("JPEG 压缩失败");
        stream.flush();
      }
      String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
      File saved =
          new File(
              directory,
              "IMG_" + stamp + "_" + Long.toHexString(System.nanoTime() & 0xffff) + ".jpg");
      if (!result.renameTo(saved)) throw new IOException("无法完成照片文件");
      result = null;
      return saved;
    } finally {
      if (decoded != null) decoded.recycle();
      if (output != null) output.recycle();
      if (decoder != null) decoder.recycle();
      source.delete();
      if (result != null) result.delete();
    }
  }

  void showOptions() {
    if (taking || saving) return;
    cancelTimer();
    int selected = optionsShowing ? overlaySelection : 0;
    FrameLayout panel = newOverlay();
    optionsShowing = true;
    LinearLayout column = new LinearLayout(getContext());
    column.setOrientation(LinearLayout.VERTICAL);
    panel.addView(column, new LayoutParams(-1, -1));
    TextView title = label("相机选项", 19);
    title.setPadding(10, 0, 0, 0);
    title.setBackgroundColor(BLUE);
    column.addView(title, new LinearLayout.LayoutParams(-1, 34));
    ScrollView scroll = new ScrollView(getContext());
    column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout rows = new LinearLayout(getContext());
    rows.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(rows);
    option(rows, "模式", "照片 · 本工程未接入录像", false, null);
    option(
        rows,
        "前后镜头",
        lenses.size() > 1 ? "切换主摄 / 前摄" : "设备仅提供一个摄像头",
        lenses.size() > 1,
        this::switchLens);
    option(
        rows,
        "闪光灯",
        capabilities.flash.size() > 1 ? flashLabel(selectedFlash) : "设备不支持可调闪光灯",
        capabilities.flash.size() > 1,
        () -> {
          selectedFlash = next(capabilities.flash, selectedFlash);
          requestConfiguration();
          showOptions();
        });
    option(
        rows,
        "白平衡",
        capabilities.whiteBalance.size() > 1 ? whiteLabel(selectedWhiteBalance) : "设备未提供可调白平衡",
        capabilities.whiteBalance.size() > 1,
        () -> {
          selectedWhiteBalance = next(capabilities.whiteBalance, selectedWhiteBalance);
          requestConfiguration();
          showOptions();
        });
    option(
        rows,
        "自拍定时",
        timerSeconds == 0 ? "关闭" : timerSeconds + " 秒",
        true,
        () -> {
          timerSeconds = timerSeconds == 0 ? 2 : timerSeconds == 2 ? 10 : 0;
          showOptions();
        });
    CameraCapturePolicy.Size output = currentOutputSize();
    option(
        rows,
        "照片尺寸",
        (sizeMultiplier == 1 ? "屏幕（默认）" : sizeMultiplier + " 倍屏幕")
            + " · "
            + output.width
            + "×"
            + output.height,
        true,
        () -> {
          sizeMultiplier = sizeMultiplier % 3 + 1;
          requestConfiguration();
          showOptions();
        });
    option(
        rows,
        "JPEG 质量",
        jpegQuality == 90 ? "标准" : jpegQuality == 96 ? "精细" : "节省空间",
        true,
        () -> {
          jpegQuality = jpegQuality == 90 ? 96 : jpegQuality == 96 ? 78 : 90;
          showOptions();
        });
    option(
        rows,
        "取景网格",
        gridEnabled ? "显示" : "隐藏",
        true,
        () -> {
          gridEnabled = !gridEnabled;
          grid.invalidate();
          showOptions();
        });
    option(
        rows,
        "查看照片",
        lastSaved == null ? "拍摄后可查看本次照片" : lastSaved.getName(),
        lastSaved != null,
        this::showReview);
    option(rows, "保存说明", "按可见取景裁剪；前摄与镜像取景一致\n最长 1600 像素，镜头分辨率不足时下调", false, null);
    TextView done = button("完成 · 返回取景", this::hideOverlay);
    done.setBackgroundColor(BLUE);
    column.addView(done, new LinearLayout.LayoutParams(-1, 34));
    overlayChoice(done, BLUE, this::hideOverlay);
    selectOverlay(Math.min(selected, overlayChoices.size() - 1));
  }

  private void option(
      LinearLayout rows, String title, String value, boolean enabled, Runnable action) {
    TextView row = label(title + "\n" + value, 15);
    row.setPadding(10, 7, 8, 7);
    int color = rows.getChildCount() % 2 == 0 ? 0xff182b44 : 0xff102139;
    row.setBackgroundColor(color);
    row.setAlpha(enabled ? 1f : .48f);
    row.setEnabled(enabled);
    row.setContentDescription(title + "，" + value + (enabled ? "，按确认键切换" : "，不可调节"));
    if (enabled && action != null) overlayChoice(row, color, action);
    rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
  }

  private void showReview() {
    if (taking || saving) return;
    if (lastSaved == null) {
      message = "拍照后可在此查看；全部照片见内屏相册";
      updateStatus();
      return;
    }
    cancelTimer();
    FrameLayout panel = newOverlay();
    ImageView image = new ImageView(getContext());
    reviewImage = image;
    image.setScaleType(ImageView.ScaleType.MATRIX);
    image.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitReview());
    LayoutParams picture = new LayoutParams(-1, -1);
    picture.bottomMargin = 34;
    panel.addView(image, picture);
    TextView done = button("照片 " + savedCount + " · 返回取景", this::hideOverlay);
    done.setBackgroundColor(BLUE);
    panel.addView(done, new LayoutParams(-1, 34, Gravity.BOTTOM));
    overlayChoice(done, BLUE, this::hideOverlay);
    selectOverlay(0);
    final int token = ++reviewGeneration;
    final File file = lastSaved;
    final int width = Math.max(1, getWidth()), height = Math.max(1, getHeight());
    Thread reader =
        new Thread(
            () -> {
              Bitmap bitmap = null;
              try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize =
                    CameraCapturePolicy.sampleSize(
                        bounds.outWidth, bounds.outHeight, width, height);
                bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
              } catch (RuntimeException | OutOfMemoryError ignored) {
              }
              Bitmap loaded = bitmap;
              ui.post(
                  () -> {
                    if (!active || token != reviewGeneration || overlay != panel) {
                      if (loaded != null) loaded.recycle();
                      return;
                    }
                    if (loaded == null) {
                      hideOverlay();
                      fail("无法读取已保存的照片。");
                    } else {
                      reviewBitmap = loaded;
                      image.setImageBitmap(loaded);
                      fitReview();
                    }
                  });
            },
            "lcd-camera-review");
    reader.setDaemon(true);
    reader.start();
  }

  /** Returns false in the viewfinder so MainActivity retains its ordinary capture controls. */
  boolean handleKey(String key) {
    if (overlay == null) return false;
    switch (key) {
      case "UP":
      case "LEFT":
        selectOverlay(overlaySelection - 1);
        return true;
      case "DOWN":
      case "RIGHT":
        selectOverlay(overlaySelection + 1);
        return true;
      case "OK":
      case "POWER":
      case "SOFT_LEFT":
        if (overlaySelection >= 0 && overlaySelection < overlayActions.size())
          overlayActions.get(overlaySelection).run();
        return true;
      case "SOFT_RIGHT":
      case "CLEAR":
      case "BACK":
        hideOverlay();
        return true;
      case "CAMERA":
        // The shutter must never dismiss an option and accidentally capture on its next event.
        return true;
      default:
        return false;
    }
  }

  private void overlayChoice(TextView view, int color, Runnable action) {
    final int item = overlayChoices.size();
    overlayChoices.add(view);
    overlayColors.add(color);
    overlayActions.add(action);
    view.setOnClickListener(
        v -> {
          selectOverlay(item);
          action.run();
        });
  }

  private void selectOverlay(int selected) {
    if (overlayChoices.isEmpty()) return;
    int count = overlayChoices.size();
    overlaySelection = ((selected % count) + count) % count;
    for (int i = 0; i < overlayChoices.size(); i++) {
      TextView view = overlayChoices.get(i);
      boolean chosen = i == overlaySelection;
      view.setSelected(chosen);
      view.setTextColor(chosen ? 0xff081c31 : INK);
      view.setBackgroundColor(chosen ? 0xff9edbff : overlayColors.get(i));
    }
    TextView chosen = overlayChoices.get(overlaySelection);
    chosen.post(
        () -> {
          if (overlay != null && chosen.isSelected() && overlayChoices.contains(chosen))
            chosen.requestRectangleOnScreen(new Rect(0, 0, chosen.getWidth(), chosen.getHeight()), false);
        });
  }

  private FrameLayout newOverlay() {
    hideOverlay();
    overlay = new FrameLayout(getContext());
    overlay.setBackgroundColor(0xff0b1829);
    overlay.setClickable(true);
    addView(overlay, new LayoutParams(-1, -1));
    return overlay;
  }

  private void hideOverlay() {
    reviewGeneration++;
    optionsShowing = false;
    overlayChoices.clear();
    overlayActions.clear();
    overlayColors.clear();
    overlaySelection = 0;
    if (overlay != null) {
      removeView(overlay);
      overlay = null;
    }
    reviewImage = null;
    if (reviewBitmap != null) {
      reviewBitmap.recycle();
      reviewBitmap = null;
    }
  }

  private static String next(List<String> values, String value) {
    return values.isEmpty() ? value : values.get((values.indexOf(value) + 1) % values.size());
  }

  private static String flashLabel(String value) {
    return "auto".equals(value) ? "自动" : "on".equals(value) ? "开" : "关";
  }

  private static String whiteLabel(String value) {
    switch (value) {
      case "daylight":
        return "日光";
      case "cloudy-daylight":
        return "阴天";
      case "incandescent":
        return "白炽灯";
      case "fluorescent":
        return "荧光灯";
      case "warm-fluorescent":
        return "暖荧光灯";
      case "twilight":
        return "黄昏";
      case "shade":
        return "阴影";
      default:
        return "自动";
    }
  }

  private TextView label(String text, int size) {
    TextView view = new TextView(getContext());
    view.setText(text);
    view.setTextColor(INK);
    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
    view.setGravity(Gravity.CENTER_VERTICAL);
    return view;
  }

  private TextView button(String text, Runnable action) {
    TextView view = label(text, 15);
    view.setGravity(Gravity.CENTER);
    view.setOnClickListener(v -> action.run());
    return view;
  }

  private CameraCapturePolicy.Size currentOutputSize() {
    CameraCapturePolicy.Size target =
        CameraCapturePolicy.outputSize(viewWidth, viewHeight, sizeMultiplier);
    Session s = session;
    if (s != null && s.pictureSize != null && s.previewSize != null) {
      CameraCapturePolicy.Size picture =
          CameraCapturePolicy.oriented(s.pictureSize, s.pictureRotation);
      CameraCapturePolicy.Size shown =
          CameraCapturePolicy.oriented(s.previewSize, s.previewRotation);
      target =
          CameraCapturePolicy.limitToSource(
              target,
              CameraCapturePolicy.visibleCrop(picture.width, picture.height, shown, target));
    }
    return CameraCapturePolicy.oriented(target, lcdRotation);
  }

  private void updateStatus() {
    if (status == null) return;
    CameraCapturePolicy.Size output = currentOutputSize();
    status.setText(
        message.isEmpty()
            ? output.width
                + "×"
                + output.height
                + " · "
                + (capabilities.flash.size() > 1 ? "闪光" + flashLabel(selectedFlash) + " · " : "")
                + savedCount
                + " 张"
            : message);
  }

  private void fail(String problem) {
    message = problem == null ? "相机操作失败" : problem;
    updateStatus();
    if (active) listener.error(message);
  }

  private static String readable(Throwable error) {
    return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
  }

  void resume() {
    active = true;
    if (session == null && preview.isAvailable()) open(preview.getSurfaceTexture());
  }

  void close() {
    active = false;
    reopenWhenReleased = false;
    cancelTimer();
    hideOverlay();
    releaseSession();
    taking = false;
  }

  private void releaseSession() {
    Session s = session;
    session = null;
    capabilities = Capabilities.EMPTY;
    if (s == null) return;
    releasing++;
    s.handler.post(
        () -> {
          try {
            if (s.camera != null) {
              s.camera.setErrorCallback(null);
              try {
                s.camera.stopPreview();
              } catch (RuntimeException ignored) {
              }
              s.camera.release();
              s.camera = null;
            }
          } catch (RuntimeException ignored) {
            // A disconnected HAL may throw during release; the worker must still terminate.
          } finally {
            s.thread.quitSafely();
            ui.post(
                () -> {
                  releasing--;
                  // Lens switching and rapid pause/resume must wait until the previous HAL is
                  // released.
                  if (releasing == 0
                      && reopenWhenReleased
                      && active
                      && session == null
                      && preview.isAvailable()) open(preview.getSurfaceTexture());
                });
          }
        });
  }

  private final class GridView extends View {
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    GridView(Context context) {
      super(context);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (!gridEnabled) return;
      paint.setColor(0x99ffffff);
      paint.setStrokeWidth(1);
      for (int i = 1; i < 3; i++) {
        canvas.drawLine(getWidth() * i / 3f, 0, getWidth() * i / 3f, getHeight(), paint);
        canvas.drawLine(0, getHeight() * i / 3f, getWidth(), getHeight() * i / 3f, paint);
      }
    }
  }
}
