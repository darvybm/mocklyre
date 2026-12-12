package com.darvybm.mockupapi.portability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.dto.request.ConnectionRequest;
import com.darvybm.mockupapi.dto.request.DestinationRequest;
import com.darvybm.mockupapi.dto.request.EndpointRequest;
import com.darvybm.mockupapi.dto.request.ExportRequest;
import com.darvybm.mockupapi.dto.request.ExportRequest.ExportPiece;
import com.darvybm.mockupapi.dto.request.ImportRequest;
import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.request.ScenarioCreateRequest;
import com.darvybm.mockupapi.dto.request.ScenarioSequenceRequest;
import com.darvybm.mockupapi.dto.request.ScenarioUpdateRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.response.ExportResponse;
import com.darvybm.mockupapi.dto.response.ImportItem;
import com.darvybm.mockupapi.dto.response.ImportResponse;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.ImportAction;
import com.darvybm.mockupapi.model.enums.PortableFormat;
import com.darvybm.mockupapi.model.enums.PortableKind;
import com.darvybm.mockupapi.model.enums.PortableStandard;
import com.darvybm.mockupapi.model.enums.PortableWarningCode;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.repository.UserRepository;
import com.darvybm.mockupapi.service.ConnectionService;
import com.darvybm.mockupapi.service.DestinationService;
import com.darvybm.mockupapi.service.DestinationService.Owner;
import com.darvybm.mockupapi.service.MockEndpointService;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.RecordService;
import com.darvybm.mockupapi.service.ResourceService;
import com.darvybm.mockupapi.service.ScenarioSequenceService;
import com.darvybm.mockupapi.service.ScenarioService;
import com.darvybm.mockupapi.service.StreamService;
import com.darvybm.mockupapi.service.WebhookService;
import com.darvybm.mockupapi.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Export and import against the real services and database, without a surrounding transaction: as
 * in production, each imported piece commits on its own.
 */
@IntegrationTest
class PortabilityServiceTest {

  static final String AUTHORS =
      """
      {"name": "Autores", "icon": null, "basePath": "/authors", "operations": ["LIST", "GET"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "name", "type": "STRING", "generator": "person.fullName", "args": [],
          "required": true, "unique": false, "references": null}
       ]}
      """;

  static final String BOOKS =
      """
      {"name": "Libros", "icon": "book", "basePath": "/books",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "title", "type": "STRING", "generator": "book.title", "args": [],
          "required": true, "unique": false, "references": null},
         {"name": "authorId", "type": "INTEGER", "generator": null, "args": [],
          "required": true, "unique": false, "references": "/authors"}
       ]}
      """;

  static final String ENDPOINT =
      """
      {"name": "Portada", "method": "GET", "pathTemplate": "/covers/{id}", "enabled": true,
       "authMode": "INHERIT",
       "responses": [
         {"name": "OK", "defaultResponse": true, "statusCode": 200,
          "contentType": "application/json", "body": "{\\"ok\\": true}"},
         {"name": "Falla", "defaultResponse": false, "statusCode": 503,
          "contentType": "application/json", "body": null,
          "rules": [{"source": "QUERY", "key": "fail", "operator": "EQUALS", "value": "1"}]}]}
      """;

  static final String LOCKED =
      """
      {"name": "Privado", "method": "GET", "pathTemplate": "/private", "enabled": true,
       "authMode": "CUSTOM",
       "auth": {"type": "API_KEY", "apiKeyHeader": "X-Key", "apiKeyValue": "llave-secreta"},
       "responses": [
         {"name": "OK", "defaultResponse": true, "statusCode": 200,
          "contentType": "application/json", "body": "{}"}]}
      """;

  static final String SENSORS =
      """
      {"name": "Sensores", "icon": null, "path": "/sensors", "channel": "SSE",
       "status": "PAUSED", "source": "FIELDS", "template": "SENSORS", "resourcePath": null,
       "resourceMode": null, "eventsPerMinute": 120, "entityCount": 5}
      """;

