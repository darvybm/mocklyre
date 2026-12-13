package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.dto.request.ListFormat;
import com.darvybm.mocklyre.dto.response.ConnectionResponse;
import com.darvybm.mocklyre.dto.response.DestinationResponse;
import com.darvybm.mocklyre.dto.response.EndpointDetailResponse;
import com.darvybm.mocklyre.dto.response.EndpointSummaryResponse;
import com.darvybm.mocklyre.dto.response.PortableWarning;
import com.darvybm.mocklyre.dto.response.ResourceSummaryResponse;
import com.darvybm.mocklyre.dto.response.ScenarioResponse;
import com.darvybm.mocklyre.dto.response.ScenarioSequenceResponse;
import com.darvybm.mocklyre.dto.response.StreamDetailResponse;
import com.darvybm.mocklyre.dto.response.StreamSummaryResponse;
import com.darvybm.mocklyre.dto.response.WebhookDetailResponse;
import com.darvybm.mocklyre.dto.response.WebhookSummaryResponse;
import com.darvybm.mocklyre.dto.scenario.ScenarioData;
import com.darvybm.mocklyre.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mocklyre.dto.webhook.WebhookTrigger;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.ProjectSettings;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.AuthType;
import com.darvybm.mocklyre.model.enums.PortableKind;
import com.darvybm.mocklyre.model.enums.PortableWarningCode;
import com.darvybm.mocklyre.model.enums.ScenarioDataSource;
import com.darvybm.mocklyre.model.enums.StreamSource;
import com.darvybm.mocklyre.service.ConnectionService;
import com.darvybm.mocklyre.service.DestinationService;
import com.darvybm.mocklyre.service.DestinationService.Owner;
import com.darvybm.mocklyre.service.MockEndpointService;
import com.darvybm.mocklyre.service.ResourceData;
import com.darvybm.mocklyre.service.ResourceService;
import com.darvybm.mocklyre.service.ResourceSources;
import com.darvybm.mocklyre.service.ScenarioSequenceService;
import com.darvybm.mocklyre.service.ScenarioService;
import com.darvybm.mocklyre.service.StreamService;
import com.darvybm.mocklyre.service.WebhookService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes a project's pieces as Mocklyre documents, reading them as the API shows them to their
 * owner. Ids become paths and names, secrets are left out and each loss is told as a warning.
 */
@Component
@RequiredArgsConstructor
public class ProjectExporter {

  private final ResourceSources resourceSources;
  private final JsonMapper mapper;
  private final ResourceService resourceService;
  private final ResourceData resourceData;
  private final MockEndpointService endpointService;
  private final StreamService streamService;
  private final WebhookService webhookService;
  private final ScenarioService scenarioService;
  private final ScenarioSequenceService sequenceService;
  private final ConnectionService connectionService;
  private final DestinationService destinationService;

  /** A piece written out, with the name its file is called after. */
  public record Exported(ObjectNode item, String name) {}

  /** What one export reads of the project, loaded once and shared by its pieces. */
  final class Session {
    final Project project;
    final User owner;
    final boolean records;
    final List<PortableWarning> warnings = new ArrayList<>();
    private @Nullable Map<UUID, String> connectionNames;
    private @Nullable Map<UUID, String> streamPaths;
    private @Nullable Map<UUID, String> webhookNames;
    private @Nullable Map<UUID, String> scenarioSlugs;
    private final Map<UUID, EndpointDetailResponse> endpoints = new HashMap<>();

    /**
     * When the document goes to a stream: what to write at the end of some items, by item (by
     * identity), instead of putting it in the tree. Resources' records go here, so an export never
     * holds them (see PortableText#write).
     */
    final Map<JsonNode, Consumer<JsonGenerator>> tails = new IdentityHashMap<>();

    private boolean streaming;

    /** Records will be written as the document streams, not put in the tree. */
    void streamRecords() {
      streaming = true;
    }

    Session(Project project, User owner, boolean records) {
      this.project = project;
      this.owner = owner;
      this.records = records;
    }

    UUID projectId() {
      return project.getId();
    }

    void warn(PortableWarningCode code, @Nullable String item, @Nullable String detail) {
      warnings.add(new PortableWarning(code, item, detail));
    }

    Map<UUID, String> connectionNames() {
      if (connectionNames == null) {
        connectionNames =
            connectionService.list(projectId(), owner).stream()
                .collect(Collectors.toMap(ConnectionResponse::id, ConnectionResponse::name));
      }
      return connectionNames;
    }

