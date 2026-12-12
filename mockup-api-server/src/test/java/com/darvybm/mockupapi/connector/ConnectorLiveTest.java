package com.darvybm.mockupapi.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.dto.request.ConnectionRequest;
import com.darvybm.mockupapi.dto.request.DestinationRequest;
import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.response.ConnectionResponse;
import com.darvybm.mockupapi.dto.response.ConnectionTestResponse;
import com.darvybm.mockupapi.dto.response.DestinationResponse;
import com.darvybm.mockupapi.exception.ConnectionInUseException;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.entity.Connection;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.ConnectionStatus;
import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.darvybm.mockupapi.model.enums.DestinationStatus;
import com.darvybm.mockupapi.model.enums.RecordChange;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.repository.ConnectionRepository;
import com.darvybm.mockupapi.repository.UserRepository;
import com.darvybm.mockupapi.service.ConnectionService;
import com.darvybm.mockupapi.service.DestinationService;
import com.darvybm.mockupapi.service.DestinationService.Owner;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.ResourceService;
import com.darvybm.mockupapi.service.StreamService;
import com.darvybm.mockupapi.service.WebhookService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Connections and destinations end to end, against a real HTTP receiver. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ConnectorLiveTest {

  static final String BOOKS =
      """
      {"name": "Libros", "icon": null, "basePath": "/books",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "title", "type": "STRING", "generator": "book.title", "args": [],
          "required": true, "unique": false, "references": null}
       ]}
      """;

  @LocalServerPort int port;
  @Autowired UserRepository users;
  @Autowired ProjectService projects;
  @Autowired ResourceService resources;
  @Autowired StreamService streams;
  @Autowired WebhookService webhooks;
  @Autowired ConnectionService connections;
  @Autowired ConnectionRepository connectionRows;
  @Autowired DestinationService destinations;
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private User owner;
  private UUID projectId;
  private String base;

  private record Received(String path, Map<String, List<String>> headers, byte[] body) {

    String header(String name) {
      return headers.entrySet().stream()
          .filter(entry -> entry.getKey().equalsIgnoreCase(name))
          .map(entry -> entry.getValue().getFirst())
          .findFirst()
          .orElse(null);
    }

    String text() throws IOException {
      if ("gzip".equals(header("Content-Encoding"))) {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
          return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
      }
      return new String(body, StandardCharsets.UTF_8);
    }
  }

  private HttpServer receiver;
  private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
  private volatile int answer = 200;
  private String address;

  @BeforeEach
  void setUp() throws IOException {
    String name = "conn" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Conn", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    var project = projects.create(new ProjectRequest("Conn " + name, null, null, null), owner);
    projectId = project.id();
    base = "http://localhost:" + port + "/m/" + project.publicId();
    receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    receiver.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    receiver.createContext("/", this::receive);
    receiver.start();
    address = "http://127.0.0.1:" + receiver.getAddress().getPort();
  }

  private void receive(HttpExchange exchange) throws IOException {
    byte[] body = exchange.getRequestBody().readAllBytes();
    if (!exchange.getRequestMethod().equals("HEAD")) {
      received.add(
          new Received(
              exchange.getRequestURI().getPath(), Map.copyOf(exchange.getRequestHeaders()), body));
    }
    exchange.sendResponseHeaders(answer, -1);
    exchange.close();
  }

  @AfterEach
  void tearDown() {
    receiver.stop(0);
    projects.delete(projectId, owner);
    users.delete(owner);
  }

  private ConnectionResponse httpConnection(String url, String token) {
    return connections.create(
        projectId,
        new ConnectionRequest("Receiver", "HTTP", Map.of("url", url), Map.of("token", token)),
        owner);
  }

  private static DestinationRequest destination(
      UUID connectionId,
      String target,
      DestinationFormat format,
      int batchSize,
      int intervalMs,
      DestinationCompression compression,
      List<RecordChange> operations) {
    return new DestinationRequest(
        connectionId,
        true,
        target,
        format,
        null,
        batchSize,
        intervalMs,
        compression,
        false,
        operations);
  }

  private Received next() throws InterruptedException {
    Received got = received.poll(20, TimeUnit.SECONDS);
    assertThat(got).as("something reached the receiver").isNotNull();
    return got;
  }

  // ------------------------------------------------------------------ connections

  @Test
  void keepsSecretsSealedAndNeverSendsThemBack() {
    ConnectionResponse created =
        connections.create(
            projectId,
            new ConnectionRequest(
                "Kafka",
                "KAFKA",
                Map.of(
                    "bootstrapServers", "broker:9092",
                    "securityProtocol", "SASL_SSL",
                    "username", "mockeus",
                    "unknown", "dropped"),
                Map.of("password", "s3cret")),
            owner);

    assertThat(created.status()).isEqualTo(ConnectionStatus.UNTESTED);
    assertThat(created.settings())
        .containsOnlyKeys("bootstrapServers", "securityProtocol", "username");
    assertThat(created.secretsSet()).containsExactly("password");
    Connection row = connectionRows.findById(created.id()).orElseThrow();
    assertThat(row.getSealedSecrets()).startsWith("v1:").doesNotContain("s3cret");

    // A secret left out keeps its value; the service stays the same.
    ConnectionResponse changed =
        connections.update(
            projectId,
            created.id(),
            new ConnectionRequest(
                "Kafka 2", "KAFKA", Map.of("bootstrapServers", "other:9092"), Map.of()),
            owner);
    assertThat(changed.name()).isEqualTo("Kafka 2");
    assertThat(changed.secretsSet()).containsExactly("password");
    assertThatThrownBy(() ->
            connections.update(
                projectId,
                created.id(),
                new ConnectionRequest("Kafka", "MQTT", Map.of(), Map.of()),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
  }

  @Test
  void refusesUnknownServicesAndValuesOutsideAField() {
    assertThatThrownBy(() ->
            connections.create(
                projectId, new ConnectionRequest("X", "KINESIS", Map.of(), Map.of()), owner))
        .isInstanceOf(InvalidFieldsException.class);
    assertThatThrownBy(() ->
            connections.create(
                projectId,
                new ConnectionRequest("X", "KAFKA", Map.of("securityProtocol", "TELNET"), Map.of()),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
    assertThatThrownBy(() ->
            connections.create(
                projectId,
                new ConnectionRequest("X", "RABBITMQ", Map.of("port", 70_000), Map.of()),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
  }

  @Test
  void testsForRealAndKeepsTheOutcome() {
    ConnectionResponse good = httpConnection(address + "/in", "token");
    ConnectionTestResponse worked = connections.test(projectId, good.id(), owner);
    assertThat(worked.ok()).isTrue();
    assertThat(worked.message()).isEqualTo("Reached 127.0.0.1");
    assertThat(worked.connection().status()).isEqualTo(ConnectionStatus.OK);
    assertThat(worked.connection().lastTestedAt()).isNotNull();

    answer = 401;
    ConnectionTestResponse refused = connections.test(projectId, good.id(), owner);
    assertThat(refused.ok()).isFalse();
    assertThat(refused.message()).startsWith("Authentication failed");
    assertThat(refused.connection().status()).isEqualTo(ConnectionStatus.ERROR);
    assertThat(refused.connection().lastError()).isEqualTo(refused.message());

    ConnectionResponse nowhere = httpConnection("http://127.0.0.1:9", "token");
    ConnectionTestResponse unreachable = connections.test(projectId, nowhere.id(), owner);
    assertThat(unreachable.ok()).isFalse();
    assertThat(unreachable.message()).contains("127.0.0.1");

    ConnectionResponse missing =
        connections.create(
            projectId, new ConnectionRequest("Slack", "SLACK", Map.of(), Map.of()), owner);
    assertThat(connections.test(projectId, missing.id(), owner).message())
        .isEqualTo("Missing value for webhookUrl");
  }

  @Test
  void aConnectionInUseCannotGo() {
    UUID resource = books();
    ConnectionResponse connection = httpConnection(address + "/in", "token");
    destinations.create(
        projectId,
        Owner.RESOURCE,
        resource,
        destination(
            connection.id(),
            "/changes",
            DestinationFormat.JSON,
            1,
            0,
            DestinationCompression.NONE,
            null),
        owner);

    assertThat(connections.list(projectId, owner).getFirst().usedBy()).isEqualTo(1);
    assertThatThrownBy(() -> connections.delete(projectId, connection.id(), owner))
        .isInstanceOf(ConnectionInUseException.class);
  }

  // ------------------------------------------------------------------ destinations

  @Test
  void checksADestinationAgainstItsService() {
    UUID resource = books();
    ConnectionResponse connection = httpConnection(address + "/in", "token");
    ConnectionResponse postgres =
        connections.create(
            projectId,
            new ConnectionRequest(
                "Pg", "POSTGRESQL", Map.of("host", "db", "database", "app"), Map.of()),
            owner);

    assertThatThrownBy(() ->
            destinations.create(
                projectId,
                Owner.RESOURCE,
                resource,
                destination(
                    connection.id(),
                    "/x",
                    DestinationFormat.AVRO,
                    1,
                    0,
                    DestinationCompression.NONE,
                    null),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
    assertThatThrownBy(() ->
            destinations.create(
                projectId,
                Owner.RESOURCE,
                resource,
                destination(
                    postgres.id(),
                    "drop table; --",
                    DestinationFormat.JSON,
                    1,
                    0,
                    DestinationCompression.NONE,
                    null),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
    assertThatThrownBy(() ->
            destinations.create(
                projectId,
                Owner.RESOURCE,
                resource,
                destination(
                    connection.id(),
                    "/x",
                    DestinationFormat.JSON,
                    1,
                    0,
                    DestinationCompression.NONE,
                    List.of()),
                owner))
        .isInstanceOf(InvalidFieldsException.class);

    // Every change by default, and never a resource's chaos (it has none).
    DestinationResponse made =
        destinations.create(
            projectId,
            Owner.RESOURCE,
            resource,
            new DestinationRequest(
                connection.id(),
                true,
                " /x ",
                DestinationFormat.JSON,
                " ",
                1,
                0,
                DestinationCompression.NONE,
                true,
                null),
            owner);
    assertThat(made.operations())
        .containsExactly(RecordChange.CREATED, RecordChange.UPDATED, RecordChange.DELETED);
    assertThat(made.applyChaos()).isFalse();
    assertThat(made.target()).isEqualTo("/x");
    assertThat(made.partitionKey()).isNull();
    assertThat(made.sentPerMinute()).hasSize(30);
  }

  @Test
  void sendsAStreamsEventsInGroups() throws Exception {
    UUID stream =
        streams
            .create(
                projectId,
                new StreamRequest(
                    "Ticks",
                    null,
                    "/ticks",
                    StreamChannel.SSE,
                    StreamStatus.RUNNING,
                    StreamSource.FIELDS,
                    StreamTemplate.SENSORS,
                    null,
                    null,
                    1_200,
                    1),
                owner)
            .id();
    ConnectionResponse connection = httpConnection(address + "/base", "tok");
    DestinationResponse made =
        destinations.create(
            projectId,
            Owner.STREAM,
            stream,
            destination(
                connection.id(),
                "events",
                DestinationFormat.NDJSON,
                5,
                60_000,
                DestinationCompression.GZIP,
                null),
            owner);

    Received got = next();
    assertThat(got.path()).isEqualTo("/base/events");
    assertThat(got.header("Authorization")).isEqualTo("Bearer tok");
    assertThat(got.header("Content-Type")).isEqualTo("application/x-ndjson");
    String[] lines = got.text().split("\n");
    assertThat(lines).hasSize(5);
    for (String line : lines) {
      assertThat(mapper.readTree(line).isObject()).isTrue();
    }
    DestinationResponse after =
        waitFor(Owner.STREAM, stream, made.id(), destination -> destination.sentCount() >= 5);
    assertThat(after.status()).isEqualTo(DestinationStatus.SENDING);
    assertThat(after.sentPerMinute().getLast()).isGreaterThanOrEqualTo(5);
  }

  @Test
  void showsTheErrorWhenTheServiceRefuses() throws Exception {
    UUID stream =
        streams
            .create(
                projectId,
                new StreamRequest(
                    "Ticks",
                    null,
                    "/ticks",
                    StreamChannel.SSE,
                    StreamStatus.RUNNING,
                    StreamSource.FIELDS,
                    StreamTemplate.SENSORS,
                    null,
                    null,
                    600,
                    1),
                owner)
            .id();
    answer = 500;
    ConnectionResponse connection = httpConnection(address + "/in", "tok");
    DestinationResponse made =
        destinations.create(
            projectId,
            Owner.STREAM,
            stream,
            destination(
                connection.id(),
                "",
                DestinationFormat.JSON,
                1,
                0,
                DestinationCompression.NONE,
                null),
            owner);

    DestinationResponse failing =
        waitFor(
            Owner.STREAM,
            stream,
            made.id(),
            destination -> destination.status() == DestinationStatus.ERROR);
    assertThat(failing.lastError()).startsWith("The service answered HTTP 500");

    answer = 200;
    DestinationResponse paused =
        destinations.update(
            projectId,
            Owner.STREAM,
            stream,
            made.id(),
            new DestinationRequest(
                connection.id(),
                false,
                "",
                DestinationFormat.JSON,
                null,
                1,
                0,
                DestinationCompression.NONE,
                false,
                null),
            owner);
    assertThat(paused.status()).isEqualTo(DestinationStatus.PAUSED);
  }

  @Test
  void announcesTheRecordChangesItIsAskedFor() throws Exception {
    UUID resource = books();
    ConnectionResponse connection = httpConnection(address + "/in", "tok");
    destinations.create(
        projectId,
        Owner.RESOURCE,
        resource,
        destination(
            connection.id(),
            "/books",
            DestinationFormat.JSON,
            1,
            0,
            DestinationCompression.NONE,
            List.of(RecordChange.CREATED)),
        owner);

    HttpResponse<String> created =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/books"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"title\": \"Rayuela\"}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(created.statusCode()).isEqualTo(201);
    String id = mapper.readTree(created.body()).get("id").asString();

    JsonNode sent = mapper.readTree(next().text());
    assertThat(sent.isArray()).isTrue();
    assertThat(sent.get(0).get("op").asString()).isEqualTo("created");
    assertThat(sent.get(0).get("title").asString()).isEqualTo("Rayuela");

    // A deletion is not asked for: nothing more arrives.
    http.send(
        HttpRequest.newBuilder(URI.create(base + "/books/" + id)).DELETE().build(),
        HttpResponse.BodyHandlers.discarding());
    assertThat(received.poll(1500, TimeUnit.MILLISECONDS)).isNull();
  }

  @Test
  void copiesWhatAWebhookFires() throws Exception {
    books();
    var hook =
        webhooks.create(
            projectId,
            mapper.readValue(
                """
                {"name": "Hook", "icon": null, "url": "%s/hook", "status": "ACTIVE",
                 "trigger": {"kind": "RESOURCE", "resourcePath": "/books", "events": ["CREATED"]}}
                """
                    .formatted(address),
                WebhookRequest.class),
            owner);
    ConnectionResponse connection = httpConnection(address + "/copies", "tok");
    destinations.create(
        projectId,
        Owner.WEBHOOK,
        hook.id(),
        destination(
            connection.id(), "", DestinationFormat.JSON, 1, 0, DestinationCompression.NONE, null),
        owner);

    http.send(
        HttpRequest.newBuilder(URI.create(base + "/books"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"title\": \"Ficciones\"}"))
            .build(),
        HttpResponse.BodyHandlers.discarding());

    Received first = next();
    Received second = next();
    Received hookCall = first.path().equals("/hook") ? first : second;
    Received copy = first.path().equals("/copies") ? first : second;
    assertThat(copy.path()).isEqualTo("/copies");
    JsonNode copied = mapper.readTree(copy.text()).get(0);
    assertThat(copied).isEqualTo(mapper.readTree(hookCall.text()));
  }

  private UUID books() {
    return resources.create(projectId, mapper.readValue(BOOKS, ResourceRequest.class), owner).id();
  }

  private DestinationResponse waitFor(
      Owner kind,
      UUID ownerId,
      UUID id,
      java.util.function.Predicate<DestinationResponse> condition)
      throws InterruptedException {
    DestinationResponse last = null;
    for (int i = 0; i < 100; i++) {
      last =
          destinations.list(projectId, kind, ownerId, owner).stream()
              .filter(destination -> destination.id().equals(id))
              .findFirst()
              .orElseThrow();
      if (condition.test(last)) {
        return last;
      }
      Thread.sleep(200);
    }
    throw new AssertionError("The destination never got there: " + last);
  }
}
