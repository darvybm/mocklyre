package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.config.WebhookProperties;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse.Answer;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse.SentRequest;
import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import com.darvybm.mockupapi.stream.RecordChangedEvent;
import com.darvybm.mockupapi.stream.StreamHub;
import com.darvybm.mockupapi.stream.StreamsChangedEvent;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.ArrayList;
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
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The webhooks that run: what triggers each one, and the deliveries it sends, tries again and
 * keeps. Sends go out on virtual threads, at most {@code inFlight} at once across all webhooks;
 * each webhook takes at most {@code perSecond} events a second and lets the rest go.
 */
@Slf4j
@Component
public class WebhookRuntime {

  /** Events one webhook may have waiting to go out; more are let go. */
  static final int MAX_PENDING = 1_000;

  /** Longest a burst waits for its events before it goes out with those it has. */
  static final long BURST_WAIT_MS = 30_000;

  /** Chance an event opens a burst, when bursts are on. */
  static final double BURST_CHANCE = 0.1;

  static final String USER_AGENT = "MockupAPI-Webhooks/1.0";

  private final WebhookLoader loader;
  private final WebhookStore store;
  private final WebhookRenderer renderer;
  private final WebhookHttp http;
  private final WebhookJson json;
  private final WebhookProperties properties;
  private final StreamHub hub;
  private final List<WebhookTap> taps;