  @Autowired JsonMapper mapper;
  @Autowired UserRepository users;
  @Autowired ProjectRepository projectRows;
  @Autowired ProjectService projects;
  @Autowired ResourceService resources;
  @Autowired RecordService records;
  @Autowired MockEndpointService endpoints;
  @Autowired StreamService streams;
  @Autowired WebhookService webhooks;
  @Autowired ScenarioService scenarios;
  @Autowired ScenarioSequenceService sequences;
  @Autowired ConnectionService connections;
  @Autowired DestinationService destinations;
  @Autowired PortabilityService portability;

  private final AsyncApi.Server server = new AsyncApi.Server("localhost:5173", "", false);
  private User owner;
  private UUID projectId;

  @BeforeEach
  void setUp() {
    String name = "port" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Port", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    projectId =
        projects
            .create(new ProjectRequest("Librería", "Libros y autores", null, "book"), owner)
            .id();
  }

  @AfterEach
  void tearDown() {
    projectRows.findAllByOwnerId(owner.getId()).forEach(p -> projects.delete(p.getId(), owner));
    users.delete(owner);
  }

  private <T> T read(String json, Class<T> type) {
    return mapper.readValue(json, type);
  }

  /** A project with one piece of each kind, pointing to each other. */
  private void buildProject() {
    UUID connection =
        connections
            .create(
                projectId,
                new ConnectionRequest(
                    "Receptor",
                    "HTTP",
                    Map.of("url", "http://127.0.0.1:9/in"),
                    Map.of("token", "token-secreto")),
                owner)
            .id();
    resources.create(projectId, read(AUTHORS, ResourceRequest.class), owner);
    UUID books = resources.create(projectId, read(BOOKS, ResourceRequest.class), owner).id();
    destinations.create(
        projectId,
        Owner.RESOURCE,
        books,
        new DestinationRequest(
            connection,
            true,
            "libros",
            com.darvybm.mockupapi.model.enums.DestinationFormat.JSON,
            null,
            1,
            0,
            com.darvybm.mockupapi.model.enums.DestinationCompression.NONE,
            false,
            null),
        owner);
    var cover = endpoints.create(projectId, read(ENDPOINT, EndpointRequest.class), owner);
    endpoints.create(projectId, read(LOCKED, EndpointRequest.class), owner);
    UUID sensors = streams.create(projectId, read(SENSORS, StreamRequest.class), owner).id();
    UUID hook =
        webhooks
            .create(
                projectId,
                read(
                    """
                    {"name": "Alertas", "icon": null, "url": "http://127.0.0.1:9/hooks",
                     "status": "PAUSED",
                     "trigger": {"kind": "STREAM", "streamId": "%s", "eventType": null}}
                    """
                        .formatted(sensors),
                    WebhookRequest.class),
                owner)
            .id();
    UUID scenario =
        scenarios.create(projectId, new ScenarioCreateRequest("Caída", "caida", null), owner).id();
    UUID failing =
        cover.responses().stream()
            .filter(r -> r.name().equals("Falla"))
            .findFirst()
            .orElseThrow()
            .id();
    scenarios.update(
        projectId,
        scenario,
        read(
            """
            {"name": "Caída", "slug": "caida", "data": null, "network": null, "auth": null,
             "ignoreOwnChaos": true,
             "endpoints": [{"endpointId": "%s", "responseId": "%s"}],
             "streams": [{"streamId": "%s", "paused": true, "speed": 1, "dropRate": 0,
                          "duplicateRate": 0, "disorderRate": 0}],
             "webhooks": [{"webhookId": "%s", "paused": false, "delayMs": 100,
                           "duplicateRate": 0, "disorderRate": 0}]}
            """
                .formatted(cover.id(), failing, sensors, hook),
            ScenarioUpdateRequest.class),
        owner);
    sequences.create(
        projectId,
        read(
            """
            {"name": "Ensayo", "loop": true,
             "steps": [{"scenarioId": "%s", "seconds": 30}, {"scenarioId": null, "seconds": 10}]}
            """
                .formatted(scenario),
            ScenarioSequenceRequest.class),
        owner);
  }