    Map<UUID, String> streamPaths() {
      if (streamPaths == null) {
        streamPaths =
            streamService.list(projectId(), owner).stream()
                .collect(Collectors.toMap(StreamSummaryResponse::id, s -> path(s.id())));
      }
      return streamPaths;
    }

    private String path(UUID streamId) {
      return streamService.get(projectId(), streamId, owner).path();
    }

    Map<UUID, String> webhookNames() {
      if (webhookNames == null) {
        webhookNames =
            webhookService.list(projectId(), owner).stream()
                .collect(
                    Collectors.toMap(WebhookSummaryResponse::id, WebhookSummaryResponse::name));
      }
      return webhookNames;
    }

    Map<UUID, String> scenarioSlugs() {
      if (scenarioSlugs == null) {
        scenarioSlugs =
            scenarioService.list(projectId(), owner).stream()
                .collect(Collectors.toMap(ScenarioResponse::id, ScenarioResponse::slug));
      }
      return scenarioSlugs;
    }

    Optional<EndpointDetailResponse> endpoint(UUID id) {
      if (!endpoints.containsKey(id)) {
        try {
          endpoints.put(id, endpointService.get(projectId(), id, owner));
        } catch (RuntimeException e) {
          return Optional.empty();
        }
      }
      return Optional.ofNullable(endpoints.get(id));
    }
  }

  Session session(Project project, User owner, boolean records) {
    return new Session(project, owner, records);
  }

  // ------------------------------------------------------------------ the whole project

  /** Every piece of the project, in the order they are created. */
  List<ObjectNode> all(Session session) {
    UUID projectId = session.projectId();
    User owner = session.owner;
    List<ObjectNode> items = new ArrayList<>();
    connectionService.list(projectId, owner).forEach(c -> items.add(connection(session, c)));
    resourceService.list(projectId, owner).stream()
        .map(ResourceSummaryResponse::id)
        .forEach(id -> items.add(resource(session, id).item()));
    endpointService.list(projectId, owner, Pageable.unpaged()).content().stream()
        .map(EndpointSummaryResponse::id)
        .forEach(
            id -> items.add(endpoint(session, endpointService.get(projectId, id, owner)).item()));
    streamService.list(projectId, owner).stream()
        .map(StreamSummaryResponse::id)
        .forEach(id -> items.add(stream(session, id).item()));
    webhookService.list(projectId, owner).stream()
        .map(WebhookSummaryResponse::id)
        .forEach(id -> items.add(webhook(session, id).item()));
    scenarioService.list(projectId, owner).forEach(s -> items.add(scenario(session, s).item()));
    sequenceService.list(projectId, owner).forEach(s -> items.add(sequence(session, s).item()));
    return items;
  }

