package com.nokia.ultra;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.telephony.SmsManager;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;

/** Device data and permissions; all application UI is supplied by the inner LCD. */
public final class DeviceServices {
  public interface Listener {
    void onChanged();

    void onNotice(String title, String message);
  }

  public static final class Row {
    public final String title, detail, key, photoUri;

    public Row(String t, String d, String k) {
      this(t, d, k, "");
    }

    public Row(String t, String d, String k, String photo) {
      title = t == null ? "" : t;
      detail = d == null ? "" : d;
      key = k == null ? "" : k;
      photoUri = photo == null ? "" : photo;
    }
  }

  private final Activity activity;
  private final Listener listener;
  private final ArrayList<BroadcastReceiver> receivers = new ArrayList<>();

  public DeviceServices(Activity a, Listener l) {
    activity = a;
    listener = l;
  }

  public boolean hasPermission(String p) {
    return activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
  }

  public void requestPermissions(String... permissions) {
    ArrayList<String> missing = new ArrayList<>();
    for (String p : permissions) if (!hasPermission(p)) missing.add(p);
    if (!missing.isEmpty()) activity.requestPermissions(missing.toArray(new String[0]), 41);
  }

  public void onPermissionsResult(int request, String[] p, int[] results) {
    boolean denied = false;
    for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) denied = true;
    if (!denied) listener.onChanged();
    else
      listener.onNotice(
          "访问未授权", "对应功能需要系统权限。短信读取/发送还可能受到 Android 的受限权限策略限制；本应用不会假装读取或发送成功。可继续使用本地草稿与其它功能。");
  }

  public File defaultFilesDirectory() {
    File d = activity.getExternalFilesDir(null);
    return d == null ? activity.getFilesDir() : d;
  }

  public List<Row> files(File directory) {
    ArrayList<Row> rows = new ArrayList<>();
    File[] fs = directory.listFiles();
    if (fs == null) return rows;
    Arrays.sort(
        fs,
        (a, b) ->
            a.isDirectory() != b.isDirectory()
                ? (a.isDirectory() ? -1 : 1)
                : a.getName().compareToIgnoreCase(b.getName()));
    for (File f : fs) {
      rows.add(
          new Row(f.getName(), f.isDirectory() ? "文件夹" : size(f.length()), f.getAbsolutePath()));
    }
    return rows;
  }

  /** DocumentsContract.isTreeUri is API 24; SAF trees themselves are supported on API 21+. */
  private static boolean isDocumentTree(Uri uri) {
    if (uri == null || !"content".equals(uri.getScheme())) return false;
    List<String> segments = uri.getPathSegments();
    return segments.size() >= 2 && "tree".equals(segments.get(0)) && !segments.get(1).isEmpty();
  }

  public List<Row> documentRoots() {
    ArrayList<Row> rows = new ArrayList<>();
    for (UriPermission p : activity.getContentResolver().getPersistedUriPermissions()) {
      if (!p.isReadPermission() || !isDocumentTree(p.getUri())) continue;
      String name = p.getUri().getLastPathSegment();
      try {
        androidx.documentfile.provider.DocumentFile root =
            androidx.documentfile.provider.DocumentFile.fromTreeUri(activity, p.getUri());
        if (root != null && root.getName() != null) name = root.getName();
      } catch (RuntimeException ignored) {
      }
      rows.add(
          new Row(
              name == null ? "已授权目录" : name,
              (p.isWritePermission() ? "读写授权" : "只读授权") + " · " + p.getUri().getAuthority(),
              p.getUri().toString()));
    }
    return rows;
  }

  public boolean revokeDirectoryGrant(String key) {
    Uri selected = Uri.parse(key);
    for (UriPermission grant : activity.getContentResolver().getPersistedUriPermissions()) {
      if (!grant.getUri().equals(selected) || !isDocumentTree(selected)) continue;
      int flags =
          (grant.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
              | (grant.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
      try {
        activity.getContentResolver().releasePersistableUriPermission(selected, flags);
        for (UriPermission remaining : activity.getContentResolver().getPersistedUriPermissions())
          if (remaining.getUri().equals(selected)) {
            listener.onNotice("取消失败", "系统仍保留此目录的授权。");
            return false;
          }
        return true;
      } catch (SecurityException e) {
        listener.onNotice("取消失败", "系统未允许撤销该目录授权。");
        return false;
      }
    }
    listener.onNotice("目录授权", "此目录授权已经不存在。");
    return true;
  }

  private boolean hasDirectoryGrant(Uri uri) {
    if (!isDocumentTree(uri)) return false;
    try {
      String tree = DocumentsContract.getTreeDocumentId(uri);
      for (UriPermission grant : activity.getContentResolver().getPersistedUriPermissions())
        if (grant.isReadPermission()
            && isDocumentTree(grant.getUri())
            && Objects.equals(uri.getAuthority(), grant.getUri().getAuthority())
            && tree.equals(DocumentsContract.getTreeDocumentId(grant.getUri()))) return true;
    } catch (IllegalArgumentException ignored) {
    }
    return false;
  }

  public void chooseDirectory() {
    Intent i =
        new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
    try {
      activity.startActivityForResult(i, 42);
    } catch (ActivityNotFoundException e) {
      listener.onNotice("目录授权", "设备没有系统目录授权组件。");
    }
  }

  public void onActivityResult(int request, int result, Intent data) {
    if (request != 42 || result != Activity.RESULT_OK || data == null || data.getData() == null)
      return;
    try {
      int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
      if ((data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0)
        flags |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
      activity.getContentResolver().takePersistableUriPermission(data.getData(), flags);
      listener.onChanged();
    } catch (SecurityException e) {
      listener.onNotice("访问失败", "无法保存目录授权，请重新选择目录。");
    }
  }

  public List<Row> documents(String key) {
    ArrayList<Row> rows = new ArrayList<>();
    Uri tree = Uri.parse(key);
    if (!hasDirectoryGrant(tree)) {
      listener.onNotice("目录授权已取消", "请在文件管理中重新添加存储目录。");
      return rows;
    }
    String id =
        DocumentsContract.isDocumentUri(activity, tree)
            ? DocumentsContract.getDocumentId(tree)
            : DocumentsContract.getTreeDocumentId(tree);
    Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
    try (Cursor c =
        activity
            .getContentResolver()
            .query(
                children,
                new String[] {
                  DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                  DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                  DocumentsContract.Document.COLUMN_MIME_TYPE,
                  DocumentsContract.Document.COLUMN_SIZE
                },
                null,
                null,
                null)) {
      if (c != null)
        while (c.moveToNext())
          rows.add(
              new Row(
                  c.getString(1),
                  DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))
                      ? "文件夹"
                      : size(c.getLong(3)),
                  DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString()));
    } catch (Exception e) {
      listener.onNotice("访问失败", "此目录的访问已失效，或设备拒绝了访问。");
    }
    Collections.sort(
        rows,
        (a, b) ->
            a.detail.equals("文件夹") != b.detail.equals("文件夹")
                ? (a.detail.equals("文件夹") ? -1 : 1)
                : a.title.compareToIgnoreCase(b.title));
    return rows;
  }

  public Uri uri(String key) {
    return key.startsWith("content:") ? Uri.parse(key) : Uri.fromFile(new File(key));
  }

  public InputStream open(String key) throws IOException {
    return key.startsWith("content:")
        ? activity.getContentResolver().openInputStream(Uri.parse(key))
        : new FileInputStream(key);
  }

  public String mime(String key) {
    if (key.startsWith("content:")) {
      try {
        String type = activity.getContentResolver().getType(Uri.parse(key));
        return type == null ? "application/octet-stream" : type;
      } catch (Exception e) {
        return "application/octet-stream";
      }
    }
    File f = new File(key);
    if (f.isDirectory()) return DocumentsContract.Document.MIME_TYPE_DIR;
    String ext = MimeTypeMap.getFileExtensionFromUrl(f.getName().replace(" ", "_"));
    String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
    return type == null ? "application/octet-stream" : type;
  }

  public List<Row> contacts(String query) {
    ArrayList<Row> rows = new ArrayList<>();
    if (!hasPermission(Manifest.permission.READ_CONTACTS)) return rows;
    try (Cursor c =
        activity
            .getContentResolver()
            .query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[] {
                  ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                  ContactsContract.CommonDataKinds.Phone.NUMBER,
                  ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI
                },
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
      if (c != null)
        while (c.moveToNext() && rows.size() < 500) {
          String name = c.getString(0), number = c.getString(1);
          if (query.isEmpty()
              || (name != null && name.contains(query))
              || (number != null && number.contains(query)))
            rows.add(new Row(name == null ? number : name, number, number, c.getString(2)));
        }
    } catch (SecurityException e) {
      listener.onNotice("联系人", "Android 未允许读取联系人。");
    }
    return rows;
  }

  public void addContact(String name, String phone) {
    if (!hasPermission(Manifest.permission.WRITE_CONTACTS)) {
      requestPermissions(Manifest.permission.WRITE_CONTACTS);
      return;
    }
    try {
      ArrayList<ContentProviderOperation> ops = new ArrayList<>();
      ops.add(
          ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
              .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
              .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
              .build());
      ops.add(
          ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
              .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
              .withValue(
                  ContactsContract.Data.MIMETYPE,
                  ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
              .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
              .build());
      ops.add(
          ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
              .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
              .withValue(
                  ContactsContract.Data.MIMETYPE,
                  ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
              .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
              .withValue(
                  ContactsContract.CommonDataKinds.Phone.TYPE,
                  ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
              .build());
      activity.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops);
      listener.onNotice("联系人", "已保存。");
    } catch (Exception e) {
      listener.onNotice("联系人", "保存失败：" + e.getMessage());
    }
  }

  public List<Row> smsThreads() {
    ArrayList<Row> rows = new ArrayList<>();
    if (!hasPermission(Manifest.permission.READ_SMS)) return rows;
    Set<String> seen = new HashSet<>();
    try (Cursor c =
        activity
            .getContentResolver()
            .query(
                Telephony.Sms.CONTENT_URI,
                new String[] {"address", "body", "date"},
                null,
                null,
                "date DESC")) {
      if (c != null)
        while (c.moveToNext() && rows.size() < 200) {
          String address = c.getString(0);
          if (address != null && seen.add(address))
            rows.add(new Row(address, c.getString(1), address));
        }
    } catch (Exception e) {
      listener.onNotice("信息", "Android 拒绝了短信读取；可在机身内编写和保存草稿。");
    }
    return rows;
  }

  public List<Row> smsMessages(String address) {
    ArrayList<Row> rows = new ArrayList<>();
    if (!hasPermission(Manifest.permission.READ_SMS)) return rows;
    try (Cursor c =
        activity
            .getContentResolver()
            .query(
                Telephony.Sms.CONTENT_URI,
                new String[] {"body", "date", "type"},
                "address=?",
                new String[] {address},
                "date DESC")) {
      if (c != null)
        while (c.moveToNext() && rows.size() < 100)
          rows.add(
              new Row(
                  SmsStatus.label(c.getInt(2))
                      + " · "
                      + android.text.format.DateFormat.format("MM-dd HH:mm", c.getLong(1)),
                  c.getString(0),
                  ""));
    } catch (Exception e) {
      listener.onNotice("读取失败", e.getMessage());
    }
    return rows;
  }

  /** type 1: inbox; type 2: sent; type 4: pending, failed, and queued messages. */
  public List<Row> smsFolder(int type) {
    if (type != 1 && type != 2 && type != 4)
      throw new IllegalArgumentException("不支持的短信文件夹：" + type);
    ArrayList<Row> rows = new ArrayList<>();
    if (!hasPermission(Manifest.permission.READ_SMS)) return rows;
    String selection = type == 4 ? "type IN (4,5,6)" : "type=?";
    String[] selectionArgs = type == 4 ? null : new String[] {Integer.toString(type)};
    try (Cursor c =
        activity
            .getContentResolver()
            .query(
                Telephony.Sms.CONTENT_URI,
                new String[] {"address", "body", "date", "type"},
                selection,
                selectionArgs,
                "date DESC")) {
      if (c != null)
        while (c.moveToNext() && rows.size() < 200) {
          String address = c.getString(0);
          rows.add(
              new Row(
                  (address == null || address.isEmpty() ? "未知号码" : address)
                      + " · "
                      + SmsStatus.label(c.getInt(3))
                      + " · "
                      + android.text.format.DateFormat.format("MM-dd HH:mm", c.getLong(2)),
                  c.getString(1),
                  address == null ? "" : address));
        }
    } catch (Exception e) {
      listener.onNotice("读取失败", e.getMessage());
    }
    return rows;
  }

  @SuppressWarnings("deprecation")
  public void sendSms(String address, String text) {
    if (address.trim().isEmpty() || text.trim().isEmpty()) {
      listener.onNotice("信息", "请输入收件人号码和正文。");
      return;
    }
    if (!hasPermission(Manifest.permission.SEND_SMS)) {
      requestPermissions(Manifest.permission.SEND_SMS);
      return;
    }
    try {
      SmsManager manager = SmsManager.getDefault();
      ArrayList<String> parts = manager.divideMessage(text);
      String action = activity.getPackageName() + ".SMS_SENT_" + System.nanoTime();
      BroadcastReceiver receiver =
          new BroadcastReceiver() {
            int received;
            boolean failed;

            public void onReceive(Context c, Intent i) {
              received++;
              failed |= getResultCode() != Activity.RESULT_OK;
              if (received >= parts.size()) {
                listener.onNotice(
                    failed ? "发送失败" : "短信已发出",
                    failed ? "运营商或系统拒绝了本次发送，请检查 SIM 卡、短信权限和话费。" : "全部短信分段已交给运营商发出；这不代表对方已经收到。");
                try {
                  activity.unregisterReceiver(this);
                } catch (Exception ignored) {
                }
                receivers.remove(this);
              }
            }
          };
      if (Build.VERSION.SDK_INT >= 33)
        activity.registerReceiver(
            receiver, new IntentFilter(action), Context.RECEIVER_NOT_EXPORTED);
      else activity.registerReceiver(receiver, new IntentFilter(action));
      receivers.add(receiver);
      ArrayList<PendingIntent> intents = new ArrayList<>();
      for (int n = 0; n < parts.size(); n++)
        intents.add(
            PendingIntent.getBroadcast(
                activity,
                n,
                new Intent(action).setPackage(activity.getPackageName()),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
      manager.sendMultipartTextMessage(address, null, parts, intents, null);
      listener.onNotice("正在发送", "已提交短信请求，等待运营商返回结果。");
    } catch (Exception e) {
      listener.onNotice("发送失败", "设备不支持短信或 Android 限制了发送：" + e.getMessage());
    }
  }

  /** Opens only another dialer; it never places a call or asks to become the default app. */
  public void openExternalDialer(String number) {
    if (number == null || number.trim().isEmpty()) {
      listener.onNotice("拨号", "请输入电话号码。");
      return;
    }
    try {
      Intent dial = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number.trim(), null));
      ArrayList<Intent> targets = new ArrayList<>();
      Set<String> packages = new HashSet<>();
      for (android.content.pm.ResolveInfo resolved :
          activity
              .getPackageManager()
              .queryIntentActivities(dial, PackageManager.MATCH_DEFAULT_ONLY)) {
        android.content.pm.ActivityInfo info = resolved.activityInfo;
        if (info == null
            || !CallRouting.isExternalDialer(
                activity.getPackageName(),
                info.packageName,
                info.name,
                info.exported,
                info.enabled && (info.applicationInfo == null || info.applicationInfo.enabled)))
          continue;
        if (packages.add(info.packageName)) {
          targets.add(
              new Intent(dial).setComponent(new ComponentName(info.packageName, info.name)));
        }
      }
      if (targets.isEmpty()) {
        listener.onNotice("手机电话", "未找到其他可用拨号应用。你可安装或启用手机电话应用，或主动选择 Ultra 机身内通话。");
        return;
      }
      Intent chooser = Intent.createChooser(targets.remove(0), "选择电话应用（仅填入号码）");
      if (!targets.isEmpty())
        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.toArray(new Intent[0]));
      activity.startActivity(chooser);
    } catch (ActivityNotFoundException | SecurityException e) {
      listener.onNotice("手机电话", "所选电话应用不可用，请在 Android 设置中启用电话应用后重试。");
    }
  }

  public void call(String number) {
    if (number.trim().isEmpty()) {
      listener.onNotice("拨号", "请输入电话号码。");
      return;
    }
    if (!hasPermission(Manifest.permission.CALL_PHONE)) {
      requestPermissions(Manifest.permission.CALL_PHONE);
      return;
    }
    try {
      android.telecom.TelecomManager telecom =
          (android.telecom.TelecomManager) activity.getSystemService(Context.TELECOM_SERVICE);
      if (!activity.getPackageName().equals(telecom.getDefaultDialerPackage())) {
        listener.onNotice("通话", "请先在默认电话页面申请角色授权。");
        return;
      }
      telecom.placeCall(Uri.fromParts("tel", number, null), new Bundle());
    } catch (SecurityException e) {
      listener.onNotice("通话未授权", "Android 已拒绝或撤销通话权限，请重新授权后再确认拨打。");
    } catch (Exception e) {
      listener.onNotice("通话失败", "无法建立通话：" + e.getMessage());
    }
  }

  public boolean copyOrMove(String sourceKey, String destinationKey, boolean move) {
    try {
      if (sourceKey == null || destinationKey == null) throw new IOException("未选择源文件或目标目录");
      boolean sourceDocument = sourceKey.startsWith("content:");
      boolean destinationDocument = destinationKey.startsWith("content:");
      File source = sourceDocument ? null : SafeStoragePaths.normalize(new File(sourceKey));
      File destination = destinationDocument ? null : SafeStoragePaths.normalize(new File(destinationKey));
      if (sourceDocument && !hasDirectoryGrant(Uri.parse(sourceKey))) throw new IOException("源目录授权不可用");
      if (!sourceDocument && !source.exists()) throw new IOException("源项目不可用");
      if (destinationDocument && !hasDirectoryGrant(Uri.parse(destinationKey))) throw new IOException("目标目录授权不可用");
      if (!destinationDocument && (destination == null || !destination.isDirectory())) throw new IOException("目标目录不可用");
      if (!sourceDocument && !destinationDocument && source.isDirectory() && isInside(destination, source))
        throw new IOException("不能把文件夹复制或移动到自身内部");
      if (sourceDocument && destinationDocument
          && directoryUri(Uri.parse(sourceKey)).equals(directoryUri(Uri.parse(destinationKey))))
        throw new IOException("源目录不能复制到自身");
      String sourceName = sourceDocument ? documentName(Uri.parse(sourceKey)) : source.getName();
      Uri destinationUri = destinationDocument ? directoryUri(Uri.parse(destinationKey)) : null;
      if (destinationDocument ? documentChildExists(destinationUri, sourceName)
          : new File(destination, sourceName).exists()) throw new IOException("目标已存在同名项目：" + sourceName);
      int[] count = {0};
      if (sourceDocument) copyDocument(Uri.parse(sourceKey), destination, destinationUri, count, 0);
      else copyFile(source, destination, destinationUri, count, 0);
      if (move) {
        boolean removed = sourceDocument
            ? DocumentsContract.deleteDocument(activity.getContentResolver(), Uri.parse(sourceKey))
            : deleteTree(source);
        if (!removed) throw new IOException("目标复制完成，但无法删除源项目；两份文件均已保留");
      }
      return true;
    } catch (Exception e) {
      listener.onNotice(move ? "移动失败" : "复制失败", e.getMessage() == null ? e.toString() : e.getMessage());
      return false;
    }
  }

  private static boolean isInside(File candidate, File parent) throws IOException {
    String child = candidate.getCanonicalPath(), root = parent.getCanonicalPath();
    return child.equals(root) || child.startsWith(root + File.separator);
  }

  private void copyFile(File source, File destination, Uri documentDestination,
      int[] count, int depth) throws IOException {
    if (++count[0] > 30000 || depth > 64) throw new IOException("项目数量或目录层级超过安全范围");
    if (!source.getAbsoluteFile().equals(source.getCanonicalFile())) throw new IOException("源路径包含符号链接，已拒绝操作");
    if (source.isDirectory()) {
      if (documentDestination != null) {
        Uri target = DocumentsContract.createDocument(activity.getContentResolver(), documentDestination,
            DocumentsContract.Document.MIME_TYPE_DIR, source.getName());
        if (target == null) throw new IOException("无法创建目标目录：" + source.getName());
        File[] children = source.listFiles(); if (children == null) throw new IOException("无法读取源目录");
        for (File child : children) copyFile(child, null, target, count, depth + 1);
      } else {
        File target = new File(destination, source.getName());
        if (!target.mkdir()) throw new IOException("无法创建目标目录：" + target.getName());
        File[] children = source.listFiles(); if (children == null) throw new IOException("无法读取源目录");
        for (File child : children) copyFile(child, target, null, count, depth + 1);
      }
      return;
    }
    try (InputStream input = new FileInputStream(source)) {
      if (documentDestination == null) {
        File target = new File(destination, source.getName());
        try (OutputStream output = new FileOutputStream(target)) { transfer(input, output); }
      } else {
        Uri target = DocumentsContract.createDocument(activity.getContentResolver(), documentDestination,
            mimeType(source.getName()), source.getName());
        if (target == null) throw new IOException("目标文件创建失败");
        try (OutputStream output = activity.getContentResolver().openOutputStream(target, "w")) {
          if (output == null) throw new IOException("目标文件不可写"); transfer(input, output);
        }
      }
    }
  }

  private void copyDocument(Uri source, File destination, Uri documentDestination,
      int[] count, int depth) throws IOException {
    if (++count[0] > 30000 || depth > 64) throw new IOException("项目数量或目录层级超过安全范围");
    String mime = mime(source.toString()), name = documentName(source);
    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
      Uri targetDoc = null; File targetFile = null;
      if (documentDestination != null) targetDoc = DocumentsContract.createDocument(
          activity.getContentResolver(), documentDestination, DocumentsContract.Document.MIME_TYPE_DIR, name);
      else { targetFile = new File(destination, name); if (!targetFile.mkdir()) throw new IOException("无法创建目标目录：" + name); }
      if (documentDestination != null && targetDoc == null) throw new IOException("目标目录创建失败：" + name);
      String id = DocumentsContract.getDocumentId(source);
      Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(source, id);
      try (Cursor cursor = activity.getContentResolver().query(children,
          new String[] {DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
        if (cursor == null) throw new IOException("无法读取授权目录：" + name);
        while (cursor.moveToNext()) copyDocument(
            DocumentsContract.buildDocumentUriUsingTree(source, cursor.getString(0)), targetFile,
            targetDoc, count, depth + 1);
      }
    } else {
      try (InputStream input = activity.getContentResolver().openInputStream(source)) {
        if (input == null) throw new IOException("源文件不可读取：" + name);
        if (documentDestination != null) {
          Uri target = DocumentsContract.createDocument(activity.getContentResolver(),
              documentDestination, mime, name);
          if (target == null) throw new IOException("目标文件创建失败：" + name);
          try (OutputStream output = activity.getContentResolver().openOutputStream(target, "w")) {
            if (output == null) throw new IOException("目标文件不可写：" + name); transfer(input, output);
          }
        } else {
          File target = new File(destination, name);
          try (OutputStream output = new FileOutputStream(target)) { transfer(input, output); }
        }
      }
    }
  }

  private Uri directoryUri(Uri uri) throws IOException {
    if (DocumentsContract.isDocumentUri(activity, uri)) return uri;
    try { return DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)); }
    catch (IllegalArgumentException error) { throw new IOException("授权目录 URI 无效", error); }
  }

  private String documentName(Uri uri) throws IOException {
    try (Cursor c = activity.getContentResolver().query(uri,
        new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
      if (c != null && c.moveToFirst()) return c.getString(0);
    } catch (RuntimeException e) { throw new IOException("无法读取文档名称", e); }
    throw new IOException("无法读取文档名称");
  }

  private boolean documentChildExists(Uri parent, String name) {
    try (Cursor c = activity.getContentResolver().query(
        DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent)),
        new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
      if (c != null) while (c.moveToNext()) if (name.equalsIgnoreCase(c.getString(0))) return true;
    } catch (RuntimeException ignored) { }
    return false;
  }

  private static String mimeType(String name) {
    String ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(name);
    String type = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
    return type == null ? "application/octet-stream" : type;
  }

  private static void transfer(InputStream input, OutputStream output) throws IOException {
    byte[] buffer = new byte[65536]; int n; while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
    output.flush();
  }

  private static void copyTree(File source, File target) throws IOException {
    if (!source.getAbsoluteFile().equals(source.getCanonicalFile())) throw new IOException("源路径包含符号链接，已拒绝操作");
    if (source.isDirectory()) {
      if (!target.mkdir()) throw new IOException("无法创建目标目录：" + target.getName());
      File[] children = source.listFiles();
      if (children == null) throw new IOException("无法读取源目录");
      for (File child : children) copyTree(child, new File(target, child.getName()));
    } else {
      try (InputStream input = new FileInputStream(source); OutputStream output = new FileOutputStream(target)) {
        byte[] buffer = new byte[65536]; int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        output.flush();
      } catch (IOException error) { target.delete(); throw error; }
    }
  }

  private static boolean deleteTree(File file) {
    if (file.isDirectory()) { File[] children = file.listFiles(); if (children == null) return false; for (File child : children) if (!deleteTree(child)) return false; }
    return !file.exists() || file.delete();
  }

  public boolean createFolder(String parent, String name) {
    if (!validName(name)) return false;
    try {
      if (parent.startsWith("content:")) {
        Uri uri = Uri.parse(parent);
        if (!DocumentsContract.isDocumentUri(activity, uri))
          uri =
              DocumentsContract.buildDocumentUriUsingTree(
                  uri, DocumentsContract.getTreeDocumentId(uri));
        if (DocumentsContract.createDocument(
                activity.getContentResolver(), uri, DocumentsContract.Document.MIME_TYPE_DIR, name)
            == null) throw new IOException("设备未创建目录");
      } else if (!new File(parent, name).mkdir()) throw new IOException("目录已存在或不可写");
      return true;
    } catch (Exception e) {
      listener.onNotice("创建失败", e.getMessage());
      return false;
    }
  }

  public boolean rename(String key, String name) {
    if (!validName(name)) return false;
    try {
      if (key.startsWith("content:")) {
        if (DocumentsContract.renameDocument(activity.getContentResolver(), Uri.parse(key), name)
            == null) throw new IOException("目录提供方拒绝重命名");
      } else {
        File source = new File(key), target = new File(source.getParentFile(), name);
        if (target.exists() || !source.renameTo(target)) throw new IOException("目标已存在或没有写权限");
      }
      return true;
    } catch (Exception e) {
      listener.onNotice("重命名失败", e.getMessage());
      return false;
    }
  }

  public boolean delete(String key) {
    try {
      if (key.startsWith("content:")) {
        if (!DocumentsContract.deleteDocument(activity.getContentResolver(), Uri.parse(key)))
          throw new IOException("目录提供方拒绝删除");
      } else if (!new File(key).delete()) throw new IOException("目录非空或没有写权限；不会递归删除");
      return true;
    } catch (Exception e) {
      listener.onNotice("删除失败", e.getMessage());
      return false;
    }
  }

  private boolean validName(String name) {
    if (name.trim().isEmpty()
        || name.equals(".")
        || name.equals("..")
        || name.contains("/")
        || name.contains("\\")
        || name.indexOf(0) >= 0) {
      listener.onNotice("名称错误", "请输入普通文件名，不能包含路径分隔符。");
      return false;
    }
    return true;
  }

  public void close() {
    for (BroadcastReceiver receiver : new ArrayList<>(receivers))
      try {
        activity.unregisterReceiver(receiver);
      } catch (Exception ignored) {
      }
    receivers.clear();
  }

  static String size(long bytes) {
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1048576) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
    return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
  }
}
