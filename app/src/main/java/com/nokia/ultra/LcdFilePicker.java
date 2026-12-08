package com.nokia.ultra;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Handler;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/** Single-file selection inside the LCD, independent of media-library importing. */
final class LcdFilePicker {
  interface Selection { void onSelected(String title, String key); }

  private final Context context;
  private final DeviceServices device;
  private final Executor worker;
  private final Handler handler;
  private final MediaImportPicker.Host host;
  private final List<MediaImportPicker.Root> roots;
  private final String extension;
  private final Selection selection;
  private final ArrayList<DeviceServices.Row> parents = new ArrayList<>();
  private MediaImportPicker.Root root;
  private int generation;
  private boolean closed;

  LcdFilePicker(Context context, DeviceServices device, Executor worker, Handler handler,
      MediaImportPicker.Host host, List<MediaImportPicker.Root> roots, String extension,
      Selection selection) {
    this.context = context;
    this.device = device;
    this.worker = worker;
    this.handler = handler;
    this.host = host;
    this.roots = new ArrayList<>(roots);
    this.extension = extension.startsWith(".") ? extension.toLowerCase(Locale.ROOT) : "." + extension.toLowerCase(Locale.ROOT);
    this.selection = selection;
  }

  void open() {
    if (closed) return;
    generation++;
    parents.clear();
    root = null;
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> actions = new ArrayList<>();
    for (MediaImportPicker.Root location : roots) {
      labels.add(location.title + (location.shared && !PhoneStorage.isGranted(context) ? "（未授权）" : ""));
      actions.add(() -> {
        if (location.shared && !PhoneStorage.isGranted(context)) {
          showMessage("手机存储未授权", "请先在文件管理 → F: 手机存储授予访问权限。\n也可选择应用文件、模拟盘或已有授权目录。", this::open);
          return;
        }
        root = location;
        navigate(new DeviceServices.Row(location.title, "文件夹", location.key));
      });
    }
    labels.add("取消");
    actions.add(this::close);
    show("选择 " + extension.toUpperCase(Locale.ROOT) + " 文件", "选择存储位置", labels, actions, this::close);
  }

  private void navigate(DeviceServices.Row directory) {
    parents.add(directory);
    browse();
  }

  private void up() {
    generation++;
    if (!parents.isEmpty()) parents.remove(parents.size() - 1);
    if (parents.isEmpty()) open(); else browse();
  }

  private void browse() {
    if (closed || parents.isEmpty()) return;
    DeviceServices.Row directory = parents.get(parents.size() - 1);
    MediaImportPicker.Root location = root;
    int request = ++generation;
    showMessage("读取目录", directory.title, this::up);
    worker.execute(() -> {
      try {
        checkAccess(location, directory.key);
        List<DeviceServices.Row> rows = directory.key.startsWith("content:")
            ? device.documents(directory.key) : device.files(localFile(location, directory.key));
        if (!directory.key.startsWith("content:") && !localFile(location, directory.key).canRead()) throw new IOException("目录不可读取");
        ArrayList<DeviceServices.Row> entries = new ArrayList<>();
        for (DeviceServices.Row row : rows) {
          try {
            checkAccess(location, row.key);
            if (row.detail.equals("文件夹") || matches(row.title, extension)) entries.add(row);
          } catch (IOException | SecurityException denied) {
            // Skip inaccessible children and aliases outside the root.
          }
        }
        handler.post(() -> {
          if (!current(request)) return;
          ArrayList<String> labels = new ArrayList<>();
          ArrayList<Runnable> actions = new ArrayList<>();
          labels.add("↑ 上一级"); actions.add(this::up);
          for (DeviceServices.Row entry : entries) {
            boolean folder = entry.detail.equals("文件夹");
            labels.add((folder ? "▸ " : "") + entry.title);
            actions.add(() -> { if (folder) navigate(entry); else select(location, entry); });
          }
          if (entries.isEmpty()) {
            labels.add("此目录没有匹配的文件"); actions.add(this::browse);
          }
          show("选择文件", directory.title + (rows.size() >= 1000 ? "\n仅显示前 1000 项。" : ""), labels, actions, this::up);
        });
      } catch (Exception denied) {
        handler.post(() -> { if (current(request)) showMessage("目录不可用", "无法读取目录，权限可能已撤销。\n" + directory.title, this::up); });
      }
    });
  }

  static boolean matches(String title, String extension) {
    return title != null && title.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT));
  }

  private void select(MediaImportPicker.Root location, DeviceServices.Row entry) {
    int request = ++generation;
    showMessage("打开文件", "正在检查 " + entry.title, this::up);
    worker.execute(() -> {
      try {
        checkAccess(location, entry.key);
        if (!matches(entry.title, extension)) throw new IOException("文件类型不匹配");
        try (InputStream input = device.open(entry.key)) {
          if (input == null) throw new IOException("文件不可读取");
        }
        handler.post(() -> {
          if (!current(request)) return;
          invalidate();
          host.close();
          selection.onSelected(entry.title, entry.key);
        });
      } catch (Exception denied) {
        handler.post(() -> { if (current(request)) showMessage("文件不可用", "文件不可读取或目录授权已撤销。", this::browse); });
      }
    });
  }

  private File localFile(MediaImportPicker.Root location, String key) throws IOException {
    return SafeStoragePaths.normalizeUnder(new File(location.key), new File(key));
  }

  private void checkAccess(MediaImportPicker.Root location, String key) throws IOException {
    if (location == null || (location.shared && !PhoneStorage.isGranted(context))) throw new IOException("手机存储未授权");
    if (key.startsWith("content:") != location.key.startsWith("content:")) throw new IOException("存储类型不符");
    if (!key.startsWith("content:")) { localFile(location, key); return; }
    Uri uri = Uri.parse(key), rootUri = Uri.parse(location.key);
    String tree = DocumentsContract.getTreeDocumentId(uri);
    if (!java.util.Objects.equals(uri.getAuthority(), rootUri.getAuthority())
        || !tree.equals(DocumentsContract.getTreeDocumentId(rootUri))) throw new IOException("目录越界");
    for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
      if (grant.isReadPermission() && grant.getUri().equals(rootUri)) return;
    }
    throw new IOException("目录授权已撤销");
  }

  private boolean current(int request) { return !closed && generation == request && host.isCurrent(); }
  private void showMessage(String title, String message, Runnable back) {
    if (!closed && host.isCurrent()) host.show(title, message, new String[] {"返回"}, new Runnable[] {back}, back, this::invalidate);
  }
  private void show(String title, String path, List<String> labels, List<Runnable> actions, Runnable back) {
    if (!closed && host.isCurrent()) host.show(title, path, labels.toArray(new String[0]), actions.toArray(new Runnable[0]), back, this::invalidate);
  }
  private void invalidate() { closed = true; generation++; }
  void close() { invalidate(); host.close(); }
}
