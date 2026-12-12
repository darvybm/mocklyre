package com.darvybm.mockupapi.connector;

import com.darvybm.mockupapi.config.ConnectorProperties;
import com.darvybm.mockupapi.model.entity.Connection;
import com.darvybm.mockupapi.model.entity.Destination;
import com.darvybm.mockupapi.model.enums.ConnectionStatus;
import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.darvybm.mockupapi.model.enums.DestinationStatus;
import com.darvybm.mockupapi.model.enums.RecordChange;
import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.repository.ConnectionRepository;
import com.darvybm.mockupapi.repository.DestinationRepository;
import com.darvybm.mockupapi.scenario.ScenarioLookup;
import com.darvybm.mockupapi.stream.RecordChangedEvent;
import com.darvybm.mockupapi.stream.StreamHub;
import com.darvybm.mockupapi.stream.StreamTap;
import com.darvybm.mockupapi.webhook.WebhookTap;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The destinations that run: each one gathers what its owner sends (a stream's events, a resource's
 * record changes, a webhook's deliveries), and sends it in groups through its own open way to the
 * service, trying each group a few times before it shows the error and moves on.
 */
@Slf4j
@Component
public class DestinationRuntime implements WebhookTap {

  /** Events a destination may hold while the service is slow; older ones are let go. */
  static final int MAX_BUFFER = 10_000;

  /** Most events one send takes from a destination that sends one by one. */
  static final int MAX_UNBATCHED = 500;

  static final int HISTORY_MINUTES = 30;

  /** How long a failing destination waits before it tries the service again. */
  static final long FAILING_PAUSE_MS = 5_000;

  /** Since its last event, how long a destination still counts as sending. */
  static final long SENDING_FOR_MS = 60_000;

  private static final long TICK_MS = 100;
  private static final long SAVE_EVERY_MS = 30_000;
  private static final TypeReference<LinkedHashMap<String, Object>> OBJECT =
      new TypeReference<>() {};

  private final DestinationRepository destinations;
  private final ConnectionRepository connections;
  private final ConnectionCodec codec;
  private final Payloads payloads;
  private final StreamHub hub;
  private final ScenarioLookup scenarios;
  private final ConnectorProperties properties;
  private final JsonMapper mapper;
  private final TransactionTemplate transactions;
  private final Map<ConnectorKind.Driver, ConnectorDriver> drivers =
      new EnumMap<>(ConnectorKind.Driver.class);

  private final Map<UUID, Live> live = new ConcurrentHashMap<>();
  private final Map<UUID, Set<UUID>> byProject = new ConcurrentHashMap<>();

  private final ScheduledExecutorService ticker =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().name("destinations").daemon().factory());
  private final ExecutorService senders = Executors.newVirtualThreadPerTaskExecutor();

  public DestinationRuntime(
      DestinationRepository destinations,
      ConnectionRepository connections,
      ConnectionCodec codec,
      Payloads payloads,
      StreamHub hub,
      ScenarioLookup scenarios,
      ConnectorProperties properties,
      JsonMapper mapper,
      PlatformTransactionManager transactionManager,
      List<ConnectorDriver> drivers) {
    this.destinations = destinations;
    this.connections = connections;
    this.codec = codec;
    this.payloads = payloads;
    this.hub = hub;
    this.scenarios = scenarios;
    this.properties = properties;
    this.mapper = mapper;
    this.transactions = new TransactionTemplate(transactionManager);
    drivers.forEach(driver -> this.drivers.put(driver.driver(), driver));
  }

  // ------------------------------------------------------------------ what runs

  /** A destination as it was saved, with its connection ready to use. */
  record Setup(
      UUID id,
      UUID projectId,
      @Nullable UUID streamId,
      @Nullable UUID resourceId,
      @Nullable UUID webhookId,
      UUID connectionId,
      long connectionVersion,
      ConnectorKind kind,
      boolean enabled,
      String target,
      DestinationFormat format,
      @Nullable String partitionKey,
      int batchSize,
      int batchIntervalMs,
      DestinationCompression compression,
      boolean applyChaos,
      Set<RecordChange> operations,
      @Nullable ConnectionConfig config,
      @Nullable String configError,
      @Nullable String testError,
      @Nullable Instant testedAt) {}

  /** A destination as it runs: what it holds, what it has sent and how it went. */
  final class Live {

    volatile Setup setup;
    final ArrayDeque<Outgoing.Item> buffer = new ArrayDeque<>();
    final AtomicBoolean busy = new AtomicBoolean();
    final AtomicLong sent;
    volatile long saved;
    final long[] perMinute = new long[HISTORY_MINUTES + 1];
    final long[] minuteOf = new long[HISTORY_MINUTES + 1];
    volatile @Nullable String lastError;
    volatile boolean failing;
    volatile long failedAt;
    volatile long lastEventAt;
    volatile long lastSuccessAt;
    volatile long lastFlushAt = System.currentTimeMillis();
    volatile long dropped;
    ConnectorDriver.@Nullable Sink sink;
    @Nullable StreamTap tap;

    Live(Setup setup, long sentCount) {
      this.setup = setup;
      this.sent = new AtomicLong(sentCount);
      this.saved = sentCount;
    }

    void offer(Outgoing.Item item) {
      if (!setup.enabled()) {
        return;
      }
      synchronized (buffer) {
        if (buffer.size() >= MAX_BUFFER) {
          buffer.pollFirst();
          dropped++;
        }
        buffer.addLast(item);
      }
      lastEventAt = System.currentTimeMillis();
    }

    int held() {
      synchronized (buffer) {
        return buffer.size();
      }
    }

    synchronized void counted(int events, long now) {
      sent.addAndGet(events);
      long minute = now / 60_000;
      int slot = (int) (minute % perMinute.length);
      if (minuteOf[slot] != minute) {
        minuteOf[slot] = minute;
        perMinute[slot] = 0;
      }
      perMinute[slot] += events;
    }

    /** Events sent in each of the last 30 minutes, oldest first; the last one is this minute. */
    synchronized List<Integer> history(long now) {
      long minute = now / 60_000;
      List<Integer> out = new ArrayList<>(HISTORY_MINUTES);
      for (long at = minute - HISTORY_MINUTES + 1; at <= minute; at++) {
        int slot = (int) (at % perMinute.length);
        out.add(minuteOf[slot] == at ? (int) Math.min(Integer.MAX_VALUE, perMinute[slot]) : 0);
      }
      return out;
    }

    DestinationStatus status(long now) {
      Setup own = setup;
      if (!own.enabled()) {
        return DestinationStatus.PAUSED;
      }
      if (error() != null) {
        return DestinationStatus.ERROR;
      }
      return now - lastEventAt < SENDING_FOR_MS || held() > 0
          ? DestinationStatus.SENDING
          : DestinationStatus.IDLE;
    }

    /**
     * Why it fails: the last send's error, its connection's secrets that cannot be read, or its
     * connection's last test, until a send works after it.
     */
    @Nullable String error() {
      Setup own = setup;
      if (own.configError() != null) {
        return own.configError();
      }
      if (failing) {
        return lastError;
      }
      if (own.testError() != null
          && own.testedAt() != null
          && lastSuccessAt < own.testedAt().toEpochMilli()) {
        return own.testError();
      }
      return null;
    }
  }

  /** What a destination shows besides its settings. */
  public record Stats(
      DestinationStatus status,
      long sentCount,
      List<Integer> sentPerMinute,
      @Nullable String lastError) {}

  // ------------------------------------------------------------------ lifecycle

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    for (UUID projectId : destinations.findProjectIds()) {
      reload(projectId);
    }
    ticker.scheduleWithFixedDelay(
        () -> safely(this::tick), TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    ticker.scheduleWithFixedDelay(
        () -> safely(this::saveCounts), SAVE_EVERY_MS, SAVE_EVERY_MS, TimeUnit.MILLISECONDS);
  }

  @PreDestroy
  public void shutdown() {
    ticker.shutdownNow();
    safely(this::saveCounts);
    for (Live running : live.values()) {
      closeSink(running);
    }
    senders.shutdown();
    try {
      senders.awaitTermination(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @TransactionalEventListener(fallbackExecution = true)
  public void onDestinationsChanged(DestinationsChangedEvent event) {
    reload(event.projectId());
  }

  /** Takes a project's destinations and connections as they are now in the database. */
  public synchronized void reload(UUID projectId) {
    List<Destination> saved;
    Map<UUID, Connection> byId = new LinkedHashMap<>();
    try {
      saved = destinations.findAllByProjectIdOrderByCreatedAtAsc(projectId);
      connections
          .findAllByProjectIdOrderByCreatedAtAsc(projectId)
          .forEach(connection -> byId.put(connection.getId(), connection));
    } catch (RuntimeException e) {
      log.warn("Could not load the destinations of project {}", projectId, e);
      return;
    }
    Set<UUID> kept = new HashSet<>();
    for (Destination destination : saved) {
      Connection connection = byId.get(destination.getConnectionId());
      if (connection == null) {
        continue;
      }
      Setup setup = setup(destination, connection);
      Live running = live.get(destination.getId());
      if (running == null) {
        running = new Live(setup, destination.getSentCount());
        live.put(destination.getId(), running);
      } else {
        Setup before = running.setup;
        running.setup = setup;
        if (before.connectionVersion() != setup.connectionVersion()
            || before.kind() != setup.kind()) {
          // The connection changed: the next send opens it anew and tries again at once.
          running.failing = false;
          running.lastError = null;
          closeSink(running);
        }
        if (!setup.enabled()) {
          synchronized (running.buffer) {
            running.buffer.clear();
          }
        }
      }
      hookStream(running);
      kept.add(destination.getId());
    }
    Set<UUID> before = byProject.getOrDefault(projectId, Set.of());
    for (UUID id : before) {
      if (!kept.contains(id)) {
        Live gone = live.remove(id);
        if (gone != null) {
          unhookStream(gone);
          closeSink(gone);
        }
      }
    }
    if (kept.isEmpty()) {
      byProject.remove(projectId);
    } else {
      byProject.put(projectId, Set.copyOf(kept));
    }
  }

  private Setup setup(Destination destination, Connection connection) {
    ConnectorKind kind = ConnectorKind.of(connection.getKind()).orElse(ConnectorKind.HTTP);
    ConnectionConfig config = null;
    String configError = null;
    try {
      config = codec.config(connection);
    } catch (RuntimeException e) {
      configError = ConnectorException.describe(e);
    }
    Set<RecordChange> operations = EnumSet.noneOf(RecordChange.class);
    if (destination.getOperations() != null) {
      Arrays.stream(destination.getOperations().split(","))
          .filter(name -> !name.isBlank())
          .forEach(name -> operations.add(RecordChange.valueOf(name)));
    }
    return new Setup(
        destination.getId(),
        destination.getProjectId(),
        destination.getStreamId(),
        destination.getResourceId(),
        destination.getWebhookId(),
        connection.getId(),
        connection.getVersion(),
        kind,
        destination.isEnabled(),
        destination.getTarget(),
        destination.getFormat(),
        destination.getPartitionKey(),
        destination.getBatchSize(),
        destination.getBatchIntervalMs(),
        destination.getCompression(),
        destination.isApplyChaos(),
        operations,
        config,
        configError,
        connection.getStatus() == ConnectionStatus.ERROR ? connection.getLastError() : null,
        connection.getLastTestedAt());
  }

  // ------------------------------------------------------------------ sources

  /** A stream's destination that is on makes the stream run, even with nobody connected. */
  private void hookStream(Live running) {
    Setup setup = running.setup;
    if (setup.streamId() == null) {
      return;
    }
    if (!setup.enabled()) {
      unhookStream(running);
      return;
    }
    if (running.tap == null) {
      running.tap = streamTap(running);
      hub.tap(setup.streamId(), setup.id(), running.tap);
    }
  }

  private void unhookStream(Live running) {
    if (running.tap != null && running.setup.streamId() != null) {
      hub.untap(running.setup.streamId(), running.setup.id());
      running.tap = null;
    }
  }

  private StreamTap streamTap(Live running) {
    return new StreamTap() {
      @Override
      public void sent(Map<String, Object> event, @Nullable String type) {
        running.offer(new Outgoing.Item(event, payloads.json(event), type));
      }

      @Override
      public void delivered(
          Map<String, Object> event,
          @Nullable String type,
          String text,
          @Nullable StreamChaosKind chaos) {
        if (running.setup.applyChaos()) {
          // As it went out: broken or altered, and once more for each repeat.
          running.offer(new Outgoing.Item(chaos == null ? event : parsed(text, event), text, type));
        } else if (chaos != StreamChaosKind.DUPLICATES) {
          running.offer(
              new Outgoing.Item(event, chaos == null ? text : payloads.json(event), type));
        }
      }
    };
  }

  /**
   * A record changed: the destinations of its resource that announce the change get it, as the
   * streams of a resource's changes send it. Only the records the project serves now count: the
   * real ones, or the active scenario's.
   */
  @TransactionalEventListener(fallbackExecution = true)
  public void onRecordChanged(RecordChangedEvent event) {
    if (event.op() == null || event.record() == null) {
      return;
    }
    Set<UUID> ids = byProject.get(event.projectId());
    if (ids == null) {
      return;
    }
    RecordChange change;
    try {
      change = RecordChange.valueOf(event.op().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return;
    }
    List<Live> listening = new ArrayList<>();
    for (UUID id : ids) {
      Live running = live.get(id);
      if (running != null
          && event.resourceId().equals(running.setup.resourceId())
          && running.setup.enabled()
          && running.setup.operations().contains(change)) {
        listening.add(running);
      }
    }
    if (listening.isEmpty() || !event.dataset().equals(scenarios.liveDataset(event.projectId()))) {
      return;
    }
    Map<String, Object> sent = new LinkedHashMap<>();
    sent.put("op", event.op().toLowerCase(Locale.ROOT));
    sent.putAll(event.record());
    String json = payloads.json(sent);
    for (Live running : listening) {
      running.offer(new Outgoing.Item(sent, json, event.op().toLowerCase(Locale.ROOT)));
    }
  }

  @Override
  public void fired(UUID webhookId, String type, String body) {
    fromWebhook(webhookId, type, body, false);
  }

  @Override
  public void attempted(UUID webhookId, String type, String body) {
    fromWebhook(webhookId, type, body, true);
  }

  /** A webhook's event: as rendered for the clean ones, as each delivery went for the rest. */
  private void fromWebhook(UUID webhookId, String type, String body, boolean chaotic) {
    Map<String, Object> event = null;
    for (Live running : live.values()) {
      Setup setup = running.setup;
      if (!webhookId.equals(setup.webhookId())
          || !setup.enabled()
          || setup.applyChaos() != chaotic) {
        continue;
      }
      if (event == null) {
        event = parsed(body, Map.of("body", body));
      }
      running.offer(new Outgoing.Item(event, body, type));
    }
  }

  private Map<String, Object> parsed(String text, Map<String, Object> fallback) {
    try {
      Object value = mapper.readValue(text, OBJECT);
      return value instanceof Map<?, ?> ? mapper.convertValue(value, OBJECT) : fallback;
    } catch (JacksonException | IllegalArgumentException e) {
      return fallback;
    }
  }

  // ------------------------------------------------------------------ sending

  private void tick() {
    long now = System.currentTimeMillis();
    for (Live running : live.values()) {
      Setup setup = running.setup;
      int held = running.held();
      if (held == 0 || !setup.enabled() || running.busy.get()) {
        continue;
      }
      if (running.failing && now - running.failedAt < FAILING_PAUSE_MS) {
        continue;
      }
      boolean due =
          !setup.kind().batched()
              || held >= setup.batchSize()
              || now - running.lastFlushAt >= setup.batchIntervalMs();
      if (due && running.busy.compareAndSet(false, true)) {
        senders.execute(() -> {
          try {
            flush(running);
          } catch (RuntimeException e) {
            log.warn("Destination {} could not send", setup.id(), e);
          } finally {
            running.lastFlushAt = System.currentTimeMillis();
            running.busy.set(false);
          }
        });
      }
    }
  }

  /** Sends what the destination holds, a group at a time, while it is due. */
  private void flush(Live running) {
    Setup setup = running.setup;
    int size = setup.kind().batched() ? setup.batchSize() : MAX_UNBATCHED;
    while (true) {
      List<Outgoing.Item> items = new ArrayList<>(Math.min(size, 1_000));
      synchronized (running.buffer) {
        while (items.size() < size && !running.buffer.isEmpty()) {
          items.add(running.buffer.pollFirst());
        }
      }
      if (items.isEmpty()) {
        return;
      }
      if (!send(running, setup, items)) {
        return;
      }
      // A batched destination sends the next group now only if it is already full.
      if (setup.kind().batched() && running.held() < setup.batchSize()) {
        return;
      }
    }
  }

  /** Sends one group, trying again a few times; false when every attempt failed. */
  private boolean send(Live running, Setup setup, List<Outgoing.Item> items) {
    if (setup.config() == null) {
      failed(running, setup.configError());
      return false;
    }
    ConnectorDriver driver = drivers.get(setup.kind().driver());
    Outgoing outgoing =
        new Outgoing(
            setup.target(), items, setup.format(), setup.partitionKey(), setup.compression());
    Duration timeout = Duration.ofMillis(properties.timeoutMs());
    Exception last = null;
    for (int attempt = 1; attempt <= properties.attempts(); attempt++) {
      try {
        if (running.sink == null) {
          running.sink = driver.open(setup.config(), timeout);
        }
        running.sink.send(outgoing);
        long now = System.currentTimeMillis();
        running.counted(items.size(), now);
        running.lastSuccessAt = now;
        running.failing = false;
        running.lastError = null;
        return true;
      } catch (Exception e) {
        last = e;
        closeSink(running);
        if (attempt < properties.attempts()) {
          try {
            Thread.sleep(500L << (attempt - 1));
          } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            break;
          }
        }
      }
    }
    log.debug("Destination {} could not send {} events", setup.id(), items.size(), last);
    failed(running, last == null ? "Could not send" : ConnectorException.describe(last));
    return false;
  }

  private static void failed(Live running, @Nullable String why) {
    running.lastError = why;
    running.failing = true;
    running.failedAt = System.currentTimeMillis();
  }

  private void closeSink(Live running) {
    ConnectorDriver.Sink sink = running.sink;
    running.sink = null;
    if (sink != null) {
      try {
        sink.close();
      } catch (RuntimeException e) {
        log.debug("A destination's connection did not close cleanly", e);
      }
    }
  }

  // ------------------------------------------------------------------ reading

  /** What a destination shows now; for one that does not run yet, what was saved. */
  public Stats stats(Destination destination) {
    Live running = live.get(destination.getId());
    long now = System.currentTimeMillis();
    if (running == null) {
      return new Stats(
          destination.isEnabled() ? DestinationStatus.IDLE : DestinationStatus.PAUSED,
          destination.getSentCount(),
          new ArrayList<>(java.util.Collections.nCopies(HISTORY_MINUTES, 0)),
          null);
    }
    // What was just saved wins over the runtime, which takes it once the change is committed.
    if (!destination.isEnabled()) {
      return new Stats(DestinationStatus.PAUSED, running.sent.get(), running.history(now), null);
    }
    return new Stats(
        running.status(now), running.sent.get(), running.history(now), running.error());
  }

  /** The count the runtime kept, to save with a destination that is changed. */
  public Optional<Long> sentCount(UUID destinationId) {
    Live running = live.get(destinationId);
    return running == null ? Optional.empty() : Optional.of(running.sent.get());
  }

  private void saveCounts() {
    for (Live running : live.values()) {
      long count = running.sent.get();
      if (count != running.saved) {
        transactions.executeWithoutResult(
            status -> destinations.saveSentCount(running.setup.id(), count));
        running.saved = count;
      }
    }
  }

  private static void safely(Runnable task) {
    try {
      task.run();
    } catch (RuntimeException e) {
      log.warn("Destinations could not run a task", e);
    }
  }
}
