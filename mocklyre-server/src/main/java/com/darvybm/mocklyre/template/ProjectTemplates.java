package com.darvybm.mocklyre.template;

import com.darvybm.mocklyre.dto.request.ImportRequest;
import com.darvybm.mocklyre.dto.request.TemplateProjectRequest;
import com.darvybm.mocklyre.dto.response.ImportResponse;
import com.darvybm.mocklyre.dto.response.TemplateSummary;
import com.darvybm.mocklyre.dto.response.TemplateVariable;
import com.darvybm.mocklyre.exception.InvalidField;
import com.darvybm.mocklyre.exception.InvalidFieldsException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.portability.PortabilityService;
import com.darvybm.mocklyre.portability.PortableText;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * The templates that come with Mocklyre (resources/templates/*.yaml): Mocklyre documents with a
 * {@code template} block that tells the galleries what they are and the values they ask for,
 * written into the document as {@code {{template.key}}}. A template starts a new project, or adds
 * its pieces to one that exists; its {@code galleries} say where it is offered. See
 * docs/templates.md.
 */
@Component
public class ProjectTemplates {

  private static final Pattern ID = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

  /** Where a template can be offered: new project, or the "new" of each kind of piece. */
  private static final List<String> GALLERIES =
      List.of("project", "resource", "endpoint", "stream", "webhook", "scenario");

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*template\\.(\\w+)\\s*}}");

  /** Characters a value may not hold: it lands inside JSON bodies and variables as it is. */
  private static final Pattern UNSAFE = Pattern.compile("[\"\\\\{}\\p{Cntrl}]");

  private record Loaded(TemplateSummary summary, ObjectNode document) {}

  private final Map<String, Loaded> templates = new LinkedHashMap<>();
  private final PortabilityService portability;
  private final JsonMapper json;

  public ProjectTemplates(PortabilityService portability, PortableText text, JsonMapper json)
      throws IOException {
    this.portability = portability;
    this.json = json;
    Resource[] files =
        new PathMatchingResourcePatternResolver().getResources("classpath*:templates/*.yaml");
    List<Loaded> loaded = new ArrayList<>();
    for (Resource file : files) {
      String name = Objects.requireNonNull(file.getFilename());
      String content = file.getContentAsString(StandardCharsets.UTF_8);
      if (!(text.read(content).tree() instanceof ObjectNode document)) {
        throw new IllegalStateException("templates/" + name + " is not a document");
      }
      loaded.add(load(name.substring(0, name.length() - ".yaml".length()), document));
    }
    loaded.sort(Comparator.comparing(template -> template.summary().title()));
    loaded.forEach(template -> templates.put(template.summary().id(), template));
  }

  public List<TemplateSummary> list(@Nullable String kind) {
    return templates.values().stream()
        .map(Loaded::summary)
        .filter(summary -> kind == null || kind.isBlank() || summary.galleries().contains(kind))
        .toList();
  }

  /** Creates the template's project, its values written in, as importing it would. */
  public ImportResponse createProject(String id, TemplateProjectRequest request, User owner) {
    return portability.importProject(filled(id, request), owner);
  }

  /**
   * Adds the template's pieces to a project, its values written in, as importing them would: a
   * piece whose path or name the project has already comes in as a copy, and the project's own
   * settings stay as they are.
   */
  public ImportResponse addToProject(
      UUID projectId, String id, TemplateProjectRequest request, User owner) {
    return portability.importInto(projectId, filled(id, request), owner);
  }

  private ImportRequest filled(String id, TemplateProjectRequest request) {
    Loaded template = templates.get(id);
    if (template == null) {
      throw ResourceNotFoundException.of("Template", id);
    }
    Map<String, String> values = values(template.summary(), request.variables());
    ObjectNode document = template.document().deepCopy();
    document.remove("template");
    JsonNode filled = fill(document, values);
    return new ImportRequest(json.writeValueAsString(filled), false, Map.of());
  }

  private static Map<String, String> values(TemplateSummary summary, Map<String, String> given) {
    List<InvalidField> problems = new ArrayList<>();
    for (String key : given.keySet()) {
      if (summary.variables().stream().noneMatch(variable -> variable.key().equals(key))) {
        problems.add(new InvalidField("variables." + key, "is not a variable of this template"));
      }
    }
    Map<String, String> values = new LinkedHashMap<>();
    for (TemplateVariable variable : summary.variables()) {
      String value = given.get(variable.key());
      value = value == null || value.isBlank() ? variable.defaultValue() : value.strip();
      String at = "variables." + variable.key();
      if (value.length() > TemplateProjectRequest.MAX_VALUE) {
        problems.add(
            new InvalidField(at, "must be at most " + TemplateProjectRequest.MAX_VALUE + " long"));
      } else if (UNSAFE.matcher(value).find()) {
        problems.add(new InvalidField(at, "must not hold quotes, backslashes or braces"));
      } else if (variable.options() != null && !variable.options().contains(value)) {
        problems.add(new InvalidField(at, "must be one of " + variable.options()));
      }
      values.put(variable.key(), value);
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    return values;
  }

  /** The tree with every {{template.key}} in its texts replaced by the key's value. */
  private static JsonNode fill(JsonNode node, Map<String, String> values) {
    if (node instanceof ObjectNode object) {
      object.propertyNames().stream()
          .toList()
          .forEach(name -> object.set(name, fill(object.get(name), values)));
      return object;
    }
    if (node instanceof ArrayNode array) {
      for (int i = 0; i < array.size(); i++) {
        array.set(i, fill(array.get(i), values));
      }
      return array;
    }
    if (node.isString()) {
      Matcher matcher = PLACEHOLDER.matcher(node.asString());
      return StringNode.valueOf(
          matcher.replaceAll(
              match -> Matcher.quoteReplacement(values.getOrDefault(match.group(1), ""))));
    }
    return node;
  }

  private static Loaded load(String id, ObjectNode document) {
    String at = "templates/" + id + ".yaml: ";
    if (!ID.matcher(id).matches()) {
      throw new IllegalStateException(at + "the file name must be an id such as tienda-online");
    }
    if (!(document.get("template") instanceof ObjectNode block)) {
      throw new IllegalStateException(at + "has no template block");
    }
    if (!id.equals(text(block, "id"))) {
      throw new IllegalStateException(at + "its id must be its file name");
    }
    List<TemplateVariable> variables = new ArrayList<>();
    for (JsonNode variable : block.path("variables")) {
      List<String> options = null;
      if (variable.get("options") instanceof ArrayNode list) {
        options = list.valueStream().map(JsonNode::asString).toList();
      }
      variables.add(
          new TemplateVariable(
              required(variable, "key", at),
              required(variable, "label", at),
              required(variable, "default", at),
              options));
    }
    String kind = document.path("kind").asString("project");
    List<String> galleries =
        block.get("galleries") instanceof ArrayNode list
            ? list.valueStream().map(JsonNode::asString).toList()
            : List.of(kind);
    if (galleries.isEmpty() || !GALLERIES.containsAll(galleries)) {
      throw new IllegalStateException(at + "galleries must be some of " + GALLERIES);
    }
    if (galleries.contains("project") && !kind.equals("project")) {
      throw new IllegalStateException(at + "only a project document can start a project");
    }
    Map<String, Integer> counts = new LinkedHashMap<>();
    if (kind.equals("project")) {
      for (JsonNode item : document.path("items")) {
        counts.merge(item.path("kind").asString(""), 1, Integer::sum);
      }
    } else {
      counts.put(kind, 1);
    }
    TemplateSummary summary =
        new TemplateSummary(
            id,
            kind,
            galleries,
            required(block, "title", at),
            required(block, "description", at),
            required(block, "category", at),
            required(block, "icon", at),
            block.path("tags").valueStream().map(JsonNode::asString).toList(),
            counts.getOrDefault("resource", 0),
            counts.getOrDefault("endpoint", 0),
            counts.getOrDefault("stream", 0),
            counts.getOrDefault("webhook", 0),
            counts.getOrDefault("scenario", 0),
            List.copyOf(variables));
    return new Loaded(summary, document);
  }

  private static String required(JsonNode node, String name, String at) {
    String value = text(node, name);
    if (value.isBlank()) {
      throw new IllegalStateException(at + "needs " + name);
    }
    return value;
  }

  private static String text(JsonNode node, String name) {
    JsonNode value = node.get(name);
    return value == null || value.isNull() ? "" : value.asString();
  }
}