  private final ScheduledExecutorService timer =
      Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("webhooks").factory());
  private final ExecutorService senders = Executors.newVirtualThreadPerTaskExecutor();
  private final Semaphore inFlight;

  private final Map<UUID, Live> live = new ConcurrentHashMap<>();
  private final Map<UUID, Set<UUID>> byProject = new ConcurrentHashMap<>();

  /** Attempts already waiting on the timer to be retried. */
  private final Set<UUID> queued = ConcurrentHashMap.newKeySet();

  public WebhookRuntime(
      WebhookLoader loader,
      WebhookStore store,
      WebhookRenderer renderer,
      WebhookHttp http,
      WebhookJson json,
      WebhookProperties properties,
      StreamHub hub,
      List<WebhookTap> taps) {
    this.loader = loader;
    this.store = store;
    this.renderer = renderer;
    this.http = http;
    this.json = json;
    this.properties = properties;
    this.hub = hub;
    this.taps = List.copyOf(taps);
    this.inFlight = new Semaphore(Math.max(1, properties.inFlight()));
    timer.scheduleWithFixedDelay(this::prune, 1, 10, TimeUnit.MINUTES);
  }

  // ------------------------------------------------------------------ what runs

  /** A webhook as it runs: its setup, what triggers it and what it holds. */
  private final class Live {
    volatile WebhookSetup setup;
    final AtomicInteger pending = new AtomicInteger();
    final AtomicLong dropped = new AtomicLong();
    double tokens;
    long refilledAt = System.nanoTime();
    @Nullable ScheduledFuture<?> schedule;
    @Nullable UUID tappedStream;
    @Nullable List<Delivery> burst;
    @Nullable ScheduledFuture<?> burstTimer;

    Live(WebhookSetup setup) {
      this.setup = setup;
      this.tokens = properties.perSecond();
    }

    /** Whether one more event fits in this second's share. */
    synchronized boolean take() {
      long now = System.nanoTime();
      double rate = Math.max(1, properties.perSecond());
      tokens = Math.min(rate, tokens + (now - refilledAt) / 1e9 * rate);
      refilledAt = now;
      if (tokens < 1) {
        return false;
      }
      tokens -= 1;
      return true;
    }
  }

  /**
   * One attempt to send: what goes and how it is kept.
   *
   * @param retried the attempt this one retries, which ends as failed when this one is kept
   * @param oneShot a copy that chaos duplicated: it is never retried
   */
  private record Delivery(
      String eventId,
      String type,
      String body,
      int attempt,
      boolean manual,
      @Nullable WebhookChaosKind chaos,
      @Nullable UUID retried,
      boolean oneShot) {

    Delivery withChaos(WebhookChaosKind kind) {
      return new Delivery(eventId, type, body, attempt, manual, kind, retried, oneShot);
    }

    Delivery copy() {
      return new Delivery(eventId, type, body, attempt, manual, chaos, null, true);
    }
  }

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    try {
      loader.projectsWithWebhooks().forEach(this::reload);
    } catch (RuntimeException e) {
      log.warn("Webhooks could not start", e);
    }
  }

  @PreDestroy
  void stop() {
    timer.shutdownNow();
    senders.shutdownNow();
  }

  @TransactionalEventListener(fallbackExecution = true)
  public void onWebhooksChanged(WebhooksChangedEvent event) {
    reload(event.projectId());
  }

  /** The project changed or went away; its resources and streams may have too. */
  @TransactionalEventListener(fallbackExecution = true)
  public void onStreamsChanged(StreamsChangedEvent event) {
    if (byProject.containsKey(event.projectId())) {
      reload(event.projectId());
    }
  }

  /** Takes a project's webhooks as they are now in the database. */
  public synchronized void reload(UUID projectId) {
    Optional<List<WebhookSetup>> loaded;
    try {
      loaded = loader.project(projectId);
    } catch (RuntimeException e) {
      log.warn("The webhooks of project {} could not be loaded", projectId, e);
      return;
    }
    Set<UUID> before = byProject.getOrDefault(projectId, Set.of());
    Set<UUID> now = ConcurrentHashMap.newKeySet();
    for (WebhookSetup setup : loaded.orElse(List.of())) {
      now.add(setup.id());
      Live running = live.get(setup.id());
      if (running == null) {
        running = new Live(setup);
        live.put(setup.id(), running);
      } else {
        unhook(running);
        running.setup = setup;
      }
      hook(running);
    }
    for (UUID gone : before) {
      if (!now.contains(gone)) {
        Live removed = live.remove(gone);
        if (removed != null) {
          unhook(removed);
        }
      }
    }
    if (now.isEmpty()) {
      byProject.remove(projectId);
    } else {
      byProject.put(projectId, now);
    }
  }

  /** Starts what triggers an active webhook and queues its retries again. */
  private void hook(Live running) {
    WebhookSetup setup = running.setup;
    if (!setup.active()) {
      return;
    }
    switch (setup.trigger()) {
      case WebhookTrigger.Schedule schedule -> {
        long every = Math.max(WebhookTrigger.EVERY_MIN, schedule.everySeconds());
        running.schedule =
            timer.scheduleAtFixedRate(
                () ->
                    fire(
                        running,
                        WebhookEvent.of(
                            Instant.now(), Map.of("everySeconds", schedule.everySeconds()))),
                every,
                every,
                TimeUnit.SECONDS);
      }
      case WebhookTrigger.Stream stream -> {
        running.tappedStream = stream.streamId();
        hub.tap(
            stream.streamId(),
            setup.id(),
            (event, type) -> {
              String wanted =
                  running.setup.trigger() instanceof WebhookTrigger.Stream own
                      ? own.eventType()
                      : null;
              if (wanted == null || wanted.equals(type)) {
                fire(running, WebhookEvent.of(Instant.now(), event));
              }
            });
      }
      default -> {}
    }
    for (WebhookAttempt waiting : store.retrying(setup.id())) {
      queueRetry(waiting);
    }
  }

  private void unhook(Live running) {
    if (running.schedule != null) {
      running.schedule.cancel(false);
      running.schedule = null;
    }
    if (running.tappedStream != null) {
      hub.untap(running.tappedStream, running.setup.id());
      running.tappedStream = null;
    }
    releaseBurst(running);
  }

  /** A record changed: webhooks of its resource that listen to the change fire. */
  @TransactionalEventListener(fallbackExecution = true)
  public void onRecordChanged(RecordChangedEvent event) {
    if (event.op() == null || event.record() == null) {
      return;
    }
    Set<UUID> ids = byProject.get(event.projectId());
    if (ids == null) {
      return;
    }
    String change = event.op().toUpperCase(Locale.ROOT);
    for (UUID id : ids) {
      Live running = live.get(id);
      if (running == null
          || !running.setup.active()
          || !event.resourceId().equals(running.setup.resourceId())
          || !event.dataset().equals(running.setup.dataset())
          || !(running.setup.trigger() instanceof WebhookTrigger.Resource resource)
          || resource.events().stream().noneMatch(wanted -> wanted.name().equals(change))) {
        continue;
      }
      fire(
          running,
          new WebhookEvent(
              WebhookEvent.newId(), Instant.now(), wire(running, event.record()), change));
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> wire(Live running, Map<String, Object> record) {
    return running.setup.names().out(record) instanceof Map<?, ?> map
        ? (Map<String, Object>) map
        : record;
  }

  // ------------------------------------------------------------------ firing

  /** An event triggered the webhook: it goes out after its wait, as chaos leaves it. */
  private void fire(Live running, WebhookEvent event) {
    WebhookSetup setup = running.setup;
    ScenarioWebhookOverride scenario = setup.scenario();
    if (!setup.active() || (scenario != null && scenario.paused())) {
      return;
    }
    if (!running.take() || running.pending.get() >= MAX_PENDING) {
      running.dropped.incrementAndGet();
      return;
    }
    Delivery delivery;
    WebhookRenderer.Rendered made;
    try {
      made = renderer.render(setup.content(), event, ownType(setup, event));
      delivery = withChaos(setup, event, made, false);
    } catch (RuntimeException e) {
      log.warn("Webhook {} could not render an event", setup.id(), e);
      return;
    }
    for (WebhookTap tap : taps) {
      safely(() -> tap.fired(setup.id(), made.type(), made.body()));
    }
    long wait = between(setup.delivery().delayMinMs(), setup.delivery().delayMaxMs());
    WebhookChaos chaos = setup.chaos();
    if (delivery.chaos() == WebhookChaosKind.DELAY) {
      wait += chaos.delayMs();
    } else if (delivery.chaos() == WebhookChaosKind.OUT_OF_ORDER) {
      wait += between(500, 3_000);
    }
    // The active scenario delays every delivery, and holds back or repeats some.
    boolean twice = false;
    if (scenario != null) {
      wait += scenario.delayMs();
      if (scenarioRoll(scenario.disorderRate())) {
        wait += between(500, 3_000);
      }
      twice = scenarioRoll(scenario.duplicateRate());
    }
    if (chaos.on(WebhookChaosKind.BURST) && hold(running, delivery)) {
      return;
    }
    later(running, delivery, wait);
    if (delivery.chaos() == WebhookChaosKind.DUPLICATES || twice) {
      later(running, delivery.copy(), wait + between(50, 1_000));
    }
  }

  /** Hands something to a tap; one that fails does not stop the webhook. */
  private void safely(Runnable call) {
    try {
      call.run();
    } catch (RuntimeException e) {
      log.warn("A webhook tap failed", e);
    }
  }

  private static boolean scenarioRoll(double percent) {
    return percent > 0 && ThreadLocalRandom.current().nextDouble(100) < percent;
  }

  /** What an event sends, with the chaos rolled for it; by hand, the wait-free kinds only. */
  private Delivery rendered(WebhookSetup setup, WebhookEvent event, boolean manual) {
    return withChaos(
        setup, event, renderer.render(setup.content(), event, ownType(setup, event)), manual);
  }

  private Delivery withChaos(
      WebhookSetup setup, WebhookEvent event, WebhookRenderer.Rendered rendered, boolean manual) {
    WebhookChaosKind chaos = roll(setup.chaos(), manual);
    String body = rendered.body();
    if (chaos == WebhookChaosKind.BROKEN_JSON) {
      body = body.substring(0, Math.max(1, body.length() / 2));
    } else if (chaos == WebhookChaosKind.MISSING_FIELDS) {
      body = withoutFields(body);
    }
    return new Delivery(event.id(), rendered.type(), body, 1, manual, chaos, null, false);
  }

  /**
   * The event's type: a resource webhook that keeps the type its trigger proposes ("books.created")
   * names each change for what it is ("books.deleted").
   */
  static String ownType(WebhookSetup setup, WebhookEvent event) {
    String type = setup.content().eventType();
    if (event.change() != null
        && setup.trigger() instanceof WebhookTrigger.Resource resource
        && !resource.events().isEmpty()) {
      String slug = WebhookContent.slugOf(resource.resourcePath());
      String proposed = slug + "." + resource.events().getFirst().name().toLowerCase(Locale.ROOT);
      if (type.equals(proposed)) {
        return slug + "." + event.change().toLowerCase(Locale.ROOT);
      }
    }
    return type;
  }

  /** The kind of chaos that touches a delivery, rolled for each one on, in the app's order. */
  private static @Nullable WebhookChaosKind roll(WebhookChaos chaos, boolean manual) {
    Object[][] shares = {
      {WebhookChaosKind.INVALID_SIGNATURE, chaos.invalidSignaturePercent()},
      {WebhookChaosKind.BROKEN_JSON, chaos.brokenJsonPercent()},
      {WebhookChaosKind.MISSING_FIELDS, chaos.missingFieldsPercent()},
      {WebhookChaosKind.DUPLICATES, chaos.duplicatePercent()},
      {WebhookChaosKind.OUT_OF_ORDER, chaos.outOfOrderPercent()},
      {WebhookChaosKind.DELAY, chaos.delayPercent()},
    };
    for (Object[] share : shares) {
      WebhookChaosKind kind = (WebhookChaosKind) share[0];
      if (manual && (kind == WebhookChaosKind.OUT_OF_ORDER || kind == WebhookChaosKind.DELAY)) {
        continue;
      }
      if (chaos.on(kind) && ThreadLocalRandom.current().nextDouble(100) < (int) share[1]) {
        return kind;
      }
    }
    return null;
  }

  /** The body without the first two fields of its data, or of itself when it has none. */
  private String withoutFields(String body) {
    JsonNode parsed = json.parse(body);
    if (!(parsed instanceof ObjectNode root)) {
      return body;
    }
    ObjectNode target = root.get("data") instanceof ObjectNode data ? data : root;
    List<String> names = new ArrayList<>(target.propertyNames());
    names.stream().limit(2).forEach(target::remove);
    return json.pretty(root);
  }

  /**
   * Holds a delivery in the webhook's burst: one opens now and then, and goes out whole when it has
   * its size or after {@link #BURST_WAIT_MS}.
   *
   * @return whether the burst took it
   */
  private boolean hold(Live running, Delivery delivery) {
    List<Delivery> ready = null;
    synchronized (running) {
      if (running.burst == null) {
        if (ThreadLocalRandom.current().nextDouble() >= BURST_CHANCE) {
          return false;
        }
        running.burst = new ArrayList<>();
        running.burstTimer =
            timer.schedule(() -> releaseBurst(running), BURST_WAIT_MS, TimeUnit.MILLISECONDS);
      }
      running.burst.add(
          delivery.chaos() == null ? delivery.withChaos(WebhookChaosKind.BURST) : delivery);
      running.pending.incrementAndGet();
      if (running.burst.size() >= Math.max(2, running.setup.chaos().burstSize())) {
        ready = takeBurst(running);
      }
    }
    if (ready != null) {
      sendAll(running, ready);
    }
    return true;
  }

  private void releaseBurst(Live running) {
    List<Delivery> ready;
    synchronized (running) {
      ready = takeBurst(running);
    }
    sendAll(running, ready);
  }

  private static List<Delivery> takeBurst(Live running) {
    List<Delivery> taken = running.burst == null ? List.of() : running.burst;
    running.burst = null;
    if (running.burstTimer != null) {
      running.burstTimer.cancel(false);
      running.burstTimer = null;
    }
    return taken;
  }

  private void sendAll(Live running, List<Delivery> deliveries) {
    for (Delivery delivery : deliveries) {
      running.pending.decrementAndGet();
      later(running, delivery, 0);
    }
  }

  private void later(Live running, Delivery delivery, long waitMs) {
    running.pending.incrementAndGet();
    Runnable go =
        () ->
            senders.execute(() -> {
              try {
                inFlight.acquire();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                running.pending.decrementAndGet();
                return;
              }
              try {
                send(running, delivery);
              } catch (RuntimeException e) {
                log.warn("Webhook {} could not deliver", running.setup.id(), e);
              } finally {
                inFlight.release();
                running.pending.decrementAndGet();
              }
            });
    if (waitMs <= 0) {
      go.run();
    } else {
      timer.schedule(go, waitMs, TimeUnit.MILLISECONDS);
    }
  }

  // ------------------------------------------------------------------ sending

  /** Sends one attempt and keeps it; a failure with attempts left waits for the next one. */
  private WebhookAttempt send(Live running, Delivery delivery) {
    WebhookSetup setup = running.setup;
    UUID id = UUID.randomUUID();
    Instant at = Instant.now();
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Content-Type", "application/json");
    headers.put("User-Agent", USER_AGENT);
    headers.put("X-Mockup-Event", delivery.type());
    headers.put("X-Mockup-Event-Id", delivery.eventId());
    headers.put("X-Mockup-Delivery", id.toString());
    headers.put("X-Mockup-Attempt", String.valueOf(delivery.attempt()));
    headers.putAll(setup.content().headers());
    if (setup.signature().enabled()) {
      headers.put(
          setup.signature().header(),
          delivery.chaos() == WebhookChaosKind.INVALID_SIGNATURE
              ? WebhookSigner.forged(
                  setup.signature().style(), setup.signature().secret(), delivery.body(), at)
              : WebhookSigner.sign(
                  setup.signature().style(), setup.signature().secret(), delivery.body(), at));
    }
    String method = setup.delivery().method().name();
    WebhookHttp.Answer answer =
        http.send(method, setup.url(), headers, delivery.body(), setup.delivery().timeoutMs());
    int max = delivery.oneShot() ? 1 : setup.delivery().retries().attempts();
    WebhookDeliveryOutcome outcome;
    Instant next = null;
    if (answer.ok()) {
      outcome = WebhookDeliveryOutcome.OK;
    } else if (delivery.attempt() < max) {
      outcome = WebhookDeliveryOutcome.RETRYING;
      next =
          Instant.now().plusMillis(setup.delivery().retries().waitMillisAfter(delivery.attempt()));
    } else {
      outcome = WebhookDeliveryOutcome.FAILED;
    }
    WebhookAttempt kept =
        new WebhookAttempt(
            id,
            setup.id(),
            delivery.eventId(),
            delivery.type(),
            at,
            delivery.attempt(),
            Math.max(max, delivery.attempt()),
            answer.status(),
            answer.durationMs(),
            outcome,
            delivery.manual(),
            delivery.chaos(),
            new SentRequest(method, setup.url(), headers, delivery.body()),
            answer.status() == null ? null : new Answer(answer.headers(), answer.body()),
            next);
    store.record(kept, delivery.retried());
    if (delivery.attempt() == 1 && !delivery.manual()) {
      for (WebhookTap tap : taps) {
        safely(() -> tap.attempted(setup.id(), delivery.type(), delivery.body()));
      }
    }
    if (outcome == WebhookDeliveryOutcome.RETRYING) {
      queueRetry(kept);
    }
    return kept;
  }

  private void queueRetry(WebhookAttempt waiting) {
    if (waiting.nextAttemptAt() == null || !queued.add(waiting.id())) {
      return;
    }
    long wait = Math.max(0, waiting.nextAttemptAt().toEpochMilli() - System.currentTimeMillis());
    timer.schedule(() -> senders.execute(() -> retry(waiting)), wait, TimeUnit.MILLISECONDS);
  }

  /**
   * Tries an attempt again with the body it sent, signed anew. A paused webhook keeps it waiting
   * until it is resumed; one sent again by hand in the meantime has already ended it.
   */
  private void retry(WebhookAttempt waiting) {
    queued.remove(waiting.id());
    Live running = live.get(waiting.webhookId());
    if (running == null || !running.setup.active()) {
      return;
    }
    Optional<WebhookAttempt> now = store.attempt(waiting.webhookId(), waiting.id());
    if (now.isEmpty() || now.get().outcome() != WebhookDeliveryOutcome.RETRYING) {
      return;
    }
    try {
      inFlight.acquire();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return;
    }
    try {
      send(
          running,
          new Delivery(
              waiting.eventId(),
              waiting.eventType(),
              waiting.request().body(),
              waiting.attempt() + 1,
              waiting.manual(),
              null,
              waiting.id(),
              false));
    } catch (RuntimeException e) {
      log.warn("Webhook {} could not retry a delivery", waiting.webhookId(), e);
    } finally {
      inFlight.release();
    }
  }

  // ------------------------------------------------------------------ by hand

  /**
   * Sends the webhook's event now and answers with how it went: chaos that changes what is sent
   * applies, waits do not.
   */
  public WebhookAttempt sendNow(UUID projectId, UUID webhookId) {
    Live running = running(projectId, webhookId);
    WebhookSetup setup = running.setup;
    WebhookEvent event = WebhookEvent.of(Instant.now(), loader.manualData(setup));
    Delivery delivery = rendered(setup, event, true);
    WebhookAttempt sent = send(running, delivery);
    if (delivery.chaos() == WebhookChaosKind.DUPLICATES) {
      later(running, delivery.copy(), between(50, 1_000));
    }
    return sent;
  }

  /** Sends a delivery's event again, as the next attempt; one still waiting to be retried ends. */
  public Optional<WebhookAttempt> redeliver(UUID projectId, UUID webhookId, UUID deliveryId) {
    Optional<WebhookAttempt> found = store.attempt(webhookId, deliveryId);
    if (found.isEmpty()) {
      return Optional.empty();
    }
    Live running = running(projectId, webhookId);
    List<WebhookAttempt> attempts = store.attemptsOf(webhookId, found.get().eventId());
    WebhookAttempt last = attempts.isEmpty() ? found.get() : attempts.getLast();
    UUID retried = last.outcome() == WebhookDeliveryOutcome.RETRYING ? last.id() : null;
    return Optional.of(
        send(
            running,
            new Delivery(
                found.get().eventId(),
                found.get().eventType(),
                found.get().request().body(),
                last.attempt() + 1,
                true,
                null,
                retried,
                true)));
  }

  private Live running(UUID projectId, UUID webhookId) {
    Live running = live.get(webhookId);
    if (running == null) {
      reload(projectId);
      running = live.get(webhookId);
    }
    if (running == null) {
      throw new IllegalStateException("Webhook " + webhookId + " is not loaded");
    }
    return running;
  }

  /** A webhook of the project at a public id, as it runs. */
  public Optional<WebhookSetup> setup(String publicId, UUID webhookId) {
    Live running = live.get(webhookId);
    return running != null && running.setup.publicId().equals(publicId)
        ? Optional.of(running.setup)
        : Optional.empty();
  }

  /** How the project at a public id answers, when it has webhooks. */
  public Optional<ProjectContext> contextOf(String publicId) {
    return live.values().stream()
        .map(running -> running.setup)
        .filter(setup -> setup.publicId().equals(publicId))
        .map(WebhookSetup::context)
        .findFirst();
  }

  /** Events the webhook let go since it started: more than its share a second. */
  public long dropped(UUID webhookId) {
    Live running = live.get(webhookId);
    return running == null ? 0 : running.dropped.get();
  }

  private void prune() {
    senders.execute(() -> {
      try {
        store.prune(Instant.now());
      } catch (RuntimeException e) {
        log.warn("Old webhook deliveries could not be pruned", e);
      }
    });
  }

  private static long between(long min, long max) {
    return max <= min ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
  }

  /** For tests: whether nothing is waiting to go out. */
  boolean idle() {
    return live.values().stream().allMatch(running -> running.pending.get() == 0);
  }
}