  private ExportResponse exportAll(UUID project, PortableFormat format) {
    return portability.export(project, new ExportRequest(null, true, format, null), owner, server);
  }

  private JsonNode tree(String content) {
    return mapper.readTree(content);
  }

  /** The items of a project document, by key, without what differs between projects. */
  private Map<String, JsonNode> byKey(JsonNode document) {
    return java.util.stream.StreamSupport.stream(document.get("items").spliterator(), false)
        .collect(
            Collectors.toMap(
                item -> item.get("kind").asString() + ":" + ref(item),
                item -> {
                  ObjectNode copy = ((ObjectNode) item).deepCopy();
                  copy.remove("records");
                  return copy;
                }));
  }

  private static String ref(JsonNode item) {
    JsonNode spec = item.get("spec");
    return switch (item.get("kind").asString()) {
      case "resource" -> spec.get("basePath").asString();
      case "endpoint" -> spec.get("method").asString() + " " + spec.get("pathTemplate").asString();
      case "stream" -> spec.get("path").asString();
      case "scenario" -> spec.get("slug").asString();
      default -> spec.get("name").asString();
    };
  }

  private static Map<String, ImportItem> items(ImportResponse response) {
    return response.items().stream()
        .collect(Collectors.toMap(ImportItem::key, Function.identity()));
  }

  @Test
  void exportsTheWholeProjectWithoutSecrets() {
    buildProject();

    ExportResponse exported = exportAll(projectId, PortableFormat.JSON);

    assertThat(exported.filename()).isEqualTo("libreria.mockupapi.json");
    assertThat(exported.content())
        .doesNotContain("token-secreto")
        .doesNotContain("llave-secreta")
        .doesNotContain("\"secret\"")
        .doesNotContainPattern("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-")
        .contains("\"records\": [");
    JsonNode document = tree(exported.content());
    assertThat(document.get("mockupapi").asInt()).isEqualTo(1);
    assertThat(document.get("kind").asString()).isEqualTo("project");
    assertThat(document.at("/spec/name").asString()).isEqualTo("Librería");
    assertThat(document.at("/spec/settings/paginationStyle").isString()).isTrue();
    assertThat(byKey(document))
        .containsOnlyKeys(
            "connection:Receptor",
            "resource:/authors",
            "resource:/books",
            "endpoint:GET /covers/{id}",
            "endpoint:GET /private",
            "stream:/sensors",
            "webhook:Alertas",
            "scenario:caida",
            "sequence:Ensayo");
    Map<String, JsonNode> items = byKey(document);
    assertThat(items.get("webhook:Alertas").at("/spec/trigger/streamPath").asString())
        .isEqualTo("/sensors");
    assertThat(items.get("resource:/books").at("/spec/destinations/0/connection").asString())
        .isEqualTo("Receptor");
    assertThat(items.get("scenario:caida").at("/spec/endpoints/0").toString())
        .isEqualTo("{\"endpoint\":\"GET /covers/{id}\",\"response\":\"Falla\"}");
    assertThat(items.get("sequence:Ensayo").at("/spec/steps/0/scenario").asString())
        .isEqualTo("caida");
    assertThat(exported.warnings())
        .extracting(w -> w.code() + " " + w.item())
        .containsExactlyInAnyOrder(
            "SECRETS_REMOVED connection:Receptor", "AUTH_REMOVED endpoint:GET /private");
  }

