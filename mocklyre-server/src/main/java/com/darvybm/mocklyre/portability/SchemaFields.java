package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.model.enums.FieldType;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads JSON Schemas into Mocklyre fields, for the standards imported from: AsyncAPI payloads and
 * OpenAPI schemas. Local "$ref"s resolve against the document they come from.
 */
final class SchemaFields {

  static final String FIXED = "fixed";
  static final String ONE_OF = "oneOf";
  private static final String TYPE = "type";
  private static final String OBJECT = "object";
  private static final String NUMBER = "number";
  private static final String INTEGER = "integer";
  private static final String ARRAY = "array";
  private static final String PROPERTIES = "properties";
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
  private final JsonNode document;

  SchemaFields(JsonMapper mapper, JsonNode document) {
    this.mapper = mapper;
    this.document = document;
  }

  /** A field from a JSON Schema property: its type, the values it can take, nested fields. */
  ObjectNode field(String name, JsonNode raw, boolean required, int depth) {
    JsonNode schema = schema(raw);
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
                ? field("", schema.path("items"), true, depth + 1)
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

  /**
   * A schema with its "$ref" followed and its combinations made plain: "allOf" joins the properties
   * of its parts, "oneOf" and "anyOf" take their first option.
   */
  JsonNode schema(JsonNode raw) {
    JsonNode schema = resolve(raw);
    for (int depth = 0; depth <= MAX_REF_DEPTH && schema.isObject(); depth++) {
      JsonNode all = schema.path("allOf");
      if (all.isArray() && !all.isEmpty()) {
        ObjectNode merged = mapper.createObjectNode();
        merged.put(TYPE, OBJECT);
        ObjectNode properties = merged.putObject(PROPERTIES);
        var required = merged.putArray("required");
        for (JsonNode part : all) {
          JsonNode plain = schema(part);
          plain
              .path(PROPERTIES)
              .properties()
              .forEach(e -> properties.set(e.getKey(), e.getValue()));
          plain.path("required").forEach(required::add);
        }
        schema.path(PROPERTIES).properties().forEach(e -> properties.set(e.getKey(), e.getValue()));
        schema.path("required").forEach(required::add);
        return merged;
      }
      JsonNode options =
          schema.path("oneOf").isArray() ? schema.path("oneOf") : schema.path("anyOf");
      if (!schema.has(TYPE) && options.isArray() && !options.isEmpty()) {
        JsonNode first = options.get(0);
        for (JsonNode option : options) {
          if (!"null".equals(resolve(option).path(TYPE).asString(""))) {
            first = option;
            break;
          }
        }
        schema = resolve(first);
        continue;
      }
      return schema;
    }
    return schema;
  }

  /**
   * The schema's type; with a list of types, the first that is not null. Without one, what its
   * keywords tell: properties make an object, items an array.
   */
  static String typeOf(JsonNode schema) {
    JsonNode type = schema.path(TYPE);
    if (type.isArray()) {
      for (JsonNode candidate : type) {
        if (candidate.isString() && !candidate.asString().equals("null")) {
          return candidate.asString();
        }
      }
      return "";
    }
    if (type.isString()) {
      return type.asString();
    }
    if (schema.has(PROPERTIES)) {
      return OBJECT;
    }
    return schema.has("items") ? ARRAY : "";
  }

  static FieldType typeOfValue(JsonNode value) {
    if (value.isBoolean()) {
      return FieldType.BOOLEAN;
    }
    if (value.isNumber()) {
      return value.isIntegralNumber() ? FieldType.INTEGER : FieldType.NUMBER;
    }
    return FieldType.STRING;
  }

  /** A field with the defaults for everything not given, as the app makes a new one. */
  ObjectNode newField(String name, FieldType type, boolean required) {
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
  static ObjectNode withGenerator(ObjectNode field, String name, FieldType type) {
    BY_NAME.stream()
        .filter(candidate -> candidate.type() == type && candidate.pattern().matcher(name).find())
        .findFirst()
        .ifPresent(candidate -> field.put("generator", candidate.key()));
    return field;
  }

  /** Follows local "$ref"s such as "#/components/schemas/Order"; anything else stays as it is. */
  JsonNode resolve(JsonNode value) {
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
