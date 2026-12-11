package com.darvybm.mockupapi.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.ResourceRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.request.WebhookUpdateRequest;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryPage;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryResponse;
import com.darvybm.mockupapi.dto.response.WebhookDetailResponse;
import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookRetries;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceInUseException;
import com.darvybm.mockupapi.exception.StreamInUseException;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import com.darvybm.mockupapi.model.enums.WebhookMethod;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import com.darvybm.mockupapi.repository.UserRepository;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.ResourceService;
import com.darvybm.mockupapi.service.StreamService;
import com.darvybm.mockupapi.service.WebhookService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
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

/** Webhooks as the app being built sees them: real requests to a real receiver. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebhookLiveTest {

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
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private User owner;
  private UUID projectId;
  private String base;

  /** What the receiver got, and how it answers next. */
  private record Received(String method, Map<String, List<String>> headers, String body) {
    String header(String name) {
      return headers.entrySet().stream()
          .filter(entry -> entry.getKey().equalsIgnoreCase(name))
          .map(entry -> entry.getValue().getFirst())
          .findFirst()
          .orElse(null);
    }
  }

  private HttpServer receiver;
  private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
  private volatile Supplier<Integer> answer = () -> 200;
  private volatile long answerDelayMs;
  private String target;

  @BeforeEach
  void setUp() throws IOException {
    String name = "hook" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Hook", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    var project = projects.create(new ProjectRequest("Hooks " + name, null, null, null), owner);
    projectId = project.id();
    base = "http://localhost:" + port + "/m/" + project.publicId();

    receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    receiver.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    receiver.createContext("/hooks", this::receive);
    receiver.start();
    target = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/hooks";
  }

  private void receive(HttpExchange exchange) throws IOException {
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    received.add(
        new Received(exchange.getRequestMethod(), Map.copyOf(exchange.getRequestHeaders()), body));
    if (answerDelayMs > 0) {
      try {
        Thread.sleep(answerDelayMs);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    byte[] reply = "{\"received\":true}".getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(answer.get(), reply.length);
    exchange.getResponseBody().write(reply);
    exchange.close();
  }

  @AfterEach
  void tearDown() {
    receiver.stop(0);
    projects.delete(projectId, owner);
    users.delete(owner);
  }

  private WebhookDetailResponse webhook(String trigger) {
    var created =
        webhooks.create(
            projectId,
            mapper.readValue(
                """
                {"name": "Hook", "icon": null, "url": "%s", "status": "ACTIVE", "trigger": %s}
                """
                    .formatted(target, trigger),
                WebhookRequest.class),
            owner);
    return webhooks.get(projectId, created.id(), owner);
  }

  private WebhookDetailResponse change(
      WebhookDetailResponse webhook, WebhookDeliverySettings delivery, WebhookChaos chaos) {
    return webhooks.update(
        projectId,
        webhook.id(),
        new WebhookUpdateRequest(
            webhook.name(),
            webhook.icon(),
            webhook.url(),
            webhook.trigger(),
            webhook.content(),
            delivery,
            webhook.signature(),
            chaos),
        owner);
  }

  private static WebhookDeliverySettings retries(int timeoutMs, boolean on) {
    return new WebhookDeliverySettings(
        WebhookMethod.POST, 0, 0, timeoutMs, new WebhookRetries(on, 3, 1, 1));
  }

  private Received next() throws InterruptedException {
    Received got = received.poll(15, TimeUnit.SECONDS);
    assertThat(got).as("a request reached the receiver").isNotNull();
    return got;
  }

  private UUID books() {
    return resources.create(projectId, mapper.readValue(BOOKS, ResourceRequest.class), owner).id();
  }

  @Test
  void sendsASignedEventNowAndKeepsIt() throws Exception {
    WebhookDetailResponse hook = webhook("{\"kind\": \"MANUAL\"}");

    WebhookDeliveryResponse sent = webhooks.send(projectId, hook.id(), owner);

    assertThat(sent.outcome()).isEqualTo(WebhookDeliveryOutcome.OK);
    assertThat(sent.statusCode()).isEqualTo(200);
    Received got = next();
    assertThat(got.method()).isEqualTo("POST");
    assertThat(got.header("X-Mockup-Event")).isEqualTo("manual.sent");
    assertThat(got.header("X-Mockup-Event-Id")).isEqualTo(sent.eventId());
    String signature = got.header("X-Mockup-Signature");
    String stamp = signature.substring(2, signature.indexOf(','));
    assertThat(signature)
        .isEqualTo(
            "t="
                + stamp
                + ",v1="
                + WebhookSigner.hmac(hook.signature().secret(), stamp + "." + got.body()));
    JsonNode body = mapper.readTree(got.body());
    assertThat(body.get("id").asString()).isEqualTo(sent.eventId());
    assertThat(body.get("type").asString()).isEqualTo("manual.sent");

    WebhookDeliveryPage page = webhooks.deliveries(projectId, hook.id(), null, null, 0, 20, owner);
    assertThat(page.totalElements()).isEqualTo(1);
    assertThat(page.outcomes().ok()).isEqualTo(1);
    WebhookDeliveryDetailResponse detail =
        webhooks.delivery(projectId, hook.id(), sent.id(), owner);
    assertThat(detail.request().body()).isEqualTo(got.body());
    assertThat(detail.response().body()).contains("received");
    assertThat(webhooks.get(projectId, hook.id(), owner).deliveriesToday()).isEqualTo(1);
  }

  @Test
  void retriesAFailedAttemptWithTheSameBody() throws Exception {
    WebhookDetailResponse hook =
        change(webhook("{\"kind\": \"MANUAL\"}"), retries(5_000, true), WebhookChaos.NONE);
    AtomicInteger calls = new AtomicInteger();
    answer = () -> calls.incrementAndGet() == 1 ? 500 : 200;

    WebhookDeliveryResponse first = webhooks.send(projectId, hook.id(), owner);

    assertThat(first.outcome()).isEqualTo(WebhookDeliveryOutcome.RETRYING);
    Received failed = next();
    Received retried = next();
    assertThat(retried.body()).isEqualTo(failed.body());
    assertThat(retried.header("X-Mockup-Attempt")).isEqualTo("2");
    WebhookDeliveryDetailResponse detail = waitForOutcome(hook, first, WebhookDeliveryOutcome.OK);
    assertThat(detail.attempts())
        .extracting(WebhookDeliveryResponse::outcome)
        .containsExactly(WebhookDeliveryOutcome.FAILED, WebhookDeliveryOutcome.OK);
  }

  private WebhookDeliveryDetailResponse waitForOutcome(
      WebhookDetailResponse hook, WebhookDeliveryResponse first, WebhookDeliveryOutcome outcome)
      throws InterruptedException {
    for (int i = 0; i < 50; i++) {
      WebhookDeliveryPage page =
          webhooks.deliveries(projectId, hook.id(), null, null, 0, 20, owner);
      WebhookDeliveryResponse latest = page.content().getFirst();
      if (latest.outcome() == outcome) {
        return webhooks.delivery(projectId, hook.id(), latest.id(), owner);
      }
      Thread.sleep(100);
    }
    throw new AssertionError("The event " + first.eventId() + " never ended as " + outcome);
  }

  @Test
  void failsWhenTheAppDoesNotAnswerInTime() {
    WebhookDetailResponse hook =
        change(webhook("{\"kind\": \"MANUAL\"}"), retries(1_000, false), WebhookChaos.NONE);
    answerDelayMs = 3_000;

    WebhookDeliveryResponse sent = webhooks.send(projectId, hook.id(), owner);

    assertThat(sent.outcome()).isEqualTo(WebhookDeliveryOutcome.FAILED);
    assertThat(sent.statusCode()).isNull();
    assertThat(sent.durationMs()).isLessThan(2_500);
  }

  @Test
  void sendsEachChangeOfAResourcesRecords() throws Exception {
    books();
    webhook(
        "{\"kind\": \"RESOURCE\", \"resourcePath\": \"/books\","
            + " \"events\": [\"CREATED\", \"DELETED\"]}");

    HttpResponse<String> created =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/books"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"title\": \"Rayuela\"}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(created.statusCode()).isEqualTo(201);
    Received got = next();
    assertThat(got.header("X-Mockup-Event")).isEqualTo("books.created");
    assertThat(mapper.readTree(got.body()).get("data").get("title").asString())
        .isEqualTo("Rayuela");

    String id = mapper.readTree(created.body()).get("id").asString();
    http.send(
        HttpRequest.newBuilder(URI.create(base + "/books/" + id)).DELETE().build(),
        HttpResponse.BodyHandlers.ofString());
    assertThat(next().header("X-Mockup-Event")).isEqualTo("books.deleted");
  }

  @Test
  void sendsAStreamsEventsWithoutClients() throws Exception {
    var stream =
        streams.create(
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
            owner);
    webhook(
        "{\"kind\": \"STREAM\", \"streamId\": \"%s\", \"eventType\": null}".formatted(stream.id()));

    Received got = next();
    assertThat(got.header("X-Mockup-Event")).isEqualTo("update");
    assertThat(mapper.readTree(got.body()).get("data").isObject()).isTrue();

    assertThatThrownBy(() -> streams.delete(projectId, stream.id(), owner))
        .isInstanceOf(StreamInUseException.class);
  }

  @Test
  void spoilsWhatChaosTouches() throws Exception {
    WebhookDetailResponse hook = webhook("{\"kind\": \"MANUAL\"}");
    WebhookChaos broken =
        new WebhookChaos(List.of(WebhookChaosKind.BROKEN_JSON), 5, 10, 10, 5000, 5, 100, 5, 10);
    change(hook, WebhookDeliverySettings.DEFAULT, broken);

    WebhookDeliveryResponse sent = webhooks.send(projectId, hook.id(), owner);

    assertThat(sent.chaos()).isEqualTo(WebhookChaosKind.BROKEN_JSON);
    String spoiled = next().body();
    assertThatThrownBy(() -> mapper.readTree(spoiled)).isInstanceOf(Exception.class);
    WebhookChaos forged =
        new WebhookChaos(
            List.of(WebhookChaosKind.INVALID_SIGNATURE), 5, 10, 10, 5000, 100, 2, 5, 10);
    WebhookDetailResponse signed = change(hook, retries(5_000, false), forged);
    webhooks.send(projectId, hook.id(), owner);
    Received got = next();
    assertThat(got.header("X-Mockup-Signature"))
        .doesNotContain(WebhookSigner.hmac(signed.signature().secret(), got.body()));
  }

  @Test
  void answersItsControlEndpointsWithTheKey() throws Exception {
    WebhookDetailResponse hook = webhook("{\"kind\": \"MANUAL\"}");
    String control = base + "/_webhooks/" + hook.id();

    HttpResponse<String> refused =
        http.send(
            HttpRequest.newBuilder(URI.create(control + "/send"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(refused.statusCode()).isEqualTo(401);

    HttpResponse<String> sent = controlPost(control + "/send", hook.controlKey());
    assertThat(sent.statusCode()).isEqualTo(202);
    assertThat(mapper.readTree(sent.body()).get("outcome").asString()).isEqualTo("OK");
    next();

    assertThat(controlPost(control + "/pause", hook.controlKey()).statusCode()).isEqualTo(204);
    assertThat(webhooks.get(projectId, hook.id(), owner).status()).isEqualTo(WebhookStatus.PAUSED);
    assertThat(controlPost(control + "/resume", hook.controlKey()).statusCode()).isEqualTo(204);

    HttpResponse<String> page =
        http.send(
            HttpRequest.newBuilder(URI.create(control + "/deliveries?outcome=OK"))
                .header("X-Control-Key", hook.controlKey())
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(mapper.readTree(page.body()).get("totalElements").asInt()).isEqualTo(1);
    assertThat(controlPost(base + "/_webhooks/" + UUID.randomUUID() + "/send", "x").statusCode())
        .isEqualTo(404);
  }

  private HttpResponse<String> controlPost(String url, String key) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create(url))
            .header("X-Control-Key", key)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void keepsItsResourceAndItsPaths() {
    UUID books = books();
    WebhookDetailResponse hook =
        webhook(
            "{\"kind\": \"RESOURCE\", \"resourcePath\": \"/books\", \"events\": [\"UPDATED\"]}");
    assertThat(hook.content().eventType()).isEqualTo("books.updated");

    assertThatThrownBy(() -> resources.delete(projectId, books, owner))
        .isInstanceOf(ResourceInUseException.class);
    resources.update(
        projectId,
        books,
        mapper.readValue(BOOKS.replace("/books", "/library/books"), ResourceRequest.class),
        owner);
    WebhookDetailResponse moved = webhooks.get(projectId, hook.id(), owner);
    assertThat(mapper.valueToTree(moved.trigger()).get("resourcePath").asString())
        .isEqualTo("/library/books");
    assertThat(moved.content().eventType()).isEqualTo("library.books.updated");

    assertThatThrownBy(() ->
            resources.create(
                projectId,
                mapper.readValue(BOOKS.replace("/books", "/_webhooks"), ResourceRequest.class),
                owner))
        .isInstanceOf(InvalidFieldsException.class);
  }
}