  @Test
  void writesYamlTheAppCanFold() {
    buildProject();

    ExportResponse exported = exportAll(projectId, PortableFormat.YAML);

    assertThat(exported.filename()).isEqualTo("libreria.mockupapi.yaml");
    assertThat(exported.content())
        .startsWith("mockupapi: 1\nkind: project\n")
        .contains("records:\n");
    assertThat(
            portability
                .importInto(projectId, new ImportRequest(exported.content(), true, Map.of()), owner)
                .format())
        .isEqualTo(PortableFormat.YAML);
  }

  @Test
  void aProjectComesBackTheSameAsANewOne() {
    buildProject();
    ExportResponse exported = exportAll(projectId, PortableFormat.YAML);

    ImportResponse imported =
        portability.importProject(new ImportRequest(exported.content(), false, Map.of()), owner);

    assertThat(imported.projectName()).isEqualTo("Librería (2)");
    assertThat(imported.projectId()).isNotNull();
    Map<String, ImportItem> items = items(imported);
    // The endpoint with its own API key cannot come without it; the rest does.
    assertThat(items.get("endpoint:GET /private").error()).contains("apiKeyValue");
    assertThat(items.values().stream().filter(i -> !i.key().equals("endpoint:GET /private")))
        .allSatisfy(item -> {
          assertThat(item.error()).as(item.key()).isNull();
          assertThat(item.action()).isEqualTo(ImportAction.CREATE);
          assertThat(item.finalRef()).isEqualTo(item.ref());
        });
    assertThat(imported.warnings())
        .extracting(w -> w.code())
        .containsExactly(PortableWarningCode.SECRETS_REMOVED);

    Map<String, JsonNode> before = byKey(tree(exportAll(projectId, PortableFormat.JSON).content()));
    JsonNode copy = tree(exportAll(imported.projectId(), PortableFormat.JSON).content());
    Map<String, JsonNode> after = byKey(copy);
    before.remove("endpoint:GET /private");
    assertThat(after).isEqualTo(before);
    assertThat(copy.at("/spec/description").asString()).isEqualTo("Libros y autores");
    assertThat(resources.list(imported.projectId(), owner))
        .allSatisfy(r -> assertThat(r.recordCount()).isEqualTo(20));
  }

  @Test
  void aClashIsCopiedAndTheCopiesPointToEachOther() {
    buildProject();
    String content = exportAll(projectId, PortableFormat.JSON).content();

    ImportResponse preview =
        portability.importInto(projectId, new ImportRequest(content, true, Map.of()), owner);
    assertThat(preview.items())
        .filteredOn(item -> !item.key().equals(PortabilityService.SETTINGS_KEY))
        .allSatisfy(item -> {
          assertThat(item.conflict()).isTrue();
          assertThat(item.action()).isEqualTo(ImportAction.COPY);
          assertThat(item.finalRef()).isNull();
        });
    assertThat(items(preview).get(PortabilityService.SETTINGS_KEY).action())
        .isEqualTo(ImportAction.SKIP);
    assertThat(streams.list(projectId, owner)).hasSize(1);

    ImportResponse done =
        portability.importInto(projectId, new ImportRequest(content, false, Map.of()), owner);

    Map<String, ImportItem> items = items(done);
    assertThat(items.get("resource:/books").finalRef()).isEqualTo("/books-2");
    assertThat(items.get("endpoint:GET /covers/{id}").finalRef()).isEqualTo("GET /covers-2/{id}");
    assertThat(items.get("stream:/sensors").finalRef()).isEqualTo("/sensors-2");
    assertThat(items.get("webhook:Alertas").finalRef()).isEqualTo("Alertas (2)");
    assertThat(items.get("scenario:caida").finalRef()).isEqualTo("caida-2");
    assertThat(items.get("sequence:Ensayo").finalRef()).isEqualTo("Ensayo (2)");
    assertThat(items.get("connection:Receptor").finalRef()).isEqualTo("Receptor (2)");

    Map<String, JsonNode> after = byKey(tree(exportAll(projectId, PortableFormat.JSON).content()));
    assertThat(after.get("resource:/books-2").at("/spec/fields/2/references").asString())
        .isEqualTo("/authors-2");
    assertThat(after.get("resource:/books-2").at("/spec/destinations/0/connection").asString())
        .isEqualTo("Receptor (2)");
    assertThat(after.get("webhook:Alertas (2)").at("/spec/trigger/streamPath").asString())
        .isEqualTo("/sensors-2");
    JsonNode scenario = after.get("scenario:caida-2").get("spec");
    assertThat(scenario.at("/endpoints/0/endpoint").asString()).isEqualTo("GET /covers-2/{id}");
    assertThat(scenario.at("/streams/0/streamPath").asString()).isEqualTo("/sensors-2");
    assertThat(scenario.at("/webhooks/0/webhook").asString()).isEqualTo("Alertas (2)");
    assertThat(after.get("sequence:Ensayo (2)").at("/spec/steps/0/scenario").asString())
        .isEqualTo("caida-2");
  }

