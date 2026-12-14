package com.darvybm.mockupapi.engine;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** The JSON paths rules read, such as {@code $.user.email} or {@code $.items[0].id}. */
public final class JsonPaths {

  private static final Pattern TOKEN = Pattern.compile("\\.([A-Za-z_][A-Za-z0-9_-]*)|\\[(\\d+)]");

  private JsonPaths() {}

  /**
   * The value at a path: scalars as text, objects and arrays as compact JSON, and {@code null} when
   * there is nothing there, it is null, or the path is not one.
   */
  public static @Nullable String valueAt(@Nullable JsonNode root, String path) {
    JsonNode node = nodeAt(root, path);
    if (node == null) {
      return null;
    }
    return node.isValueNode() ? node.asString() : node.toString();
  }

  /** The node at a path, or {@code null} when there is nothing there, it is null, or no path. */
  public static @Nullable JsonNode nodeAt(@Nullable JsonNode root, String path) {
    if (root == null || !path.startsWith("$")) {
      return null;
    }
    JsonNode node = root;
    Matcher token = TOKEN.matcher(path);
    int position = 1;
    while (position < path.length()) {
      if (!token.find(position) || token.start() != position) {
        return null;
      }
      node =
          token.group(1) != null
              ? (node.isObject() ? node.get(token.group(1)) : null)
              : (node.isArray() ? node.get(Integer.parseInt(token.group(2))) : null);
      if (node == null || node.isMissingNode()) {
        return null;
      }
      position = token.end();
    }
    return node.isNull() ? null : node;
  }
}
