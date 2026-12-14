package com.darvybm.mockupapi.connector;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.github.luben.zstd.Zstd;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPOutputStream;
import org.apache.avro.Schema;
import org.apache.avro.SchemaBuilder;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.message.BinaryMessageEncoder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes events as a destination's format asks: one message for the services that take them one by
 * one, or one body for a group. AVRO is Avro's single-object encoding, with a schema read from the
 * event itself (every field optional), so a consumer that knows the schema's fingerprint reads it.
 */
@Component
public class Payloads {

  private static final int MAX_SCHEMAS = 500;

  private final JsonMapper mapper;
  private final Map<String, BinaryMessageEncoder<GenericRecord>> encoders =
      new ConcurrentHashMap<>();

  public Payloads(JsonMapper mapper) {
    this.mapper = mapper;
  }

  /** An event as JSON text, as most services take it. */
  public String json(Object value) {
    return mapper.writeValueAsString(value);
  }

  /** One event as one message. */
  public byte[] message(Map<String, Object> event, DestinationFormat format) {
    return switch (format) {
      case AVRO -> avro(event);
      case CSV -> csv(List.of(event)).getBytes(StandardCharsets.UTF_8);
      default -> json(event).getBytes(StandardCharsets.UTF_8);
    };
  }

  /** A group of events as one body: an array (JSON), a line each (NDJSON) or rows (CSV). */
  public byte[] batch(List<Map<String, Object>> events, DestinationFormat format) {
    String text =
        switch (format) {
          case NDJSON -> ndjson(events);
          case CSV -> csv(events);
          default -> json(events);
        };
    return text.getBytes(StandardCharsets.UTF_8);
  }

  public String ndjson(List<Map<String, Object>> events) {
    StringBuilder lines = new StringBuilder();
    for (Map<String, Object> event : events) {
      lines.append(json(event)).append('\n');
    }
    return lines.toString();
  }

  /**
   * A header with every field the events have, in the order they first appear, then a row each.
   * Objects and lists are written as JSON inside their cell.
   */
  public String csv(List<Map<String, Object>> events) {
    Set<String> columns = new LinkedHashSet<>();
    events.forEach(event -> columns.addAll(event.keySet()));
    StringBuilder out = new StringBuilder();
    out.append(String.join(",", columns.stream().map(Payloads::cell).toList())).append("\r\n");
    for (Map<String, Object> event : events) {
      List<String> cells = new ArrayList<>(columns.size());
      for (String column : columns) {
        Object value = event.get(column);
        cells.add(
            value == null
                ? ""
                : cell(
                    value instanceof Map<?, ?> || value instanceof Collection<?>
                        ? json(value)
                        : String.valueOf(value)));
      }
      out.append(String.join(",", cells)).append("\r\n");
    }
    return out.toString();
  }

  private static String cell(String value) {
    if (value.indexOf(',') < 0
        && value.indexOf('"') < 0
        && value.indexOf('\n') < 0
        && value.indexOf('\r') < 0) {
      return value;
    }
    return '"' + value.replace("\"", "\"\"") + '"';
  }

  // ------------------------------------------------------------------ compression

  /** The body compressed; gzip and zstd are the ones the services take over HTTP. */
  public static byte[] compress(byte[] body, DestinationCompression compression) {
    return switch (compression) {
      case GZIP -> gzip(body);
      case ZSTD -> Zstd.compress(body);
      default -> body;
    };
  }

  /** How the Content-Encoding header names a compression; null when the body is as it is. */
  public static String encoding(DestinationCompression compression) {
    return switch (compression) {
      case GZIP -> "gzip";
      case ZSTD -> "zstd";
      default -> null;
    };
  }

