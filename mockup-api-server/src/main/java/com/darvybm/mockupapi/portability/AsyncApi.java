package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.PortableKind;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * AsyncAPI, the standard that describes event APIs as OpenAPI describes HTTP ones. A project's
 * streams become the channels of an AsyncAPI 3.0 document, whose messages carry a JSON Schema made
 * from the stream's fields; an AsyncAPI document, 2.x or 3.x, becomes streams whose fields come
 * from those schemas. The same conversion as the app's (src/features/portability/asyncapi.ts).
 */
@Component
@RequiredArgsConstructor
public class AsyncApi {

  static final String FIXED = "fixed";
  static final String ONE_OF = "oneOf";
  private static final String TYPE = "type";
  private static final String OBJECT = "object";
  private static final String STRING = "string";
  private static final String NUMBER = "number";
  private static final String INTEGER = "integer";
  private static final String ARRAY = "array";
  private static final String PROPERTIES = "properties";
  private static final String EVENTS_PER_MINUTE = "x-mockupapi-events-per-minute";
  private static final int MAX_REF_DEPTH = 20;
  private static final int MAX_FIELD_DEPTH = 10;

  /** Fake data for well-known field names, as the app picks it when it makes fields. */
  private static final List<NameGenerator> BY_NAME =
      List.of(
          new NameGenerator("^e?-?mail$|email", "internet.email", FieldType.STRING),
          new NameGenerator("phone|telefono|tel$", "phone.number", FieldType.STRING),
          new NameGenerator("^first_?name$|^nombre$", "person.firstName", FieldType.STRING),
          new NameGenerator("^last_?name$|^apellido$", "person.lastName", FieldType.STRING),
          new NameGenerator("^(full_?)?name$", "person.fullName", FieldType.STRING),
          new NameGenerator("user_?name", "internet.username", FieldType.STRING),
          new NameGenerator(
              "avatar|image|photo|picture|imagen|foto", "image.url", FieldType.STRING),
          new NameGenerator("url|website|link", "internet.url", FieldType.STRING),
          new NameGenerator("city|ciudad", "location.city", FieldType.STRING),
          new NameGenerator("country|pais", "location.country", FieldType.STRING),
          new NameGenerator("address|direccion", "location.streetAddress", FieldType.STRING),
          new NameGenerator("title|titulo", "lorem.sentence", FieldType.STRING),
          new NameGenerator(
              "description|descripcion|bio|body|content", "lorem.paragraph", FieldType.STRING),
          new NameGenerator("price|precio|amount|monto|total", "commerce.price", FieldType.NUMBER),
          new NameGenerator("company|empresa", "company.name", FieldType.STRING),
          new NameGenerator("color", "color.human", FieldType.STRING),
          new NameGenerator("birth|nacimiento", "date.birthdate", FieldType.DATE),
          new NameGenerator("(created|updated|deleted)_?at$|^fecha", "date.recent", FieldType.DATE),
          new NameGenerator(
              "^(age|edad|count|quantity|cantidad|stock)$", "number.int", FieldType.INTEGER));

  private record NameGenerator(Pattern pattern, String key, FieldType type) {
    NameGenerator(String regex, String key, FieldType type) {
      this(Pattern.compile(regex, Pattern.CASE_INSENSITIVE), key, type);
    }
  }

  private final JsonMapper mapper;

  /** What a stream needs to be described as a channel. */
  public record Stream(
      String name,
      String path,
      StreamChannel channel,
      List<ResourceFieldDto> fields,
      Map<String, Object> sample,
      int eventsPerMinute) {}

  /** Where the project's streams are served: "localhost:5173", "/m/n2o9uur3", over TLS or not. */
  public record Server(String host, String pathname, boolean secure) {}

  // ------------------------------------------------------------------ writing

