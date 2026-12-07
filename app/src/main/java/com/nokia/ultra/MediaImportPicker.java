package com.nokia.ultra;

import android.content.Context;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Executor;

/** Inner-LCD picker. Navigation and importing never replace the page or its media player. */
final class MediaImportPicker {
  interface Host {
    boolean isCurrent();
    void show(String title, String path, String[] labels, Runnable[] actions, Runnable back,
        Runnable dismissed);
    void close();
  }

  static final class Root {
    final String title, key;
    final boolean shared;

    Root(String title, String key, boolean shared) {
      this.title = title;
      String normalized = key;
      if (!key.startsWith("content:")) {
        try {
          normalized = new File(key).getCanonicalPath();
        } catch (IOException ignored) {
        }
      }
      this.key = normalized;
      this.shared = shared;
    }
  }

  private final Context context;
  private final DeviceServices device;
  private final MediaLibrary library;
  private final Executor worker;
  private final Handler handler;
  private final Host host;
  private final List<Root> roots;
  private final boolean video, folder;
  private final ArrayList<DeviceServices.Row> parents = new ArrayList<>();
  private final LinkedHashMap<String, MediaImportScanner.Item> selected = new LinkedHashMap<>();
  private Root root;
  private int generation;
  private boolean closed;

  MediaImportPicker(Context context, DeviceServices device, MediaLibrary library,
      Executor worker, Handler handler, Host host, List<Root> roots, boolean video, boolean folder) {
    this.context = context;
    this.device = device;
    this.library = library;
    this.worker = worker;
    this.handler = handler;
    this.host = host;
    this.roots = roots;
    this.video = video;
    this.folder = folder;
  }

  void open() {
    parents.clear();
    root = null;
    ArrayList<String> labels = new ArrayList<>();
    ArrayList<Runnable> actions = new ArrayList<>();
    addSelection(labels, actions);
    for (Root location : roots) {
      labels.add(location.title + (location.shared && !PhoneStorage.isGranted(context) ? "（未授权）" : ""));
      actions.add(() -> {
        if (location.shared && !PhoneStorage.isGranted(context)) {
          showMessage("手机存储未授权", "请先在文件管理 → F: 手机存储授予访问权限，再返回添加媒体。\n也可选择应用文件、模拟盘或已有授权目录。", this::open);
          return;
        }
        root = location;
        navigate(new DeviceServices.Row(location.title, "文件夹", location.key));
      });
    }
    labels.add("取消");
    actions.add(this::close);
    show(folder ? "添加文件夹" : "添加文件", "选择存储位置 · " + (video ? "仅视频" : "仅音乐"), labels, actions, this::close);
  }

  private void navigate(DeviceServices.Row directory) {
    parents.add(directory);
    browse();
  }

  private void up() {
    if (!parents.isEmpty()) parents.remove(parents.size() - 1);
    if (parents.isEmpty()) open();
    else browse();
  }

