package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.datagen.RecordGenerator;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.model.enums.DataLocale;
import com.darvybm.mocklyre.model.enums.FieldType;
import com.darvybm.mocklyre.portability.ImportedPieces.Response;
import com.darvybm.mocklyre.webhook.WebhookJson;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import net.datafaker.Faker;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * OpenAPI 3.x and Swagger 2.0 as a Mocklyre document. Each operation becomes a p-endpoint that
 * answers its documented responses, with the document's examples or, without them, an example made
 * from the schema. Tags become collections.
 *
 * <p>When a collection and its records are both described, such as GET /pets returning a list of
 * Pet and GET /pets/{petId} returning one, the records become a resource that only holds data, and
 * the operations on them become p-endpoints that read and change it: the mock then keeps what is
 * created, as the real API would.
 */
@Component
@RequiredArgsConstructor
public class OpenApiImport {

  private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete");
  private static final Set<String> OTHER_METHODS = Set.of("head", "options", "trace");
  private static final Pattern RESOURCE_PATH = Pattern.compile("^(?:/[A-Za-z0-9._~-]+)+$");
  private static final Pattern ONE_PARAM = Pattern.compile("^(/.+)/\\{(\\w+)}$");
  private static final Set<FieldType> ID_TYPES =
      Set.of(FieldType.INTEGER, FieldType.UUID, FieldType.STRING);
  private static final int MAX_FIELDS = 50;
  private static final long SEED = 42;

  private final JsonMapper mapper;
  private final WebhookJson printer;
  private final RecordGenerator generator;

  /** Whether the document is OpenAPI 3.x or Swagger 2.0. */
  public static boolean isOpenApi(JsonNode tree) {
    return tree.path("openapi").asString("").startsWith("3.") || isSwagger(tree);
  }

  public static boolean isSwagger(JsonNode tree) {
    return tree.path("swagger").asString("").startsWith("2.");
  }

  /** One operation of the document, with the template of its path. */
  private record Operation(String method, String path, JsonNode node, JsonNode pathItem) {}

  public Translated translate(JsonNode document) {
    boolean swagger = isSwagger(document);
    SchemaFields schemas = new SchemaFields(mapper, document);
    ImportedPieces pieces = new ImportedPieces(mapper, printer);
    Faker faker = RecordGenerator.faker(DataLocale.ES_MX, new Random(SEED));
    Map<String, Map<String, Operation>> byPath = new LinkedHashMap<>();
    document
        .path("paths")
        .properties()
        .forEach(entry -> {
          JsonNode item = schemas.resolve(entry.getValue());
          String path = ImportedPieces.template(entry.getKey());
          item.properties()
              .forEach(op -> {
                String method = op.getKey().toLowerCase(Locale.ROOT);
                if (METHODS.contains(method)) {
                  byPath
                      .computeIfAbsent(path, key -> new LinkedHashMap<>())
                      .putIfAbsent(method, new Operation(method, path, op.getValue(), item));
                } else if (OTHER_METHODS.contains(method)) {
                  pieces.skip(method.toUpperCase(Locale.ROOT) + " " + path, "method not supported");
                }
              });
        });
    Example examples = new Example(schemas, faker, swagger, document);
    Set<Operation> sourced = new java.util.HashSet<>();
    for (Map.Entry<String, Map<String, Operation>> entry : byPath.entrySet()) {
      Matcher one = ONE_PARAM.matcher(entry.getKey());
      if (!one.matches()) {
        continue;
      }
      Map<String, Operation> collection = byPath.get(one.group(1));
      if (collection != null) {
        resource(
                one.group(1), one.group(2), collection, entry.getValue(), schemas, examples, pieces)
            .forEach(sourced::add);
      }
    }
    for (Map<String, Operation> operations : byPath.values()) {
      for (Operation operation : operations.values()) {
        if (!sourced.contains(operation)) {
          pieces.endpoint(
              name(operation),
              description(operation),
              operation.method(),
              operation.path(),
              tag(operation),
              responses(operation, examples, false));
        }
      }
    }
    JsonNode info = document.path("info");
    return new Translated(
        pieces.document(info.path("title").asString(""), info.path("description").asString(null)),
        pieces.warnings());
  }

