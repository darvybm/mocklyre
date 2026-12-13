package com.darvybm.mocklyre.portability;

import com.darvybm.mocklyre.connector.ConnectorField;
import com.darvybm.mocklyre.connector.ConnectorKind;
import com.darvybm.mocklyre.dto.request.ConnectionRequest;
import com.darvybm.mocklyre.dto.request.DestinationRequest;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ResourceRequest;
import com.darvybm.mocklyre.dto.request.ScenarioCreateRequest;
import com.darvybm.mocklyre.dto.request.ScenarioSequenceRequest;
import com.darvybm.mocklyre.dto.request.ScenarioUpdateRequest;
import com.darvybm.mocklyre.dto.request.StreamRequest;
import com.darvybm.mocklyre.dto.request.StreamStatusRequest;
import com.darvybm.mocklyre.dto.request.StreamUpdateRequest;
import com.darvybm.mocklyre.dto.request.WebhookRequest;
import com.darvybm.mocklyre.dto.request.WebhookUpdateRequest;
import com.darvybm.mocklyre.dto.response.DestinationResponse;
import com.darvybm.mocklyre.dto.response.ImportItem;
import com.darvybm.mocklyre.dto.response.PortableWarning;
import com.darvybm.mocklyre.dto.response.WebhookDetailResponse;
import com.darvybm.mocklyre.exception.ApplicationException;
import com.darvybm.mocklyre.exception.InvalidFieldsException;
import com.darvybm.mocklyre.model.entity.Connection;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.MockScenario;
import com.darvybm.mocklyre.model.entity.MockStream;
import com.darvybm.mocklyre.model.entity.MockWebhook;
import com.darvybm.mocklyre.model.entity.ScenarioSequence;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.ImportAction;
import com.darvybm.mocklyre.model.enums.ImportMode;
import com.darvybm.mocklyre.model.enums.PortableKind;
import com.darvybm.mocklyre.model.enums.PortableWarningCode;
import com.darvybm.mocklyre.model.enums.StreamSource;
import com.darvybm.mocklyre.model.enums.StreamTemplate;
import com.darvybm.mocklyre.model.enums.WebhookStatus;
import com.darvybm.mocklyre.portability.PortableDocument.Piece;
import com.darvybm.mocklyre.repository.ConnectionRepository;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.repository.MockScenarioRepository;
import com.darvybm.mocklyre.repository.MockStreamRepository;
import com.darvybm.mocklyre.repository.MockWebhookRepository;
import com.darvybm.mocklyre.repository.ScenarioSequenceRepository;
import com.darvybm.mocklyre.service.ConnectionService;
import com.darvybm.mocklyre.service.DestinationService;
import com.darvybm.mocklyre.service.DestinationService.Owner;
import com.darvybm.mocklyre.service.MockEndpointService;
import com.darvybm.mocklyre.service.RecordService;
import com.darvybm.mocklyre.service.ResourceService;
import com.darvybm.mocklyre.service.ScenarioSequenceService;
import com.darvybm.mocklyre.service.ScenarioService;
import com.darvybm.mocklyre.service.StreamService;
import com.darvybm.mocklyre.service.WebhookService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Brings a document's pieces into a project through the same services the screens use, so every
 * rule that applies when creating something by hand applies here too. Each piece is created, copied
 * under a free path or name, replaced or left out, in its own transaction: a piece that fails is
 * told with its reason and the rest goes on.
 */
@Slf4j
@Component
public class ProjectImporter {

  private final JsonMapper mapper;
  private final Validator validator;
  private final TransactionTemplate transaction;
  private final ResourceService resourceService;
  private final RecordService recordService;
  private final MockEndpointService endpointService;
  private final StreamService streamService;
  private final WebhookService webhookService;
  private final ScenarioService scenarioService;
  private final ScenarioSequenceService sequenceService;
  private final ConnectionService connectionService;
  private final DestinationService destinationService;
  private final MockResourceRepository resources;
  private final MockEndpointRepository endpoints;
  private final MockStreamRepository streams;
  private final MockWebhookRepository webhooks;
  private final MockScenarioRepository scenarios;
  private final ScenarioSequenceRepository sequences;
  private final ConnectionRepository connections;
  private final Clock clock;

