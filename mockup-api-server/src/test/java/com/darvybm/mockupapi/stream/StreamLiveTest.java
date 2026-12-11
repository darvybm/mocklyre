package com.darvybm.mockupapi.stream;

import static org.assertj.core.api.Assertions.assertThat;

import com.darvybm.mockupapi.dto.request.ProjectRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.response.StreamRecordingResponse;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import com.darvybm.mockupapi.model.enums.UserRole;
import com.darvybm.mockupapi.repository.UserRepository;
import com.darvybm.mockupapi.service.ProjectService;
import com.darvybm.mockupapi.service.StreamService;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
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

/** Streams as clients see them: real SSE and WebSocket connections on a real port. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class StreamLiveTest {

  @LocalServerPort int port;
  @Autowired UserRepository users;
  @Autowired ProjectService projects;
  @Autowired StreamService streams;
  @Autowired StreamHub hub;
  @Autowired JsonMapper mapper;

  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private User owner;
  private UUID projectId;
  private String base;

  @BeforeEach
  void setUp() {
    String name = "live" + UUID.randomUUID().toString().substring(0, 8);
    owner =
        users.saveAndFlush(
            new User("Live", name, name + "@example.com", "{noop}Secret123", UserRole.USER));
    var project = projects.create(new ProjectRequest("Live " + name, null, null, null), owner);
    projectId = project.id();
    base = "http://localhost:" + port + "/m/" + project.publicId();
  }

  @AfterEach
  void tearDown() {
    projects.delete(projectId, owner);
    users.delete(owner);
  }

  private StreamSummaryResponse stream(String path, StreamChannel channel, int perMinute) {
    return streams.create(
        projectId,
        new StreamRequest(
            "Test",
            null,
            path,
            channel,
            StreamStatus.RUNNING,
            StreamSource.FIELDS,
            StreamTemplate.BLANK,
            null,
            null,
            perMinute,
            1),
        owner);
  }

  private InputStream open(String path, String lastEventId) throws Exception {
    HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path)).GET();
    if (lastEventId != null) {
      request.header("Last-Event-ID", lastEventId);
    }
    HttpResponse<InputStream> response =
        http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("text/event-stream"));
    return response.body();
  }

  /** Reads SSE frames until there are this many: their ids and data. */
  private static List<String[]> frames(InputStream in, int count) throws Exception {
    BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    List<String[]> frames = new ArrayList<>();
    String id = null;
    String line;
    while (frames.size() < count && (line = reader.readLine()) != null) {
      if (line.startsWith("id: ")) {
        id = line.substring(4);
      } else if (line.startsWith("data: ")) {
        frames.add(new String[] {id, line.substring(6)});
      }
    }
    return frames;
  }

  @Test
  void sendsServerSentEventsAndResumesFromTheLastOne() throws Exception {
    stream("/ticks", StreamChannel.SSE, 1200);
    List<String[]> first;
    try (InputStream in = open("/ticks", null)) {
      first = frames(in, 5);
      assertThat(streams.clients(projectId, hub.running().getFirst().id, owner)).hasSize(1);
    }
    assertThat(first).hasSize(5);
    long last = Long.parseLong(first.getLast()[0]);
    for (String[] frame : first) {
      assertThat(mapper.readTree(frame[1]).isObject()).isTrue();
    }
    try (InputStream in = open("/ticks", String.valueOf(last))) {
      List<String[]> resumed = frames(in, 1);
      assertThat(Long.parseLong(resumed.getFirst()[0])).isEqualTo(last + 1);
    }
  }

  @Test
  void sendsOverWebSocketWhatTheClientSubscribesTo() throws Exception {
    stream("/ws", StreamChannel.WEBSOCKET, 1200);
    List<String> messages = new CopyOnWriteArrayList<>();
    CompletableFuture<Void> enough = new CompletableFuture<>();
    WebSocket socket =
        http.newWebSocketBuilder()
            .buildAsync(
                URI.create(base.replace("http", "ws") + "/ws"),
                new WebSocket.Listener() {
                  @Override
                  public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                    messages.add(data.toString());
                    if (messages.size() >= 5) {
                      enough.complete(null);
                    }
                    ws.request(1);
                    return null;
                  }
                })
            .get(5, TimeUnit.SECONDS);
    enough.get(5, TimeUnit.SECONDS);
    assertThat(mapper.readTree(messages.getFirst()).isObject()).isTrue();

    // A type no event has: nothing more arrives.
    socket.sendText("{\"type\":\"subscribe\",\"entities\":[],\"types\":[\"none\"]}", true).get();
    Thread.sleep(300);
    int before = messages.size();
    Thread.sleep(500);
    assertThat(messages.size()).isEqualTo(before);
    socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get();

    HttpResponse<String> plain =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/ws")).build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(plain.statusCode()).isEqualTo(426);
    // A trailing slash reaches the same stream.
    HttpResponse<String> slashed =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/ws/")).build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(slashed.statusCode()).isEqualTo(426);
  }

  @Test
  void theControlEndpointsNeedTheKey() throws Exception {
    StreamSummaryResponse created = stream("/ctl", StreamChannel.SSE, 1);
    HttpRequest.Builder send =
        HttpRequest.newBuilder(URI.create(base + "/ctl/_control/events"))
            .POST(HttpRequest.BodyPublishers.ofString("{\"hello\":\"world\"}"));
    assertThat(http.send(send.build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        .isEqualTo(401);

    try (InputStream in = open("/ctl", null)) {
      HttpResponse<String> sent =
          http.send(
              send.header("X-Control-Key", created.controlKey()).build(),
              HttpResponse.BodyHandlers.ofString());
      assertThat(sent.statusCode()).isEqualTo(202);
      assertThat(mapper.readTree(sent.body()).get("clients").asInt()).isEqualTo(1);
      assertThat(frames(in, 1).getFirst()[1]).isEqualTo("{\"hello\":\"world\"}");
    }

    HttpResponse<String> paused =
        http.send(
            HttpRequest.newBuilder(URI.create(base + "/ctl/_control/pause"))
                .header("X-Control-Key", created.controlKey())
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(paused.statusCode()).isEqualTo(204);
    assertThat(streams.get(projectId, created.id(), owner).status()).isEqualTo(StreamStatus.PAUSED);
  }

  @Test
  void recordsWhatItSends() throws Exception {
    StreamSummaryResponse created = stream("/rec", StreamChannel.SSE, 3000);
    StreamRecordingResponse recording = streams.startRecording(projectId, created.id(), owner);
    Thread.sleep(700);
    StreamRecordingResponse stopped =
        streams.stopRecording(projectId, created.id(), UUID.fromString(recording.id()), owner);
    assertThat(stopped.events()).isPositive();
    String content = "";
    for (int i = 0; i < 50 && content.isEmpty(); i++) {
      Thread.sleep(100);
      content =
          streams.recordedEvents(projectId, created.id(), UUID.fromString(recording.id()), owner);
    }
    JsonNode line = mapper.readTree(content.lines().findFirst().orElseThrow());
    assertThat(line.get("at").asString()).isNotBlank();
    assertThat(line.get("event").isObject()).isTrue();
  }

  @Test
  void aConsoleGetsTheEventsAndTheCounts() throws Exception {
    StreamSummaryResponse created = stream("/watched", StreamChannel.SSE, 6000);
    MonitorSession session = streams.watch(projectId, created.id(), owner);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Thread writer =
        Thread.ofVirtual()
            .start(() -> {
              try {
                session.run(out);
              } catch (Exception e) {
                // Closed.
              }
            });
    Thread.sleep(1600);
    streams.unwatch(created.id(), session);
    writer.join(2000);
    String text = out.toString(StandardCharsets.UTF_8);
    assertThat(text).contains("event: snapshot", "event: events", "event: metrics");
    String metrics =
        text.lines().dropWhile(l -> !l.equals("event: metrics")).skip(1).findFirst().orElseThrow();
    JsonNode counts = mapper.readTree(metrics.substring("data: ".length()));
    assertThat(counts.get("perSecond").asLong()).isPositive();
  }

  /** A thousand events a second to a hundred clients: each gets them all, none fall behind. */
  @Test
  void keepsUpWithAThousandEventsASecondToAHundredClients() throws Exception {
    stream("/load", StreamChannel.SSE, 60_000);
    int clients = 100;
    List<AtomicLong> counts = new ArrayList<>();
    List<InputStream> streamsOpen = new ArrayList<>();
    List<Thread> readers = new ArrayList<>();
    for (int i = 0; i < clients; i++) {
      AtomicLong count = new AtomicLong();
      counts.add(count);
      InputStream in = open("/load", null);
      streamsOpen.add(in);
      readers.add(
          Thread.ofVirtual()
              .start(() -> {
                try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                  String line;
                  while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data: ")) {
                      count.incrementAndGet();
                    }
                  }
                } catch (Exception e) {
                  // Closed by the test.
                }
              }));
    }
    Thread.sleep(1000);
    long[] start = counts.stream().mapToLong(AtomicLong::get).toArray();
    Thread.sleep(3000);
    long min = Long.MAX_VALUE;
    long total = 0;
    for (int i = 0; i < clients; i++) {
      long got = counts.get(i).get() - start[i];
      min = Math.min(min, got);
      total += got;
    }
    for (InputStream in : streamsOpen) {
      in.close();
    }
    System.out.printf(
        "Load: %d clients, slowest %d events in 3 s, %d in all%n", clients, min, total);
    // 3000 due in 3 s; allow for scheduling on a shared test machine.
    assertThat(min).isGreaterThan(2400);
  }
}
