package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.dto.response.PortableWarning;
import com.darvybm.mocklyre.model.enums.PortableKind;
import com.darvybm.mocklyre.model.enums.PortableWarningCode;
import com.darvybm.mocklyre.webhook.WebhookJson;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the translators of other formats (OpenAPI, Postman, cURL) have in common: they make the
 * specs of a Mocklyre document, endpoint by endpoint, so the import reviews them as it reviews its
 * own. Paths become templates a p-endpoint takes, and each endpoint is kept once per method and
 * path.
 */
final class ImportedPieces {

  static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");
  static final String JSON = "application/json";

  /** The header a request sends to get a documented response other than the default one. */
  static final String PREFER = "Prefer";

  private static final int MAX_NAME = 100;
  private static final int MAX_DESCRIPTION = 1000;
  private static final int MAX_BODY = 60_000;
  private static final int MAX_RESPONSES = 20;
  private static final int MAX_SEGMENTS = 20;

  private static final Pattern PARAM =
      Pattern.compile("^(?:\\{\\{\\s*([^{}]+?)\\s*}}|\\{([^{}]+)}|:([^/]+))$");

  private final JsonMapper mapper;
  private final WebhookJson printer;
  private final Map<String, PortableDocument.Piece> pieces = new LinkedHashMap<>();
  private final List<PortableWarning> warnings = new ArrayList<>();

  ImportedPieces(JsonMapper mapper, WebhookJson printer) {
    this.mapper = mapper;
    this.printer = printer;
  }

  /** A response to add to an endpoint. */
  record Response(
      String name, int status, String contentType, String body, @Nullable ObjectNode source) {}

  // ------------------------------------------------------------------ building

