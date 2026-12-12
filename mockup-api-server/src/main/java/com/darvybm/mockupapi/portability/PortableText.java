package com.darvybm.mockupapi.portability;

import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.enums.PortableFormat;
import com.darvybm.mockupapi.webhook.WebhookJson;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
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
                    .setCodePointLimit(ImportRequest.MAX_LENGTH + 1)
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
  static final long MAX_TOKENS = 50_000_000;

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
