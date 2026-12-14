package com.darvybm.mockupapi.engine;

import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.enums.ResourceOperation;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Finds the resource route a request is for: {@code GET /books} lists, {@code POST /books} creates,
 * and {@code GET|PUT|PATCH|DELETE /books/{id}} work on one record, each only when the resource
 * answers that operation.
 */
final class ResourceRoutes {

  sealed interface Match {}

  /** No resource has this path. */
  record None() implements Match {}

  /** A resource has the path, but not for this method. */
  record WrongMethod(Set<String> allowedMethods) implements Match {}

  record Found(MockResource resource, ResourceOperation operation, @Nullable String recordKey)
      implements Match {}

  private ResourceRoutes() {}

  static Match match(List<MockResource> resources, @Nullable String method, String path) {
    for (MockResource resource : resources) {
      String base = resource.getBasePath();
      boolean collection = path.equals(base) || path.equals(base + "/");
      String key = null;
      if (!collection) {
        if (!path.startsWith(base + "/")) {
          continue;
        }
        String rest = path.substring(base.length() + 1);
        if (rest.isEmpty() || rest.contains("/")) {
          continue;
        }
        key = URLDecoder.decode(rest, StandardCharsets.UTF_8);
      }
      Set<String> allowed = new TreeSet<>();
      for (ResourceOperation operation : resource.getOperations()) {
        if (operation.onRecord() == !collection) {
          if (operation.method().equals(method)) {
            return new Found(resource, operation, key);
          }
          allowed.add(operation.method());
        }
      }
      if (!allowed.isEmpty()) {
        return new WrongMethod(allowed);
      }
    }
    return new None();
  }
}