  private void browse() {
    DeviceServices.Row directory = parents.get(parents.size() - 1);
    final Root location = root;
    int request = ++generation;
    showMessage("读取目录", directory.title, this::up);
    worker.execute(() -> {
      try {
        checkAccess(location, directory.key);
        List<DeviceServices.Row> rows = directory.key.startsWith("content:")
            ? device.documents(directory.key) : device.files(localFile(location, directory.key));
        if (!directory.key.startsWith("content:") && !localFile(location, directory.key).canRead())
          throw new IOException("此目录不可读取");
        ArrayList<MediaImportScanner.Item> items = new ArrayList<>();
        for (DeviceServices.Row row : rows) {
          try {
            MediaImportScanner.Item item = item(location, row.title, row.key, row.detail.equals("文件夹"));
            if (item.directory || (!folder && MediaImportScanner.matches(item.mime, video))) items.add(item);
          } catch (IOException | SecurityException denied) {
            // An unreadable child or a symlink is never followed outside the chosen root.
          }
        }
        handler.post(() -> {
          if (!current(request)) return;
          ArrayList<String> labels = new ArrayList<>();
          ArrayList<Runnable> actions = new ArrayList<>();
          if (folder) {
            labels.add("添加此文件夹（包含子文件夹）");
            actions.add(() -> importFolder(location, directory));
          } else addSelection(labels, actions);
          labels.add("↑ 上一级");
          actions.add(this::up);
          for (MediaImportScanner.Item entry : items) {
            labels.add(entry.directory ? "▸ " + entry.title : (selected.containsKey(entry.identity) ? "✓ " : "□ ") + entry.title);
            actions.add(() -> {
              if (entry.directory) navigate(new DeviceServices.Row(entry.title, "文件夹", entry.key));
              else {
                if (selected.containsKey(entry.identity)) selected.remove(entry.identity);
                else selected.put(entry.identity, entry);
                browse();
              }
            });
          }
          if (items.isEmpty()) {
            labels.add(folder ? "此目录没有可浏览的子文件夹" : "此目录没有可添加的媒体");
            actions.add(this::browse);
          }
          String path = directory.title + (rows.size() >= 1000 ? "\n仅显示前 1000 项；添加文件夹将扫描全部子目录。" : "");
          show(folder ? "添加文件夹" : "选择文件", path, labels, actions, this::up);
        });
      } catch (Exception denied) {
        handler.post(() -> {
          if (current(request)) showMessage("目录不可用", "无法读取目录，权限可能已撤销。\n" + directory.title, this::up);
        });
      }
    });
  }

  private void addSelection(List<String> labels, List<Runnable> actions) {
    if (folder || selected.isEmpty()) return;
    labels.add("添加所选文件（" + selected.size() + "）");
    actions.add(this::importFiles);
  }

  private void importFiles() {
    final ArrayList<MediaImportScanner.Item> items = new ArrayList<>(selected.values());
    int request = ++generation;
    showMessage("添加文件", "正在检查所选文件…", this::close);
    worker.execute(() -> {
      int added = 0, duplicates = 0, denied = 0, limited = 0;
      for (MediaImportScanner.Item entry : items) {
        try {
          Root location = findRoot(entry.key);
          item(location, entry.title, entry.key, false);
          try (java.io.InputStream input = device.open(entry.key)) {
            if (input == null) throw new IOException("无法读取文件");
          }
          MediaLibrary.ImportResult result = library.importSelection(entry, false, video,
              parent -> Collections.emptyList(), (path, files, directories) -> {});
          added += result.added;
          duplicates += result.duplicates;
          if (result.scan.limited) limited++;
        } catch (Exception unavailable) {
          denied++;
        }
      }
      final String message = "已加入 " + added + " 个文件，跳过 " + duplicates + " 个重复项目。"
          + (denied == 0 ? "" : "\n" + denied + " 个文件不可读或授权已撤销。")
          + (limited == 0 ? "" : "\n达到媒体库上限，" + limited + " 个文件未加入。");
      handler.post(() -> { if (current(request)) showMessage("媒体库", message, this::close); });
    });
  }

  private void importFolder(Root location, DeviceServices.Row directory) {
    int request = ++generation;
    showMessage("添加文件夹", "正在递归扫描当前" + (video ? "视频" : "音乐") + "类别…", this::close);
    worker.execute(() -> {
      try {
        MediaImportScanner.Item start = item(location, directory.title, directory.key, true);
        MediaLibrary.ImportResult result = library.importSelection(start, true, video,
            parent -> children(location, parent), (path, files, directories) -> {});
        String message = "已加入 " + result.added + " 个文件，跳过 " + result.duplicates + " 个重复项目。"
            + "\n检查目录：" + result.scan.directories + "，文件：" + result.scan.files
            + (result.scan.inaccessible == 0 ? "" : "\n不可读目录：" + result.scan.inaccessible + "（未绕过授权）")
            + (result.scan.limited ? "\n达到导入上限，部分项目未加入。" : "");
        handler.post(() -> { if (current(request)) showMessage("文件夹导入完成", message, this::close); });
      } catch (Exception denied) {
        handler.post(() -> { if (current(request)) showMessage("添加失败", "此目录不可读或授权已撤销。", this::close); });
      }
    });
  }

