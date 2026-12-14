package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.enums.PortableKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A MockupAPI document: one piece of a project, or a whole project with its pieces. Pieces point to
 * each other by path or name, never by id, so a document from one project works in another.
 *
 * <pre>
 *   mockupapi: 1
 *   kind: resource
 *   spec: { name: Capturas, basePath: /captures, fields: [...] }
 *   records: [...]
 * </pre>
 *
 * Reading checks the envelope and what tells each piece apart; everything else in a spec is checked
 * by the same rules that create the piece.
 *
 * @param project the project's spec; null for a document of one piece
 */
public record PortableDocument(@Nullable ObjectNode project, List<Piece> pieces) {

  public static final int VERSION = 1;

  /** The order pieces are created in, so what they point to exists first. */
  public static final List<PortableKind> ORDER =
      List.of(
          PortableKind.CONNECTION,
          PortableKind.RESOURCE,
          PortableKind.ENDPOINT,
          PortableKind.STREAM,
          PortableKind.WEBHOOK,
          PortableKind.SCENARIO,
          PortableKind.SEQUENCE);

  private static final Set<String> METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

  /** One piece: its kind and spec, and a resource's records when it carries them. */
  public record Piece(PortableKind kind, ObjectNode spec, @Nullable ArrayNode records) {

    /** What tells it apart in a project: its path, method and path, slug or name. */
    public String ref() {
      return switch (kind) {
        case RESOURCE -> text(spec, "basePath");
        case ENDPOINT -> text(spec, "method") + " " + text(spec, "pathTemplate");
        case STREAM -> text(spec, "path");
        case SCENARIO -> text(spec, "slug");
        default -> name();
      };
    }

    public String key() {
      return kind.key() + ":" + ref();
    }

    public String name() {
      return text(spec, "name");
    }
  }

  public boolean isProject() {
    return project != null;
  }

  /** The pieces in the order they are created. */
  public List<Piece> ordered() {
    return pieces.stream()
        .sorted(Comparator.comparingInt(piece -> ORDER.indexOf(piece.kind())))
        .toList();
  }

  // ------------------------------------------------------------------ reading

  /** Reads a parsed document, failing with every problem of its envelope at once. */
  public static PortableDocument of(JsonNode root) {
    List<InvalidField> problems = new ArrayList<>();
    if (!root.isObject()) {
      throw InvalidFieldsException.of("document", "must be an object");
    }
    JsonNode version = root.path("mockupapi");
    if (!version.isIntegralNumber() || version.asInt() != VERSION) {
      problems.add(new InvalidField("mockupapi", "must be " + VERSION));
    }
    String kind = root.path("kind").isString() ? root.path("kind").asString() : "";
    PortableDocument document = null;
    if (kind.equals("project")) {
      ObjectNode spec = named(root.get("spec"), "spec", problems);
      JsonNode items = root.path("items");
      List<Piece> pieces = new ArrayList<>();
      if (!items.isArray()) {
        problems.add(new InvalidField("items", "must be a list"));
      } else {
        for (int i = 0; i < items.size(); i++) {
          Piece piece = piece(items.get(i), "items." + i + ".", problems);
          if (piece != null) {
            pieces.add(piece);
          }
        }
      }
      document = spec == null ? null : new PortableDocument(spec, pieces);
    } else {
      Piece piece = piece(root, "", problems);
      document = piece == null ? null : new PortableDocument(null, List.of(piece));
    }
    if (!problems.isEmpty() || document == null) {
      throw new InvalidFieldsException(problems);
    }
    return document;
  }

  private static @Nullable Piece piece(JsonNode node, String at, List<InvalidField> problems) {
    if (!node.isObject()) {
      problems.add(
          new InvalidField(
              at.isEmpty() ? "document" : at.substring(0, at.length() - 1), "must be an object"));
      return null;
    }
    String key = node.path("kind").isString() ? node.path("kind").asString() : "";
    PortableKind kind = ORDER.stream().filter(k -> k.key().equals(key)).findFirst().orElse(null);
    if (kind == null) {
      problems.add(
          new InvalidField(
              at + "kind",
              "must be one of project, "
                  + String.join(", ", ORDER.stream().map(PortableKind::key).toList())));
      return null;
    }
    int before = problems.size();
    ObjectNode spec = named(node.get("spec"), at + "spec", problems);
    if (spec == null) {
      return null;
    }
    String in = at + "spec.";
    switch (kind) {
      case RESOURCE -> path(spec, "basePath", in, problems);
      case ENDPOINT -> {
        path(spec, "pathTemplate", in, problems);
        if (!METHODS.contains(text(spec, "method"))) {
          problems.add(new InvalidField(in + "method", "must be GET, POST, PUT, PATCH or DELETE"));
        }
      }
      case STREAM -> path(spec, "path", in, problems);
      case SCENARIO -> filled(spec, "slug", in, problems);
      case SEQUENCE -> {
        if (!spec.path("steps").isArray()) {
          problems.add(new InvalidField(in + "steps", "must be a list"));
        }
      }
      case CONNECTION -> filled(spec, "kind", in, problems);
      default -> {
        // A webhook is told apart by its name alone.
      }
    }
    ArrayNode records = null;
    if (kind == PortableKind.RESOURCE && node.has("records") && !node.get("records").isNull()) {
      JsonNode list = node.get("records");
      boolean objects = list.isArray();
      for (JsonNode record : list) {
        objects &= record.isObject();
      }
      if (objects) {
        records = (ArrayNode) list;
      } else {
        problems.add(new InvalidField(at + "records", "must be a list of objects"));
      }
    }
    return problems.size() == before ? new Piece(kind, spec, records) : null;
  }

  private static @Nullable ObjectNode named(
      @Nullable JsonNode spec, String at, List<InvalidField> problems) {
    if (spec == null || !spec.isObject()) {
      problems.add(new InvalidField(at, "must be an object"));
      return null;
    }
    if (text(spec, "name").isEmpty()) {
      problems.add(new InvalidField(at + ".name", "must not be empty"));
    }
    return (ObjectNode) spec;
  }

  private static void path(ObjectNode spec, String key, String at, List<InvalidField> problems) {
    if (!text(spec, key).startsWith("/")) {
      problems.add(new InvalidField(at + key, "must start with /"));
    }
  }

  private static void filled(ObjectNode spec, String key, String at, List<InvalidField> problems) {
    if (text(spec, key).isEmpty()) {
      problems.add(new InvalidField(at + key, "must not be empty"));
    }
  }

  /** A text property, or empty when it is missing or not text. */
  static String text(JsonNode node, String key) {
    JsonNode value = node.path(key);
    return value.isString() ? value.asString() : "";
  }
}
