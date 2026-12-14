package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.enums.PortableFormat;
import com.darvybm.mockupapi.webhook.WebhookJson;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLAnchorReplayingFactory;
import tools.jackson.dataformat.yaml.YAMLFactory;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

/**
 * Documents as text, JSON or YAML, written as the app writes them: JSON indented with two spaces
 * like {@code JSON.stringify}, YAML in block style without a start marker. JSON is told apart from
 * YAML by its first character.
 */
@Component
public class PortableText {

  private final JsonMapper json;
  private final WebhookJson printer;
  private final YAMLMapper yaml;
  private final YAMLMapper yamlReader;

  public PortableText(JsonMapper json, WebhookJson printer) {
    this.json = json;
    this.printer = printer;
    YAMLFactory factory =
        YAMLFactory.builder()
            .loadSettings(
                LoadSettings.builder().setCodePointLimit(ImportRequest.MAX_LENGTH + 1).build())
            .disable(YAMLWriteFeature.WRITE_DOC_START_MARKER, YAMLWriteFeature.SPLIT_LINES)
            .enable(
                YAMLWriteFeature.MINIMIZE_QUOTES,
                YAMLWriteFeature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS,
                YAMLWriteFeature.LITERAL_BLOCK_STYLE,
                YAMLWriteFeature.INDENT_ARRAYS_WITH_INDICATOR)
            .build();
    this.yaml = new YAMLMapper(factory);
    // Other tools write a repeated object once, with an anchor, and point to it after; reading
    // replays it. Replayed tokens count toward the limit, so a document cannot grow without end.
    YAMLFactory reading =
        YAMLFactory.builder()
            .loadSettings(
                LoadSettings.builder()
                    // Files stream, so their size is not limited here: text documents keep the
                    // limit of ImportRequest, and aliases (the costly part of YAML) keep theirs.
                    .setCodePointLimit(Integer.MAX_VALUE)
                    .setMaxAliasesForCollections(MAX_ALIASES)
                    .build())
            .streamReadConstraints(
                StreamReadConstraints.builder().maxTokenCount(MAX_TOKENS).build())
            .build();
    this.yamlReader = new YAMLMapper(new YAMLAnchorReplayingFactory(reading));
  }

  /** Aliases a YAML document may use, such as {@code *a1}. */
  static final int MAX_ALIASES = 500;

  /** Tokens a document may expand to, its aliases replayed. */
  static final long MAX_TOKENS = 500_000_000;

  /** A document's text read as a tree, with the format it was written in. */
  public record Read(PortableFormat format, JsonNode tree) {}

  public Read read(String content) {
    String text = content.strip();
    if (text.isEmpty()) {
      throw InvalidFieldsException.of("content", "must not be empty");
    }
    PortableFormat format = text.startsWith("{") ? PortableFormat.JSON : PortableFormat.YAML;
    try {
      JsonNode tree =
          format == PortableFormat.JSON ? json.readTree(text) : yamlReader.readTree(text);
      return new Read(format, tree);
    } catch (JacksonException e) {
      throw new InvalidFieldsException(
          List.of(new InvalidField("document", firstLine(e.getOriginalMessage()))));
    }
  }

  /**
   * Reads a document file as it arrives (see {@link RecordSpools}): everything but the resources'
   * records becomes a tree, and the records go to temporary files. JSON or YAML, by the first
   * character that is not a space.
   */
  public Read readFile(InputStream in, RecordSpools spools) {
    try {
      BufferedInputStream buffered = new BufferedInputStream(in);
      buffered.mark(64);
      int first;
      do {
        first = buffered.read();
      } while (first != -1 && Character.isWhitespace(first));
      buffered.reset();
      if (first == -1) {
        throw InvalidFieldsException.of("file", "must not be empty");
      }
      PortableFormat format = first == '{' ? PortableFormat.JSON : PortableFormat.YAML;
      try (JsonParser parser =
          format == PortableFormat.JSON
              ? json.createParser(buffered)
              : yamlReader.createParser(buffered)) {
        parser.nextToken();
        return new Read(format, node(parser, true, "", spools));
      }
    } catch (JacksonException e) {
      throw new InvalidFieldsException(
          List.of(new InvalidField("document", firstLine(e.getOriginalMessage()))));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Builds the node the parser stands on. Pieces sit at the root (a document of one piece) or in
   * the root's "items"; a piece's "records" list is spooled instead of kept.
   */
  private JsonNode node(JsonParser parser, boolean piece, String at, RecordSpools spools) {
    JsonToken token = parser.currentToken();
    if (token == JsonToken.START_OBJECT) {
      ObjectNode object = json.createObjectNode();
      boolean root = at.isEmpty();
      while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
        String name = parser.currentName();
        JsonToken value = parser.nextToken();
        String path = at.isEmpty() ? name : at + "." + name;
        if (piece && name.equals("records") && value == JsonToken.START_ARRAY) {
          object.set(name, spools.spool(parser, path));
        } else if (root && name.equals("items") && value == JsonToken.START_ARRAY) {
          ArrayNode items = object.putArray(name);
          int index = 0;
          while (parser.nextToken() != JsonToken.END_ARRAY) {
            items.add(node(parser, true, path + "[" + index++ + "]", spools));
          }
        } else {
          object.set(name, node(parser, false, path, spools));
        }
      }
      return object;
    }
    // Anything else is small: read as it is. The values after it in the file are not "trailing"
    // content, so that check is off.
    return json.readerFor(JsonNode.class)
        .without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .readValue(parser);
  }

  /**
   * Writes a document to a stream as it is built, adding to some of its objects content written on
   * the spot: a resource's records, read from the database a chunk at a time. Only the document's
   * small part is ever a tree.
   *
   * @param tails what to write at the end of an object, by the object (by identity)
   */
  public void write(
      JsonNode document,
      PortableFormat format,
      OutputStream out,
      Map<JsonNode, Consumer<JsonGenerator>> tails) {
    try (JsonGenerator generator =
        format == PortableFormat.JSON
            ? json.writerWithDefaultPrettyPrinter().createGenerator(out)
            : yaml.createGenerator(out)) {
      tree(generator, document, tails);
    }
  }

  private static void tree(
      JsonGenerator generator, JsonNode node, Map<JsonNode, Consumer<JsonGenerator>> tails) {
    if (node.isObject()) {
      generator.writeStartObject();
      for (Map.Entry<String, JsonNode> property : node.properties()) {
        generator.writeName(property.getKey());
        tree(generator, property.getValue(), tails);
      }
      Consumer<JsonGenerator> tail = tails.get(node);
      if (tail != null) {
        tail.accept(generator);
      }
      generator.writeEndObject();
    } else if (node.isArray()) {
      generator.writeStartArray();
      for (JsonNode item : node) {
        tree(generator, item, tails);
      }
      generator.writeEndArray();
    } else {
      generator.writeTree(node);
    }
  }

  public String write(JsonNode document, PortableFormat format) {
    return format == PortableFormat.JSON
        ? printer.pretty(document) + "\n"
        : yaml.writeValueAsString(document);
  }

  /** A file name from a piece's name: "Capturas" gives "capturas.mockupapi.yaml". */
  public static String fileName(String name, PortableFormat format, String standard) {
    String base =
        Normalizer.normalize(name, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
    return (base.isEmpty() ? "mockupapi" : base)
        + "."
        + standard
        + "."
        + (format == PortableFormat.JSON ? "json" : "yaml");
  }

  private static String firstLine(String message) {
    String line = message == null ? "" : message.lines().findFirst().orElse("");
    return line.isBlank() ? "is not valid JSON or YAML" : line;
  }
}
