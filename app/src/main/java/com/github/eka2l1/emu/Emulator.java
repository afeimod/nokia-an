/*
 * Copyright (c) 2020 EKA2L1 Team
 * Copyright (c) 2012- PPSSPP Project
 *
 * This file is part of EKA2L1 project.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.github.eka2l1.emu;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.Surface;
import androidx.annotation.RequiresApi;
import androidx.documentfile.provider.DocumentFile;
import java.util.*;

/** JNI adapter ported from EKA2L1; application UI stays inside the Nokia LCD. */
public final class Emulator {
  public interface Host {
    void input(String value, int max);

    void question(long id, String text, String yes, String no);

    void dismissInput();

    void dismissQuestion(long id);

    void exited();

    boolean openWeb(String url);

    void prepareAudioRecord();
  }

  private static Context context;
  public static Host host;
  private static boolean initialized;
  private static WifiManager.MulticastLock multicastLock;
  private static final int STORAGE_ERROR_SUCCESS = 0, STORAGE_ERROR_UNKNOWN = -1;
  private static final String[] columns = {
    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_SIZE,
    DocumentsContract.Document.COLUMN_FLAGS,
    DocumentsContract.Document.COLUMN_MIME_TYPE,
    DocumentsContract.Document.COLUMN_LAST_MODIFIED
  };

  static {
    System.loadLibrary("native-lib");
    try {
      System.loadLibrary("renderbridge");
    } catch (UnsatisfiedLinkError unavailable) {
      // Preserve the pre-bridge core behavior on old APKs or unsupported ABIs.
    }
  }

  public static synchronized void initialize(Context app, String dir) {
    context = app.getApplicationContext();
    if (initialized) return;
    setDirectory(dir + "/");
    if (!startNative(0)) throw new IllegalStateException("5320 内核初始化失败");
    initialized = true;
  }

  public static boolean isInitialized() {
    return initialized;
  }

  public static ClassLoader getAppClassLoader() {
    return context.getClassLoader();
  }