  @SuppressWarnings("java:S107") // The services a document's pieces go through.
  public ProjectImporter(
      JsonMapper mapper,
      Validator validator,
      PlatformTransactionManager transactions,
      ResourceService resourceService,
      RecordService recordService,
      MockEndpointService endpointService,
      StreamService streamService,
      WebhookService webhookService,
      ScenarioService scenarioService,
      ScenarioSequenceService sequenceService,
      ConnectionService connectionService,
      DestinationService destinationService,
      MockResourceRepository resources,
      MockEndpointRepository endpoints,
      MockStreamRepository streams,
      MockWebhookRepository webhooks,
      MockScenarioRepository scenarios,
      ScenarioSequenceRepository sequences,
      ConnectionRepository connections,
      Clock clock) {
    this.mapper = mapper;
    this.validator = validator;
    this.transaction = new TransactionTemplate(transactions);
    this.resourceService = resourceService;
    this.recordService = recordService;
    this.endpointService = endpointService;
    this.streamService = streamService;
    this.webhookService = webhookService;
    this.scenarioService = scenarioService;
    this.sequenceService = sequenceService;
    this.connectionService = connectionService;
    this.destinationService = destinationService;
    this.resources = resources;
    this.endpoints = endpoints;
    this.streams = streams;
    this.webhooks = webhooks;
    this.scenarios = scenarios;
    this.sequences = sequences;
    this.connections = connections;
    this.clock = clock;
  }

  /** What importing does with one piece, and how it went. */
  static final class Planned {
    final Piece piece;
    final String key;
    final String ref;
    final @Nullable UUID existingId;
    final ImportAction action;
    @Nullable String finalRef;
    @Nullable String error;

    Planned(Piece piece, @Nullable UUID existingId, ImportAction action) {
      this.piece = piece;
      this.key = piece.key();
      this.ref = piece.ref();
      this.existingId = existingId;
      this.action = action;
    }

    boolean replaces() {
      return action == ImportAction.REPLACE && existingId != null;
    }

    ImportItem item() {
      return new ImportItem(
          key, piece.kind(), piece.name(), ref, existingId != null, action, finalRef, error);
    }
  }

  /**
   * What importing would do with each piece, in the order they are created. A piece that clashes
   * with one of the project is copied unless asked otherwise; creating it is not an option.
   */
  public List<Planned> plan(UUID projectId, List<Piece> pieces, Map<String, ImportAction> actions) {
    Map<String, UUID> existing = existing(projectId);
    return pieces.stream()
        .sorted(
            java.util.Comparator.comparingInt(
                piece -> PortableDocument.ORDER.indexOf(piece.kind())))
        .map(piece -> {
          UUID existingId = existing.get(piece.key());
          ImportAction asked = actions.get(piece.key());
          ImportAction action;
          if (existingId != null) {
            action = asked != null && asked != ImportAction.CREATE ? asked : ImportAction.COPY;
          } else {
            action = asked == ImportAction.SKIP ? ImportAction.SKIP : ImportAction.CREATE;
          }
          return new Planned(piece, existingId, action);
        })
        .toList();
  }

  /** Everything the project has, by kind and ref, with its id. */
  private Map<String, UUID> existing(UUID projectId) {
    Map<String, UUID> refs = new HashMap<>();
    for (MockResource resource : resources.findAllByProjectIdOrderByBasePathAsc(projectId)) {
      refs.put("resource:" + resource.getBasePath(), resource.getId());
    }
    for (MockEndpoint endpoint : endpoints.findAllByProjectId(projectId, Pageable.unpaged())) {
      refs.put(
          "endpoint:" + endpoint.getMethod() + " " + endpoint.getPathTemplate(), endpoint.getId());
    }
    for (MockStream stream : streams.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      refs.put("stream:" + stream.getPath(), stream.getId());
    }
    for (MockWebhook webhook : webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      refs.putIfAbsent("webhook:" + webhook.getName(), webhook.getId());
    }
    for (MockScenario scenario : scenarios.findAllByProjectIdOrderByCreatedAtDesc(projectId)) {
      refs.put("scenario:" + scenario.getSlug(), scenario.getId());
    }
    for (Connection connection : connections.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      refs.putIfAbsent("connection:" + connection.getName(), connection.getId());
    }
    for (ScenarioSequence sequence : sequences.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      refs.putIfAbsent("sequence:" + sequence.getName(), sequence.getId());
    }
    return refs;
  }