  private List<MediaImportScanner.Item> children(Root location, MediaImportScanner.Item parent) throws IOException {
    checkAccess(location, parent.key);
    ArrayList<MediaImportScanner.Item> result = new ArrayList<>();
    if (!parent.key.startsWith("content:")) {
      File[] files = localFile(location, parent.key).listFiles();
      if (files == null) throw new IOException("目录不可读");
      for (File child : files) {
        try {
          result.add(item(location, child.getName(), child.getAbsolutePath(), child.isDirectory()));
        } catch (IOException | SecurityException denied) {
          // Do not follow child aliases or files outside this root.
        }
      }
    } else {
      Uri tree = Uri.parse(parent.key);
      String id = DocumentsContract.isDocumentUri(context, tree)
          ? DocumentsContract.getDocumentId(tree) : DocumentsContract.getTreeDocumentId(tree);
      Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
      try (Cursor cursor = context.getContentResolver().query(children, new String[] {
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
        if (cursor == null) throw new IOException("目录提供方未返回数据");
        while (cursor.moveToNext()) {
          String mime = cursor.getString(2), name = cursor.getString(1);
          String key = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString();
          boolean directory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
          if (mime == null || mime.equals("application/octet-stream")) mime = MediaLibrary.mediaMime(name);
          result.add(new MediaImportScanner.Item(name, key, mime, MediaLibrary.mediaIdentity(key), directory));
        }
      }
    }
    return result;
  }

  private MediaImportScanner.Item item(Root location, String title, String key, boolean directory) throws IOException {
    checkAccess(location, key);
    String mime = directory ? DocumentsContract.Document.MIME_TYPE_DIR : device.mime(key);
    if (mime == null || mime.equals("application/octet-stream")) mime = MediaLibrary.mediaMime(title);
    return new MediaImportScanner.Item(title, key, mime, MediaLibrary.mediaIdentity(key), directory);
  }

  private Root findRoot(String key) throws IOException {
    for (Root location : roots) {
      try {
        checkAccess(location, key);
        return location;
      } catch (IOException | SecurityException denied) {
      }
    }
    throw new IOException("文件不在可访问的存储目录内");
  }

  private File localFile(Root location, String key) throws IOException {
    File anchor = new File(location.key);
    return SafeStoragePaths.normalizeUnder(anchor, new File(key));
  }

  private void checkAccess(Root location, String key) throws IOException {
    if (location.shared && !PhoneStorage.isGranted(context)) throw new IOException("手机存储未授权");
    if (key.startsWith("content:") != location.key.startsWith("content:")) throw new IOException("存储类型不符");
    if (!key.startsWith("content:")) {
      localFile(location, key);
      return;
    }
    Uri uri = Uri.parse(key), rootUri = Uri.parse(location.key);
    String tree = DocumentsContract.getTreeDocumentId(uri);
    if (!java.util.Objects.equals(uri.getAuthority(), rootUri.getAuthority())
        || !tree.equals(DocumentsContract.getTreeDocumentId(rootUri))) throw new IOException("目录越界");
    for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
      if (grant.isReadPermission() && grant.getUri().equals(rootUri)) return;
    }
    throw new IOException("目录授权已撤销");
  }

  private boolean current(int request) {
    return !closed && generation == request && host.isCurrent();
  }

  private void showMessage(String title, String message, Runnable back) {
    if (!closed && host.isCurrent())
      host.show(title, message, new String[] {"返回"}, new Runnable[] {back}, back, this::invalidate);
  }

  private void show(String title, String path, List<String> labels, List<Runnable> actions, Runnable back) {
    if (!closed && host.isCurrent()) host.show(title, path, labels.toArray(new String[0]),
        actions.toArray(new Runnable[0]), back, this::invalidate);
  }

  private void invalidate() {
    closed = true;
    generation++;
  }

  private void close() {
    invalidate();
    host.close();
  }
}