  /** An AsyncAPI 3.0 document of the given streams, served from the project's mock URL. */
  public ObjectNode document(
      String title, @Nullable String description, Server server, List<Stream> streams) {
    ObjectNode document = mapper.createObjectNode();
    document.put("asyncapi", "3.0.0");
    ObjectNode info = document.putObject("info");
    info.put("title", title);
    info.put("version", "1.0.0");
    if (description != null && !description.isEmpty()) {
      info.put("description", description);
    }
    document.put("defaultContentType", "application/json");
    ObjectNode servers = document.putObject("servers");
    Set<StreamChannel> protocols = new HashSet<>();
    streams.forEach(stream -> protocols.add(stream.channel()));
    if (protocols.contains(StreamChannel.SSE)) {
      ObjectNode sse = servers.putObject("sse");
      sse.put("host", server.host());
      sse.put("pathname", server.pathname());
      sse.put("protocol", server.secure() ? "https" : "http");
      sse.put("description", "Server-Sent Events");
    }
    if (protocols.contains(StreamChannel.WEBSOCKET)) {
      ObjectNode websocket = servers.putObject("websocket");
      websocket.put("host", server.host());
      websocket.put("pathname", server.pathname());
      websocket.put("protocol", server.secure() ? "wss" : "ws");
      websocket.put("description", "WebSocket");
    }
    ObjectNode channels = document.putObject("channels");
    ObjectNode operations = document.putObject("operations");
    for (Stream stream : streams) {
      String key = channelKey(stream.path());
      String serverKey = stream.channel() == StreamChannel.SSE ? "sse" : "websocket";
      ObjectNode channel = channels.putObject(key);
      channel.put("address", stream.path());
      channel.put("title", stream.name());
      channel.putArray("servers").addObject().put("$ref", "#/servers/" + serverKey);
      ObjectNode message = channel.putObject("messages").putObject("event");
      message.put("name", "event");
      message.put("contentType", "application/json");
      message.set(
          "payload",
          stream.fields().isEmpty()
              ? schemaOfValue(mapper.valueToTree(stream.sample()))
              : objectSchema(stream.fields()));
      message.putArray("examples").addObject().set("payload", mapper.valueToTree(stream.sample()));
      channel.put(EVENTS_PER_MINUTE, stream.eventsPerMinute());
      ObjectNode operation = operations.putObject(camel("receive-" + key));
      operation.put("action", "receive");
      operation.putObject("channel").put("$ref", "#/channels/" + key);
      operation
          .putArray("messages")
          .addObject()
          .put("$ref", "#/channels/" + key + "/messages/event");
    }
    return document;
  }

  /** A channel's key: the path without slashes, such as "humedad" or "pedidos-tienda". */
  static String channelKey(String path) {
    String key = path.replaceAll("^/+|/+$", "").replaceAll("[^A-Za-z0-9]+", "-");
    return key.isEmpty() ? "root" : key;
  }