  // ------------------------------------------------------------------ applying

  /** Pieces copied under another ref along the import, so others point to the copy. */
  private static final class Renames {
    private final Map<PortableKind, Map<String, String>> byKind = new EnumMap<>(PortableKind.class);

    void put(PortableKind kind, String from, String to) {
      byKind.computeIfAbsent(kind, k -> new HashMap<>()).put(from, to);
    }

    String of(PortableKind kind, String ref) {
      return byKind.getOrDefault(kind, Map.of()).getOrDefault(ref, ref);
    }
  }

  /** One import into a project: who imports, what was renamed and what went wrong. */
  private record Run(
      UUID projectId,
      User owner,
      Renames renames,
      List<PortableWarning> warnings,
      RecordSpools spools) {

    void missing(String item, String detail) {
      warnings.add(new PortableWarning(PortableWarningCode.MISSING_REFERENCE, item, detail));
    }
  }

  /** Creates, copies or replaces each piece in order; a piece that fails does not stop the rest. */
  public void apply(
      UUID projectId,
      User owner,
      List<Planned> planned,
      List<PortableWarning> warnings,
      RecordSpools spools) {
    Set<String> taken = new HashSet<>(existing(projectId).keySet());
    Run run = new Run(projectId, owner, new Renames(), warnings, spools);
    for (Planned piece : planned) {
      if (piece.action == ImportAction.SKIP) {
        continue;
      }
      PortableKind kind = piece.piece.kind();
      String ref = piece.action == ImportAction.COPY ? freeRef(kind, piece.ref, taken) : piece.ref;
      List<PortableWarning> own = new ArrayList<>();
      Run inPiece = new Run(projectId, owner, run.renames(), own, spools);
      try {
        transaction.executeWithoutResult(status -> applyPiece(inPiece, piece, ref));
        warnings.addAll(own);
        if (piece.action == ImportAction.COPY) {
          run.renames().put(kind, piece.ref, ref);
        }
        taken.add(kind.key() + ":" + ref);
        piece.finalRef = ref;
      } catch (RuntimeException e) {
        piece.error = reason(e);
      }
    }
  }

  private void applyPiece(Run run, Planned planned, String ref) {
    Piece piece = planned.piece;
    switch (piece.kind()) {
      case CONNECTION -> applyConnection(run, planned, ref);
      case RESOURCE -> applyResource(run, planned, ref);
      case ENDPOINT -> applyEndpoint(run, planned, ref.substring(ref.indexOf(' ') + 1));
      case STREAM -> applyStream(run, planned, ref);
      case WEBHOOK -> applyWebhook(run, planned, ref);
      case SCENARIO -> applyScenario(run, planned, ref);
      case SEQUENCE -> applySequence(run, planned, ref);
      case PROJECT -> throw new IllegalArgumentException("A project is not a piece");
    }
  }

  /**
   * A ref no piece uses yet: "/orders" gives "/orders-2", "GET /pokemon/{id}" gives "GET
   * /pokemon-2/{id}", a slug "caida" gives "caida-2" and a name "Pagos" gives "Pagos (2)".
   */
  static String freeRef(PortableKind kind, String ref, Set<String> taken) {
    IntFunction<String> variant =
        n ->
            switch (kind) {
              case WEBHOOK, CONNECTION, SEQUENCE -> ref + " (" + n + ")";
              case SCENARIO -> ref + "-" + n;
              case ENDPOINT -> {
                int space = ref.indexOf(' ');
                yield ref.substring(0, space + 1) + numbered(ref.substring(space + 1), n);
              }
              default -> numbered(ref, n);
            };
    int n = 2;
    while (taken.contains(kind.key() + ":" + variant.apply(n))) {
      n++;
    }
    return variant.apply(n);
  }

  /** A path whose first segment gets the number: "/pokemon/{id}" gives "/pokemon-2/{id}". */
  private static String numbered(String path, int n) {
    String[] segments = path.split("/", -1);
    if (segments.length < 2) {
      return path + "-" + n;
    }
    segments[1] = segments[1] + "-" + n;
    return String.join("/", segments);
  }

