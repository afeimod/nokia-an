package com.nokia.ultra;

import android.content.Intent;
import android.net.Uri;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Storage Access Framework selection for packages, including Android 16. */
final class InstallDocumentPicker {
  static final long MAX_PACKAGE_BYTES = 512L * 1024 * 1024;

  private InstallDocumentPicker() {}

  static Intent intent() {
    // SIS/JAR/ZIP providers often report generic MIME types. Validate the display
    // name after selection instead of hiding valid packages in the system UI.
    return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  }

  static Uri selectedUri(Intent result) {
    Uri uri = result == null ? null : result.getData();
    if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())
        || (result.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) return null;
    return uri;
  }

  static void copy(InputStream input, OutputStream output) throws IOException {
    if (input == null) throw new IOException("所选文件不可读取，授权可能已撤销");
    byte[] buffer = new byte[65536];
    long total = 0;
    int count;
    while ((count = input.read(buffer)) != -1) {
      if (Thread.currentThread().isInterrupted()) throw new IOException("已取消读取安装包");
      if (count == 0) continue;
      total += count;
      if (total > MAX_PACKAGE_BYTES) throw new IOException("安装包超过 512 MB");
      output.write(buffer, 0, count);
    }
    if (total == 0) throw new IOException("安装文件为空");
  }
}