  @Test
  void replacingKeepsTheIdAndTakesTheRecords() {
    UUID books = resources.create(projectId, read(BOOKS, ResourceRequest.class), owner).id();
    resources.create(projectId, read(AUTHORS, ResourceRequest.class), owner);
    String document =
        """
        mockupapi: 1
        kind: resource
        spec:
          name: Libros nuevos
          basePath: /books
          operations: [LIST, GET]
          fields:
            - {name: id, type: INTEGER, generator: null, args: [], required: true, unique: true, references: null}
            - {name: title, type: STRING, generator: null, args: [], required: true, unique: false, references: null}
        records:
          - {id: 1, title: Rayuela}
          - {id: 2, title: Ficciones}
        """;

    ImportResponse done =
        portability.importInto(
            projectId,
            new ImportRequest(document, false, Map.of("resource:/books", ImportAction.REPLACE)),
            owner);

    assertThat(done.items())
        .singleElement()
        .satisfies(item -> {
          assertThat(item.action()).isEqualTo(ImportAction.REPLACE);
          assertThat(item.error()).isNull();
        });
    assertThat(resources.get(projectId, books, owner).name()).isEqualTo("Libros nuevos");
    assertThat(records.list(projectId, books, 0, 100, null, owner).content())
        .extracting(r -> r.get("title"))
        .containsExactly("Rayuela", "Ficciones");
  }

  @Test
  void skippingLeavesAPieceOut() {
    buildProject();
    String content = exportAll(projectId, PortableFormat.JSON).content();

    ImportResponse done =
        portability.importProject(
            new ImportRequest(content, false, Map.of("stream:/sensors", ImportAction.SKIP)), owner);

    assertThat(items(done).get("stream:/sensors").action()).isEqualTo(ImportAction.SKIP);
    assertThat(streams.list(done.projectId(), owner)).isEmpty();
    // The webhook and the scenario pointed at the stream that stayed behind.
    assertThat(items(done).get("webhook:Alertas").error()).contains("/sensors");
    assertThat(done.warnings())
        .extracting(w -> w.code() + " " + w.item() + " " + w.detail())
        .contains("MISSING_REFERENCE scenario:caida stream:/sensors");
  }

  @Test
  void exportsOnePieceAlone() {
    buildProject();
    UUID books =
        resources.list(projectId, owner).stream()
            .filter(r -> r.basePath().equals("/books"))
            .findFirst()
            .orElseThrow()
            .id();

    ExportResponse exported =
        portability.export(
            projectId,
            new ExportRequest(
                List.of(new ExportPiece(PortableKind.RESOURCE, books)),
                false,
                PortableFormat.JSON,
                PortableStandard.MOCKUPAPI),
            owner,
            server);

    JsonNode document = tree(exported.content());
    assertThat(exported.filename()).isEqualTo("libros.mockupapi.json");
    assertThat(document.get("kind").asString()).isEqualTo("resource");
    assertThat(document.has("records")).isFalse();
    assertThat(document.at("/spec/basePath").asString()).isEqualTo("/books");
    assertThatThrownBy(() ->
            portability.export(
                projectId,
                new ExportRequest(
                    List.of(new ExportPiece(PortableKind.STREAM, books)),
                    false,
                    PortableFormat.JSON,
                    null),
                owner,
                server))
        .hasMessageContaining("Piece");
  }