  private void applyConnection(Run run, Planned planned, String name) {
    ObjectNode spec = planned.piece.spec();
    ObjectNode body = mapper.createObjectNode();
    body.put("name", name);
    body.set("kind", spec.get("kind"));
    body.set("settings", spec.has("settings") ? spec.get("settings") : mapper.createObjectNode());
    body.putObject("secrets");
    ConnectionRequest request = read(body, ConnectionRequest.class);
    if (planned.replaces()) {
      connectionService.update(run.projectId(), planned.existingId, request, run.owner());
    } else {
      connectionService.create(run.projectId(), request, run.owner());
    }
    boolean secrets =
        ConnectorKind.of(request.kind()).stream()
            .flatMap(kind -> kind.fields().stream())
            .anyMatch(ConnectorField::secret);
    if (secrets) {
      run.warnings()
          .add(
              new PortableWarning(PortableWarningCode.SECRETS_REMOVED, "connection:" + name, null));
    }
  }

  private void applyResource(Run run, Planned planned, String basePath) {
    ObjectNode spec = planned.piece.spec().deepCopy();
    JsonNode destinations = spec.remove("destinations");
    spec.put("basePath", basePath);
    if (spec.get("fields") instanceof ArrayNode fields) {
      retarget(fields, run.renames());
    }
    ArrayNode records = planned.piece.records();
    UUID id = planned.existingId;
    if (planned.replaces()) {
      resourceService.update(run.projectId(), id, read(spec, ResourceRequest.class), run.owner());
    } else {
      id =
          resourceService
              .create(run.projectId(), read(spec, ResourceRequest.class), run.owner())
              .id();
    }
    // Records stream from the document (or its spooled file) to the database, never as a list.
    if (records != null) {
      recordService.importRecords(
          run.projectId(), id, ImportMode.REPLACE, run.spools().records(records), run.owner());
    }
    applyDestinations(run, planned, Owner.RESOURCE, id, "resource:" + basePath, destinations);
  }

  /** Fields that point to a resource copied along the import point to the copy. */
  private static void retarget(ArrayNode fields, Renames renames) {
    for (JsonNode field : fields) {
      if (!(field instanceof ObjectNode written)) {
        continue;
      }
      JsonNode references = written.get("references");
      if (references != null && references.isString()) {
        written.put("references", renames.of(PortableKind.RESOURCE, references.asString()));
      }
      if (written.get("fields") instanceof ArrayNode nested) {
        retarget(nested, renames);
      }
      if (written.get("items") instanceof ObjectNode items) {
        retarget(singleton(items), renames);
      }
    }
  }

  private static ArrayNode singleton(ObjectNode node) {
    ArrayNode list = node.arrayNode();
    list.add(node);
    return list;
  }

  private void applyEndpoint(Run run, Planned planned, String path) {
    ObjectNode spec = planned.piece.spec().deepCopy();
    spec.put("pathTemplate", path);
    expired(spec);
    // Responses that read a resource copied along the import read the copy.
    for (JsonNode response : spec.path("responses")) {
      if (response.get("source") instanceof ObjectNode source
          && source.get("resourcePath") != null
          && source.get("resourcePath").isString()) {
        source.put(
            "resourcePath",
            run.renames().of(PortableKind.RESOURCE, source.get("resourcePath").asString()));
      }
    }
    // A signature comes without its key (it never travels): the endpoint comes without checking it.
    if (spec.get("checks") instanceof ObjectNode checks
        && checks.get("signature") instanceof ObjectNode signature
        && PortableDocument.text(signature, "secret").isBlank()) {
      checks.putNull("signature");
    }
    EndpointRequest request = read(spec, EndpointRequest.class);
    if (planned.replaces()) {
      endpointService.update(run.projectId(), planned.existingId, request, run.owner());
    } else {
      endpointService.create(run.projectId(), request, run.owner());
    }
  }

  /**
   * An endpoint that expired where it was exported comes disabled, without its expiry: it does not
   * answer, as there, and no endpoint can be saved with an expiry in the past.
   */
  private void expired(ObjectNode spec) {
    JsonNode expiresAt = spec.path("expiresAt");
    if (!expiresAt.isString()) {
      return;
    }
    try {
      if (!Instant.parse(expiresAt.asString()).isAfter(clock.instant())) {
        spec.remove("expiresAt");
        spec.put("enabled", false);
      }
    } catch (DateTimeParseException e) {
      // Left as it is: the endpoint's own rules tell what is wrong with it.
    }
  }