  private static byte[] gzip(byte[] body) {
    ByteArrayOutputStream out = new ByteArrayOutputStream(body.length / 3 + 32);
    try (GZIPOutputStream zip = new GZIPOutputStream(out)) {
      zip.write(body);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  // ------------------------------------------------------------------ Avro

  /** The event in Avro's single-object encoding, under a schema made from its own fields. */
  public byte[] avro(Map<String, Object> event) {
    Schema schema = recordSchema("Event", event);
    String key = schema.toString();
    if (encoders.size() > MAX_SCHEMAS) {
      encoders.clear();
    }
    BinaryMessageEncoder<GenericRecord> encoder =
        encoders.computeIfAbsent(key, k -> new BinaryMessageEncoder<>(GenericData.get(), schema));
    try {
      ByteBuffer buffer = encoder.encode(record(schema, event));
      byte[] bytes = new byte[buffer.remaining()];
      buffer.get(bytes);
      return bytes;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The schema an event's fields suggest: each one optional, null by default. */
  static Schema recordSchema(String name, Map<String, Object> event) {
    SchemaBuilder.FieldAssembler<Schema> fields =
        SchemaBuilder.record(name).namespace("mockeus").fields();
    for (Map.Entry<String, Object> entry : avroFields(event).entrySet()) {
      Schema type = typeOf(name + "_" + entry.getKey(), entry.getValue());
      fields =
          fields
              .name(entry.getKey())
              .type(Schema.createUnion(Schema.create(Schema.Type.NULL), type))
              .withDefault(null);
    }
    return fields.endRecord();
  }

  private static Schema typeOf(String name, Object value) {
    return switch (value) {
      case null -> Schema.create(Schema.Type.STRING);
      case Boolean b -> Schema.create(Schema.Type.BOOLEAN);
      case Integer i -> Schema.create(Schema.Type.LONG);
      case Long l -> Schema.create(Schema.Type.LONG);
      case Short s -> Schema.create(Schema.Type.LONG);
      case Number n -> Schema.create(Schema.Type.DOUBLE);
      case Map<?, ?> map -> recordSchema(safe(name), stringKeys(map));
      case Collection<?> list -> {
        Object first = list.stream().filter(item -> item != null).findFirst().orElse(null);
        boolean same =
            first != null
                && !(first instanceof Map<?, ?>)
                && !(first instanceof Collection<?>)
                && list.stream()
                    .allMatch(item -> item == null || item.getClass() == first.getClass());
        yield Schema.createArray(
            Schema.createUnion(
                Schema.create(Schema.Type.NULL),
                same ? typeOf(name, first) : Schema.create(Schema.Type.STRING)));
      }
      default -> Schema.create(Schema.Type.STRING);
    };
  }

  private GenericRecord record(Schema schema, Map<String, Object> event) {
    GenericData.Record record = new GenericData.Record(schema);
    Map<String, Object> fields = avroFields(event);
    for (Schema.Field field : schema.getFields()) {
      Schema type = field.schema().getTypes().get(1);
      record.put(field.name(), value(type, fields.get(field.name())));
    }
    return record;
  }

  private Object value(Schema type, Object value) {
    if (value == null) {
      return null;
    }
    return switch (type.getType()) {
      case BOOLEAN ->
          value instanceof Boolean ? value : Boolean.parseBoolean(String.valueOf(value));
      case LONG -> ((Number) value).longValue();
      case DOUBLE -> ((Number) value).doubleValue();
      case RECORD -> record(type, stringKeys((Map<?, ?>) value));
      case ARRAY -> {
        Schema item = type.getElementType().getTypes().get(1);
        List<Object> items = new ArrayList<>();
        for (Object element : (Collection<?>) value) {
          items.add(
              element == null
                  ? null
                  : item.getType() == Schema.Type.STRING ? text(element) : value(item, element));
        }
        yield items;
      }
      default -> text(value);
    };
  }

  private String text(Object value) {
    return value instanceof Map<?, ?> || value instanceof Collection<?>
        ? json(value)
        : String.valueOf(value);
  }

  /** The event's fields under names Avro accepts: letters, digits and underscores. */
  private static Map<String, Object> avroFields(Map<String, Object> event) {
    Map<String, Object> fields = new LinkedHashMap<>();
    event.forEach((key, value) -> fields.putIfAbsent(safe(key), value));
    return fields;
  }

  private static String safe(String name) {
    String cleaned = name.replaceAll("[^A-Za-z0-9_]", "_");
    return cleaned.isEmpty() || Character.isDigit(cleaned.charAt(0)) ? "_" + cleaned : cleaned;
  }

  private static Map<String, Object> stringKeys(Map<?, ?> map) {
    Map<String, Object> keyed = new LinkedHashMap<>();
    map.forEach((key, value) -> keyed.put(String.valueOf(key), value));
    return keyed;
  }
}