  @Test
  void streamsGoOutAndComeBackAsAsyncApi() {
    buildProject();

    ExportResponse exported =
        portability.export(
            projectId,
            new ExportRequest(null, false, PortableFormat.YAML, PortableStandard.ASYNCAPI),
            owner,
            server);

    assertThat(exported.filename()).isEqualTo("sensores.asyncapi.yaml");
    JsonNode document =
        mapper.readTree(
            mapper.writeValueAsString(
                new tools.jackson.dataformat.yaml.YAMLMapper().readTree(exported.content())));
    assertThat(document.get("asyncapi").asString()).isEqualTo("3.0.0");
    assertThat(document.at("/servers/sse/host").asString()).isEqualTo("localhost:5173");
    assertThat(document.at("/servers/sse/pathname").asString()).startsWith("/m/");
    assertThat(document.at("/channels/sensors/address").asString()).isEqualTo("/sensors");
    assertThat(document.at("/channels/sensors/messages/event/payload/type").asString())
        .isEqualTo("object");
    assertThat(document.at("/operations/receiveSensors/action").asString()).isEqualTo("receive");

    ImportResponse imported =
        portability.importProject(new ImportRequest(exported.content(), false, Map.of()), owner);

    assertThat(imported.items())
        .singleElement()
        .satisfies(item -> {
          assertThat(item.key()).isEqualTo("stream:/sensors");
          assertThat(item.error()).isNull();
        });
    var stream = streams.list(imported.projectId(), owner).getFirst();
    assertThat(streams.get(imported.projectId(), stream.id(), owner).fields()).isNotEmpty();
  }

  @Test
  void readsAnAsyncApi2Document() {
    String document =
        """
        {"asyncapi": "2.6.0", "info": {"title": "Tienda", "version": "1"},
         "servers": {"prod": {"url": "ws://example.com", "protocol": "ws"}},
         "channels": {
           "orders/{id}/updated": {
             "subscribe": {"summary": "Pedidos", "message": {"$ref": "#/components/messages/Order"}}}},
         "components": {
           "messages": {"Order": {"payload": {"$ref": "#/components/schemas/Order"}}},
           "schemas": {"Order": {"type": "object", "required": ["total"],
             "properties": {"total": {"type": "number"},
                            "status": {"type": "string", "enum": ["new", "paid"]},
                            "email": {"type": "string"},
                            "at": {"type": "string", "format": "date-time"}}}}}}
        """;

    ImportResponse imported =
        portability.importProject(new ImportRequest(document, false, Map.of()), owner);

    assertThat(imported.projectName()).isEqualTo("Tienda");
    assertThat(imported.items())
        .singleElement()
        .satisfies(item -> {
          assertThat(item.ref()).isEqualTo("/orders/updated");
          assertThat(item.error()).isNull();
        });
    var summary = streams.list(imported.projectId(), owner).getFirst();
    var stream = streams.get(imported.projectId(), summary.id(), owner);
    assertThat(stream.name()).isEqualTo("Pedidos");
    assertThat(stream.channel().name()).isEqualTo("WEBSOCKET");
    assertThat(stream.chartField()).isEqualTo("total");
    assertThat(stream.fields())
        .extracting(f -> f.name() + ":" + f.type() + ":" + f.generator())
        .containsExactly(
            "total:NUMBER:commerce.price",
            "status:STRING:oneOf",
            "email:STRING:internet.email",
            "at:DATE:null");
  }