  private void applyStream(Run run, Planned planned, String path) {
    ObjectNode spec = planned.piece.spec().deepCopy();
    JsonNode status = spec.remove("status");
    JsonNode destinations = spec.remove("destinations");
    String resourcePath = PortableDocument.text(spec, "resourcePath");
    spec.put("path", path);
    if (resourcePath.isEmpty()) {
      spec.putNull("resourcePath");
    } else {
      spec.put("resourcePath", run.renames().of(PortableKind.RESOURCE, resourcePath));
    }
    if (StreamSource.REPLAY.name().equals(PortableDocument.text(spec, "source"))) {
      spec.put("source", StreamSource.FIELDS.name());
    }
    spec.putNull("replay");
    StreamUpdateRequest update = read(spec, StreamUpdateRequest.class);
    UUID id = planned.existingId;
    if (planned.replaces()) {
      streamService.update(run.projectId(), id, update, run.owner());
      streamService.setStatus(
          run.projectId(), id, read(statusBody(status), StreamStatusRequest.class), run.owner());
    } else {
      ObjectNode create = mapper.createObjectNode();
      for (String key :
          List.of(
              "name",
              "icon",
              "path",
              "channel",
              "source",
              "resourcePath",
              "resourceMode",
              "eventsPerMinute",
              "entityCount")) {
        create.set(key, spec.get(key));
      }
      create.set("status", status);
      // The fields come right after, with the update.
      if (StreamSource.FIELDS.name().equals(PortableDocument.text(spec, "source"))) {
        create.put("template", StreamTemplate.BLANK.name());
      } else {
        create.putNull("template");
      }
      id =
          streamService
              .create(run.projectId(), read(create, StreamRequest.class), run.owner())
              .id();
      streamService.update(run.projectId(), id, update, run.owner());
    }
    applyDestinations(run, planned, Owner.STREAM, id, "stream:" + path, destinations);
  }

  private ObjectNode statusBody(@Nullable JsonNode status) {
    ObjectNode body = mapper.createObjectNode();
    body.set("status", status);
    return body;
  }

  /** A trigger as the API takes it: a stream by its id, a resource by its path as imported. */
  private JsonNode trigger(Run run, JsonNode trigger) {
    ObjectNode resolved =
        trigger.isObject() ? ((ObjectNode) trigger).deepCopy() : mapper.createObjectNode();
    String kind = PortableDocument.text(resolved, "kind");
    if (kind.equals("STREAM")) {
      String path =
          run.renames().of(PortableKind.STREAM, PortableDocument.text(resolved, "streamPath"));
      MockStream stream =
          streams.findAllByProjectIdOrderByCreatedAtAsc(run.projectId()).stream()
              .filter(candidate -> candidate.getPath().equals(path))
              .findFirst()
              .orElseThrow(() ->
                  InvalidFieldsException.of("trigger.streamPath", "stream " + path + " not found"));
      resolved.remove("streamPath");
      resolved.put("streamId", stream.getId().toString());
    } else if (kind.equals("RESOURCE")) {
      resolved.put(
          "resourcePath",
          run.renames().of(PortableKind.RESOURCE, PortableDocument.text(resolved, "resourcePath")));
    }
    return resolved;
  }

  private void applyWebhook(Run run, Planned planned, String name) {
    ObjectNode spec = planned.piece.spec();
    JsonNode trigger = trigger(run, spec.path("trigger"));
    UUID id = planned.existingId;
    if (!planned.replaces()) {
      ObjectNode create = mapper.createObjectNode();
      create.put("name", name);
      create.set("icon", spec.get("icon"));
      create.set("url", spec.get("url"));
      create.set("trigger", trigger);
      create.set("status", spec.get("status"));
      id =
          webhookService
              .create(run.projectId(), read(create, WebhookRequest.class), run.owner())
              .id();
    }
    // The secret stays the project's own: a new one for a new webhook, the old one on replace.
    WebhookDetailResponse current = webhookService.get(run.projectId(), id, run.owner());
    ObjectNode update = mapper.createObjectNode();
    update.put("name", name);
    update.set("icon", spec.get("icon"));
    update.set("url", spec.get("url"));
    update.set("trigger", trigger);
    update.set("content", spec.get("content"));
    update.set("delivery", spec.get("delivery"));
    ObjectNode signature =
        spec.get("signature") instanceof ObjectNode written
            ? written.deepCopy()
            : mapper.createObjectNode();
    signature.put("secret", current.signature().secret());
    update.set("signature", signature);
    update.set("chaos", spec.get("chaos"));
    webhookService.update(
        run.projectId(), id, read(update, WebhookUpdateRequest.class), run.owner());
    WebhookStatus status = read(statusBody(spec.get("status")), StatusOnly.class).status();
    if (status != null && status != current.status()) {
      webhookService.setStatus(run.projectId(), id, status, run.owner());
    }
    applyDestinations(run, planned, Owner.WEBHOOK, id, "webhook:" + name, spec.get("destinations"));
  }

