package com.darvybm.mocklyre.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mocklyre.dto.request.AccessTokenRequest;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ExportRequest;
import com.darvybm.mocklyre.dto.request.ImportRequest;
import com.darvybm.mocklyre.dto.request.ProjectRequest;
import com.darvybm.mocklyre.dto.request.ResourceRequest;
import com.darvybm.mocklyre.dto.response.RequestLogSummaryResponse;
import com.darvybm.mocklyre.engine.EngineResponse;
import com.darvybm.mocklyre.engine.IncomingRequest;
import com.darvybm.mocklyre.engine.Resolution.ProjectContext;
import com.darvybm.mocklyre.engine.Resolution.ResourceCall;
import com.darvybm.mocklyre.engine.ResourceEngine;
import com.darvybm.mocklyre.exception.ConflictException;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.ErrorFormat;
import com.darvybm.mocklyre.model.enums.PortableFormat;
import com.darvybm.mocklyre.model.enums.ResourceOperation;
import com.darvybm.mocklyre.model.enums.UserRole;
import com.darvybm.mocklyre.portability.AsyncApi;
import com.darvybm.mocklyre.portability.PortabilityService;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.RequestLogFilter;
import com.darvybm.mocklyre.repository.UserRepository;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What has to hold when many do the same at once, with real requests and transactions. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ConcurrencyLiveTest {

  private static final String PEOPLE =
      """
      {"name": "Personas", "icon": null, "basePath": "/people",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "email", "type": "STRING", "generator": "internet.email", "args": [],
          "required": true, "unique": true, "references": null},
         {"name": "a", "type": "INTEGER", "generator": null, "args": [], "required": false,
          "unique": false, "references": null},
         {"name": "b", "type": "INTEGER", "generator": null, "args": [], "required": false,
          "unique": false, "references": null},
         {"name": "c", "type": "INTEGER", "generator": null, "args": [], "required": false,
          "unique": false, "references": null},
         {"name": "d", "type": "INTEGER", "generator": null, "args": [], "required": false,
          "unique": false, "references": null}
       ],
       "records": []}
      """;

  private static final String PING =
      """
      {"name": "Ping", "method": "POST", "pathTemplate": "/ping", "enabled": true,
       "responses": [{"name": "Pong", "defaultResponse": true, "priority": 1, "statusCode": 200,
         "contentType": "application/json", "headers": {}, "body": "{}"}]}
      """;

  @LocalServerPort int port;
  @Autowired UserRepository users;
  @Autowired ProjectRepository projectRows;
  @Autowired ProjectService projects;
  @Autowired ResourceService resources;
  @Autowired RecordService records;
  @Autowired RecordLocks locks;
  @Autowired TransactionTemplate transactions;
  @Autowired ResourceEngine engine;
  @Autowired PortabilityService portability;
  @Autowired AccessTokenService tokens;
  @Autowired InspectorStream inspectors;
  @Autowired RequestLogService inspector;
  @Autowired EndpointControlService control;
  @Autowired MockEndpointService endpoints;
  @Autowired UsageService usage;
  @Autowired JdbcTemplate jdbc;
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private User owner;
  private UUID projectId;
  private UUID resourceId;
  private String people;

  @BeforeEach
  void setUp() {
    String name = "many" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Many", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    var project = projects.create(new ProjectRequest("Personas", null, null, null), owner);
    projectId = project.id();
    resourceId =
        resources.create(projectId, mapper.readValue(PEOPLE, ResourceRequest.class), owner).id();
    people = "http://localhost:" + port + "/m/" + project.publicId() + "/people";
  }

  @AfterEach
  void tearDown() {
    projectRows.findAllByOwnerId(owner.getId()).forEach(p -> projects.delete(p.getId(), owner));
    users.delete(owner);
  }

  /** Does something several times at the same moment and returns what each got. */
  private static <T> List<T> together(int times, IntFunction<Callable<T>> what) throws Exception {
    CountDownLatch go = new CountDownLatch(1);
    List<Future<T>> running = new ArrayList<>();
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < times; i++) {
        Callable<T> one = what.apply(i);
        running.add(
            executor.submit(() -> {
              go.await();
              return one.call();
            }));
      }
      go.countDown();
    }
    List<T> got = new ArrayList<>();
    for (Future<T> one : running) {
      got.add(one.get());
    }
    return got;
  }

  private HttpResponse<String> send(String method, String url, String body) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json")
            .method(method, HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static String person(int i) {
    return "{\"email\": \"persona" + i + "@example.com\"}";
  }

  @Test
  void aResourceCreatedWithoutRecordsIsEmpty() {
    assertThat(resources.get(projectId, resourceId, owner).recordCount()).isZero();
  }

  @Test
  void createsEachRecordWithItsOwnId() throws Exception {
    List<HttpResponse<String>> created = together(60, i -> () -> send("POST", people, person(i)));

    assertThat(created).extracting(HttpResponse::statusCode).containsOnly(201);
    assertThat(created.stream().map(answer -> mapper.readTree(answer.body()).get("id").asInt()))
        .doesNotHaveDuplicates()
        .hasSize(60);
  }

  @Test
  void keepsEveryChangeToTheSameRecord() throws Exception {
    send("POST", people, person(0));
    List<String> fields = List.of("a", "b", "c", "d");

    for (int round = 0; round < 10; round++) {
      int value = round;
      together(
          4, i -> () -> send("PATCH", people + "/1", "{\"" + fields.get(i) + "\": " + value + "}"));

      JsonNode record = mapper.readTree(send("GET", people + "/1", "").body());
      assertThat(fields)
          .allSatisfy(field -> assertThat(record.get(field).asInt()).as(field).isEqualTo(value));
    }
  }

  @Test
  void createsWhileALongListIsBeingWritten() throws Exception {
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      transactions.executeWithoutResult(status -> {
        // As a long regeneration holds it: rows of another dataset, not committed yet.
        jdbc.update(
            "INSERT INTO resource_records"
                + " (id, resource_id, dataset, record_key, position, data, search)"
                + " VALUES (gen_random_uuid(), ?, gen_random_uuid(), '1', 1, '{\"id\": 1}', '')",
            resourceId);
        Future<Integer> created =
            executor.submit(() -> send("POST", people, person(0)).statusCode());
        assertThat(created).succeedsWithin(Duration.ofSeconds(10)).isEqualTo(201);
      });
    }
  }

  @Test
  void createsWithoutWaitingForTheOnesBeingSaved() throws Exception {
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Map<String, Object> slow =
          transactions.execute(status -> {
            Map<String, Object> saving =
                records.create(projectId, resourceId, Map.of("email", "a@example.com"), owner);
            Future<HttpResponse<String>> meanwhile =
                executor.submit(() -> send("POST", people, person(0)));
            assertThat(meanwhile).succeedsWithin(Duration.ofSeconds(10));
            assertThat(mapper.readTree(meanwhile.resultNow().body()).get("id").asInt())
                .isEqualTo(2);
            return saving;
          });
      assertThat(slow).containsEntry("id", 1L);
    }
  }

  @Test
  void waitsForWhoeverHasTheWholeList() throws Exception {
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<Integer> created =
          transactions.execute(status -> {
            locks.all(resourceId);
            Future<Integer> waiting =
                executor.submit(() -> send("POST", people, person(0)).statusCode());
            assertThat(waiting).failsWithin(Duration.ofMillis(500));
            return waiting;
          });
      assertThat(created).succeedsWithin(Duration.ofSeconds(10)).isEqualTo(201);
    }
  }

  @Test
  void keepsWhatIsCreatedWhileTheFieldsChange() throws Exception {
    String renamed = PEOPLE.replace("\"name\": \"d\"", "\"name\": \"e\"");
    for (int i = 0; i < 200; i++) {
      send("POST", people, person(i));
    }

    List<Integer> statuses =
        together(
            41,
            i ->
                () -> {
                  if (i == 20) {
                    resources.update(
                        projectId,
                        resourceId,
                        mapper.readValue(renamed, ResourceRequest.class),
                        owner);
                    return 201;
                  }
                  return send("POST", people, person(1_000 + i)).statusCode();
                });

    assertThat(statuses).containsOnly(201);
    assertThat(resources.get(projectId, resourceId, owner).recordCount()).isEqualTo(240);
  }

  @Test
  void takesAUniqueValueOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      String body = "{\"email\": \"ana" + round + "@example.com\"}";

      List<Integer> statuses = together(8, i -> () -> send("POST", people, body).statusCode());

      assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
      assertThat(statuses).filteredOn(status -> status == 500).isEmpty();
    }
  }

  @Test
  void aProjectDeletedWhileItAnswersIsNotFound() {
    UUID gone = UUID.randomUUID();
    ResourceCall call =
        new ResourceCall(
            new ProjectContext(gone, null, ErrorFormat.PROBLEM_DETAILS, false, List.of(), null),
            UUID.randomUUID(),
            "Personas",
            ResourceOperation.LIST,
            null,
            Duration.ZERO,
            false,
            500,
            MockRecord.REAL);

    EngineResponse answer =
        engine.handle(
            call,
            new IncomingRequest("GET", "/people", new HttpHeaders(), Map.of(), ""),
            "/m/gone/people");

    assertThat(answer.status()).isEqualTo(404);
  }

  @Test
  void importsTheSameProjectSeveralTimesAtOnce() throws Exception {
    String document =
        portability
            .export(
                projectId,
                new ExportRequest(null, true, PortableFormat.JSON, null),
                owner,
                new AsyncApi.Server("localhost", "", false))
            .content();

    List<UUID> imported =
        together(
            6,
            i ->
                () ->
                    portability
                        .importProject(new ImportRequest(document, false, Map.of()), owner)
                        .projectId());

    assertThat(imported).doesNotContainNull().doesNotHaveDuplicates().hasSize(6);
  }

  @Test
  void givesAProjectNameOnceHoweverItIsWritten() throws Exception {
    List<Boolean> created =
        together(
            6,
            i ->
                () -> {
                  String name = i % 2 == 0 ? "Tienda" : "TIENDA";
                  try {
                    projects.create(new ProjectRequest(name, null, null, null), owner);
                    return true;
                  } catch (ConflictException e) {
                    return false;
                  }
                });

    assertThat(created).containsOnlyOnce(true);
  }

  @Test
  void anInspectorThatStopsReadingHoldsNobodyUp() throws Exception {
    String token = tokens.create(owner, new AccessTokenRequest("Inspector", null)).token();
    try (Socket socket = new Socket()) {
      socket.setReceiveBufferSize(4096);
      socket.connect(new InetSocketAddress("localhost", port));
      socket
          .getOutputStream()
          .write(
              ("GET /api/projects/"
                      + projectId
                      + "/requests/stream HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                      + token
                      + "\r\n\r\n")
                  .getBytes(StandardCharsets.US_ASCII));
      for (int i = 0; i < 100 && inspectors.subscribers(projectId) == 0; i++) {
        Thread.sleep(50);
      }
      assertThat(inspectors.subscribers(projectId)).isEqualTo(1);

      // Far more than the connection holds, and the socket is never read.
      RequestLogSummaryResponse large =
          new RequestLogSummaryResponse(
              UUID.randomUUID(),
              "GET",
              "/" + "x".repeat(100_000),
              "",
              200,
              1,
              Instant.now(),
              null,
              null,
              null);
      long start = System.nanoTime();
      for (int i = 0; i < 1_000; i++) {
        inspectors.publish(projectId, large);
      }
      assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }
  }

  /** With its own short transactions, as a page open on the inspector reads. */
  @Test
  void readsWhatTheInspectorRecorded() throws Exception {
    var endpoint =
        endpoints.create(projectId, mapper.readValue(PING, EndpointRequest.class), owner);
    String ping = people.replace("/people", "/ping");
    send("POST", ping + "?page=2", "{\"name\": \"Lucía\"}");
    send("GET", people + "/none", "");

    var all = new RequestLogFilter(null, null, null, false, null, null);
    var found = new RequestLogFilter(null, null, endpoint.id(), false, null, "lucía");
    assertThat(inspector.list(projectId, all, owner)).hasSize(2);
    var summary = inspector.list(projectId, found, owner).getFirst();
    assertThat(summary.query()).isEqualTo("page=2");
    assertThat(inspector.get(projectId, summary.id(), owner).requestBody()).contains("Lucía");

    String publicId = projects.get(projectId, owner).publicId();
    var target = control.target(publicId, endpoint.id()).orElseThrow();
    assertThat(control.received(target, 10)).hasSize(1);
    var used = usage.report(projectId, 7, owner).endpoints().getFirst();
    assertThat(used.requests()).isEqualTo(1);
    assertThat(used.responses().getFirst().count()).isEqualTo(1);

    inspector.clear(projectId, owner);
    assertThat(inspector.list(projectId, all, owner)).isEmpty();
  }

  @Test
  void findsTheLargestIdWithItsIndex() throws Exception {
    jdbc.update(
        "INSERT INTO resource_records"
            + " (id, resource_id, dataset, record_key, position, data, search)"
            + " SELECT gen_random_uuid(), s.id, s.live_dataset, i::text, i, '{\"id\": ' || i || '}', ''"
            + " FROM resources s, generate_series(1, 5000) i WHERE s.id = ?",
        resourceId);
    jdbc.execute("ANALYZE resource_records");

    UUID live =
        jdbc.queryForObject(
            "SELECT live_dataset FROM resources WHERE id = ?", UUID.class, resourceId);
    List<String> plan =
        jdbc.queryForList(
            "EXPLAIN SELECT max(r.record_key::bigint) FROM resource_records r WHERE"
                + " r.resource_id = '%s' AND r.dataset = '%s'".formatted(resourceId, live)
                + " AND r.record_key ~ '^-?[0-9]{1,18}$'",
            String.class);

    assertThat(String.join("\n", plan)).contains("ix_resource_records_number");
    HttpResponse<String> created = send("POST", people, person(0));
    assertThat(mapper.readTree(created.body()).get("id").asInt()).isEqualTo(5001);
  }
}