  // ------------------------------------------------------------------ resources

  /**
   * A collection and its records as a resource with p-endpoints that read it, when the list and the
   * record share a schema of an object. The operations it takes; none when it does not fit.
   */
  private List<Operation> resource(
      String basePath,
      String param,
      Map<String, Operation> onList,
      Map<String, Operation> onRecord,
      SchemaFields schemas,
      Example examples,
      ImportedPieces pieces) {
    Operation list = onList.get("get");
    Operation get = onRecord.get("get");
    if (list == null || get == null || !RESOURCE_PATH.matcher(basePath).matches()) {
      return List.of();
    }
    JsonNode listSchema = examples.successSchema(list.node());
    JsonNode oneSchema = examples.successSchema(get.node());
    if (listSchema == null || oneSchema == null) {
      return List.of();
    }
    JsonNode listed = schemas.schema(listSchema);
    JsonNode items = null;
    if (SchemaFields.typeOf(listed).equals("array")) {
      items = listed.path("items");
    } else if (SchemaFields.typeOf(listed).equals("object")) {
      // A page that wraps the records, such as { data: [...], total: 3 }.
      for (JsonNode property : listed.path("properties")) {
        JsonNode plain = schemas.schema(property);
        if (SchemaFields.typeOf(plain).equals("array")) {
          items = plain.path("items");
          break;
        }
      }
    }
    if (items == null || !same(items, oneSchema, schemas)) {
      return List.of();
    }
    JsonNode record = schemas.schema(oneSchema);
    if (!SchemaFields.typeOf(record).equals("object") || !record.path("properties").isObject()) {
      return List.of();
    }
    ObjectNode root = schemas.field("", record, true, 0);
    ArrayNode fields = mapper.createArrayNode();
    for (JsonNode field : root.path("fields")) {
      if (fields.size() < MAX_FIELDS) {
        fields.add(named((ObjectNode) field));
      }
    }
    String idField = null;
    for (String candidate : List.of(ImportedPieces.paramName(param), "id")) {
      for (JsonNode field : fields) {
        if (idField == null
            && field.path("name").asString().equals(candidate)
            && ID_TYPES.contains(FieldType.valueOf(field.path("type").asString()))) {
          idField = candidate;
        }
      }
    }
    if (idField == null || fields.isEmpty()) {
      return List.of();
    }
    ObjectNode spec = mapper.createObjectNode();
    String last = basePath.substring(basePath.lastIndexOf('/') + 1);
    spec.put("name", ImportedPieces.cut(capitalized(last), 100));
    spec.putNull("icon");
    spec.put("basePath", basePath);
    spec.set("fields", fields);
    spec.putArray("operations");
    spec.put("idField", idField);
    pieces.resource(spec);

    List<Operation> taken = new ArrayList<>();
    String key = "{{request.path." + param + "}}";
    Map<Operation, String> actions = new LinkedHashMap<>();
    actions.put(list, "LIST");
    if (onList.get("post") != null) {
      actions.put(onList.get("post"), "CREATE");
    }
    actions.put(get, "GET");
    for (String method : List.of("put", "patch")) {
      if (onRecord.get(method) != null) {
        actions.put(onRecord.get(method), "UPDATE");
      }
    }
    if (onRecord.get("delete") != null) {
      actions.put(onRecord.get("delete"), "DELETE");
    }
    actions.forEach((operation, action) -> {
      ObjectNode source = mapper.createObjectNode();
      source.put("resourcePath", basePath);
      source.put("action", action);
      if (action.equals("LIST") || action.equals("CREATE")) {
        source.putNull("key");
      } else {
        source.put("key", key);
      }
      source.putNull("filters");
      source.putNull("fields");
      source.putNull("changes");
      List<Response> responses = new ArrayList<>(responses(operation, examples, true));
      Response first = responses.getFirst();
      responses.set(0, new Response(first.name(), first.status(), ImportedPieces.JSON, "", source));
      pieces.endpoint(
          name(operation),
          description(operation),
          operation.method(),
          operation.path(),
          tag(operation),
          responses);
      taken.add(operation);
    });
    return taken;
  }

