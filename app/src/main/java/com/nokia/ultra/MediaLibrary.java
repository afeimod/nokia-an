package com.nokia.ultra;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Persistent local playlists. Scans only app storage, granted document trees and permitted media.
 */
final class MediaLibrary {
  interface Progress {
    void update(String path, int files, int directories);
  }

  static final class Entry {
    final String title, key, mime, artist, album;
    final boolean manual;

    Entry(String title, String key, String mime, String artist, String album, boolean manual) {
      this.title = title == null || title.isEmpty() ? "未命名媒体" : title;
      this.key = key;
      this.mime = mime == null ? "application/octet-stream" : mime;
      this.artist = cleanTag(artist);
      this.album = cleanTag(album);
      this.manual = manual;
    }

    boolean isVideo() {
      return mime.startsWith("video/");
    }

    private static String cleanTag(String tag) {
      return tag == null || tag.equals("<unknown>") ? "" : tag;
    }
  }

  private static final int LIMIT = 3000;
  private final Context context;
  private final SharedPreferences prefs;
  private List<Entry> cachedEntries;

  MediaLibrary(Context context) {
    this.context = context.getApplicationContext();
    prefs = this.context.getSharedPreferences("ultra-media-library", Context.MODE_PRIVATE);
  }

  synchronized List<Entry> entries(boolean video) {
    ArrayList<Entry> result = new ArrayList<>();
    for (Entry entry : all()) if (entry.isVideo() == video) result.add(entry);
    Collections.sort(result, (a, b) -> a.title.compareToIgnoreCase(b.title));
    return result;
  }

  synchronized Entry find(String key) {
    for (Entry entry : all()) if (entry.key.equals(key)) return entry;
    return null;
  }

  synchronized void add(Entry entry) {
    LinkedHashMap<String, Entry> merged = new LinkedHashMap<>();
    for (Entry old : all()) merged.put(old.key, old);
    merged.put(entry.key, entry);
    save(new ArrayList<>(merged.values()));
  }

  synchronized void remove(String key) {
    ArrayList<Entry> result = new ArrayList<>();
    for (Entry entry : all()) if (!entry.key.equals(key)) result.add(entry);
    save(result);
    Set<String> custom = new HashSet<>(prefs.getStringSet("custom", Collections.emptySet()));
    custom.remove(key);
    prefs.edit().putStringSet("custom", custom).apply();
  }

  synchronized boolean isCustom(String key) {
    return prefs.getStringSet("custom", Collections.emptySet()).contains(key);
  }

  synchronized void toggleCustom(String key) {
    Set<String> values = new HashSet<>(prefs.getStringSet("custom", Collections.emptySet()));
    if (!values.remove(key)) values.add(key);
    prefs.edit().putStringSet("custom", values).apply();
  }

  synchronized List<Entry> custom(boolean video) {
    Set<String> selected = prefs.getStringSet("custom", Collections.emptySet());
    ArrayList<Entry> result = new ArrayList<>();
    for (Entry entry : entries(video)) if (selected.contains(entry.key)) result.add(entry);
    return result;
  }

  synchronized void recordPlayed(String key) {
    try {
      JSONArray old = new JSONArray(prefs.getString("recent", "[]"));
      JSONArray updated = new JSONArray();
      updated.put(key);
      for (int i = 0; i < old.length() && updated.length() < 50; i++) {
        String value = old.optString(i);
        if (!value.equals(key)) updated.put(value);
      }
      prefs.edit().putString("recent", updated.toString()).apply();
    } catch (JSONException ignored) {
      prefs.edit().putString("recent", new JSONArray().put(key).toString()).apply();
    }
  }

  synchronized List<Entry> recent(boolean video) {
    ArrayList<Entry> result = new ArrayList<>();
    try {
      JSONArray data = new JSONArray(prefs.getString("recent", "[]"));
      for (int i = 0; i < data.length(); i++) {
        Entry entry = find(data.optString(i));
        if (entry != null && entry.isVideo() == video) result.add(entry);
      }
    } catch (JSONException ignored) {
    }
    return result;
  }

  Entry describe(Uri uri, boolean manual) {
    String key = "file".equals(uri.getScheme()) ? uri.getPath() : uri.toString();
    String title = uri.getLastPathSegment();
    String mime = null;
    if ("content".equals(uri.getScheme())) {
      mime = context.getContentResolver().getType(uri);
      try (Cursor c =
          context
              .getContentResolver()
              .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
        if (c != null && c.moveToFirst()) title = c.getString(0);
      } catch (RuntimeException ignored) {
      }
    }
    if (mime == null || mime.equals("application/octet-stream")) mime = mediaMime(title);
    if (key == null || mime == null) return null;
    return new Entry(title, key, mime, "", "", manual);
  }