  public static boolean vibrate(int duration) {
    if (context.checkSelfPermission(android.Manifest.permission.VIBRATE)
        != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
    Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    if (v != null) v.vibrate(Math.max(1, Math.min(duration, 2000)));
    return true;
  }

  public static void stopVibrate() {
    Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    if (v != null) v.cancel();
  }

  public static synchronized void setMulticastLock(boolean held) {
    if (multicastLock == null) {
      WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
      if (wifi == null) return;
      multicastLock = wifi.createMulticastLock("Ultra EKA");
      multicastLock.setReferenceCounted(false);
    }
    if (held) multicastLock.acquire();
    else if (multicastLock.isHeld()) multicastLock.release();
  }

  public static void showInputDialog(String text, int max) {
    if (host != null) host.input(text, max);
    else submitInput("");
  }

  public static void closeInputDialog() {
    if (host != null) host.dismissInput();
  }

  public static void showQuestionDialog(long id, String text, String yes, String no) {
    if (host != null) host.question(id, text, yes, no);
    else submitQuestionDialogResponse(id, -1);
  }

  public static void closeQuestionDialog(long id) {
    if (host != null) host.dismissQuestion(id);
  }

  public static void exitInstance() {
    if (host != null) host.exited();
  }

  public static void prepareAudioRecord() {
    if (host != null) host.prepareAudioRecord();
  }

  public static boolean openWebPage(String url) {
    return host != null && host.openWeb(url);
  }

  public static void debugLaunchApp(long uid) {}

  public static void debugCloseApp() {}

  public static void debugContentChanged() {}

  private static Uri resolveContentUri(Uri uri) {
    try {
      final String treeId = DocumentsContract.getTreeDocumentId(uri);
      final String documentId =
          DocumentsContract.isDocumentUri(context, uri)
              ? DocumentsContract.getDocumentId(uri)
              : treeId;
      if (documentId.equals(treeId)) {
        return DocumentsContract.buildDocumentUriUsingTree(uri, treeId);
      }
      if (!documentId.startsWith(treeId + "/")) {
        // Preserve already-authentic provider URIs; synthetic descendants are
        // encoded by appending slash-separated names to the selected tree ID.
        return uri;
      }

      DocumentFile current = DocumentFile.fromTreeUri(context, uri);
      if (current == null) {
        return uri;
      }
      for (String component : documentId.substring(treeId.length() + 1).split("/")) {
        if (component.isEmpty()) {
          continue;
        }
        current = current.findFile(component);
        if (current == null) {
          return uri;
        }
      }
      return current.getUri();
    } catch (Exception ignored) {
      return uri;
    }
  }

  public static int openContentUri(String uriString, String mode) {
    try {
      Uri uri = resolveContentUri(Uri.parse(uriString));
      ParcelFileDescriptor filePfd = context.getContentResolver().openFileDescriptor(uri, mode);
      if (filePfd == null) {
        return -1;
      }
      return filePfd.detachFd();
    } catch (Exception e) {
      e.printStackTrace();
      return -1;
    }
  }

  private static DocumentFile contentUriDirectory(Uri uri) {
    DocumentFile directory = DocumentFile.fromTreeUri(context, uri);
    if (directory == null) {
      return null;
    }

    final String treeId = DocumentsContract.getTreeDocumentId(uri);
    final String documentId =
        DocumentsContract.isDocumentUri(context, uri)
            ? DocumentsContract.getDocumentId(uri)
            : treeId;
    if (documentId.equals(treeId)) {
      return directory;
    }
    if (!documentId.startsWith(treeId + "/")) {
      return null;
    }

    final String relativePath = documentId.substring(treeId.length() + 1);
    for (String component : relativePath.split("/")) {
      if (component.isEmpty()) {
        continue;
      }
      directory = directory.findFile(component);
      if (directory == null || !directory.isDirectory()) {
        return null;
      }
    }
    return directory;
  }

  public static int contentUriCreateDirectory(String rootTreeUri, String dirName) {
    try {
      Uri uri = Uri.parse(rootTreeUri);
      DocumentFile documentFile = contentUriDirectory(uri);
      if (documentFile != null) {
        DocumentFile createdDir = documentFile.createDirectory(dirName);
        return createdDir != null ? STORAGE_ERROR_SUCCESS : STORAGE_ERROR_UNKNOWN;
      } else {
        return STORAGE_ERROR_UNKNOWN;
      }
    } catch (Exception e) {
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  public static int contentUriCreateFile(String rootTreeUri, String fileName) {
    try {
      Uri uri = Uri.parse(rootTreeUri);
      DocumentFile documentFile = contentUriDirectory(uri);
      if (documentFile != null) {
        // TODO: Check the file extension and choose MIME type appropriately.
        DocumentFile createdFile = documentFile.createFile("application/octet-stream", fileName);
        return createdFile != null ? STORAGE_ERROR_SUCCESS : STORAGE_ERROR_UNKNOWN;
      } else {
        return STORAGE_ERROR_UNKNOWN;
      }
    } catch (Exception e) {
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  // NOTE: The destination is the parent directory! This means that contentUriCopyFile
  // cannot rename things as part of the operation.
  @RequiresApi(api = Build.VERSION_CODES.N)
  public static int contentUriMoveFile(
      String srcFileUri, String srcParentDirUri, String dstParentDirUri) {
    try {
      Uri srcUri = resolveContentUri(Uri.parse(srcFileUri));
      Uri srcParentUri = resolveContentUri(Uri.parse(srcParentDirUri));
      Uri dstParentUri = resolveContentUri(Uri.parse(dstParentDirUri));
      return DocumentsContract.moveDocument(
                  context.getContentResolver(), srcUri, srcParentUri, dstParentUri)
              != null
          ? STORAGE_ERROR_SUCCESS
          : STORAGE_ERROR_UNKNOWN;
    } catch (Exception e) {
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  @RequiresApi(api = Build.VERSION_CODES.N)
  public static int contentUriCopyFile(String srcFileUri, String dstParentDirUri) {
    try {
      Uri srcUri = resolveContentUri(Uri.parse(srcFileUri));
      Uri dstParentUri = resolveContentUri(Uri.parse(dstParentDirUri));
      return DocumentsContract.copyDocument(context.getContentResolver(), srcUri, dstParentUri)
              != null
          ? STORAGE_ERROR_SUCCESS
          : STORAGE_ERROR_UNKNOWN;
    } catch (Exception e) {
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  public static int contentUriRemoveFile(String fileName) {
    try {
      Uri uri = resolveContentUri(Uri.parse(fileName));
      DocumentFile documentFile = DocumentFile.fromSingleUri(context, uri);
      if (documentFile != null) {
        return documentFile.delete() ? STORAGE_ERROR_SUCCESS : STORAGE_ERROR_UNKNOWN;
      } else {
        return STORAGE_ERROR_UNKNOWN;
      }
    } catch (Exception e) {
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  public static int contentUriRenameFileTo(String fileUri, String newName) {
    try {
      Uri uri = resolveContentUri(Uri.parse(fileUri));
      // Due to a design flaw, we can't use DocumentFile.renameTo().
      // Instead we use the DocumentsContract API directly.
      // See
      // https://stackoverflow.com/questions/37168200/android-5-0-new-sd-card-access-api-documentfile-renameto-unsupportedoperation.
      Uri newUri = DocumentsContract.renameDocument(context.getContentResolver(), uri, newName);
      return STORAGE_ERROR_SUCCESS;
    } catch (Exception e) {
      // TODO: More detailed exception processing.
      e.printStackTrace();
      return STORAGE_ERROR_UNKNOWN;
    }
  }

  private static String cursorToString(Cursor c) {
    final int flags = c.getInt(2);
    // Filter out any virtual or partial nonsense.
    // There's a bunch of potentially-interesting flags here btw,
    // to figure out how to set access flags better, etc.
    if ((flags
            & (DocumentsContract.Document.FLAG_PARTIAL
                | DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT))
        != 0) {
      return null;
    }

    final String mimeType = c.getString(3);
    final boolean isDirectory = mimeType.equals(DocumentsContract.Document.MIME_TYPE_DIR);
    final String documentName = c.getString(0);
    final long size = c.getLong(1);
    final long lastModified = c.getLong(4);

    String str = "F|";
    if (isDirectory) {
      str = "D|";
    }
    return str + size + "|" + documentName + "|" + lastModified;
  }

  public static String contentUriGetFileInfo(String fileName) {
    Cursor c = null;
    try {
      Uri uri = resolveContentUri(Uri.parse(fileName));
      final ContentResolver resolver = context.getContentResolver();
      c = resolver.query(uri, columns, null, null, null);
      if (c.moveToNext()) {
        String str = cursorToString(c);
        return str;
      } else {
        return null;
      }
    } catch (Exception e) {
      e.printStackTrace();
      return null;
    } finally {
      if (c != null) {
        c.close();
      }
    }
  }

  private static void closeQuietly(AutoCloseable closeable) {
    if (closeable != null) {
      try {
        closeable.close();
      } catch (RuntimeException rethrown) {
        throw rethrown;
      } catch (Exception ignored) {
      }
    }
  }

  public static boolean contentUriFileExists(String fileUri) {
    Cursor c = null;
    try {
      Uri uri = resolveContentUri(Uri.parse(fileUri));
      c =
          context
              .getContentResolver()
              .query(
                  uri,
                  new String[] {DocumentsContract.Document.COLUMN_DOCUMENT_ID},
                  null,
                  null,
                  null);
      return c.getCount() > 0;
    } catch (Exception e) {
      // Log.w(TAG, "Failed query: " + e);
      return false;
    } finally {
      closeQuietly(c);
    }
  }

  public static boolean isExternalStoragePreservedLegacy() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      // In 29 and later, we can check whether we got preserved storage legacy.
      return Environment.isExternalStorageLegacy();
    } else {
      // In 28 and earlier, we won't call this - we'll still request an exception.
      return false;
    }
  }

  // TODO: Maybe add a cheaper version that doesn't extract all the file information?
  // TODO: Replace with a proper query:
  // * https://stackoverflow.com/questions/42186820/documentfile-is-very-slow
  public static String[] listContentUriDir(String uriString) {
    Cursor c = null;
    try {
      Uri uri = resolveContentUri(Uri.parse(uriString));
      final ContentResolver resolver = context.getContentResolver();
      final Uri childrenUri =
          DocumentsContract.buildChildDocumentsUriUsingTree(
              uri, DocumentsContract.getDocumentId(uri));
      final ArrayList<String> listing = new ArrayList<>();
      c = resolver.query(childrenUri, columns, null, null, null);
      while (c.moveToNext()) {
        String str = cursorToString(c);
        if (str != null) {
          listing.add(str);
        }
      }
      // Is ArrayList weird or what?
      String[] strings = new String[listing.size()];
      return listing.toArray(strings);
    } catch (IllegalArgumentException e) {
      // Due to sloppy exception handling in resolver.query, we get this wrapping
      // a FileNotFoundException if the directory doesn't exist.
      return new String[] {};
    } catch (Exception e) {
      e.printStackTrace();
      return new String[] {};
    } finally {
      if (c != null) {
        c.close();
      }
    }
  }

  public static native boolean closeSessionNative();

  private static native void setDirectory(String path);

  private static native boolean startNative(int debugControlPort);

  public static native String[] getApps();

  public static native void launchApp(int uid);

  public static native void surfaceChanged(Surface surface, int width, int height);

  public static native void surfaceDestroyed();

  public static native void surfaceRedrawNeeded();

  public static native void pressKey(int key, int keyState);

  public static native void touchScreen(int x, int y, int z, int action, int id);

  public static native int installApp(String path);

  public static native String[] getDevices();

  public static native String[] getDeviceFirmwareCodes();

  public static native void setCurrentDevice(int id, boolean isTemporary);

  public static native void setDeviceName(int id, String newName);

  public static native void rescanDevices();

  public static native boolean deleteDevice(int id);

  public static native int getCurrentDevice();

  // Falls back to the current device when the code is null or unknown.
  public static native boolean isTouchScreenDevice(String firmwareCode);

  public static native int installDevice(
      String rpkgPath, String romPath, boolean installRPKG, boolean isolateDrives);

  public static native boolean doesRomNeedRPKG(String romPath);

  public static native String[] getPackages();

  public static native void uninstallPackage(int uid, int extIndex);

  public static native void mountSdCard(String path);

  public static native int installNGageGame(String path);

  public static native void loadConfig();

  public static native boolean validHostMapping(String hostname, String target);

  public static native void setLanguage(int languageId);

  public static native void setRtosLevel(int level);

  public static native void updateAppSetting(int uid);

  public static native String getDefaultTexturePackPath();

  public static native int[] getScreenModeSizes();

  public static native Bitmap getAppIcon(long uid);

  public static native String[] getLanguageIds();

  /**
   * Fixed result schema for extractInstalledTextures(int,String,AtomicBoolean). Slots 0..16 are the
   * minimum compatible result; slots 17..24 are optional archive diagnostics. Slot 0 is one of
   * TEXTURE_SCAN_STATUS_* status values; slots 1..16 are the boolean/counter fields documented
   * below. Booleans are encoded as 0/1. [1] application_resolved, [2] files_planned, [3]
   * files_considered, [4] files_read, [5] read_errors, [6] unrecognized_files, [7] candidates, [8]
   * images_found (successful decode), [9] outputs_verified, [10] write_errors, [11] images_skipped,
   * [12] input_bytes, [13] rgba_bytes, [14] budget_exhausted, [15] cancelled, [16]
   * unsupported_files (recognized resources not supported by the decoder). [17]
   * rejected_signatures, [18] archives_opened, [19] archive_entries, [20] compressed_streams, [21]
   * encrypted_entries, [22] archive_errors, [23] files_limited, [24] expanded_bytes.
   */
  public static final int TEXTURE_SCAN_STATUS_OK = 0;

  public static final int TEXTURE_SCAN_STATUS_NO_APP = 1;
  public static final int TEXTURE_SCAN_STATUS_NO_PACKAGE = 2;
  public static final int TEXTURE_SCAN_STATUS_NO_RECOGNIZED_FILES = 3;
  public static final int TEXTURE_SCAN_STATUS_CANCELLED = 4;
  public static final int TEXTURE_SCAN_STATUS_BUDGET_EXHAUSTED = 5;
  public static final int TEXTURE_SCAN_STATUS_ERROR = 6;
  public static final int TEXTURE_SCAN_STATUS_INVALID_ARGS = 7;
  public static final int TEXTURE_SCAN_STATUS_UNSUPPORTED_RESOURCES = 8;
  public static final int TEXTURE_SCAN_RESULT_LENGTH = 17;
  public static final int TEXTURE_SCAN_EXTENDED_LENGTH = 25;
  public static final int TEXTURE_SCAN_STATUS = 0;
  public static final int TEXTURE_SCAN_APPLICATION_RESOLVED = 1;
  public static final int TEXTURE_SCAN_FILES_PLANNED = 2;
  public static final int TEXTURE_SCAN_FILES_CONSIDERED = 3;
  public static final int TEXTURE_SCAN_FILES_READ = 4;
  public static final int TEXTURE_SCAN_READ_ERRORS = 5;
  public static final int TEXTURE_SCAN_UNRECOGNIZED_FILES = 6;
  public static final int TEXTURE_SCAN_CANDIDATES = 7;
  public static final int TEXTURE_SCAN_IMAGES_FOUND = 8;
  public static final int TEXTURE_SCAN_OUTPUTS_VERIFIED = 9;
  public static final int TEXTURE_SCAN_WRITE_ERRORS = 10;
  public static final int TEXTURE_SCAN_IMAGES_SKIPPED = 11;
  public static final int TEXTURE_SCAN_INPUT_BYTES = 12;
  public static final int TEXTURE_SCAN_RGBA_BYTES = 13;
  public static final int TEXTURE_SCAN_BUDGET_EXHAUSTED = 14;
  public static final int TEXTURE_SCAN_CANCELLED = 15;
  public static final int TEXTURE_SCAN_UNSUPPORTED_FILES = 16;
  public static final int TEXTURE_SCAN_REJECTED_SIGNATURES = 17;
  public static final int TEXTURE_SCAN_ARCHIVES_OPENED = 18;
  public static final int TEXTURE_SCAN_ARCHIVE_ENTRIES = 19;
  public static final int TEXTURE_SCAN_COMPRESSED_STREAMS = 20;
  public static final int TEXTURE_SCAN_ENCRYPTED_ENTRIES = 21;
  public static final int TEXTURE_SCAN_ARCHIVE_ERRORS = 22;
  public static final int TEXTURE_SCAN_FILES_LIMITED = 23;
  public static final int TEXTURE_SCAN_EXPANDED_BYTES = 24;

  public static native long[] extractInstalledTextures(
      int uid, String root, java.util.concurrent.atomic.AtomicBoolean cancelled);

  public static native String[] getLanguageNames();

  public static native void setScreenParams(
      int backgroundColor,
      int scaleRatio,
      int scaleType,
      int gravity,
      String bgImgPath,
      float bgImgOpacity,
      boolean bgImgKeepAspect);

  private static native boolean setRenderScaleNative(int scale);

  private static native int[] getRenderBufferSizeNative();

  /**
   * Requests a native guest-relative render scale (1x..4x) without changing the guest screen mode
   * or recreating the native session. Returns false when the loaded native library predates this
   * API, EKA is not initialized, or the requested scale is unsupported.
   */
  public static boolean setRenderScale(int scale) {
    if (scale < 1 || scale > 4) return false;
    try {
      return setRenderScaleNative(scale);
    } catch (UnsatisfiedLinkError oldNativeLibrary) {
      return false;
    }
  }

  /** Returns current guest logical mode dimensions multiplied by its native render scale, or null. */
  public static int[] getRenderBufferSize() {
    try {
      return getRenderBufferSizeNative();
    } catch (UnsatisfiedLinkError oldNativeLibrary) {
      return null;
    }
  }

  public static native boolean runTest(String testName);

  public static native void submitInput(String text);

  public static native void submitQuestionDialogResponse(long id, int value);

  public static native String[] getSuccessInstalledLicenseGames();

  public static native String[] getFailedInstalledLicenseGames();

  public static native boolean installNG2Licenses(String content);

  public static native void setCurrentMMCID(String newMMCID);

  public static native boolean saveScreenshotTo(String filePath);
}
