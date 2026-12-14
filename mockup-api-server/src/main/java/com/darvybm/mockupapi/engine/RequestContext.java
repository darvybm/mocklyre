package com.darvybm.mockupapi.engine;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read access to the values of a matched request, as inspected by response rules. The JSON body is
 * parsed lazily and at most once.
 */
public final class RequestContext {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final IncomingRequest request;
  private final Map<String, String> pathParams;
  private Optional<JsonNode> jsonBody;

  public RequestContext(IncomingRequest request, Map<String, String> pathParams) {
    this.request = request;
    this.pathParams = Map.copyOf(pathParams);
  }

  public IncomingRequest request() {
    return request;
  }

  public Map<String, String> pathParams() {
    return pathParams;
  }

  public String header(String name) {
    return request.headers().getFirst(name);
  }

  public String queryParam(String name) {
    List<String> values = request.query().get(name);
    return values == null || values.isEmpty() ? null : values.getFirst();
  }

  public String pathParam(String name) {
    return pathParams.get(name);
  }

  /**
   * Resolves a JSON path such as {@code $.user.email} or {@code $.items[0].id} against the body.
   * Scalars are returned as text; objects and arrays as compact JSON; missing values as {@code
   * null}.
   */
  public String bodyValue(String jsonPath) {
    return JsonPaths.valueAt(jsonBody().orElse(null), jsonPath);
  }

  /** The body node at a JSON path, or {@code null} when there is none. */
  public @Nullable JsonNode bodyNode(String jsonPath) {
    return JsonPaths.nodeAt(jsonBody().orElse(null), jsonPath);
  }

  private Optional<JsonNode> jsonBody() {
    if (jsonBody == null) {
      jsonBody = parse(request.body());
    }
    return jsonBody;
  }

  private static Optional<JsonNode> parse(String body) {
    if (body == null || body.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(MAPPER.readTree(body));
    } catch (JacksonException e) {
      return Optional.empty();
    }
  }
}