  /** A webhook's status, read on its own. */
  private record StatusOnly(@Nullable WebhookStatus status) {}

  private void applyScenario(Run run, Planned planned, String slug) {
    ObjectNode spec = planned.piece.spec();
    String item = "scenario:" + slug;
    UUID projectId = run.projectId();
    ArrayNode endpointOverrides = mapper.createArrayNode();
    for (JsonNode override : spec.path("endpoints")) {
      String target =
          run.renames().of(PortableKind.ENDPOINT, PortableDocument.text(override, "endpoint"));
      String response = PortableDocument.text(override, "response");
      Optional<MockEndpoint> endpoint =
          endpoints.findAllByProjectId(projectId, Pageable.unpaged()).stream()
              .filter(candidate ->
                  (candidate.getMethod() + " " + candidate.getPathTemplate()).equals(target))
              .findFirst();
      Optional<UUID> responseId =
          endpoint.flatMap(found ->
              found.getResponses().stream()
                  .filter(candidate -> candidate.getName().equals(response))
                  .findFirst()
                  .map(answer -> answer.getId()));
      if (endpoint.isEmpty() || responseId.isEmpty()) {
        run.missing(item, "endpoint:" + target);
        continue;
      }
      ObjectNode written = endpointOverrides.addObject();
      written.put("endpointId", endpoint.get().getId().toString());
      written.put("responseId", responseId.get().toString());
    }
    Map<String, UUID> streamIds =
        streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
            .collect(Collectors.toMap(MockStream::getPath, MockStream::getId, (a, b) -> a));
    Map<String, UUID> webhookIds =
        webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
            .collect(Collectors.toMap(MockWebhook::getName, MockWebhook::getId, (a, b) -> a));
    ArrayNode streamOverrides =
        overrides(
            run,
            item,
            spec.path("streams"),
            "streamPath",
            "streamId",
            PortableKind.STREAM,
            streamIds);
    ArrayNode webhookOverrides =
        overrides(
            run,
            item,
            spec.path("webhooks"),
            "webhook",
            "webhookId",
            PortableKind.WEBHOOK,
            webhookIds);
    UUID id = planned.existingId;
    if (!planned.replaces()) {
      ObjectNode create = mapper.createObjectNode();
      create.set("name", spec.get("name"));
      create.put("slug", slug);
      create.putNull("preset");
      id =
          scenarioService
              .create(projectId, read(create, ScenarioCreateRequest.class), run.owner())
              .id();
    }
    ObjectNode update = mapper.createObjectNode();
    update.set("name", spec.get("name"));
    update.put("slug", slug);
    update.set("data", spec.get("data"));
    update.set("network", spec.get("network"));
    update.set("auth", spec.get("auth"));
    update.set("ignoreOwnChaos", spec.get("ignoreOwnChaos"));
    update.set("endpoints", endpointOverrides);
    update.set("streams", streamOverrides);
    update.set("webhooks", webhookOverrides);
    scenarioService.update(projectId, id, read(update, ScenarioUpdateRequest.class), run.owner());
  }

  /** Overrides whose path or name becomes the id of what they act on in the project. */
  private ArrayNode overrides(
      Run run,
      String item,
      JsonNode list,
      String refKey,
      String idKey,
      PortableKind kind,
      Map<String, UUID> ids) {
    ArrayNode resolved = mapper.createArrayNode();
    for (JsonNode override : list) {
      if (!(override instanceof ObjectNode written)) {
        continue;
      }
      String ref = run.renames().of(kind, PortableDocument.text(written, refKey));
      UUID id = ids.get(ref);
      if (id == null) {
        run.missing(item, kind.key() + ":" + ref);
        continue;
      }
      ObjectNode entry = written.deepCopy();
      entry.remove(refKey);
      entry.put(idKey, id.toString());
      resolved.add(entry);
    }
    return resolved;
  }