  @Test
  void anInvalidDocumentTellsEveryProblem() {
    String document =
        """
        {"mockupapi": 2, "kind": "project", "spec": {"name": ""},
         "items": [{"kind": "resource", "spec": {"name": "X", "basePath": "x"}},
                   {"kind": "table", "spec": {}}]}
        """;

    assertThatThrownBy(() ->
            portability.importInto(projectId, new ImportRequest(document, true, Map.of()), owner))
        .isInstanceOfSatisfying(
            InvalidFieldsException.class,
            e ->
                assertThat(e.getErrors())
                    .extracting(error -> error.field())
                    .containsExactlyInAnyOrder(
                        "mockupapi", "spec.name", "items.0.spec.basePath", "items.1.kind"));
    assertThatThrownBy(() ->
            portability.importInto(projectId, new ImportRequest("{nope", true, Map.of()), owner))
        .isInstanceOf(InvalidFieldsException.class);
    assertThat(endpoints.list(projectId, owner, Pageable.unpaged()).content()).isEmpty();
  }

  @Test
  void readsYamlAnchorsButNotEndlessOnes() {
    String anchored =
        """
        mockupapi: 1
        kind: project
        spec: {name: Anclas, settings: null}
        items:
          - kind: stream
            spec: &stream
              name: Uno
              icon: null
              path: /uno
              channel: SSE
              status: PAUSED
              source: FIELDS
              resourcePath: null
              resourceMode: null
              replay: null
              entityCount: 1
              eventsPerMinute: 60
              fields: &fields
                - {name: value, type: NUMBER, generator: null, args: [], required: true, unique: false, references: null}
              fieldStates: {}
              notices: []
              typeField: type
              eventName: update
              chartField: value
              unit: null
              seed: null
              destinations: []
          - kind: stream
            spec: {name: Dos, path: /dos, fields: *fields, channel: SSE, status: PAUSED, source: FIELDS, entityCount: 1, eventsPerMinute: 60, typeField: type, eventName: update}
        """;

    ImportResponse preview =
        portability.importInto(projectId, new ImportRequest(anchored, true, Map.of()), owner);

    assertThat(preview.items())
        .extracting(ImportItem::key)
        .containsExactly("stream:/uno", "stream:/dos");

    StringBuilder bomb = new StringBuilder("a0: &a0 [x, x, x, x, x, x, x, x, x, x]\n");
    for (int level = 1; level <= 12; level++) {
      bomb.append("a%d: &a%d [".formatted(level, level));
      bomb.append(String.join(", ", java.util.Collections.nCopies(10, "*a" + (level - 1))));
      bomb.append("]\n");
    }
    bomb.append("mockupapi: 1\nkind: webhook\nspec: {name: X}\n");
    assertThatThrownBy(() ->
            portability.importInto(
                projectId, new ImportRequest(bomb.toString(), true, Map.of()), owner))
        .isInstanceOf(InvalidFieldsException.class);
  }

  @Test
  void anExpiredEndpointComesDisabled() {
    String document =
        """
        {"mockupapi": 1, "kind": "endpoint",
         "spec": {"name": "Viejo", "method": "GET", "pathTemplate": "/old", "enabled": true,
                  "expiresAt": "2020-01-01T00:00:00Z", "authMode": "INHERIT",
                  "responses": [{"name": "OK", "defaultResponse": true, "statusCode": 200,
                                 "contentType": "application/json", "body": "{}"}]}}
        """;

    ImportResponse done =
        portability.importInto(projectId, new ImportRequest(document, false, Map.of()), owner);

    assertThat(done.items()).singleElement().satisfies(item -> assertThat(item.error()).isNull());
    var endpoint = endpoints.list(projectId, owner, Pageable.unpaged()).content().getFirst();
    assertThat(endpoint.enabled()).isFalse();
    assertThat(endpoint.expiresAt()).isNull();
  }
}
