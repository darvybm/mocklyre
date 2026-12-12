package com.darvybm.mockupapi.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.dto.request.EndpointRequest;
import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.request.ResponseRequest;
import com.darvybm.mockupapi.dto.request.RuleRequest;
import com.darvybm.mockupapi.dto.request.ScenarioCreateRequest;
import com.darvybm.mockupapi.dto.request.ScenarioSequenceRequest;
import com.darvybm.mockupapi.dto.request.ScenarioUpdateRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.response.EndpointDetailResponse;
import com.darvybm.mockupapi.dto.response.ScenarioResponse;
import com.darvybm.mockupapi.dto.response.ScenarioSequenceResponse;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.dto.scenario.ScenarioDataRequest;
import com.darvybm.mockupapi.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioNetwork;
import com.darvybm.mockupapi.dto.scenario.ScenarioSequenceStep;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.exception.ConflictException;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.HttpMethod;
import com.darvybm.mockupapi.model.enums.RuleOperator;
import com.darvybm.mockupapi.model.enums.RuleSource;
import com.darvybm.mockupapi.model.enums.ScenarioDataSource;
import com.darvybm.mockupapi.model.enums.ScenarioPreset;
import com.darvybm.mockupapi.model.enums.ScenarioTemplate;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.repository.UserRepository;
import com.darvybm.mockupapi.service.MockEndpointService;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.ResourceService;
import com.darvybm.mockupapi.service.ScenarioSequenceService;
import com.darvybm.mockupapi.service.ScenarioService;
import com.darvybm.mockupapi.service.StreamService;
import com.darvybm.mockupapi.service.WebhookService;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