  /** Whether two schemas are the same: the same "$ref", or the same once followed. */
  private static boolean same(JsonNode a, JsonNode b, SchemaFields schemas) {
    String refA = a.path("$ref").asString("");
    String refB = b.path("$ref").asString("");
    if (!refA.isEmpty() && refA.equals(refB)) {
      return true;
    }
    return schemas.schema(a).equals(schemas.schema(b));
  }

  /** A field whose name a resource takes: letters, digits and "_", not starting with a digit. */
  private static ObjectNode named(ObjectNode field) {
    String name = field.path("name").asString("");
    if (!name.isEmpty()) {
      String clean = name.replaceAll("[^A-Za-z0-9_]+", "_");
      field.put("name", Character.isDigit(clean.charAt(0)) ? "_" + clean : clean);
    }
    field.path("fields").forEach(nested -> named((ObjectNode) nested));
    if (field.get("items") instanceof ObjectNode items) {
      named(items);
    }
    return field;
  }

  private static String capitalized(String text) {
    String spaced = text.replaceAll("[-_.]+", " ").strip();
    return spaced.isEmpty()
        ? "Registros"
        : spaced.substring(0, 1).toUpperCase(Locale.ROOT) + spaced.substring(1);
  }

  // ------------------------------------------------------------------ operations

  private static String name(Operation operation) {
    JsonNode node = operation.node();
    String summary = node.path("summary").asString("").strip();
    if (!summary.isEmpty()) {
      return summary;
    }
    String id = node.path("operationId").asString("").strip();
    return id.isEmpty() ? operation.method().toUpperCase(Locale.ROOT) + " " + operation.path() : id;
  }

  private static @Nullable String description(Operation operation) {
    String text = operation.node().path("description").asString("");
    return text.isBlank() ? null : text;
  }

  private static @Nullable String tag(Operation operation) {
    JsonNode tags = operation.node().path("tags");
    return tags.isArray() && !tags.isEmpty() && tags.get(0).isString()
        ? tags.get(0).asString()
        : null;
  }

  /**
   * The documented responses, the first success first. Without any, a 200 with {} (or the plain
   * success of the sourced action).
   */
  private List<Response> responses(Operation operation, Example examples, boolean sourced) {
    JsonNode documented = operation.node().path("responses");
    List<Map.Entry<Integer, JsonNode>> codes = new ArrayList<>();
    Map<Integer, Boolean> seen = new HashMap<>();
    documented
        .properties()
        .forEach(entry -> {
          int status =
              entry.getKey().equals("default") && documented.size() == 1
                  ? 200
                  : status(entry.getKey());
          if (status > 0 && seen.putIfAbsent(status, true) == null) {
            codes.add(Map.entry(status, entry.getValue()));
          }
        });
    codes.sort((a, b) -> Boolean.compare(!success(a.getKey()), !success(b.getKey())));
    List<Response> responses = new ArrayList<>();
    for (Map.Entry<Integer, JsonNode> code : codes) {
      JsonNode response = examples.schemas().resolve(code.getValue());
      String name = response.path("description").asString("");
      if (sourced && responses.isEmpty()) {
        responses.add(new Response(name, code.getKey(), ImportedPieces.JSON, "", null));
        continue;
      }
      Example.Body body = examples.body(operation.node(), response, code.getKey());
      responses.add(new Response(name, code.getKey(), body.contentType(), body.text(), null));
    }
    if (responses.isEmpty()) {
      int status = sourced && operation.method().equals("post") ? 201 : 200;
      responses.add(new Response("", status, ImportedPieces.JSON, sourced ? "" : "{}", null));
    }
    return responses;
  }

  private static boolean success(int status) {
    return status >= 200 && status < 300;
  }

  /** "200" or "2XX" as a status; "default" as 500, the error the others do not name. */
  private static int status(String key) {
    if (key.matches("\\d{3}")) {
      int status = Integer.parseInt(key);
      return status >= 100 && status <= 599 ? status : 0;
    }
    if (key.matches("(?i)[1-5]xx")) {
      return (key.charAt(0) - '0') * 100;
    }
    return key.equals("default") ? 500 : 0;
  }

  // ------------------------------------------------------------------ examples

  /** Bodies of responses: the document's example when it has one, else one made up. */
  private final class Example {