  void scan(boolean video, List<File> roots, List<Uri> trees, Progress progress) {
    LinkedHashMap<String, Entry> discovered = new LinkedHashMap<>();
    scanMediaStore(video, discovered);
    Set<String> visited = new HashSet<>();
    ArrayDeque<File> queue = new ArrayDeque<>(roots);
    int files = discovered.size(), directories = 0;
    while (!queue.isEmpty() && discovered.size() < LIMIT && directories < 12000) {
      File directory = queue.removeFirst();
      try {
        if (!visited.add(directory.getCanonicalPath())) continue;
      } catch (IOException ignored) {
        continue;
      }
      directories++;
      File[] children = directory.listFiles();
      if (children == null) continue;
      for (File child : children) {
        if (child.isDirectory()) {
          if (!child.getName().startsWith(".") && queue.size() < 12000) queue.add(child);
        } else {
          files++;
          String mime = mediaMime(child.getName());
          if (mime != null && mime.startsWith(video ? "video/" : "audio/")) {
            String key = child.getAbsolutePath();
            discovered.put(key, new Entry(child.getName(), key, mime, "", "", false));
            if (discovered.size() >= LIMIT) break;
          }
        }
      }
      if (directories % 8 == 1) progress.update(directory.getName(), files, directories);
    }
    Set<String> seenDocuments = new HashSet<>();
    for (Uri tree : trees) {
      if (discovered.size() >= LIMIT) break;
      ArrayDeque<Uri> documents = new ArrayDeque<>();
      documents.add(tree);
      while (!documents.isEmpty() && discovered.size() < LIMIT && directories < 12000) {
        Uri parent = documents.removeFirst();
        String id;
        try {
          id =
              DocumentsContract.isDocumentUri(context, parent)
                  ? DocumentsContract.getDocumentId(parent)
                  : DocumentsContract.getTreeDocumentId(parent);
        } catch (IllegalArgumentException ignored) {
          continue;
        }
        if (!seenDocuments.add(parent.getAuthority() + ":" + id)) continue;
        directories++;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        try (Cursor c =
            context
                .getContentResolver()
                .query(
                    children,
                    new String[] {
                      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                      DocumentsContract.Document.COLUMN_MIME_TYPE
                    },
                    null,
                    null,
                    null)) {
          if (c != null)
            while (c.moveToNext() && discovered.size() < LIMIT) {
              String name = c.getString(1), mime = c.getString(2);
              Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0));
              if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                if (documents.size() < 12000) documents.add(uri);
              } else {
                files++;
                if (mime == null || mime.equals("application/octet-stream")) mime = mediaMime(name);
                if (mime != null && mime.startsWith(video ? "video/" : "audio/")) {
                  String key = uri.toString();
                  discovered.put(key, new Entry(name, key, mime, "", "", false));
                }
              }
            }
        } catch (RuntimeException ignored) {
        }
        if (directories % 8 == 1) progress.update(id, files, directories);
      }
    }
    synchronized (this) {
      ArrayList<Entry> merged = new ArrayList<>();
      for (Entry old : all()) {
        if (old.isVideo() != video) merged.add(old);
        else if (old.manual) discovered.put(old.key, old);
      }
      merged.addAll(discovered.values());
      save(merged);
    }
    progress.update(discovered.size() >= LIMIT ? "已达到 3000 首上限" : "扫描完成", files, directories);
  }

  static final class ImportResult {
    final int added, duplicates;
    final MediaImportScanner.Result scan;

    ImportResult(int added, int duplicates, MediaImportScanner.Result scan) {
      this.added = added;
      this.duplicates = duplicates;
      this.scan = scan;
    }
  }

  ImportResult importSelection(
      MediaImportScanner.Item selected,
      boolean folder,
      boolean video,
      MediaImportScanner.Source source,
      Progress progress) {
    MediaImportScanner.Result scanned;
    if (folder) {
      scanned = MediaImportScanner.scan(selected, video, source, progress::update);
    } else {
      scanned = new MediaImportScanner.Result();
      scanned.files = 1;
      if (MediaImportScanner.matches(selected.mime, video)) scanned.items.add(selected);
    }
    synchronized (this) {
      LinkedHashMap<String, Entry> merged = new LinkedHashMap<>();
      int categorySize = 0;
      for (Entry old : all()) {
        merged.put(mediaIdentity(old.key), old);
        if (old.isVideo() == video) categorySize++;
      }
      int added = 0, duplicates = 0;
      for (MediaImportScanner.Item item : scanned.items) {
        String identity = mediaIdentity(item.key);
        if (merged.containsKey(identity)) {
          Entry old = merged.get(identity);
          if (!old.manual)
            merged.put(identity, new Entry(old.title, old.key, old.mime, old.artist, old.album, true));
          duplicates++;
          continue;
        }
        if (categorySize >= LIMIT) {
          scanned.limited = true;
          break;
        }
        merged.put(identity, new Entry(item.title, item.key, item.mime, "", "", true));
        added++;
        categorySize++;
      }
      save(new ArrayList<>(merged.values()));
      return new ImportResult(added, duplicates, scanned);
    }
  }

  /** Documents from overlapping grants and local aliases represent one library item. */
  static String mediaIdentity(String key) {
    try {
      if (key.startsWith("content:")) {
        Uri uri = Uri.parse(key);
        if (uri.getPathSegments().contains("document"))
          return "document:" + uri.getAuthority() + ":" + DocumentsContract.getDocumentId(uri);
        return key;
      }
      File file = key.startsWith("file:") ? new File(Uri.parse(key).getPath()) : new File(key);
      return file.getCanonicalPath();
    } catch (IOException | IllegalArgumentException ignored) {
      return key;
    }
  }

  private void scanMediaStore(boolean video, LinkedHashMap<String, Entry> result) {
    String permission =
        Build.VERSION.SDK_INT >= 33
            ? (video ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_MEDIA_AUDIO)
            : Manifest.permission.READ_EXTERNAL_STORAGE;
    if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return;
    Uri collection =
        video
            ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    String[] projection =
        video
            ? new String[] {
              MediaStore.MediaColumns._ID,
              MediaStore.MediaColumns.DISPLAY_NAME,
              MediaStore.MediaColumns.MIME_TYPE
            }
            : new String[] {
              MediaStore.MediaColumns._ID,
              MediaStore.MediaColumns.DISPLAY_NAME,
              MediaStore.MediaColumns.MIME_TYPE,
              MediaStore.Audio.Media.ARTIST,
              MediaStore.Audio.Media.ALBUM
            };
    try (Cursor c = context.getContentResolver().query(collection, projection, null, null, null)) {
      if (c == null) return;
      while (c.moveToNext() && result.size() < LIMIT) {
        String mime = c.getString(2);
        if (mime == null || !mime.startsWith(video ? "video/" : "audio/")) continue;
        String key = ContentUris.withAppendedId(collection, c.getLong(0)).toString();
        result.put(
            key,
            new Entry(
                c.getString(1),
                key,
                mime,
                video ? "" : c.getString(3),
                video ? "" : c.getString(4),
                false));
      }
    } catch (RuntimeException ignored) {
    }
  }

  static String mediaMime(String name) {
    if (name == null) return null;
    int dot = name.lastIndexOf('.');
    if (dot < 0) return null;
    String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
    String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
    if (mime != null && (mime.startsWith("audio/") || mime.startsWith("video/"))) return mime;
    switch (extension) {
      case "mp3":
        return "audio/mpeg";
      case "m4a":
      case "aac":
        return "audio/mp4";
      case "flac":
        return "audio/flac";
      case "ogg":
      case "opus":
        return "audio/ogg";
      case "wav":
        return "audio/wav";
      case "amr":
        return "audio/amr";
      case "mid":
      case "midi":
        return "audio/midi";
      case "mp4":
      case "m4v":
        return "video/mp4";
      case "3gp":
        return "video/3gpp";
      case "mkv":
        return "video/x-matroska";
      case "webm":
        return "video/webm";
      default:
        return null;
    }
  }

  private List<Entry> all() {
    if (cachedEntries != null) return cachedEntries;
    ArrayList<Entry> result = new ArrayList<>();
    try {
      JSONArray values = new JSONArray(prefs.getString("entries", "[]"));
      for (int i = 0; i < values.length() && i < LIMIT * 2; i++) {
        JSONObject entry = values.optJSONObject(i);
        if (entry == null || entry.optString("key").isEmpty()) continue;
        result.add(
            new Entry(
                entry.optString("title"),
                entry.optString("key"),
                entry.optString("mime"),
                entry.optString("artist"),
                entry.optString("album"),
                entry.optBoolean("manual")));
      }
    } catch (JSONException ignored) {
    }
    cachedEntries = Collections.unmodifiableList(result);
    return cachedEntries;
  }

  private void save(List<Entry> entries) {
    JSONArray result = new JSONArray();
    for (Entry entry : entries) {
      if (result.length() >= LIMIT * 2) break;
      try {
        result.put(
            new JSONObject()
                .put("title", entry.title)
                .put("key", entry.key)
                .put("mime", entry.mime)
                .put("artist", entry.artist)
                .put("album", entry.album)
                .put("manual", entry.manual));
      } catch (JSONException ignored) {
      }
    }
    cachedEntries =
        Collections.unmodifiableList(
            new ArrayList<>(entries.subList(0, Math.min(entries.size(), LIMIT * 2))));
    prefs.edit().putString("entries", result.toString()).apply();
  }
}
