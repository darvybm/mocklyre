package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.datagen.RecordGenerator.IdsOf;
import com.darvybm.mockupapi.dto.request.StreamPaths;
import com.darvybm.mockupapi.dto.response.StreamClientDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamClientResponse;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.service.ResourceData;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs every stream: one shared scheduler makes their events (no thread per stream), each client
 * writes from a thread of its own, and consoles get a batch of events four times a second and the
 * counts once a second. Streams are loaded from the database at start and again, for a project,
 * whenever its streams change.
 */
@Slf4j
@Component
public class StreamHub {

  /** How often a stream makes the events due: 40 times a second. */
  static final long TICK_MS = 25;

  static final long BATCH_MS = 250;
  static final long SECOND_MS = 1000;

  /** Events a console gets when it opens, so it does not start empty. */
  static final int SNAPSHOT = 50;

  private final StreamStore store;
  private final StreamJson json;
  private final RecordGenerator generator;
  private final ResourceData resourceData;
  private final Clock clock;
  private final ZoneId zone = ZoneId.systemDefault();

  private final ScheduledExecutorService ticker;
  private final ScheduledExecutorService housekeeper;
  private final ExecutorService writer = Executors.newVirtualThreadPerTaskExecutor();

  private final Map<UUID, LiveStream> streams = new ConcurrentHashMap<>();
  private final Map<UUID, ScheduledFuture<?>> ticks = new ConcurrentHashMap<>();

  /** Each project's streams by path, and projects by public id. */
  private final Map<UUID, Routes> projects = new ConcurrentHashMap<>();

  private final Map<String, UUID> publicIds = new ConcurrentHashMap<>();
  private final Map<UUID, Set<MonitorSession>> projectMonitors = new ConcurrentHashMap<>();

  /** What hears each stream's events besides its clients, such as webhooks, by stream and key. */
  private final Map<UUID, Map<UUID, StreamTap>> taps = new ConcurrentHashMap<>();

  private record Routes(String publicId, Map<String, LiveStream> byPath) {}