/** Scenarios as the app being built sees them: real requests to the mock API. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ScenarioLiveTest {

  static final String BOOKS =
      """
      {"name": "Libros", "icon": null, "basePath": "/books",
       "operations": ["LIST", "GET", "CREATE", "REPLACE", "UPDATE", "DELETE"],
       "fields": [
         {"name": "id", "type": "INTEGER", "generator": null, "args": [], "required": true,
          "unique": true, "references": null},
         {"name": "title", "type": "STRING", "generator": "book.title", "args": [],
          "required": true, "unique": false, "references": null},
         {"name": "subtitle", "type": "STRING", "generator": "book.title", "args": [],
          "required": false, "unique": false, "references": null}
       ]}
      """;

  @LocalServerPort int port;
  @Autowired UserRepository users;
  @Autowired ProjectService projects;
  @Autowired ResourceService resources;
  @Autowired MockEndpointService endpoints;
  @Autowired WebhookService webhooks;
  @Autowired StreamService streams;
  @Autowired ScenarioService scenarios;
  @Autowired ScenarioSequenceService sequences;
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .connectTimeout(Duration.ofSeconds(5))
          .build();
  private User owner;
  private UUID projectId;
  private String base;

  @BeforeEach
  void setUp() {
    String name = "scen" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Scen", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    var project = projects.create(new ProjectRequest("Scenarios " + name, null, null, null), owner);
    projectId = project.id();
    base = "http://localhost:" + port + "/m/" + project.publicId();
  }

  @AfterEach
  void tearDown() {
    projects.delete(projectId, owner);
    users.delete(owner);
  }

  private void books() {
    resources.create(projectId, mapper.readValue(BOOKS, ResourceRequest.class), owner);
  }

  private ScenarioResponse scenario(String slug, ScenarioPreset preset) {
    return scenarios.create(projectId, new ScenarioCreateRequest(slug, slug, preset), owner);
  }

  private ScenarioResponse update(
      ScenarioResponse scenario,
      ScenarioDataRequest data,
      ScenarioNetwork network,
      List<ScenarioEndpointOverride> endpoints,
      List<ScenarioWebhookOverride> hooks) {
    return scenarios.update(
        projectId,
        scenario.id(),
        new ScenarioUpdateRequest(
            scenario.name(),
            scenario.slug(),
            data,
            network,
            scenario.auth(),
            scenario.ignoreOwnChaos(),
            endpoints,
            List.of(),
            hooks),
        owner);
  }

  private HttpResponse<String> call(String method, String path, String scenario, String body)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(20))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (scenario != null) {
      request.header("X-Mockup-Scenario", scenario);
    }
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> get(String path, String scenario) throws Exception {
    return call("GET", path, scenario, null);
  }

  private int count(HttpResponse<String> response) {
    JsonNode body = mapper.readTree(response.body());
    return body.isArray() ? body.size() : body.get("data").size();
  }

  @Test
  void keepsTheRecordsOfAScenarioApartFromTheRealOnes() throws Exception {
    books();
    int real = count(get("/books", null));
    assertThat(real).isPositive();
    ScenarioResponse empty = scenario("vacio", ScenarioPreset.EMPTY_DATA);
    assertThat(empty.data().template()).isEqualTo(ScenarioTemplate.EMPTY);
    assertThat(empty.data().recordCount()).isZero();

    HttpResponse<String> asked = get("/books", "vacio");
    assertThat(asked.statusCode()).isEqualTo(200);
    assertThat(count(asked)).isZero();
    assertThat(asked.headers().firstValue("X-Mockup-Scenario")).hasValue("vacio");

    HttpResponse<String> created =
        call("POST", "/books", "vacio", "{\"title\": \"Solo en el escenario\"}");
    assertThat(created.statusCode()).isEqualTo(201);
    assertThat(count(get("/books", "vacio"))).isEqualTo(1);
    assertThat(count(get("/books", null))).isEqualTo(real);
    assertThat(get("/books", null).headers().firstValue("X-Mockup-Scenario")).isEmpty();

    scenarios.activate(projectId, empty.id(), owner);
    assertThat(count(get("/books", null))).isEqualTo(1);
    assertThat(count(get("/books", "no-existe"))).isEqualTo(real);
    scenarios.deactivate(projectId, owner);
    assertThat(count(get("/books", null))).isEqualTo(real);

    ScenarioResponse copy =
        update(
            empty,
            new ScenarioDataRequest(ScenarioDataSource.CURRENT, null, null),
            null,
            List.of(),
            List.of());
    assertThat(copy.data().recordCount()).isEqualTo(real);
    assertThat(count(get("/books", "vacio"))).isEqualTo(real);

    ScenarioResponse sparse = scenario("disperso", ScenarioPreset.SPARSE_DATA);
    JsonNode first = mapper.readTree(get("/books", "disperso").body()).get(0);
    assertThat(sparse.data().recordCount()).isEqualTo(real);
    assertThat(first.get("title").isNull()).isFalse();
    assertThat(first.get("subtitle").isNull()).isTrue();

    ScenarioResponse bulk = scenario("masivo", ScenarioPreset.BULK_DATA);
    assertThat(bulk.data().recordCount()).isEqualTo(ScenarioService.BULK_RECORDS);

    scenarios.delete(projectId, empty.id(), owner);
    assertThat(count(get("/books", "vacio"))).isEqualTo(real);
  }

  @Test
  void refusesAccessAndFailsAsTheScenarioSays() throws Exception {
    books();
    scenario("sin-sesion", ScenarioPreset.LOGGED_OUT);
    scenario("caducada", ScenarioPreset.EXPIRED_TOKEN);
    scenario("caido", ScenarioPreset.SERVER_DOWN);
    ScenarioResponse limited = scenario("limitado", ScenarioPreset.RATE_LIMITED);

    HttpResponse<String> out = get("/books", "sin-sesion");
    assertThat(out.statusCode()).isEqualTo(401);
    assertThat(out.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
    assertThat(out.body()).contains("Missing or invalid credentials");
    assertThat(out.headers().firstValue("X-Mockup-Scenario")).hasValue("sin-sesion");

    HttpResponse<String> expired = get("/books", "caducada");
    assertThat(expired.statusCode()).isEqualTo(401);
    assertThat(expired.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"invalid_token\"");

    HttpResponse<String> down = get("/books", "caido");
    assertThat(down.statusCode()).isEqualTo(503);
    assertThat(down.body()).contains("Simulated by the scenario");

    for (int i = 0; i < 10; i++) {
      assertThat(get("/books", "limitado").statusCode()).isEqualTo(200);
    }
    HttpResponse<String> tooMany = get("/books", "limitado");
    assertThat(tooMany.statusCode()).isEqualTo(429);
    assertThat(tooMany.headers().firstValue("Retry-After")).hasValue("60");

    ScenarioResponse slow =
        update(limited, null, ScenarioNetwork.CALM.withLatency(400, 0), List.of(), List.of());
    long start = System.nanoTime();
    assertThat(get("/books", slow.slug()).statusCode()).isEqualTo(200);
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofMillis(390));
  }

  @Test
  void closesTheConnectionWithoutAnswerWhenOffline() {
    scenario("offline", ScenarioPreset.OFFLINE);

    assertThatThrownBy(() -> get("/books", "offline")).isInstanceOf(IOException.class);
  }

  @Test
  void forcesTheResponseOfAnEndpoint() throws Exception {
    EndpointDetailResponse endpoint =
        endpoints.create(
            projectId,
            new EndpointRequest(
                "Pedidos",
                null,
                HttpMethod.GET,
                "/orders",
                true,
                null,
                null,
                List.of(
                    response("OK", true, 200, "{\"ok\": true}"),
                    response("Falla", false, 500, "{\"ok\": false}"))),
            owner);
    UUID failure =
        endpoint.responses().stream()
            .filter(r -> r.name().equals("Falla"))
            .findFirst()
            .orElseThrow()
            .id();
    ScenarioResponse forced = scenario("forzado", null);
    update(
        forced,
        null,
        null,
        List.of(
            new ScenarioEndpointOverride(endpoint.id(), failure),
            new ScenarioEndpointOverride(UUID.randomUUID(), UUID.randomUUID())),
        List.of());
    assertThat(scenarios.get(projectId, forced.id(), owner).endpoints()).hasSize(1);

    assertThat(get("/orders", null).statusCode()).isEqualTo(200);
    HttpResponse<String> failed = get("/orders", "forzado");
    assertThat(failed.statusCode()).isEqualTo(500);
    assertThat(failed.body()).contains("false");
  }

  @Test
  void leavesOutTheChaosOfEndpointsWhenTheScenarioSaysSo() throws Exception {
    endpoints.create(
        projectId,
        new EndpointRequest(
            "Inestable",
            null,
            HttpMethod.GET,
            "/flaky",
            true,
            null,
            null,
            List.of(
                new ResponseRequest(
                    "OK",
                    true,
                    0,
                    null,
                    200,
                    "application/json",
                    Map.of(),
                    "{}",
                    false,
                    0,
                    0,
                    100,
                    502,
                    List.of()))),
        owner);
    ScenarioResponse adds = scenario("suma", null);
    ScenarioResponse only = scenario("solo", null);
    scenarios.update(
        projectId,
        only.id(),
        new ScenarioUpdateRequest(
            only.name(), only.slug(), null, null, null, true, List.of(), List.of(), List.of()),
        owner);

    assertThat(get("/flaky", adds.slug()).statusCode()).isEqualTo(502);
    assertThat(get("/flaky", only.slug()).statusCode()).isEqualTo(200);
    assertThat(scenarios.get(projectId, only.id(), owner).ignoreOwnChaos()).isTrue();
  }

  private static ResponseRequest response(String name, boolean main, int status, String body) {
    return new ResponseRequest(
        name,
        main,
        0,
        null,
        status,
        "application/json",
        Map.of(),
        body,
        false,
        0,
        0,
        0,
        null,
        main
            ? List.of()
            : List.of(new RuleRequest(RuleSource.HEADER, "X-Never", RuleOperator.EQUALS, "x")));
  }

  @Test
  void checksWhatItKeeps() {
    ScenarioResponse first = scenario("uno", null);
    assertThatThrownBy(() -> scenario("uno", null)).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() ->
            update(first, null, ScenarioNetwork.CALM.withErrors(120, 302), List.of(), List.of()))
        .isInstanceOf(InvalidFieldsException.class);
    assertThatThrownBy(() ->
            sequences.create(
                projectId,
                new ScenarioSequenceRequest(
                    "Mala", List.of(new ScenarioSequenceStep(first.id(), 2)), false),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
  }

  @Test
  void runsASequenceStepByStep() throws Exception {
    ScenarioResponse a = scenario("paso-a", null);
    ScenarioResponse b = scenario("paso-b", null);
    ScenarioSequenceResponse sequence =
        sequences.create(
            projectId,
            new ScenarioSequenceRequest(
                "Ciclo",
                List.of(new ScenarioSequenceStep(a.id(), 5), new ScenarioSequenceStep(b.id(), 5)),
                false),
            owner);

    ScenarioSequenceResponse started = sequences.start(projectId, sequence.id(), owner);
    assertThat(started.running()).isTrue();
    assertThat(started.current().step()).isZero();
    assertThat(active()).isEqualTo("paso-a");
    assertThat(get("/anything", null).headers().firstValue("X-Mockup-Scenario")).hasValue("paso-a");

    for (int i = 0; i < 40 && !"paso-b".equals(active()); i++) {
      Thread.sleep(250);
    }
    assertThat(active()).isEqualTo("paso-b");

    scenarios.activate(projectId, a.id(), owner);
    assertThat(sequences.list(projectId, owner).getFirst().running()).isFalse();
    assertThat(active()).isEqualTo("paso-a");

    sequences.start(projectId, sequence.id(), owner);
    scenarios.delete(projectId, a.id(), owner);
    assertThat(sequences.list(projectId, owner).getFirst().steps().getFirst().scenarioId())
        .isNull();
    sequences.stop(projectId, owner);
    assertThat(active()).isNull();
  }

  private String active() {
    return scenarios.list(projectId, owner).stream()
        .filter(ScenarioResponse::active)
        .map(ScenarioResponse::slug)
        .findFirst()
        .orElse(null);
  }

  @Test
  void webhooksFollowTheActiveScenario() throws Exception {
    books();
    BlockingQueue<String> received = new LinkedBlockingQueue<>();
    HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    receiver.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    receiver.createContext(
        "/hooks",
        exchange -> {
          received.add(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          exchange.sendResponseHeaders(204, -1);
          exchange.close();
        });
    receiver.start();
    try {
      String target = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/hooks";
      var hook =
          webhooks.create(
              projectId,
              mapper.readValue(
                  """
                  {"name": "Hook", "icon": null, "url": "%s", "status": "ACTIVE",
                   "trigger": {"kind": "RESOURCE", "resourcePath": "/books",
                               "events": ["CREATED"]}}
                  """
                      .formatted(target),
                  WebhookRequest.class),
              owner);
      ScenarioResponse apart = scenario("aparte", ScenarioPreset.EMPTY_DATA);

      // Records of a scenario that is not active trigger nothing.
      call("POST", "/books", "aparte", "{\"title\": \"Aparte\"}");
      assertThat(received.poll(1500, TimeUnit.MILLISECONDS)).isNull();

      call("POST", "/books", null, "{\"title\": \"Real\"}");
      assertThat(received.poll(10, TimeUnit.SECONDS)).contains("Real");

      ScenarioResponse paused =
          update(
              apart,
              new ScenarioDataRequest(ScenarioDataSource.TEMPLATE, ScenarioTemplate.EMPTY, null),
              null,
              List.of(),
              List.of(new ScenarioWebhookOverride(hook.id(), true, 0, 0, 0)));
      scenarios.activate(projectId, paused.id(), owner);
      call("POST", "/books", null, "{\"title\": \"En pausa\"}");
      assertThat(received.poll(1500, TimeUnit.MILLISECONDS)).isNull();

      update(
          paused,
          new ScenarioDataRequest(ScenarioDataSource.TEMPLATE, ScenarioTemplate.EMPTY, null),
          null,
          List.of(),
          List.of(new ScenarioWebhookOverride(hook.id(), false, 0, 0, 0)));
      call("POST", "/books", null, "{\"title\": \"Del escenario\"}");
      assertThat(received.poll(10, TimeUnit.SECONDS)).contains("Del escenario");
    } finally {
      receiver.stop(0);
    }
  }

  @Test
  void pausesAStreamWithoutDisconnectingItsClients() throws Exception {
    StreamSummaryResponse ticks =
        streams.create(
            projectId,
            new StreamRequest(
                "Ticks",
                null,
                "/ticks",
                StreamChannel.SSE,
                StreamStatus.RUNNING,
                StreamSource.FIELDS,
                StreamTemplate.BLANK,
                null,
                null,
                1200,
                1),
            owner);
    ScenarioResponse quiet = scenario("quieto", null);
    scenarios.update(
        projectId,
        quiet.id(),
        new ScenarioUpdateRequest(
            quiet.name(),
            quiet.slug(),
            null,
            null,
            null,
            false,
            List.of(),
            List.of(new ScenarioStreamOverride(ticks.id(), true, 1, 0, 0, 0)),
            List.of()),
        owner);

    HttpResponse<InputStream> opened =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/ticks")).GET().build(),
            HttpResponse.BodyHandlers.ofInputStream());
    AtomicInteger events = new AtomicInteger();
    Thread reader =
        Thread.ofVirtual()
            .start(() -> {
              try (BufferedReader lines =
                  new BufferedReader(
                      new InputStreamReader(opened.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                  if (line.startsWith("data: ")) {
                    events.incrementAndGet();
                  }
                }
              } catch (IOException e) {
                // The test ends the connection.
              }
            });
    try {
      waitFor(() -> events.get() >= 3);

      scenarios.activate(projectId, quiet.id(), owner);
      Thread.sleep(700);
      int paused = events.get();
      Thread.sleep(1_500);
      assertThat(events.get()).isEqualTo(paused);
      assertThat(reader.isAlive()).isTrue();

      scenarios.deactivate(projectId, owner);
      waitFor(() -> events.get() >= paused + 3);
    } finally {
      reader.interrupt();
      opened.body().close();
    }
  }

  private static void waitFor(java.util.function.BooleanSupplier condition)
      throws InterruptedException {
    for (int i = 0; i < 60 && !condition.getAsBoolean(); i++) {
      Thread.sleep(100);
    }
    assertThat(condition.getAsBoolean()).isTrue();
  }
}