    private final SchemaFields schemas;
    private final Faker faker;
    private final boolean swagger;
    private final JsonNode document;

    Example(SchemaFields schemas, Faker faker, boolean swagger, JsonNode document) {
      this.schemas = schemas;
      this.faker = faker;
      this.swagger = swagger;
      this.document = document;
    }

    SchemaFields schemas() {
      return schemas;
    }

    record Body(String contentType, String text) {}

    /** The schema of the first success of an operation, unresolved; null without one. */
    @Nullable JsonNode successSchema(JsonNode operation) {
      for (Map.Entry<String, JsonNode> entry : operation.path("responses").properties()) {
        int status = status(entry.getKey());
        if (!success(status)) {
          continue;
        }
        JsonNode response = schemas.resolve(entry.getValue());
        if (swagger) {
          return response.has("schema") ? response.get("schema") : null;
        }
        var media = media(response.path("content"));
        return media != null && media.getValue().has("schema")
            ? media.getValue().get("schema")
            : null;
      }
      return null;
    }

    Body body(JsonNode operation, JsonNode response, int status) {
      if (status == 204 || status == 304) {
        return new Body(ImportedPieces.JSON, "");
      }
      if (swagger) {
        String type = produced(operation);
        JsonNode examples = response.path("examples");
        if (examples.isObject() && !examples.isEmpty()) {
          var first = examples.properties().iterator().next();
          return written(first.getKey(), first.getValue());
        }
        return response.has("schema")
            ? written(type, made(response.get("schema")))
            : new Body(type, "");
      }
      var found = media(response.path("content"));
      if (found == null) {
        return new Body(ImportedPieces.JSON, "");
      }
      String type = found.getKey();
      JsonNode media = found.getValue();
      if (media.has("example")) {
        return written(type, media.get("example"));
      }
      JsonNode examples = media.path("examples");
      if (examples.isObject() && !examples.isEmpty()) {
        JsonNode example = schemas.resolve(examples.values().iterator().next());
        if (example.has("value")) {
          return written(type, example.get("value"));
        }
      }
      if (!media.has("schema")) {
        return new Body(type, "");
      }
      JsonNode schema = schemas.schema(media.get("schema"));
      return written(type, schema.has("example") ? schema.get("example") : made(schema));
    }

    private String produced(JsonNode operation) {
      JsonNode produces =
          operation.path("produces").isArray()
              ? operation.path("produces")
              : document.path("produces");
      for (JsonNode type : produces) {
        if (ImportedPieces.isJsonType(type.asString(""))) {
          return type.asString();
        }
      }
      return produces.isArray() && !produces.isEmpty()
          ? produces.get(0).asString(ImportedPieces.JSON)
          : ImportedPieces.JSON;
    }

    /** The content to answer: JSON when there is one, else the first. */
    private Map.@Nullable Entry<String, JsonNode> media(JsonNode content) {
      Map.Entry<String, JsonNode> first = null;
      for (Map.Entry<String, JsonNode> entry : content.properties()) {
        if (ImportedPieces.isJsonType(entry.getKey())) {
          return entry;
        }
        if (first == null) {
          first = entry;
        }
      }
      return first;
    }

    private Body written(String type, JsonNode value) {
      String contentType = type.contains("*") ? ImportedPieces.JSON : type;
      if (ImportedPieces.isJsonType(contentType)) {
        return new Body(contentType, printer.pretty(value));
      }
      return new Body(contentType, value.isString() ? value.asString() : value.toString());
    }

    /** A value made up from a schema, the same each time for the same document. */
    private JsonNode made(JsonNode schema) {
      ObjectNode field = schemas.field("value", schema, true, 0);
      everyRequired(field);
      ResourceFieldDto dto = mapper.treeToValue(field, ResourceFieldDto.class);
      Map<String, Object> record = generator.one(List.of(dto), faker, path -> List.of());
      return mapper.valueToTree(record.get("value"));
    }

    private static void everyRequired(ObjectNode field) {
      field.put("required", true);
      field.path("fields").forEach(nested -> everyRequired((ObjectNode) nested));
      if (field.get("items") instanceof ObjectNode items) {
        everyRequired(items);
      }
    }
  }
}