  /** The project's own spec: its name, look and settings; its authentication is left out. */
  ObjectNode projectSpec(Session session) {
    Project project = session.project;
    if (project.getAuth().getType() != AuthType.NONE) {
      session.warn(PortableWarningCode.AUTH_REMOVED, "project", project.getAuth().getType().name());
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", project.getName());
    if (project.getDescription() != null) {
      spec.put("description", project.getDescription());
    }
    if (project.getColor() != null) {
      spec.put("color", project.getColor().name());
    }
    if (project.getIcon() != null) {
      spec.put("icon", project.getIcon());
    }
    ProjectSettings settings = project.getSettings();
    ObjectNode written = spec.putObject("settings");
    written.put("paginationStyle", settings.getPaginationStyle().name());
    written.put("responseEnvelope", settings.getResponseEnvelope().name());
    written.put("namingConvention", settings.getNamingConvention().name());
    written.put("errorFormat", settings.getErrorFormat().name());
    written.put("corsEnabled", settings.isCorsEnabled());
    written.set("allowedOrigins", mapper.valueToTree(settings.getAllowedOrigins()));
    written.put("defaultDelayMs", settings.getDefaultDelayMs());
    return spec;
  }

  // ------------------------------------------------------------------ one piece

  /** A piece by its kind and id; empty when the project has none such. */
  Optional<Exported> piece(Session session, PortableKind kind, UUID id) {
    UUID projectId = session.projectId();
    User owner = session.owner;
    try {
      return Optional.of(
          switch (kind) {
            case RESOURCE -> resource(session, id);
            case ENDPOINT -> endpoint(session, endpointService.get(projectId, id, owner));
            case STREAM -> stream(session, id);
            case WEBHOOK -> webhook(session, id);
            case SCENARIO -> scenario(session, scenarioService.get(projectId, id, owner));
            case SEQUENCE ->
                sequence(
                    session,
                    sequenceService.list(projectId, owner).stream()
                        .filter(s -> s.id().equals(id))
                        .findFirst()
                        .orElseThrow());
            case CONNECTION ->
                connectionService.list(projectId, owner).stream()
                    .filter(c -> c.id().equals(id))
                    .findFirst()
                    .map(c -> new Exported(connection(session, c), c.name()))
                    .orElseThrow();
            case PROJECT -> throw new IllegalArgumentException("A project is not a piece");
          });
    } catch (RuntimeException e) {
      // Not found in the project, or not a piece: the caller tells it as not found.
      return Optional.empty();
    }
  }

  /** The envelope of a piece, without the document version. */
  private ObjectNode item(PortableKind kind, ObjectNode spec) {
    ObjectNode item = mapper.createObjectNode();
    item.put("kind", kind.key());
    item.set("spec", spec);
    return item;
  }

  private Exported resource(Session session, UUID id) {
    MockResource resource = resourceService.owned(session.projectId(), id, session.owner);
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", resource.getName());
    spec.put("icon", resource.getIcon());
    spec.put("basePath", resource.getBasePath());
    spec.put("idField", resource.getIdField());
    spec.set("fields", mapper.valueToTree(resourceData.fields(resource)));
    spec.set("operations", mapper.valueToTree(List.copyOf(resource.getOperations())));
    spec.put("defaultPageSize", resource.getDefaultPageSize());
    spec.put("maxPageSize", resource.getMaxPageSize());
    spec.put("delayMinMs", resource.getDelayMinMs());
    spec.put("delayMaxMs", resource.getDelayMaxMs());
    spec.put("failureRate", resource.getFailureRate());
    spec.put("failureStatusCode", resource.getFailureStatusCode());
    ListFormat listFormat = resourceSources.listFormat(resource);
    if (listFormat != null) {
      spec.set("listFormat", mapper.valueToTree(listFormat));
    }
    destinations(session, Owner.RESOURCE, id, spec, false);
    ObjectNode item = item(PortableKind.RESOURCE, spec);
    if (session.records && session.streaming) {
      // Written when the document reaches this item: a chunk of records read, written, dropped.
      session.tails.put(
          item,
          generator -> {
            generator.writeName("records");
            generator.writeStartArray();
            resourceData.forEachText(
                resource,
                MockRecord.REAL,
                texts -> texts.forEach(text -> generator.writeTree(mapper.readTree(text))));
            generator.writeEndArray();
          });
    } else if (session.records) {
      ArrayNode list = item.putArray("records");
      resourceData.forEachText(
          resource,
          MockRecord.REAL,
          texts -> texts.forEach(text -> list.add(mapper.readTree(text))));
    }
    return new Exported(item, resource.getName());
  }

  private Exported endpoint(Session session, EndpointDetailResponse endpoint) {
    var auth = endpoint.auth();
    String ref = endpoint.method() + " " + endpoint.pathTemplate();
    if (endpoint.authMode() == AuthMode.CUSTOM && auth != null && auth.type() != AuthType.NONE) {
      session.warn(PortableWarningCode.AUTH_REMOVED, "endpoint:" + ref, auth.type().name());
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", endpoint.name());
    if (endpoint.description() != null && !endpoint.description().isEmpty()) {
      spec.put("description", endpoint.description());
    }
    if (endpoint.collection() != null) {
      spec.put("collection", endpoint.collection());
    }
    spec.put("method", endpoint.method().name());
    spec.put("pathTemplate", endpoint.pathTemplate());
    spec.put("enabled", endpoint.enabled());
    if (endpoint.expiresAt() != null) {
      spec.put("expiresAt", endpoint.expiresAt().toString());
    }
    spec.put("authMode", endpoint.authMode().name());
    if (auth == null) {
      spec.putNull("auth");
    } else {
      ObjectNode written = spec.putObject("auth");
      written.put("type", auth.type().name());
      if (auth.apiKeyHeader() != null && !auth.apiKeyHeader().isEmpty()) {
        written.put("apiKeyHeader", auth.apiKeyHeader());
      }
      if (auth.basicUsername() != null && !auth.basicUsername().isEmpty()) {
        written.put("basicUsername", auth.basicUsername());
      }
    }
    ArrayNode responses = mapper.valueToTree(endpoint.responses());
    for (JsonNode response : responses) {
      ObjectNode written = (ObjectNode) response;
      written.remove("id");
      dropNull(written, "body");
      dropNull(written, "source");
      for (JsonNode rule : written.path("rules")) {
        ((ObjectNode) rule).remove("id");
        dropNull((ObjectNode) rule, "value");
      }
    }
    spec.set("responses", responses);
    if (endpoint.checks() != null) {
      ObjectNode checks = mapper.valueToTree(endpoint.checks());
      if (checks.get("signature") instanceof ObjectNode signature) {
        // The key it checks with never travels: the import leaves the signature out.
        signature.remove("secret");
        session.warn(PortableWarningCode.SIGNATURE_REMOVED, "endpoint:" + ref, null);
      }
      spec.set("checks", checks);
    }
    return new Exported(item(PortableKind.ENDPOINT, spec), endpoint.name());
  }

  private Exported stream(Session session, UUID id) {
    StreamDetailResponse stream = streamService.get(session.projectId(), id, session.owner);
    boolean replaying = stream.source() == StreamSource.REPLAY;
    if (replaying) {
      session.warn(PortableWarningCode.REPLAY_DROPPED, "stream:" + stream.path(), null);
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", stream.name());
    spec.put("icon", stream.icon());
    spec.put("path", stream.path());
    spec.put("channel", stream.channel().name());
    spec.put("status", stream.status().name());
    // A file played back stays behind: the stream keeps its own fields instead.
    spec.put("source", replaying ? StreamSource.FIELDS.name() : stream.source().name());
    spec.put("resourcePath", stream.resourcePath());
    spec.set("resourceMode", mapper.valueToTree(stream.resourceMode()));
    spec.putNull("replay");
    spec.put("entityCount", stream.entityCount());
    spec.put("eventsPerMinute", stream.eventsPerMinute());
    spec.set("emitter", mapper.valueToTree(stream.emitter()));
    spec.set("fields", mapper.valueToTree(stream.fields()));
    spec.set("fieldStates", mapper.valueToTree(stream.fieldStates()));
    spec.set("notices", mapper.valueToTree(stream.notices()));
    spec.put("typeField", stream.typeField());
    spec.put("eventName", stream.eventName());
    spec.put("chartField", stream.chartField());
    spec.put("unit", stream.unit());
    spec.set("rhythm", mapper.valueToTree(stream.rhythm()));
    spec.set("chaos", mapper.valueToTree(stream.chaos()));
    spec.set("seed", mapper.valueToTree(stream.seed()));
    destinations(session, Owner.STREAM, id, spec, true);
    return new Exported(item(PortableKind.STREAM, spec), stream.name());
  }

  private Exported webhook(Session session, UUID id) {
    WebhookDetailResponse webhook = webhookService.get(session.projectId(), id, session.owner);
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", webhook.name());
    spec.put("icon", webhook.icon());
    spec.put("url", webhook.url());
    spec.put("status", webhook.status().name());
    if (webhook.trigger() instanceof WebhookTrigger.Stream stream) {
      ObjectNode trigger = spec.putObject("trigger");
      trigger.put("kind", stream.kind());
      trigger.put("streamPath", session.streamPaths().getOrDefault(stream.streamId(), ""));
      trigger.put("eventType", stream.eventType());
    } else {
      spec.set("trigger", mapper.valueToTree(webhook.trigger()));
    }
    spec.set("content", mapper.valueToTree(webhook.content()));
    spec.set("delivery", mapper.valueToTree(webhook.delivery()));
    ObjectNode signature = mapper.valueToTree(webhook.signature());
    signature.remove("secret");
    spec.set("signature", signature);
    spec.set("chaos", mapper.valueToTree(webhook.chaos()));
    destinations(session, Owner.WEBHOOK, id, spec, false);
    return new Exported(item(PortableKind.WEBHOOK, spec), webhook.name());
  }

  private Exported scenario(Session session, ScenarioResponse scenario) {
    ScenarioData data = scenario.data();
    if (data != null && data.source() == ScenarioDataSource.SNAPSHOT) {
      session.warn(PortableWarningCode.SNAPSHOT_DROPPED, "scenario:" + scenario.slug(), null);
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", scenario.name());
    spec.put("slug", scenario.slug());
    if (data == null || data.source() == ScenarioDataSource.SNAPSHOT) {
      spec.putNull("data");
    } else {
      ObjectNode written = spec.putObject("data");
      written.put("source", data.source().name());
      written.set("template", mapper.valueToTree(data.template()));
    }
    spec.set("network", mapper.valueToTree(scenario.network()));
    spec.set("auth", mapper.valueToTree(scenario.auth()));
    spec.put("ignoreOwnChaos", scenario.ignoreOwnChaos());
    ArrayNode endpoints = spec.putArray("endpoints");
    for (ScenarioEndpointOverride override : scenario.endpoints()) {
      session
          .endpoint(override.endpointId())
          .ifPresent(endpoint ->
              endpoint.responses().stream()
                  .filter(response -> response.id().equals(override.responseId()))
                  .findFirst()
                  .ifPresent(response -> {
                    ObjectNode written = endpoints.addObject();
                    written.put("endpoint", endpoint.method() + " " + endpoint.pathTemplate());
                    written.put("response", response.name());
                  }));
    }
    spec.set(
        "streams", overrides(scenario.streams(), "streamId", "streamPath", session.streamPaths()));
    spec.set(
        "webhooks", overrides(scenario.webhooks(), "webhookId", "webhook", session.webhookNames()));
    return new Exported(item(PortableKind.SCENARIO, spec), scenario.name());
  }

  /** Overrides whose id becomes the path or name of what they act on, written first. */
  private ArrayNode overrides(List<?> list, String idKey, String refKey, Map<UUID, String> refs) {
    ArrayNode written = mapper.createArrayNode();
    for (Object override : list) {
      ObjectNode tree = mapper.valueToTree(override);
      UUID id = UUID.fromString(tree.path(idKey).asString());
      ObjectNode entry = written.addObject();
      entry.put(refKey, refs.getOrDefault(id, ""));
      tree.remove(idKey);
      entry.setAll(tree);
    }
    return written;
  }

  private Exported sequence(Session session, ScenarioSequenceResponse sequence) {
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", sequence.name());
    spec.put("loop", sequence.loop());
    ArrayNode steps = spec.putArray("steps");
    sequence
        .steps()
        .forEach(step -> {
          ObjectNode written = steps.addObject();
          written.put(
              "scenario",
              step.scenarioId() == null ? null : session.scenarioSlugs().get(step.scenarioId()));
          written.put("seconds", step.seconds());
        });
    return new Exported(item(PortableKind.SEQUENCE, spec), sequence.name());
  }

  private ObjectNode connection(Session session, ConnectionResponse connection) {
    if (!connection.secretsSet().isEmpty()) {
      session.warn(PortableWarningCode.SECRETS_REMOVED, "connection:" + connection.name(), null);
    }
    ObjectNode spec = mapper.createObjectNode();
    spec.put("name", connection.name());
    spec.put("kind", connection.kind());
    spec.set("settings", mapper.valueToTree(connection.settings()));
    return item(PortableKind.CONNECTION, spec);
  }

  /**
   * A piece's destinations, pointing to their connections by name. Streams always carry the list;
   * resources and webhooks only when they have some.
   */
  private void destinations(
      Session session, Owner kind, UUID ownerId, ObjectNode spec, boolean always) {
    List<DestinationResponse> list =
        destinationService.list(session.projectId(), kind, ownerId, session.owner);
    if (list.isEmpty() && !always) {
      return;
    }
    Function<UUID, String> names = id -> session.connectionNames().getOrDefault(id, "");
    ArrayNode written = spec.putArray("destinations");
    for (DestinationResponse destination : list) {
      ObjectNode entry = written.addObject();
      entry.put("connection", names.apply(destination.connectionId()));
      entry.put("enabled", destination.enabled());
      entry.put("target", destination.target());
      entry.put("format", destination.format().name());
      entry.put("partitionKey", destination.partitionKey());
      entry.put("batchSize", destination.batchSize());
      entry.put("batchIntervalMs", destination.batchIntervalMs());
      entry.put("compression", destination.compression().name());
      entry.put("applyChaos", destination.applyChaos());
      if (destination.operations() != null) {
        entry.set("operations", mapper.valueToTree(destination.operations()));
      }
    }
  }

  private static void dropNull(ObjectNode node, String key) {
    if (node.path(key).isNull()) {
      node.remove(key);
    }
  }
}