  public StreamHub(
      StreamStore store,
      StreamJson json,
      RecordGenerator generator,
      ResourceData resourceData,
      Clock clock) {
    this.store = store;
    this.json = json;
    this.generator = generator;
    this.resourceData = resourceData;
    this.clock = clock;
    int threads = Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    this.ticker =
        Executors.newScheduledThreadPool(
            threads, Thread.ofPlatform().name("stream-tick-", 0).daemon().factory());
    this.housekeeper =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("stream-house").daemon().factory());
  }

  // ------------------------------------------------------------------ lifecycle

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    store.endInterruptedRecordings();
    for (UUID projectId : store.projectsWithStreams()) {
      reload(projectId);
    }
    housekeeper.scheduleAtFixedRate(
        () -> safely(this::second), SECOND_MS, SECOND_MS, TimeUnit.MILLISECONDS);
    housekeeper.scheduleAtFixedRate(
        () -> safely(this::batches), BATCH_MS, BATCH_MS, TimeUnit.MILLISECONDS);
  }

  @PreDestroy
  public void shutdown() {
    housekeeper.shutdownNow();
    ticker.shutdownNow();
    Instant now = now();
    for (LiveStream stream : streams.values()) {
      if (stream.plan().definition().rhythm().stop() != null) {
        store.progress(stream.id, null, stream.run(now), stream.playback());
      }
      stream.stop("The server is shutting down");
    }
    projectMonitors.values().forEach(sessions -> sessions.forEach(MonitorSession::close));
    writer.shutdown();
    try {
      writer.awaitTermination(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @TransactionalEventListener(fallbackExecution = true)
  public void onStreamsChanged(StreamsChangedEvent event) {
    reload(event.projectId());
  }

  /**
   * A record changed: streams of the changes send it, and streams that read the resource take its
   * records anew.
   */
  @TransactionalEventListener(fallbackExecution = true)
  public void onRecordChanged(RecordChangedEvent event) {
    Routes routes = projects.get(event.projectId());
    if (routes == null) {
      return;
    }
    boolean reads = false;
    for (LiveStream stream : routes.byPath().values()) {
      Plan plan = stream.plan();
      // Only changes to the records it reads: the real ones, or the active scenario's.
      if (plan.resource() == null
          || !plan.resource().id().equals(event.resourceId())
          || !plan.resource().dataset().equals(event.dataset())) {
        continue;
      }
      if (event.op() != null && event.record() != null) {
        stream.recordChanged(event.resourceId(), event.op(), event.record());
      }
      reads |=
          plan.definition().resourceMode()
              != com.darvybm.mockupapi.model.enums.StreamResourceMode.CHANGES;
    }
    if (reads) {
      reload(event.projectId());
    }
  }

  /** Takes a project's streams as they are now in the database. */
  public synchronized void reload(UUID projectId) {
    Optional<StreamStore.ProjectPlans> loaded;
    try {
      loaded = store.project(projectId);
    } catch (RuntimeException e) {
      log.warn("Could not load the streams of project {}", projectId, e);
      return;
    }
    Routes before = projects.get(projectId);
    Instant now = now();
    Set<UUID> kept = new HashSet<>();
    Map<String, LiveStream> byPath = new HashMap<>();
    if (loaded.isPresent()) {
      for (Plan plan : loaded.get().plans()) {
        LiveStream stream = streams.get(plan.id());
        if (stream == null) {
          stream = new LiveStream(plan, this, now);
          streams.put(plan.id(), stream);
          LiveStream started = stream;
          ticks.put(
              plan.id(),
              ticker.scheduleWithFixedDelay(
                  () -> safely(() -> started.tick(now())), 0, TICK_MS, TimeUnit.MILLISECONDS));
        } else {
          stream.apply(plan, now);
        }
        kept.add(plan.id());
        byPath.put(plan.path(), stream);
      }
    }
    if (before != null) {
      for (LiveStream stream : before.byPath().values()) {
        if (!kept.contains(stream.id)) {
          remove(stream, loaded.isPresent() ? "The stream was deleted" : "The project was deleted");
        }
      }
      publicIds.remove(before.publicId(), projectId);
    }
    if (loaded.isEmpty() || byPath.isEmpty()) {
      projects.remove(projectId);
      if (loaded.isEmpty()) {
        Set<MonitorSession> sessions = projectMonitors.remove(projectId);
        if (sessions != null) {
          sessions.forEach(MonitorSession::close);
        }
      }
    } else {
      projects.put(projectId, new Routes(loaded.get().publicId(), Map.copyOf(byPath)));
      publicIds.put(loaded.get().publicId(), projectId);
    }
    Set<String> replays = new HashSet<>();
    streams
        .values()
        .forEach(stream -> {
          if (stream.plan().definition().replay() != null) {
            replays.add(stream.plan().definition().replay().id());
          }
        });
    store.keepReplays(replays);
  }

  private void remove(LiveStream stream, String reason) {
    streams.remove(stream.id);
    ScheduledFuture<?> tick = ticks.remove(stream.id);
    if (tick != null) {
      tick.cancel(false);
    }
    stream.stop(reason);
  }

  // ------------------------------------------------------------------ taps

  /** Lets a tap hear a stream's events, under a key to take it away with. */
  public void tap(UUID streamId, UUID key, StreamTap tap) {
    taps.computeIfAbsent(streamId, id -> new ConcurrentHashMap<>()).put(key, tap);
  }

  public void untap(UUID streamId, UUID key) {
    taps.computeIfPresent(
        streamId,
        (id, own) -> {
          own.remove(key);
          return own.isEmpty() ? null : own;
        });
  }

  boolean tapped(UUID streamId) {
    return taps.containsKey(streamId);
  }

  /** Hands an event to the stream's taps; one that fails does not keep it from the others. */
  void toTaps(UUID streamId, Frame frame) {
    Map<UUID, StreamTap> own = taps.get(streamId);
    if (own == null) {
      return;
    }
    for (StreamTap tap : own.values()) {
      try {
        tap.delivered(frame.event(), frame.type(), frame.text(), frame.chaos());
      } catch (RuntimeException e) {
        log.warn("A tap of stream {} failed", streamId, e);
      }
    }
  }

  // ------------------------------------------------------------------ finding streams

  /** A stream and whether the call is to its control endpoints, with what follows them. */
  public record Match(LiveStream stream, @Nullable String control) {}

  /** The stream at a path of a mock API, or under it at its control endpoints. */
  public Optional<Match> match(String publicId, String requested) {
    // A trailing slash reaches the same stream, as it reaches the same endpoint or resource.
    String path =
        requested.length() > 1 && requested.endsWith("/")
            ? requested.substring(0, requested.length() - 1)
            : requested;
    UUID projectId = publicIds.get(publicId);
    Routes routes = projectId == null ? null : projects.get(projectId);
    if (routes == null) {
      return Optional.empty();
    }
    LiveStream exact = routes.byPath().get(path);
    if (exact != null) {
      return Optional.of(new Match(exact, null));
    }
    int at = path.indexOf(StreamPaths.CONTROL);
    if (at > 0) {
      LiveStream stream = routes.byPath().get(path.substring(0, at));
      String rest = path.substring(at + StreamPaths.CONTROL.length());
      if (stream != null && (rest.isEmpty() || rest.startsWith("/"))) {
        return Optional.of(new Match(stream, rest));
      }
    }
    return Optional.empty();
  }

  public Optional<LiveStream> stream(UUID id) {
    return Optional.ofNullable(streams.get(id));
  }

  // ------------------------------------------------------------------ for the console API

  /** What a running stream has now, to answer with in place of what was saved. */
  public record Live(
      int clients,
      long eventsToday,
      List<Double> recent,
      @Nullable StreamRun run,
      @Nullable StreamPlayback playback) {}

  public Optional<Live> live(UUID id) {
    LiveStream stream = streams.get(id);
    if (stream == null) {
      return Optional.empty();
    }
    Instant now = now();
    return Optional.of(
        new Live(
            stream.clients.size(),
            stream.eventsToday(now),
            stream.chart(),
            stream.run(now),
            stream.playback()));
  }

  public List<StreamClientResponse> clients(UUID id) {
    LiveStream stream = streams.get(id);
    return stream == null
        ? List.of()
        : stream.clients.values().stream()
            .sorted(java.util.Comparator.comparing((StreamClient client) -> client.connectedAt))
            .map(StreamClient::summary)
            .toList();
  }

  public Optional<StreamClientDetailResponse> client(UUID id, String clientId) {
    LiveStream stream = streams.get(id);
    StreamClient client = stream == null ? null : stream.clients.get(clientId);
    return client == null ? Optional.empty() : Optional.of(client.detail());
  }

  /** Closes a client's connection; false when it is not connected. */
  public boolean disconnect(UUID id, String clientId) {
    LiveStream stream = streams.get(id);
    StreamClient client = stream == null ? null : stream.clients.get(clientId);
    if (client == null) {
      return false;
    }
    stream.drop(client, StreamClient.NORMAL, "Disconnected from the console", null);
    return true;
  }

  /** Sends an event now; returns the clients it went to. */
  public int send(UUID id, Map<String, Object> event) {
    LiveStream stream = streams.get(id);
    return stream == null ? 0 : stream.send(event);
  }

  public boolean hasSource(UUID id, String sourceId) {
    LiveStream stream = streams.get(id);
    return stream != null && stream.hasSource(sourceId);
  }

  /** Puts a source in a state now; false when the stream has no such source or state. */
  public boolean force(UUID id, String sourceId, String state) {
    LiveStream stream = streams.get(id);
    return stream != null && stream.force(sourceId, state);
  }

  public void restart(UUID id) {
    LiveStream stream = streams.get(id);
    if (stream != null) {
      stream.restart(now());
    }
  }

  /** Starts a recording; false when the stream is recording already or not running here. */
  public boolean startRecording(UUID id, UUID recordingId) {
    LiveStream stream = streams.get(id);
    return stream != null && stream.startRecording(recordingId, now());
  }

  /** Ends a recording in progress; false when it is not the one in progress. */
  public boolean stopRecording(UUID id, UUID recordingId) {
    LiveStream stream = streams.get(id);
    return stream != null && stream.stopRecording(recordingId);
  }

  /** Events of the recording in progress, or -1 when it is not in progress. */
  public int recorded(UUID id, UUID recordingId) {
    LiveStream stream = streams.get(id);
    return stream == null ? -1 : stream.recorded(recordingId);
  }

  // ------------------------------------------------------------------ consoles

  /** A console watching one stream: it starts with the last events and the chart. */
  public MonitorSession monitor(UUID streamId) {
    MonitorSession session = new MonitorSession();
    LiveStream stream = streams.get(streamId);
    if (stream == null) {
      session.close();
      return session;
    }
    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put("events", stream.lastFrames(SNAPSHOT).stream().map(StreamHub::frameJson).toList());
    snapshot.put("recent", stream.chart());
    snapshot.put("clients", stream.clients.size());
    snapshot.put("eventsToday", stream.eventsToday(now()));
    snapshot.put("status", stream.plan().status());
    session.send("snapshot", json(snapshot));
    stream.monitors.add(session);
    return session;
  }

  public void unmonitor(UUID streamId, MonitorSession session) {
    session.close();
    LiveStream stream = streams.get(streamId);
    if (stream != null) {
      stream.monitors.remove(session);
    }
  }

  /** A console watching every stream of a project: their counts each second. */
  public MonitorSession monitorProject(UUID projectId) {
    MonitorSession session = new MonitorSession();
    projectMonitors.computeIfAbsent(projectId, id -> ConcurrentHashMap.newKeySet()).add(session);
    return session;
  }

  public void unmonitorProject(UUID projectId, MonitorSession session) {
    session.close();
    projectMonitors.computeIfPresent(
        projectId,
        (id, sessions) -> {
          sessions.remove(session);
          return sessions.isEmpty() ? null : sessions;
        });
  }

  /** Each second: counts, the chart's point, chaos on connections, recordings that time out. */
  private void second() {
    Instant now = now();
    Map<UUID, Map<String, Object>> byProject = new HashMap<>();
    for (LiveStream stream : streams.values()) {
      LiveStream.Metrics metrics = stream.second(now);
      stream.connectionChaos(now);
      stream.recordingTimeout(now);
      if (!stream.monitors.isEmpty()) {
        String message = json(metrics);
        stream.monitors.forEach(session -> session.send("metrics", message));
      }
      UUID projectId = stream.plan().projectId();
      if (projectMonitors.containsKey(projectId)) {
        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("status", metrics.status());
        brief.put("clients", metrics.clients());
        brief.put("perSecond", metrics.perSecond());
        brief.put("eventsPerMinute", metrics.eventsPerMinute());
        brief.put("eventsToday", metrics.eventsToday());
        brief.put("point", metrics.point());
        byProject
            .computeIfAbsent(projectId, id -> new LinkedHashMap<>())
            .put(stream.id.toString(), brief);
      }
    }
    projectMonitors.forEach((projectId, sessions) -> {
      Map<String, Object> message = new LinkedHashMap<>();
      message.put("at", now);
      message.put("streams", byProject.getOrDefault(projectId, Map.of()));
      String text = json(message);
      sessions.forEach(session -> session.send("metrics", text));
    });
  }

  /** Four times a second: the events each watched stream sent, at most a batch. */
  private void batches() {
    long[] skipped = new long[1];
    for (LiveStream stream : streams.values()) {
      if (stream.monitors.isEmpty()) {
        continue;
      }
      List<Frame> frames = stream.takeBatch(skipped);
      if (frames == null) {
        continue;
      }
      Map<String, Object> message = new LinkedHashMap<>();
      message.put("events", frames.stream().map(StreamHub::frameJson).toList());
      message.put("skipped", skipped[0]);
      String text = json(message);
      stream.monitors.forEach(session -> session.send("events", text));
    }
  }

  private static Map<String, Object> frameJson(Frame frame) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("seq", frame.seq());
    out.put("at", frame.at());
    out.put("source", frame.source());
    out.put("type", frame.type());
    out.put("data", frame.text());
    out.put("parts", frame.parts() == null ? null : List.of(frame.parts()));
    out.put("chaos", frame.chaos());
    out.put("detail", frame.detail());
    out.put("manual", frame.manual());
    return out;
  }

  /** Tells the consoles watching a stream what happened to a connection. */
  void noted(
      LiveStream stream,
      String kind,
      @Nullable StreamClient client,
      @Nullable StreamChaosKind chaos) {
    if (stream.monitors.isEmpty()) {
      return;
    }
    Map<String, Object> note = new LinkedHashMap<>();
    note.put("at", now());
    note.put("kind", kind);
    if (client == null) {
      note.put("client", null);
    } else {
      Map<String, Object> who = new LinkedHashMap<>();
      who.put("id", client.id);
      who.put("address", client.address);
      who.put("agent", client.agent);
      note.put("client", who);
    }
    note.put("chaos", chaos);
    String text = json(note);
    stream.monitors.forEach(session -> session.send("note", text));
  }

  // ------------------------------------------------------------------ for the streams

  Instant now() {
    return clock.instant();
  }

  ZoneId zone() {
    return zone;
  }

  LocalDate today(Instant now) {
    return LocalDate.ofInstant(now, zone);
  }

  RecordGenerator generator() {
    return generator;
  }

  /** The ids of a project's resources in a dataset, for fields that point to one. */
  IdsOf idsOf(UUID projectId, UUID dataset) {
    IdsOf ids = resourceData.idsOf(projectId, dataset);
    return path -> {
      try {
        return ids.apply(path);
      } catch (RuntimeException e) {
        return List.of();
      }
    };
  }

  String json(Object value) {
    return json.write(value);
  }

  @Nullable Map<String, Object> jsonObject(String text) {
    return json.object(text);
  }

  tools.jackson.databind.json.JsonMapper mapper() {
    return json.mapper();
  }

  String clientId() {
    return "c-" + Long.toHexString(ThreadLocalRandom.current().nextLong() & 0xffffffffL);
  }

  void saveProgress(
      UUID streamId,
      StreamStatus status,
      @Nullable StreamRun run,
      @Nullable StreamPlayback playback) {
    writer.execute(() -> safely(() -> store.progress(streamId, status, run, playback)));
  }

  void saveRecording(
      LiveStream.Recording recording, Instant endedAt, StreamRecordingStopper stopper) {
    writer.execute(() ->
        safely(() ->
            store.finishRecording(
                recording.id, endedAt, recording.events(), stopper, recording.content())));
  }

  /** Streams running now, for the tests and the logs. */
  List<LiveStream> running() {
    return new ArrayList<>(streams.values());
  }

  private static void safely(Runnable task) {
    try {
      task.run();
    } catch (RuntimeException e) {
      log.error("A stream task failed", e);
    }
  }
}