  private static String camel(String key) {
    Matcher matcher = Pattern.compile("-(\\w)").matcher(key);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      matcher.appendReplacement(out, matcher.group(1).toUpperCase(java.util.Locale.ROOT));
    }
    matcher.appendTail(out);
    return out.toString();
  }

  /** A field as JSON Schema: its type, and the values it can take when they are known. */
  ObjectNode schemaOfField(ResourceFieldDto field) {
    ObjectNode schema = mapper.createObjectNode();
    if (FIXED.equals(field.generator())) {
      schema.set("const", mapper.valueToTree(field.value()));
      return schema;
    }
    if (ONE_OF.equals(field.generator()) && !field.args().isEmpty()) {
      schema.put(TYPE, field.type() == FieldType.STRING ? STRING : NUMBER);
      schema.set("enum", mapper.valueToTree(field.args()));
      return schema;
    }
    switch (field.type()) {
      case INTEGER -> schema.put(TYPE, INTEGER);
      case NUMBER -> schema.put(TYPE, NUMBER);
      case BOOLEAN -> schema.put(TYPE, "boolean");
      case DATE -> schema.put(TYPE, STRING).put("format", "date-time");
      case UUID -> schema.put(TYPE, STRING).put("format", "uuid");
      case OBJECT -> {
        return objectSchema(field.fields() == null ? List.of() : field.fields());
      }
      case ARRAY -> {
        schema.put(TYPE, ARRAY);
        schema.set(
            "items",
            field.items() == null ? mapper.createObjectNode() : schemaOfField(field.items()));
        List<@Nullable Object> args = field.args();
        if (!args.isEmpty() && args.get(0) instanceof Number min) {
          schema.put("minItems", min.intValue());
        }
        if (args.size() > 1 && args.get(1) instanceof Number max) {
          schema.put("maxItems", max.intValue());
        }
      }
      default -> schema.put(TYPE, STRING);
    }
    return schema;
  }

  /** Fields as the schema of an object, with the required ones listed. */
  ObjectNode objectSchema(List<ResourceFieldDto> fields) {
    ObjectNode schema = mapper.createObjectNode();
    schema.put(TYPE, OBJECT);
    ObjectNode properties = schema.putObject(PROPERTIES);
    ArrayNode required = mapper.createArrayNode();
    for (ResourceFieldDto field : fields) {
      properties.set(field.name(), schemaOfField(field));
      if (field.required()) {
        required.add(field.name());
      }
    }
    if (!required.isEmpty()) {
      schema.set("required", required);
    }
    return schema;
  }

  /** The schema of an example value, for streams whose fields are not their own (a resource's). */
  private ObjectNode schemaOfValue(JsonNode value) {
    ObjectNode schema = mapper.createObjectNode();
    if (value.isBoolean()) {
      schema.put(TYPE, "boolean");
    } else if (value.isNumber()) {
      schema.put(TYPE, value.isIntegralNumber() ? INTEGER : NUMBER);
    } else if (value.isArray()) {
      schema.put(TYPE, ARRAY);
      schema.set(
          "items", value.isEmpty() ? mapper.createObjectNode() : schemaOfValue(value.get(0)));
    } else if (value.isObject()) {
      schema.put(TYPE, OBJECT);
      ObjectNode properties = schema.putObject(PROPERTIES);
      value
          .properties()
          .forEach(entry -> properties.set(entry.getKey(), schemaOfValue(entry.getValue())));
    } else {
      schema.put(TYPE, STRING);
    }
    return schema;
  }

  // ------------------------------------------------------------------ reading

  /** Whether a parsed document is an AsyncAPI one, of any version. */
  public static boolean isAsyncApi(JsonNode document) {
    return document.isObject() && document.path("asyncapi").isString();
  }

  /** A channel found in a document, with the payload of its first message. */
  private record Found(
      String key,
      String address,
      @Nullable String title,
      JsonNode payload,
      @Nullable String protocol,
      @Nullable Integer eventsPerMinute) {}

  /**
   * The streams an AsyncAPI document describes, as a MockupAPI document: one stream per channel,
   * with fields from its message's schema, ready for the usual import review.
   */
  public PortableDocument streams(JsonNode document) {
    Resolver resolve = new Resolver(document);
    List<Found> found =
        document.path("asyncapi").asString().startsWith("2.")
            ? channels2(document, resolve)
            : channels3(document, resolve);
    JsonNode info = document.path("info");
    ObjectNode project = mapper.createObjectNode();
    project.put("name", info.path("title").isString() ? info.path("title").asString() : "AsyncAPI");
    if (info.path("description").isString()) {
      project.put("description", info.path("description").asString());
    }
    project.putNull("settings");
    List<PortableDocument.Piece> pieces = new ArrayList<>();
    Set<String> paths = new LinkedHashSet<>();
    for (Found channel : found) {
      ObjectNode stream = stream(channel, resolve);
      if (paths.add(stream.path("path").asString())) {
        pieces.add(new PortableDocument.Piece(PortableKind.STREAM, stream, null));
      }
    }
    return new PortableDocument(project, pieces);
  }

  private ObjectNode stream(Found channel, Resolver resolve) {
    ObjectNode root = field("", resolve.apply(channel.payload()), true, resolve, 0);
    ArrayNode fields;
    if (root.path(TYPE).asString().equals(FieldType.OBJECT.name())
        && root.path("fields").isArray()
        && !root.path("fields").isEmpty()) {
      fields = (ArrayNode) root.get("fields");
    } else {
      fields = mapper.createArrayNode();
      String type = root.path(TYPE).asString();
      fields.add(
          newField(
              "value",
              type.equals(FieldType.OBJECT.name()) ? FieldType.STRING : FieldType.valueOf(type),
              true));
    }
    int eventsPerMinute =
        channel.eventsPerMinute() == null
            ? 60
            : Math.clamp(channel.eventsPerMinute(), 1, StreamRhythm.MAX_PER_MINUTE);
    String chartField = null;
    for (JsonNode field : fields) {
      String type = field.path(TYPE).asString();
      if (type.equals(FieldType.NUMBER.name()) || type.equals(FieldType.INTEGER.name())) {
        chartField = field.path("name").asString();
        break;
      }
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", channel.title() == null ? channel.key() : channel.title());
    spec.putNull("icon");
    spec.put("path", streamPath(channel.address()));
    spec.put(
        "channel",
        channel.protocol() != null && channel.protocol().matches("(?i)^wss?$")
            ? StreamChannel.WEBSOCKET.name()
            : StreamChannel.SSE.name());
    spec.put("status", "RUNNING");
    spec.put("source", "FIELDS");
    spec.putNull("resourcePath");
    spec.putNull("resourceMode");
    spec.putNull("replay");
    spec.put("entityCount", 1);
    spec.put("eventsPerMinute", eventsPerMinute);
    spec.set("emitter", mapper.valueToTree(StreamEmitter.NONE));
    spec.set("fields", fields);
    spec.putObject("fieldStates");
    spec.putArray("notices");
    spec.put("typeField", "type");
    spec.put("eventName", "update");
    spec.put("chartField", chartField);
    spec.putNull("unit");
    spec.set("rhythm", mapper.valueToTree(StreamRhythm.around(eventsPerMinute)));
    spec.set("chaos", mapper.valueToTree(StreamChaos.NONE));
    spec.putNull("seed");
    spec.putArray("destinations");
    return spec;
  }

  /** The channels of a 3.x document, with the payload of their first message. */
  private List<Found> channels3(JsonNode document, Resolver resolve) {
    JsonNode servers = document.path("servers");
    List<Found> found = new ArrayList<>();
    document
        .path("channels")
        .properties()
        .forEach(entry -> {
          JsonNode channel = resolve.apply(entry.getValue());
          JsonNode messages = channel.path("messages");
          JsonNode message =
              messages.isObject() && !messages.isEmpty()
                  ? resolve.apply(messages.values().iterator().next())
                  : mapper.missingNode();
          JsonNode server =
              channel.path("servers").isArray() && !channel.path("servers").isEmpty()
                  ? resolve.apply(channel.path("servers").get(0))
                  : servers.isObject() && !servers.isEmpty()
                      ? servers.values().iterator().next()
                      : mapper.missingNode();
          JsonNode rate = channel.path(EVENTS_PER_MINUTE);
          found.add(
              new Found(
                  entry.getKey(),
                  channel.path("address").isString()
                      ? channel.path("address").asString()
                      : "/" + entry.getKey(),
                  channel.path("title").isString() ? channel.path("title").asString() : null,
                  message.path("payload"),
                  server.path("protocol").isString() ? server.path("protocol").asString() : null,
                  rate.isNumber() ? rate.asInt() : null));
        });
    return found;
  }

  /**
   * The channels of a 2.x document: the key is the address, the message hangs from an operation.
   */
  private List<Found> channels2(JsonNode document, Resolver resolve) {
    JsonNode servers = document.path("servers");
    JsonNode first =
        servers.isObject() && !servers.isEmpty()
            ? servers.values().iterator().next()
            : mapper.missingNode();
    String protocol = first.path("protocol").isString() ? first.path("protocol").asString() : null;
    List<Found> found = new ArrayList<>();
    document
        .path("channels")
        .properties()
        .forEach(entry -> {
          String address = entry.getKey();
          JsonNode channel = resolve.apply(entry.getValue());
          JsonNode operation =
              resolve.apply(
                  channel.has("subscribe") ? channel.get("subscribe") : channel.path("publish"));
          JsonNode message = resolve.apply(operation.path("message"));
          if (message.path("oneOf").isArray() && !message.path("oneOf").isEmpty()) {
            message = resolve.apply(message.path("oneOf").get(0));
          }
          found.add(
              new Found(
                  channelKey(address),
                  address.startsWith("/") ? address : "/" + address,
                  operation.path("summary").isString()
                      ? operation.path("summary").asString()
                      : null,
                  message.path("payload"),
                  protocol,
                  null));
        });
    return found;
  }

  /** A path a stream can answer at: no parameters, only safe characters. */
  static String streamPath(String address) {
    String cleaned =
        address
            .replaceAll("\\{[^}]*}", "")
            .replaceAll("[^A-Za-z0-9/_-]+", "-")
            .replaceAll("/{2,}", "/")
            .replaceAll("^[/-]+|[/-]+$", "");
    return cleaned.isEmpty() ? "/eventos" : "/" + cleaned;
  }

  /** A field from a JSON Schema property: its type, the values it can take, nested fields. */
  private ObjectNode field(
      String name, JsonNode raw, boolean required, Resolver resolve, int depth) {
    JsonNode schema = resolve.apply(raw);
    if (schema.has("const")) {
      JsonNode value = schema.get("const");
      ObjectNode field = newField(name, typeOfValue(value), required);
      field.put("generator", FIXED);
      field.set("value", value);
      return field;
    }
    JsonNode values = schema.path("enum");
    if (values.isArray() && !values.isEmpty()) {
      ArrayNode args = mapper.createArrayNode();
      boolean numbers = true;
      boolean integers = true;
      for (JsonNode value : values) {
        if (value.isString() || value.isNumber()) {
          args.add(value);
          numbers &= value.isNumber();
          integers &= value.isIntegralNumber();
        }
      }
      FieldType type =
          numbers && !args.isEmpty()
              ? (integers ? FieldType.INTEGER : FieldType.NUMBER)
              : FieldType.STRING;
      ObjectNode field = newField(name, type, required);
      field.put("generator", ONE_OF);
      field.set("args", args);
      return field;
    }
    String type = typeOf(schema);
    switch (type) {
      case INTEGER -> {
        return withGenerator(newField(name, FieldType.INTEGER, required), name, FieldType.INTEGER);
      }
      case NUMBER -> {
        return withGenerator(newField(name, FieldType.NUMBER, required), name, FieldType.NUMBER);
      }
      case "boolean" -> {
        return newField(name, FieldType.BOOLEAN, required);
      }
      case OBJECT -> {
        ObjectNode field = newField(name, FieldType.OBJECT, required);
        ArrayNode nested = field.putArray("fields");
        if (depth < MAX_FIELD_DEPTH) {
          Set<String> needed = new HashSet<>();
          schema.path("required").forEach(key -> needed.add(key.asString()));
          schema
              .path(PROPERTIES)
              .properties()
              .forEach(entry ->
                  nested.add(
                      field(
                          entry.getKey(),
                          entry.getValue(),
                          needed.contains(entry.getKey()),
                          resolve,
                          depth + 1)));
        }
        return field;
      }
      case ARRAY -> {
        int min = schema.path("minItems").isNumber() ? schema.path("minItems").asInt() : 1;
        int max =
            schema.path("maxItems").isNumber() ? schema.path("maxItems").asInt() : Math.max(min, 3);
        ObjectNode field = newField(name, FieldType.ARRAY, required);
        field.putArray("args").add(min).add(max);
        field.set(
            "items",
            depth < MAX_FIELD_DEPTH
                ? field("", schema.path("items"), true, resolve, depth + 1)
                : newField("", FieldType.STRING, true));
        return field;
      }
      default -> {
        String format = schema.path("format").asString("");
        if (format.equals("uuid")) {
          return newField(name, FieldType.UUID, required);
        }
        if (format.equals("date-time") || format.equals("date")) {
          return newField(name, FieldType.DATE, required);
        }
        return withGenerator(newField(name, FieldType.STRING, required), name, FieldType.STRING);
      }
    }
  }

  /** The schema's type; with a list of types, the first that is not null. */
  private static String typeOf(JsonNode schema) {
    JsonNode type = schema.path(TYPE);
    if (type.isArray()) {
      for (JsonNode candidate : type) {
        if (candidate.isString() && !candidate.asString().equals("null")) {
          return candidate.asString();
        }
      }
      return "";
    }
    return type.isString() ? type.asString() : "";
  }

  private static FieldType typeOfValue(JsonNode value) {
    if (value.isBoolean()) {
      return FieldType.BOOLEAN;
    }
    if (value.isNumber()) {
      return value.isIntegralNumber() ? FieldType.INTEGER : FieldType.NUMBER;
    }
    return FieldType.STRING;
  }

  /** A field with the defaults for everything not given, as the app makes a new one. */
  private ObjectNode newField(String name, FieldType type, boolean required) {
    ObjectNode field = mapper.createObjectNode();
    field.put("name", name);
    field.put(TYPE, type.name());
    field.putNull("generator");
    field.putArray("args");
    field.put("required", required);
    field.put("unique", false);
    field.putNull("references");
    return field;
  }

  /** The fake data generator that suits a field by its name and type, if one does. */
  private static ObjectNode withGenerator(ObjectNode field, String name, FieldType type) {
    BY_NAME.stream()
        .filter(candidate -> candidate.type() == type && candidate.pattern().matcher(name).find())
        .findFirst()
        .ifPresent(candidate -> field.put("generator", candidate.key()));
    return field;
  }

  /** Follows local "$ref"s such as "#/components/schemas/Order"; anything else stays as it is. */
  private final class Resolver {
    private final JsonNode document;

    Resolver(JsonNode document) {
      this.document = document;
    }

    JsonNode apply(JsonNode value) {
      JsonNode current = value;
      for (int depth = 0; depth <= MAX_REF_DEPTH; depth++) {
        if (!current.isObject() || !current.path("$ref").isString()) {
          return current;
        }
        String ref = current.path("$ref").asString();
        if (!ref.startsWith("#/")) {
          return mapper.createObjectNode();
        }
        JsonNode target = document;
        for (String part : ref.substring(2).split("/", -1)) {
          target = target.path(part.replace("~1", "/").replace("~0", "~"));
        }
        current = target;
      }
      return mapper.createObjectNode();
    }
  }
}