  /**
   * Adds an endpoint, unless one with the same method and path came first. The first response is
   * the default; each other one answers when the request sends "Prefer: code=STATUS".
   */
  void endpoint(
      String name,
      @Nullable String description,
      String method,
      String path,
      @Nullable String collection,
      List<Response> responses) {
    String upper = method.toUpperCase(java.util.Locale.ROOT);
    if (!METHODS.contains(upper)) {
      skip(upper + " " + path, "method not supported");
      return;
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", cut(name.isBlank() ? upper + " " + path : name.strip(), MAX_NAME));
    spec.put("description", description == null ? "" : cut(description.strip(), MAX_DESCRIPTION));
    spec.put("method", upper);
    spec.put("pathTemplate", path);
    spec.put("enabled", true);
    spec.putNull("expiresAt");
    spec.put("authMode", "INHERIT");
    spec.putNull("auth");
    var list = spec.putArray("responses");
    List<Response> kept =
        responses.isEmpty()
            ? List.of(new Response("OK", 200, JSON, "{}", null))
            : responses.subList(0, Math.min(responses.size(), MAX_RESPONSES));
    Set<Integer> statuses = new HashSet<>();
    for (int i = 0; i < kept.size(); i++) {
      Response response = kept.get(i);
      boolean first = i == 0;
      if (!first && !statuses.add(response.status())) {
        continue;
      }
      statuses.add(response.status());
      ObjectNode written = list.addObject();
      written.put(
          "name",
          cut(
              response.name().isBlank() ? reason(response.status()) : response.name().strip(),
              MAX_NAME));
      written.put("defaultResponse", first);
      written.put("priority", first ? 0 : i);
      written.put("matchMode", "ALL");
      written.put("statusCode", response.status());
      written.put("contentType", response.contentType());
      written.putObject("headers");
      written.put("body", fitted(response.body(), response.contentType()));
      written.put("templated", false);
      written.put("delayMinMs", 0);
      written.put("delayMaxMs", 0);
      written.put("failureRate", 0);
      written.putNull("failureStatusCode");
      var rules = written.putArray("rules");
      if (!first) {
        ObjectNode rule = rules.addObject();
        rule.put("source", "HEADER");
        rule.put("key", PREFER);
        rule.put("operator", "CONTAINS");
        rule.put("value", "code=" + response.status());
      }
      written.set("source", response.source());
    }
    String trimmed = collection == null ? "" : collection.strip().replaceAll("\\s+", " ");
    spec.put("collection", trimmed.isEmpty() ? null : cut(trimmed, MAX_NAME));
    PortableDocument.Piece piece = new PortableDocument.Piece(PortableKind.ENDPOINT, spec, null);
    pieces.putIfAbsent(piece.key(), piece);
  }

  /** Adds a resource spec as it is. */
  void resource(ObjectNode spec) {
    PortableDocument.Piece piece = new PortableDocument.Piece(PortableKind.RESOURCE, spec, null);
    pieces.putIfAbsent(piece.key(), piece);
  }

  /** Something of the document that has no place in Mocklyre. */
  void skip(String item, String detail) {
    warnings.add(new PortableWarning(PortableWarningCode.SKIPPED_OPERATION, item, detail));
  }

  List<PortableWarning> warnings() {
    return List.copyOf(warnings);
  }

  /** The document: a project named after the source, with the pieces found. */
  PortableDocument document(String projectName, @Nullable String description) {
    ObjectNode project = mapper.createObjectNode();
    String name = projectName.isBlank() ? "Importado" : cut(projectName.strip(), MAX_NAME);
    project.put("name", name);
    if (description != null && !description.isBlank()) {
      project.put("description", cut(description.strip(), MAX_DESCRIPTION));
    }
    project.putNull("settings");
    return new PortableDocument(project, List.copyOf(pieces.values()));
  }

  // ------------------------------------------------------------------ paths

  /**
   * A path as a p-endpoint template: "{id}", ":id" and "{{id}}" become "{id}", characters a route
   * cannot have become "-", and the query and a trailing slash go.
   */
  static String template(String raw) {
    String path = raw.replaceAll("[?#].*$", "");
    List<String> segments = new ArrayList<>();
    Set<String> names = new HashSet<>();
    for (String segment : path.split("/")) {
      if (segment.isBlank() || segments.size() == MAX_SEGMENTS) {
        continue;
      }
      Matcher param = PARAM.matcher(segment.strip());
      if (param.matches()) {
        String name = paramName(firstGroup(param));
        String unique = name;
        for (int n = 2; !names.add(unique); n++) {
          unique = name + n;
        }
        segments.add("{" + unique + "}");
      } else {
        String literal = segment.replaceAll("[^A-Za-z0-9._~-]+", "-").replaceAll("^-+|-+$", "");
        if (!literal.isEmpty()) {
          segments.add(literal);
        }
      }
    }
    return segments.isEmpty() ? "/" : "/" + String.join("/", segments);
  }

  private static String firstGroup(Matcher matcher) {
    for (int group = 1; group <= matcher.groupCount(); group++) {
      if (matcher.group(group) != null) {
        return matcher.group(group);
      }
    }
    return "param";
  }

  /** A parameter name a template takes: letters, digits and "_", starting with a letter. */
  static String paramName(String raw) {
    String name = raw.strip().replaceAll("[^A-Za-z0-9_]+", "_").replaceAll("^_+|_+$", "");
    if (name.isEmpty()) {
      return "param";
    }
    return Character.isLetter(name.charAt(0)) ? name : "p" + name;
  }

  // ------------------------------------------------------------------ bodies

  /** JSON written as the app writes it, indented with two spaces. */
  String pretty(JsonNode value) {
    return printer.pretty(value);
  }

  boolean isJson(String text) {
    if (text.isBlank()) {
      return false;
    }
    try {
      mapper.readTree(text);
      return true;
    } catch (JacksonException e) {
      return false;
    }
  }

  static boolean isJsonType(String contentType) {
    String lower = contentType.toLowerCase(java.util.Locale.ROOT);
    return lower.contains("json");
  }

  /** A body that fits: one too long for a response gives way to an empty one. */
  private static String fitted(String body, String contentType) {
    if (body.length() <= MAX_BODY) {
      return body;
    }
    return isJsonType(contentType) ? "{}" : "";
  }

  static String reason(int status) {
    HttpStatus known = HttpStatus.resolve(status);
    return known == null ? String.valueOf(status) : known.getReasonPhrase();
  }

  static String cut(String text, int max) {
    return text.length() <= max ? text : text.substring(0, max).strip();
  }
}
