package com.nokia.ultra;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import java.io.File;
import java.io.IOException;

/** Primary shared storage (F:); special access is always granted by the user in Android settings. */
public final class PhoneStorage {
  private PhoneStorage() {}

  /** Resolves only the framework-provided storage root; callers check access before enumeration. */
  @SuppressWarnings("deprecation")
  public static File primaryRoot() throws IOException {
    File root = Environment.getExternalStorageDirectory();
    if (root == null) throw new IOException("手机存储不可用");
    return SafeStoragePaths.normalizeUnder(root, root);
  }

  public static boolean isGranted(Context context) {
    if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
    for (String permission : legacyPermissions())
      if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
    return true;
  }

  public static String[] legacyPermissions() {
    return new String[] {Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE};
  }

  /** API 30+ only. The activity handles devices without an app-specific settings page. */
  public static Intent accessSettingsIntent(Context context) {
    if (Build.VERSION.SDK_INT < 30) throw new IllegalStateException("旧版 Android 使用运行时存储授权");
    return new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:" + context.getPackageName()));
  }
}