  private void applySequence(Run run, Planned planned, String name) {
    ObjectNode spec = planned.piece.spec();
    Map<String, UUID> slugs =
        scenarios.findAllByProjectIdOrderByCreatedAtDesc(run.projectId()).stream()
            .collect(Collectors.toMap(MockScenario::getSlug, MockScenario::getId, (a, b) -> a));
    ObjectNode body = mapper.createObjectNode();
    body.put("name", name);
    body.set("loop", spec.get("loop"));
    ArrayNode steps = body.putArray("steps");
    for (JsonNode step : spec.path("steps")) {
      ObjectNode written = steps.addObject();
      JsonNode scenario = step.path("scenario");
      if (scenario.isString()) {
        String slug = run.renames().of(PortableKind.SCENARIO, scenario.asString());
        UUID id = slugs.get(slug);
        if (id == null) {
          run.missing("sequence:" + name, "scenario:" + slug);
          written.putNull("scenarioId");
        } else {
          written.put("scenarioId", id.toString());
        }
      } else {
        written.putNull("scenarioId");
      }
      written.set("seconds", step.get("seconds"));
    }
    ScenarioSequenceRequest request = read(body, ScenarioSequenceRequest.class);
    if (planned.replaces()) {
      sequenceService.update(run.projectId(), planned.existingId, request, run.owner());
    } else {
      sequenceService.create(run.projectId(), request, run.owner());
    }
  }

  /** Adds a piece's destinations, after removing its old ones when it is replaced. */
  private void applyDestinations(
      Run run,
      Planned planned,
      Owner kind,
      UUID ownerId,
      String item,
      @Nullable JsonNode destinations) {
    UUID projectId = run.projectId();
    if (planned.replaces()) {
      for (DestinationResponse old :
          destinationService.list(projectId, kind, ownerId, run.owner())) {
        destinationService.delete(projectId, kind, ownerId, old.id(), run.owner());
      }
    }
    if (destinations == null || !destinations.isArray()) {
      return;
    }
    Map<String, UUID> byName =
        connections.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
            .collect(Collectors.toMap(Connection::getName, Connection::getId, (a, b) -> a));
    for (JsonNode destination : destinations) {
      if (!(destination instanceof ObjectNode written)) {
        continue;
      }
      String name =
          run.renames().of(PortableKind.CONNECTION, PortableDocument.text(written, "connection"));
      UUID connectionId = byName.get(name);
      if (connectionId == null) {
        run.missing(item, "connection:" + name);
        continue;
      }
      ObjectNode body = written.deepCopy();
      body.remove("connection");
      body.put("connectionId", connectionId.toString());
      destinationService.create(
          projectId, kind, ownerId, read(body, DestinationRequest.class), run.owner());
    }
  }

  // ------------------------------------------------------------------ reading specs

  /** A spec as the request the API takes, checked by the same rules as a request is. */
  <T> T read(JsonNode body, Class<T> type) {
    T request =
        mapper
            .readerFor(type)
            .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .readValue(body);
    Set<ConstraintViolation<T>> violations = validator.validate(request);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    return request;
  }

  /** Why a piece could not be imported, as the API would tell it. */
  static String reason(RuntimeException e) {
    if (e instanceof InvalidFieldsException invalid) {
      return invalid.getErrors().stream()
          .map(error -> error.field() + ": " + error.message())
          .collect(Collectors.joining("; "));
    }
    if (e instanceof ConstraintViolationException invalid) {
      return invalid.getConstraintViolations().stream()
          .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
          .sorted()
          .collect(Collectors.joining("; "));
    }
    if (e instanceof ApplicationException known) {
      return known.getMessage();
    }
    if (e instanceof JacksonException unreadable) {
      String message = unreadable.getOriginalMessage();
      return message == null ? "spec could not be read" : message.lines().findFirst().orElse("");
    }
    log.warn("A piece could not be imported", e);
    return "Could not be imported";
  }
}
