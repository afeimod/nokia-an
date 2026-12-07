package com.nokia.ultra;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bounded, cycle-safe traversal shared by internal media imports. No UI or storage grants. */
final class MediaImportScanner {
  static final int FILE_LIMIT = 3000, DIRECTORY_LIMIT = 12000;

  static final class Item {
    final String title, key, mime, identity;
    final boolean directory;

    Item(String title, String key, String mime, String identity, boolean directory) {
      this.title = title;
      this.key = key;
      this.mime = mime;
      this.identity = identity;
      this.directory = directory;
    }
  }

  interface Source {
    List<Item> children(Item parent) throws Exception;
  }

  interface Progress {
    void update(String path, int files, int directories);
  }

  static final class Result {
    final List<Item> items = new ArrayList<>();
    int files, directories, inaccessible;
    boolean limited;
  }

  static Result scan(Item root, boolean video, Source source, Progress progress) {
    Result result = new Result();
    ArrayDeque<Item> pending = new ArrayDeque<>();
    Set<String> seen = new HashSet<>(), media = new HashSet<>();
    pending.add(root);
    while (!pending.isEmpty()) {
      Item parent = pending.removeFirst();
      if (!seen.add(parent.identity)) continue;
      if (result.directories >= DIRECTORY_LIMIT) {
        result.limited = true;
        break;
      }
      result.directories++;
      try {
        List<Item> children = source.children(parent);
        if (children == null) throw new IllegalStateException("目录不可读");
        for (Item child : children) {
          if (child.directory) {
            if (pending.size() < DIRECTORY_LIMIT) pending.addLast(child);
            else result.limited = true;
          } else {
            result.files++;
            if (matches(child.mime, video) && media.add(child.identity)) result.items.add(child);
            if (result.items.size() >= FILE_LIMIT) {
              result.limited = true;
              break;
            }
          }
        }
      } catch (Exception denied) {
        result.inaccessible++;
      }
      progress.update(parent.title, result.files, result.directories);
      if (result.items.size() >= FILE_LIMIT) break;
    }
    return result;
  }

  static boolean matches(String mime, boolean video) {
    return mime != null && mime.startsWith(video ? "video/" : "audio/");
  }
}
