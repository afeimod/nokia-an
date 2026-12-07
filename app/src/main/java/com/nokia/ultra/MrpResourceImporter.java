package com.nokia.ultra;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Bounded directory import; storage owns per-file atomic commits and existing-save protection. */
final class MrpResourceImporter {
  interface Node {
    String name();
    boolean directory();
    List<Node> children() throws IOException;
    InputStream open() throws IOException;
  }
  interface Sink {
    boolean copy(String relativePath, InputStream input) throws IOException;
  }
  static final class Result {
    int imported;
    int retained;
    int visited;
    String sourceName;
    String summary() { return "导入 " + imported + " 个文件，保留已有 " + retained + " 个文件。"; }
  }
  private static final int MAX_NODES = 32768;
  private static final int MAX_FILES = 8192;
  private static final int MAX_DEPTH = 32;

  static Result copy(Node selected, Sink sink) throws IOException {
    if (selected == null || !selected.directory()) throw new IOException("请选择 mythroad 资源文件夹。");
    Result result = new Result();
    Node root = selected;
    if (!"mythroad".equalsIgnoreCase(selected.name())) {
      for (Node child : checkedChildren(selected)) {
        if (child.directory() && "mythroad".equalsIgnoreCase(child.name())) {
          if (root != selected) throw new IOException("存在多个同名 mythroad 文件夹，请直接选择需要的目录。");
          root = child;
        }
      }
    }
    result.sourceName = root.name();
    copyChildren(root, "", 0, sink, result);
    return result;
  }

  private static List<Node> checkedChildren(Node node) throws IOException {
    List<Node> children = node.children();
    if (children == null) throw new IOException("无法读取资源目录。");
    if (children.size() > MAX_NODES) throw new IOException("资源目录条目过多，请选择具体的 mythroad 目录。");
    return children;
  }

  private static void copyChildren(Node directory, String prefix, int depth, Sink sink, Result result)
      throws IOException {
    if (depth > MAX_DEPTH) throw new IOException("资源目录层级超过 32 层。");
    for (Node child : checkedChildren(directory)) {
      if (++result.visited > MAX_NODES) throw new IOException("资源目录条目超过上限。");
      String name = child.name();
      if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
          || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0)
        throw new IOException("资源目录包含无效文件名。");
      for (int n = 0; n < name.length(); n++)
        if (Character.isISOControl(name.charAt(n))) throw new IOException("资源文件名包含控制字符。");
      String path = prefix + name;
      if (child.directory()) copyChildren(child, path + "/", depth + 1, sink, result);
      else {
        if (result.imported + result.retained >= MAX_FILES) throw new IOException("资源文件超过 8192 个。");
        try (InputStream input = child.open()) {
          if (input == null) throw new IOException("无法打开资源文件：" + path);
          if (sink.copy(path, input)) result.imported++;
          else result.retained++;
        }
      }
    }
  }
}
