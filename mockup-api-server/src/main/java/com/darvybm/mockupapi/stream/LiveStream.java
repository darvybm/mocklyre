package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamNoticeTrigger;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.dto.stream.StreamStateHold;
import com.darvybm.mockupapi.dto.stream.StreamStateValue;
import com.darvybm.mockupapi.dto.stream.StreamStop;
import com.darvybm.mockupapi.engine.WireNames;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.model.enums.StreamNoticeKind;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
import com.darvybm.mockupapi.model.enums.StreamReplayTiming;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamStopKind;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * One stream running: it makes its events at its rhythm, from its own fields and sources, a
 * resource or a replay; misbehaves as its chaos asks; and hands each event, made and serialized
 * once, to its clients, the consoles watching it and its recording.
 *
 * <p>Nobody listening, it only counts the events it would send, so idle streams cost next to
 * nothing; it keeps making them for a minute after the last one leaves, so a client that reconnects
 * can resume from the last event it got.
 */
final class LiveStream {

  /** Events kept to resend to a client that resumes from one of them. */
  static final int RING = 500;

  /** Points the chart keeps. */
  static final int CHART = 40;

  /** Events a console gets each quarter of a second at most; the rest are counted. */
  static final int MONITOR_BATCH = 40;

  /** How long it keeps making events after the last listener left. */
  static final Duration WARM = Duration.ofSeconds(60);

  /** The most events one tick makes, so a stall never turns into a flood. */
  static final int MAX_PER_TICK = 5_000;

  /** How often sources are checked for notices. */
  static final Duration NOTICE_CHECK = Duration.ofMillis(250);

  /** How often RANDOM draws a new rate. */
  static final Duration RANDOM_STEP = Duration.ofSeconds(5);

  /** The field SCHEMA_DRIFT adds. */
  static final String DRIFT_FIELD = "extra";

  /** How long a client that dropped is remembered, to know it when it reconnects. */
  static final Duration REMEMBER_DROPPED = Duration.ofMinutes(10);

  final UUID id;
  private final StreamHub hub;
  private volatile Plan plan;

  // ------------------------------------------------------------------ what makes the events
  // Guarded by this.

  private @Nullable Generation generation;
  private Instant startedAt;
  private @Nullable Instant lastTick;
  private double carry;
  private long seq;
  private double randomRate;
  private Instant nextRandomAt = Instant.EPOCH;
  private Instant lastNotices = Instant.EPOCH;
  private Instant lastConsumer = Instant.EPOCH;
  private final ArrayDeque<Frame> ring = new ArrayDeque<>(RING);
  private final List<Held> held = new ArrayList<>();
  private Random chaosRandom = new Random();

  // Towards the stop, and the replay's place.
  private long runSent;
  private double runSeconds;
  private boolean runFinished;
  private int pass = 1;
  private Instant passStartedAt;
  private int cursor;
  private boolean playbackFinished;

  // Chaos that happens from time to time.
  private @Nullable Instant nextDrift;
  private int drift;
  private @Nullable Instant nextMass;
  private @Nullable Instant nextStall;
  private volatile Instant stalledUntil = Instant.EPOCH;

  // What is counted: the last minute second by second, today, and the chart.
  private final long[] window = new long[60];
  private int windowAt;
  private int windowFilled;
  private long second;
  private double chartSum;
  private int chartCount;
  private final ArrayDeque<Double> chart = new ArrayDeque<>(CHART);
  private long eventsToday;
  private LocalDate today;

  // Who gets the events.
  final Map<String, StreamClient> clients = new ConcurrentHashMap<>();
  final Set<MonitorSession> monitors = ConcurrentHashMap.newKeySet();
  private final Map<String, StreamClient.Earlier> dropped = new ConcurrentHashMap<>();
  private final Map<String, Instant> refusedUntil = new ConcurrentHashMap<>();
  private final List<Frame> batch = new ArrayList<>(MONITOR_BATCH);
  private long batchSkipped;
  private @Nullable Recording recording;

  LiveStream(Plan plan, StreamHub hub, Instant now) {
    this.id = plan.id();
    this.hub = hub;
    this.plan = plan;
    this.startedAt = now;
    this.passStartedAt = now;
    this.today = hub.today(now);
    plan.recent().stream().skip(Math.max(0, plan.recent().size() - CHART)).forEach(chart::addLast);
    StreamRun run = plan.run();
    if (run != null && plan.definition().rhythm().stop() != null) {
      runSent = run.sent();
      runSeconds = run.seconds();
      runFinished = run.finished();
    }
    StreamPlayback playback = plan.playback();
    if (playback != null && plan.source() == StreamSource.REPLAY) {
      pass = Math.max(playback.pass(), 1);
      playbackFinished = playback.finished();
    }
    restartChaos(now);
  }

  Plan plan() {
    return plan;
  }

  // ------------------------------------------------------------------ changes from outside

  /** Takes a new version of the stream, keeping what it can: clients, counts, the chart. */
  synchronized void apply(Plan next, Instant now) {
    Plan before = plan;
    plan = next;
    if (!next.path().equals(before.path()) || next.channel() != before.channel()) {
      closeAll(StreamClient.GOING_AWAY, "The stream moved to another path or channel");
    }
    if (next.remakes(before)) {
      generation = null;
      if (!java.util.Objects.equals(next.definition().replay(), before.definition().replay())
          || next.source() != before.source()) {
        resetPlayback(now);
      }
      if (!java.util.Objects.equals(
              next.definition().chartField(), before.definition().chartField())
          || next.source() != before.source()) {
        chart.clear();
        next.recent().stream()
            .skip(Math.max(0, next.recent().size() - CHART))
            .forEach(chart::addLast);
      }
    }
    if (!java.util.Objects.equals(
        next.definition().rhythm().stop(), before.definition().rhythm().stop())) {
      resetRun();
    }
    if (before.status() == StreamStatus.PAUSED && next.status() == StreamStatus.RUNNING) {
      // Resuming one that reached its stop or the end of its replay starts it over.
      if (runFinished) {
        resetRun();
      }
      if (playbackFinished) {
        resetPlayback(now);
      }
      lastTick = now;
    }
    if (!next.chaos().equals(before.chaos())) {
      restartChaos(now);
    }
  }

  /** Starts over: the same events again with a seed, the replay from its first event. */
  synchronized void restart(Instant now) {
    generation = null;
    startedAt = now;
    lastTick = now;
    carry = 0;
    held.clear();
    resetRun();
    resetPlayback(now);
    restartChaos(now);
    plan = withStatus(StreamStatus.RUNNING);
  }

  /** Stops for good: the stream was deleted. */
  void stop(String reason) {
    closeAll(StreamClient.NORMAL, reason);
    monitors.forEach(MonitorSession::close);
    Recording own;
    synchronized (this) {
      own = recording;
      recording = null;
    }
    if (own != null) {
      hub.saveRecording(own, hub.now(), StreamRecordingStopper.USER);
    }
  }

  private void resetRun() {
    runSent = 0;
    runSeconds = 0;
    runFinished = false;
  }

  private void resetPlayback(Instant now) {
    pass = 1;
    cursor = 0;
    passStartedAt = now;
    playbackFinished = false;
  }

  private void restartChaos(Instant now) {
    StreamChaos chaos = plan.chaos();
    Integer seed = plan.definition().seed();
    chaosRandom = seed == null ? new Random() : new Random(seed * 31L + 7);
    nextDrift =
        chaos.on(StreamChaosKind.SCHEMA_DRIFT)
            ? now.plus(minutes(chaos.driftEveryMinutes()))
            : null;
    drift = 0;
    nextMass =
        chaos.on(StreamChaosKind.MASS_DISCONNECT)
            ? now.plus(minutes(chaos.massEveryMinutes()))
            : null;
    nextStall =
        chaos.on(StreamChaosKind.SLOW_CONSUMER)
            ? now.plus(minutes(chaos.stallEveryMinutes()))
            : null;
    for (StreamClient client : clients.values()) {
      planClientChaos(client, now);
    }
  }

  private static Duration minutes(int minutes) {
    return Duration.ofMinutes(Math.max(minutes, 1));
  }

  private Plan withStatus(StreamStatus status) {
    Plan own = plan;
    return own.status() == status
        ? own
        : new Plan(
            own.id(),
            own.projectId(),
            own.publicId(),
            own.path(),
            own.channel(),
            status,
            own.source(),
            own.controlKey(),
            own.definition(),
            own.version(),
            own.locale(),
            own.naming(),
            own.context(),
            own.auth(),
            own.recent(),
            own.run(),
            own.playback(),
            own.resource(),
            own.replay(),
            own.scenario(),
            own.ignoreOwnChaos(),
            own.dataset());
  }

  // ------------------------------------------------------------------ the beat

  /** Makes the events due since the last tick, and releases those held back. */
  synchronized void tick(Instant now) {
    Instant previous = lastTick;
    lastTick = now;
    if (previous == null) {
      return;
    }
    double seconds = Math.min(Duration.between(previous, now).toNanos() / 1e9, 1.0);
    if (seconds <= 0) {
      return;
    }
    releaseHeld(now);
    Plan own = plan;
    // A scenario that pauses the stream keeps its clients connected but makes no events.
    if (own.status() != StreamStatus.RUNNING
        || (own.scenario() != null && own.scenario().paused())) {
      return;
    }
    if (own.definition().rhythm().stop() != null) {
      runSeconds += seconds;
    }
    boolean live = listened(now);
    switch (own.source()) {
      case FIELDS -> fieldsTick(own, now, seconds, live);
      case RESOURCE -> {
        if (own.definition().resourceMode() != StreamResourceMode.CHANGES) {
          regular(own, now, seconds, live, () -> resourceEvent(own));
        }
      }
      case REPLAY -> replayTick(own, now, seconds, live);
    }
    checkStop(own, now);
  }

  /** Whether anyone gets the events: clients, consoles, a recording, or one that just left. */
  private boolean listened(Instant now) {
    boolean anyone =
        !clients.isEmpty() || !monitors.isEmpty() || recording != null || hub.tapped(id);
    if (anyone) {
      lastConsumer = now;
      return true;
    }
    return now.isBefore(lastConsumer.plus(WARM));
  }

  private interface Maker {
    @Nullable Made make();
  }

  /** An event made, with the source that sent it and what its type field says. */
  private record Made(Map<String, Object> event, @Nullable String source, @Nullable String type) {}

  /** The regular events due by the rhythm: made when listened, only counted otherwise. */
  private void regular(Plan own, Instant now, double seconds, boolean live, Maker maker) {
    carry += perMinute(own, now) / 60 * seconds;
    int due = (int) Math.min(carry, MAX_PER_TICK);
    carry -= due;
    if (due <= 0) {
      return;
    }
    if (!live) {
      counted(due, false);
      return;
    }
    for (int i = 0; i < due; i++) {
      Made made = maker.make();
      if (made != null) {
        emit(made.event(), made.source(), made.type(), now, true, false);
      }
    }
  }

  /** The rate now, a minute's worth, for the whole stream. */
  private double perMinute(Plan own, Instant now) {
    StreamDefinition definition = own.definition();
    StreamRhythm rhythm = definition.rhythm();
    int factor =
        own.source() == StreamSource.FIELDS && definition.emitter().enabled()
            ? rhythm.factor(definition.entityCount())
            : 1;
    double rate =
        switch (rhythm.mode()) {
          case CONSTANT -> definition.eventsPerMinute();
          case RANDOM -> {
            if (!now.isBefore(nextRandomAt)) {
              double low = rhythm.minPerMinute();
              double high = Math.max(low, rhythm.maxPerMinute());
              randomRate = low + generation().random.nextDouble() * (high - low);
              nextRandomAt = now.plus(RANDOM_STEP);
            }
            yield randomRate;
          }
          case BURSTS -> {
            long every = Math.max(rhythm.burstEverySeconds(), 1);
            long into = Duration.between(startedAt, now).toSeconds() % every;
            yield into < rhythm.burstSeconds()
                ? rhythm.burstPerMinute()
                : definition.eventsPerMinute();
          }
          case DAILY -> {
            LocalTime time = LocalTime.ofInstant(now, hub.zone());
            double hour = time.toSecondOfDay() / 3600.0;
            double distance = Math.abs(hour - rhythm.peakHour());
            distance = Math.min(distance, 24 - distance);
            yield definition.eventsPerMinute()
                * (1 + (rhythm.peakFactor() - 1) * Math.exp(-(distance * distance) / 8));
          }
        };
    ScenarioStreamOverride scenario = own.scenario();
    double speed = scenario == null ? 1 : scenario.speed();
    return Math.min(rate * factor * speed, StreamRhythm.MAX_PER_MINUTE);
  }

  private void checkStop(Plan own, Instant now) {
    StreamStop stop = own.definition().rhythm().stop();
    if (stop == null || runFinished) {
      return;
    }
    boolean reached =
        stop.kind() == StreamStopKind.EVENTS
            ? runSent >= stop.value()
            : runSeconds >= stop.value() * 60.0;
    if (!reached) {
      return;
    }
    if (stop.kind() == StreamStopKind.EVENTS) {
      runSent = stop.value();
    } else {
      runSeconds = stop.value() * 60.0;
    }
    runFinished = true;
    pauseOnItsOwn(now);
  }

  /** Pauses as the stream itself decided: at its stop or at the end of its replay. */
  private void pauseOnItsOwn(Instant now) {
    plan = withStatus(StreamStatus.PAUSED);
    hub.saveProgress(id, StreamStatus.PAUSED, run(now), playback());
  }

  // ------------------------------------------------------------------ fields of its own

  /** How a stream of its own fields makes its events, rebuilt when what makes them changes. */
  private final class Generation {

    final Random random;
    final @Nullable EventMaker maker;
    final Source[] sources;
    final boolean anySilent;
    final boolean stories;
    final @Nullable WireNames names;
    long nextId;

    Generation(Plan own) {
      StreamDefinition definition = own.definition();
      Integer seed = definition.seed();
      random = seed == null ? new Random() : new Random(seed);
      names = own.source() == StreamSource.RESOURCE ? new WireNames(own.naming()) : null;
      if (own.source() == StreamSource.FIELDS) {
        int count = definition.sources(own.source());
        maker =
            new EventMaker(
                definition,
                hub.generator(),
                hub.idsOf(own.projectId(), own.dataset()),
                own.locale(),
                random,
                count);
        StreamEmitter emitter = definition.emitter();
        sources = new Source[count];
        boolean silent = false;
        for (int index = 0; index < count; index++) {
          sources[index] = new Source(emitter, index, definition.notices(), random);
          silent |=
              emitter.enabled() && emitter.states().stream().anyMatch(StreamSourceState::silent);
        }
        anySilent = silent;
        stories = emitter.enabled() && !emitter.states().isEmpty();
      } else if (own.source() == StreamSource.RESOURCE && own.resource() != null) {
        Plan.ResourceData resource = own.resource();
        StreamDefinition records =
            new StreamDefinition(
                1,
                definition.eventsPerMinute(),
                StreamEmitter.NONE,
                resource.fields(),
                Map.of(),
                List.of(),
                definition.typeField(),
                definition.eventName(),
                null,
                null,
                null,
                null,
                null,
                definition.rhythm(),
                definition.chaos(),
                seed);
        maker =
            new EventMaker(
                records,
                hub.generator(),
                hub.idsOf(own.projectId(), own.dataset()),
                own.locale(),
                random,
                1);
        sources = new Source[0];
        anySilent = false;
        stories = false;
        nextId =
            resource.records().stream()
                    .map(record -> record.get(resource.idField()))
                    .filter(Number.class::isInstance)
                    .mapToLong(value -> ((Number) value).longValue())
                    .max()
                    .orElse(0)
                + 1;
      } else {
        maker = null;
        sources = new Source[0];
        anySilent = false;
        stories = false;
      }
    }
  }

  private Generation generation() {
    Generation own = generation;
    if (own == null) {
      own = new Generation(plan);
      generation = own;
    }
    return own;
  }

  /** One source as it runs: the state it is in, its live values and its notices' memory. */
  private static final class Source {

    final int index;
    final String id;
    final SourceMath.@Nullable Story story;
    final Map<String, SourceMath.Level> levels = new HashMap<>();

    /** Per notice: WHEN, whether its condition held at the last check; EVERY, when it is due. */
    final boolean[] held;

    final double[] due;
    boolean known;

    Source(StreamEmitter emitter, int index, List<StreamNotice> notices, Random random) {
      this.index = index;
      this.id = emitter.sourceId(index);
      this.story =
          emitter.enabled() && !emitter.states().isEmpty()
              ? new SourceMath.Story(emitter, index)
              : null;
      double seed = SourceMath.sourceSeed(index, emitter.seed());
      Map<String, Object> pinned = emitter.pinnedOf(index);
      for (StreamStateValue value : emitter.state()) {
        levels.put(value.name(), new SourceMath.Level(value, seed, pinned.get(value.name())));
      }
      held = new boolean[notices.size()];
      due = new double[notices.size()];
      for (int i = 0; i < notices.size(); i++) {
        StreamNoticeTrigger trigger = notices.get(i).trigger();
        if (trigger.kind() == StreamNoticeKind.EVERY) {
          // Spread over the interval, so sources do not all speak at once.
          due[i] = random.nextDouble() * Math.max(trigger.everySeconds(), 1);
        }
      }
    }

    @Nullable StreamSourceState state() {
      return story == null ? null : story.current();
    }

    boolean silent() {
      StreamSourceState state = state();
      return state != null && state.silent();
    }

    /** A live value now: held by its state, or where its own change has taken it. */
    @Nullable Double value(String name, double minutes) {
      StreamSourceState state = state();
      if (state != null) {
        for (StreamStateHold hold : state.hold()) {
          if (hold.value().equals(name)) {
            return hold.to();
          }
        }
      }
      SourceMath.Level level = levels.get(name);
      return level == null ? null : level.at(minutes);
    }
  }

  private void fieldsTick(Plan own, Instant now, double seconds, boolean live) {
    Generation made = generation();
    double minutes = minutesAt(now);
    if (live && (made.stories || !own.definition().notices().isEmpty())) {
      notices(own, made, now, minutes);
    } else if (!live) {
      lastNotices = Instant.EPOCH;
    }
    regular(own, now, seconds, live, () -> regularEvent(own, made, now, minutes));
  }

  private double minutesAt(Instant now) {
    return Duration.between(startedAt, now).toMillis() / 60_000.0;
  }

  private double secondsAt(Instant now) {
    return Duration.between(startedAt, now).toMillis() / 1000.0;
  }

  private @Nullable Made regularEvent(Plan own, Generation made, Instant now, double minutes) {
    Source source = pick(made);
    if (source == null) {
      return null;
    }
    StreamDefinition definition = own.definition();
    String type = definition.notices().isEmpty() ? null : definition.eventName();
    Map<String, Object> event =
        made.maker.event(
            source.index,
            source.state(),
            name -> source.value(name, minutes),
            List.of(),
            type,
            secondsAt(now));
    return new Made(event, definition.emitter().enabled() ? source.id : null, type);
  }

  /** A source to send the next event: any of them, but none in a silent state. */
  private static @Nullable Source pick(Generation made) {
    Source[] sources = made.sources;
    if (sources.length == 0) {
      return null;
    }
    if (sources.length == 1) {
      return sources[0].silent() ? null : sources[0];
    }
    for (int attempt = 0; attempt < 8; attempt++) {
      Source source = sources[made.random.nextInt(sources.length)];
      if (!made.anySilent || !source.silent()) {
        return source;
      }
    }
    int start = made.random.nextInt(sources.length);
    for (int i = 0; i < sources.length; i++) {
      Source source = sources[(start + i) % sources.length];
      if (!source.silent()) {
        return source;
      }
    }
    return null;
  }

  /**
   * Moves sources through their states and sends the notices due: on entering or leaving a state,
   * when a condition becomes true, every so often. After a while unheard, sources catch up quietly:
   * what happened meanwhile is not told.
   */
  private void notices(Plan own, Generation made, Instant now, double minutes) {
    if (now.isBefore(lastNotices.plus(NOTICE_CHECK))) {
      return;
    }
    boolean quiet = lastNotices.isBefore(now.minusSeconds(2));
    lastNotices = now;
    List<StreamNotice> notices = own.definition().notices();
    double seconds = secondsAt(now);
    for (Source source : made.sources) {
      if (source.story != null) {
        for (StreamSourceState[] change : source.story.advance(minutes)) {
          if (!quiet) {
            changed(own, made, source, change[0], change[1], now, minutes);
          }
        }
      }
      for (int i = 0; i < notices.size(); i++) {
        StreamNoticeTrigger trigger = notices.get(i).trigger();
        if (trigger.kind() == StreamNoticeKind.WHEN && trigger.condition() != null) {
          Double value = source.value(trigger.condition().value(), minutes);
          boolean holds = value != null && trigger.condition().meets(value);
          if (holds && !source.held[i] && source.known && !quiet && !source.silent()) {
            notice(own, made, source, notices.get(i), now, minutes);
          }
          source.held[i] = holds;
        } else if (trigger.kind() == StreamNoticeKind.EVERY && seconds >= source.due[i]) {
          if (!quiet && !source.silent()) {
            notice(own, made, source, notices.get(i), now, minutes);
          }
          double every = Math.max(trigger.everySeconds(), 1);
          source.due[i] += every * Math.max(1, Math.ceil((seconds - source.due[i]) / every));
        }
      }
      source.known = true;
    }
  }

  /** A source left one state for another: the notices that follow either, unless now silent. */
  private void changed(
      Plan own,
      Generation made,
      Source source,
      StreamSourceState left,
      StreamSourceState entered,
      Instant now,
      double minutes) {
    if (entered.silent()) {
      return;
    }
    for (StreamNotice notice : own.definition().notices()) {
      StreamNoticeTrigger trigger = notice.trigger();
      boolean exits =
          trigger.kind() == StreamNoticeKind.EXIT && trigger.states().contains(left.name());
      boolean enters =
          trigger.kind() == StreamNoticeKind.ENTER && trigger.states().contains(entered.name());
      if (exits || enters) {
        notice(own, made, source, notice, now, minutes);
      }
    }
  }

  private void notice(
      Plan own, Generation made, Source source, StreamNotice notice, Instant now, double minutes) {
    Map<String, Object> event =
        made.maker.event(
            source.index,
            source.state(),
            name -> source.value(name, minutes),
            notice.fields(),
            notice.name(),
            secondsAt(now));
    emit(
        event,
        own.definition().emitter().enabled() ? source.id : null,
        notice.name(),
        now,
        true,
        false);
  }

  /**
   * Puts a source in a state now; its notices follow.
   *
   * @return false when the stream has no such source or state
   */
  synchronized boolean force(String sourceId, String state) {
    Plan own = plan;
    StreamEmitter emitter = own.definition().emitter();
    if (own.source() != StreamSource.FIELDS
        || !emitter.enabled()
        || emitter.states().stream().noneMatch(candidate -> candidate.name().equals(state))) {
      return false;
    }
    Generation made = generation();
    Instant now = hub.now();
    double minutes = minutesAt(now);
    for (Source source : made.sources) {
      if (source.id.equals(sourceId) && source.story != null) {
        source.story.advance(minutes);
        StreamSourceState[] change = source.story.force(state, minutes);
        if (own.status() == StreamStatus.RUNNING && listened(now)) {
          changed(own, made, source, change[0], change[1], now, minutes);
        }
        return true;
      }
    }
    return false;
  }

  /** Whether the stream has a source with this id. */
  boolean hasSource(String sourceId) {
    StreamDefinition definition = plan.definition();
    if (plan.source() != StreamSource.FIELDS || !definition.emitter().enabled()) {
      return false;
    }
    for (int index = 0; index < definition.sources(plan.source()); index++) {
      if (definition.emitter().sourceId(index).equals(sourceId)) {
        return true;
      }
    }
    return false;
  }

  // ------------------------------------------------------------------ a resource's records

  private @Nullable Made resourceEvent(Plan own) {
    Plan.ResourceData resource = own.resource();
    if (resource == null) {
      return null;
    }
    Generation made = generation();
    Map<String, Object> record;
    if (own.definition().resourceMode() == StreamResourceMode.SAMPLE) {
      if (resource.records().isEmpty()) {
        return null;
      }
      record = resource.records().get(made.random.nextInt(resource.records().size()));
    } else {
      record = made.maker.event(0, null, name -> null, List.of(), null, null);
      ResourceFieldDto idField =
          resource.fields().stream()
              .filter(field -> field.name().equals(resource.idField()))
              .findFirst()
              .orElse(null);
      if (idField != null) {
        record.put(
            resource.idField(),
            idField.type() == FieldType.INTEGER ? made.nextId++ : UUID.randomUUID().toString());
      }
    }
    return new Made(out(made, record), null, null);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> out(Generation made, Map<String, Object> record) {
    Object converted = made.names == null ? record : made.names.out(record);
    return converted instanceof Map<?, ?> map ? (Map<String, Object>) map : record;
  }

  /** A record of its resource changed through the mock API: sent at once, in CHANGES mode. */
  synchronized void recordChanged(UUID resourceId, String op, Map<String, Object> record) {
    Plan own = plan;
    if (own.source() != StreamSource.RESOURCE
        || own.definition().resourceMode() != StreamResourceMode.CHANGES
        || own.resource() == null
        || !own.resource().id().equals(resourceId)
        || own.status() != StreamStatus.RUNNING) {
      return;
    }
    Instant now = hub.now();
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("op", op);
    event.putAll(out(generation(), record));
    if (listened(now)) {
      emit(event, null, null, now, true, false);
    } else {
      counted(1, false);
    }
    checkStop(own, now);
  }

  // ------------------------------------------------------------------ played back

  private void replayTick(Plan own, Instant now, double seconds, boolean live) {
    List<Plan.Timed> events = own.replay();
    StreamReplay replay = own.definition().replay();
    if (events == null || events.isEmpty() || replay == null || playbackFinished) {
      return;
    }
    boolean original = replay.timing() == StreamReplayTiming.ORIGINAL && timed(events);
    if (original) {
      long first = events.getFirst().at();
      // The active scenario's speed plays the recording faster or slower too.
      double scenarioSpeed = own.scenario() == null ? 1 : own.scenario().speed();
      double elapsed =
          Duration.between(passStartedAt, now).toMillis() * (double) replay.speed() * scenarioSpeed;
      int sent = 0;
      while (cursor < events.size()
          && events.get(cursor).at() - first <= elapsed
          && sent < MAX_PER_TICK) {
        play(events.get(cursor++), now, live);
        sent++;
      }
    } else {
      carry += perMinute(own, now) / 60 * seconds;
      int due = (int) Math.min(carry, MAX_PER_TICK);
      carry -= due;
      for (int i = 0; i < due && cursor < events.size(); i++) {
        play(events.get(cursor++), now, live);
      }
    }
    if (cursor >= events.size()) {
      if (replay.loop()) {
        pass++;
        cursor = 0;
        passStartedAt = now;
      } else {
        playbackFinished = true;
        pauseOnItsOwn(now);
      }
    }
  }

  private void play(Plan.Timed timed, Instant now, boolean live) {
    if (live) {
      Object type = timed.event().get(plan.definition().typeField());
      emit(timed.event(), null, type instanceof String text ? text : null, now, true, false);
    } else {
      counted(1, false);
    }
  }

  private static boolean timed(List<Plan.Timed> events) {
    return events.getFirst().at() != null && events.getLast().at() != null;
  }

  // ------------------------------------------------------------------ sent by hand

  /** Sends an event now to every client, outside the rhythm and without chaos. */
  synchronized int send(Map<String, Object> event) {
    Instant now = hub.now();
    lastConsumer = now;
    Object type = event.get(plan.definition().typeField());
    emit(event, null, type instanceof String text ? text : null, now, false, true);
    return clients.size();
  }

  // ------------------------------------------------------------------ chaos and delivery

  /** An event held back by OUT_OF_ORDER, until it is let go after later ones. */
  private record Held(Instant until, Frame frame) {}

  private void releaseHeld(Instant now) {
    if (held.isEmpty()) {
      return;
    }
    Iterator<Held> iterator = held.iterator();
    while (iterator.hasNext()) {
      Held waiting = iterator.next();
      if (!waiting.until().isAfter(now)) {
        iterator.remove();
        deliver(waiting.frame());
      }
    }
  }

  /** Makes the frame of an event, with the chaos that falls on it, and hands it out. */
  private void emit(
      Map<String, Object> event,
      @Nullable String source,
      @Nullable String type,
      Instant now,
      boolean chaotic,
      boolean manual) {
    seq++;
    // The active scenario pauses the stream, or loses, repeats and holds back some events.
    ScenarioStreamOverride scenario = chaotic ? plan.scenario() : null;
    if (scenario != null && (scenario.paused() || rolled(scenario.dropRate()))) {
      return;
    }
    StreamChaos chaos = plan.chaos();
    if (!chaotic || chaos.active().isEmpty()) {
      handOut(
          new Frame(seq, now, source, type, hub.json(event), null, event, null, null, manual),
          scenario,
          now);
      counted(1, manual);
      return;
    }
    Map<String, Object> sent = event;
    StreamChaosKind kind = null;
    String detail = null;
    if (nextDrift != null && !now.isBefore(nextDrift)) {
      drift = (drift + 1) % 3;
      nextDrift = now.plus(minutes(chaos.driftEveryMinutes()));
    }
    if (drift > 0 && chaos.on(StreamChaosKind.SCHEMA_DRIFT)) {
      sent = new LinkedHashMap<>(sent);
      detail = drifted(sent);
      kind = StreamChaosKind.SCHEMA_DRIFT;
    }
    if (chaos.on(StreamChaosKind.MISSING_FIELDS)
        && chance(chaos.missingPercent())
        && !sent.isEmpty()) {
      sent = new LinkedHashMap<>(sent);
      List<String> keys = new ArrayList<>(sent.keySet());
      detail = keys.get(chaosRandom.nextInt(keys.size()));
      sent.remove(detail);
      kind = StreamChaosKind.MISSING_FIELDS;
    }
    if (chaos.on(StreamChaosKind.WRONG_TYPES)
        && chance(chaos.wrongTypePercent())
        && !sent.isEmpty()) {
      sent = new LinkedHashMap<>(sent);
      detail = wrongType(sent);
      kind = StreamChaosKind.WRONG_TYPES;
    }
    String text = hub.json(sent);
    String[] parts = null;
    if (chaos.on(StreamChaosKind.BROKEN_JSON) && chance(chaos.brokenJsonPercent())) {
      text = text.substring(0, Math.max(Math.min(8, text.length()), (int) (text.length() * 0.6)));
      kind = StreamChaosKind.BROKEN_JSON;
      detail = null;
    } else if (chaos.on(StreamChaosKind.SPLIT_MESSAGES)
        && chance(chaos.splitPercent())
        && text.length() > 1) {
      int cut = Math.clamp(text.length() / 2, 1, text.length() - 1);
      parts = new String[] {text.substring(0, cut), text.substring(cut)};
      kind = StreamChaosKind.SPLIT_MESSAGES;
      detail = null;
    }
    Frame frame = new Frame(seq, now, source, type, text, parts, event, kind, detail, manual);
    counted(1, manual);
    if (chaos.on(StreamChaosKind.OUT_OF_ORDER) && chance(chaos.outOfOrderPercent())) {
      long delay = 1 + chaosRandom.nextInt(Math.max(chaos.maxDelaySeconds(), 1) * 1000);
      held.add(
          new Held(
              now.plusMillis(delay),
              new Frame(
                  seq,
                  now,
                  source,
                  type,
                  text,
                  parts,
                  event,
                  StreamChaosKind.OUT_OF_ORDER,
                  null,
                  manual)));
      return;
    }
    handOut(frame, scenario, now);
    if (chaos.on(StreamChaosKind.DUPLICATES) && chance(chaos.duplicatePercent())) {
      deliver(frame.again());
      counted(1, true);
    }
  }

  /**
   * Hands a frame out as the active scenario says: held back for 1 to 3 seconds so later ones pass
   * it, or sent twice.
   */
  private void handOut(Frame frame, @Nullable ScenarioStreamOverride scenario, Instant now) {
    if (scenario != null && rolled(scenario.disorderRate())) {
      held.add(new Held(now.plusMillis(1_000 + chaosRandom.nextInt(2_001)), frame));
      return;
    }
    deliver(frame);
    if (scenario != null && rolled(scenario.duplicateRate())) {
      deliver(frame.again());
      counted(1, true);
    }
  }

  private boolean rolled(double percent) {
    return percent > 0 && chaosRandom.nextDouble() * 100 < percent;
  }

  private boolean chance(int percent) {
    return chaosRandom.nextInt(100) < percent;
  }

  /** A drift of the schema: first a field appears, then a number turns into text. */
  private String drifted(Map<String, Object> event) {
    event.put(DRIFT_FIELD, "v2");
    if (drift == 2) {
      for (Map.Entry<String, Object> entry : event.entrySet()) {
        if (entry.getValue() instanceof Number number) {
          entry.setValue(String.valueOf(number));
          return entry.getKey();
        }
      }
    }
    return DRIFT_FIELD;
  }

  /** One value with the wrong type: a number as text, anything else as 0. */
  private String wrongType(Map<String, Object> event) {
    List<String> keys = new ArrayList<>(event.keySet());
    String numeric =
        keys.stream().filter(key -> event.get(key) instanceof Number).findFirst().orElse(null);
    String key = numeric != null ? numeric : keys.get(chaosRandom.nextInt(keys.size()));
    Object value = event.get(key);
    event.put(key, value instanceof Number number ? String.valueOf(number) : 0);
    return key;
  }

  /** Hands a frame to whoever listens, and keeps it to resend and to chart. */
  private void deliver(Frame frame) {
    if (ring.size() >= RING) {
      ring.pollFirst();
    }
    ring.addLast(frame);
    // During a SLOW_CONSUMER stall the connections hold their writes: what piles up goes when it
    // ends, as much of it as their queues keep.
    for (StreamClient client : clients.values()) {
      client.offer(frame);
    }
    if (!monitors.isEmpty()) {
      if (batch.size() < MONITOR_BATCH) {
        batch.add(frame);
      } else {
        batchSkipped++;
      }
    }
    if (frame.chaos() != StreamChaosKind.DUPLICATES) {
      hub.toTaps(id, frame.event(), frame.type());
    }
    Recording own = recording;
    if (own != null && frame.chaos() != StreamChaosKind.DUPLICATES) {
      own.add(frame, hub);
      if (own.full(frame.at())) {
        recording = null;
        hub.saveRecording(own, frame.at(), StreamRecordingStopper.LIMIT);
      }
    }
    String field = plan.definition().chartField();
    if (field != null && frame.event().get(field) instanceof Number number) {
      chartSum += number.doubleValue();
      chartCount++;
    }
  }

  private void counted(long events, boolean manual) {
    second += events;
    eventsToday += events;
    if (!manual) {
      runSent += events;
    }
  }

  /** Whether writing to clients is on hold, as SLOW_CONSUMER does. */
  boolean stalled(Instant now) {
    return now.isBefore(stalledUntil);
  }

  Instant stalledUntil() {
    return stalledUntil;
  }

  // ------------------------------------------------------------------ clients

  /** The key a client is known by when it reconnects: where it comes from and what it is. */
  private static String who(String address, String agent) {
    return address + "|" + agent;
  }

  /**
   * Whether a client may connect now: refused while the drop of DISCONNECTS lasts for it, or by
   * REJECT_CONNECTIONS. Returns the status to refuse it with, or 0.
   */
  synchronized int refusal(String address, String agent, Instant now) {
    Instant until = refusedUntil.get(who(address, agent));
    if (until != null) {
      if (now.isBefore(until)) {
        return 503;
      }
      refusedUntil.remove(who(address, agent));
    }
    StreamChaos chaos = plan.chaos();
    if (chaos.on(StreamChaosKind.REJECT_CONNECTIONS) && chance(chaos.rejectPercent())) {
      return chaos.rejectStatus();
    }
    return 0;
  }

  /** How long a new connection waits before its first byte, as SLOW_HANDSHAKE asks. */
  Duration handshake() {
    StreamChaos chaos = plan.chaos();
    return chaos.on(StreamChaosKind.SLOW_HANDSHAKE)
        ? Duration.ofSeconds(Math.max(chaos.handshakeSeconds(), 0))
        : Duration.ZERO;
  }

  /** Registers a client; one that dropped a while ago comes back as itself. */
  StreamClient connect(String address, String agent, Set<String> sources, Instant now) {
    StreamClient.Earlier earlier = dropped.remove(who(address, agent));
    if (earlier != null && earlier.droppedAt().plus(REMEMBER_DROPPED).isBefore(now)) {
      earlier = null;
    }
    String clientId =
        earlier != null && !clients.containsKey(earlier.id()) ? earlier.id() : hub.clientId();
    StreamClient client =
        new StreamClient(clientId, address, agent, plan.channel(), now, sources, earlier);
    planClientChaos(client, now);
    clients.put(client.id, client);
    synchronized (this) {
      lastConsumer = now;
    }
    hub.noted(this, earlier == null ? "CONNECTED" : "RECONNECTED", client, null);
    return client;
  }

  private void planClientChaos(StreamClient client, Instant now) {
    StreamChaos chaos = plan.chaos();
    if (chaos.on(StreamChaosKind.DISCONNECTS)) {
      long every = Math.max(chaos.disconnectEveryMinutes(), 1) * 60_000L;
      // Somewhere between half and all of the interval, so clients do not all drop together.
      client.dropAt = now.plusMillis(every / 2 + (long) (chaosRandom.nextDouble() * every / 2));
    } else {
      client.dropAt = null;
    }
    client.expiresAt =
        chaos.on(StreamChaosKind.TOKEN_EXPIRY)
            ? client.connectedAt.plus(minutes(chaos.tokenMinutes()))
            : null;
  }

  /** The events after this one still kept, oldest first, for a client that resumes. */
  synchronized List<Frame> since(long lastSeq) {
    List<Frame> missed = new ArrayList<>();
    for (Frame frame : ring) {
      if (frame.seq() > lastSeq) {
        missed.add(frame);
      }
    }
    return missed;
  }

  /** A client's connection ended, by its side or ours. */
  void disconnected(StreamClient client, @Nullable StreamChaosKind chaos) {
    if (clients.remove(client.id, client)) {
      Instant now = hub.now();
      client.note(now, com.darvybm.mockupapi.model.enums.StreamClientEventKind.DROPPED, chaos);
      dropped.put(who(client.address, client.agent), client.earlier(now));
      hub.noted(this, "DISCONNECTED", client, chaos);
    }
  }

  /** Drops a client on purpose: by hand, or as chaos. */
  void drop(StreamClient client, int code, String reason, @Nullable StreamChaosKind chaos) {
    client.close(code, reason);
    disconnected(client, chaos);
  }

  private void closeAll(int code, String reason) {
    for (StreamClient client : List.copyOf(clients.values())) {
      drop(client, code, reason, null);
    }
  }

  /** Connection chaos that is due: clients dropped, all at once, stalls and tokens ended. */
  void connectionChaos(Instant now) {
    StreamChaos chaos = plan.chaos();
    if (chaos.active().isEmpty() || plan.status() != StreamStatus.RUNNING) {
      return;
    }
    for (StreamClient client : List.copyOf(clients.values())) {
      Instant expires = client.expiresAt;
      Instant drops = client.dropAt;
      if (expires != null && !now.isBefore(expires)) {
        drop(client, StreamClient.TOKEN_EXPIRED, "Token expired", StreamChaosKind.TOKEN_EXPIRY);
      } else if (drops != null && !now.isBefore(drops)) {
        refusedUntil.put(
            who(client.address, client.agent),
            now.plusSeconds(Math.max(chaos.disconnectSeconds(), 0)));
        drop(client, StreamClient.GOING_AWAY, "Connection dropped", StreamChaosKind.DISCONNECTS);
      }
    }
    synchronized (this) {
      if (nextMass != null && !now.isBefore(nextMass)) {
        nextMass = now.plus(minutes(chaos.massEveryMinutes()));
        for (StreamClient client : List.copyOf(clients.values())) {
          drop(
              client,
              StreamClient.GOING_AWAY,
              "Every client dropped",
              StreamChaosKind.MASS_DISCONNECT);
        }
      }
      if (nextStall != null && !now.isBefore(nextStall)) {
        nextStall = now.plus(minutes(chaos.stallEveryMinutes()));
        stalledUntil = now.plusSeconds(Math.max(chaos.stallSeconds(), 0));
        hub.noted(this, "STALLED", null, StreamChaosKind.SLOW_CONSUMER);
      }
    }
    dropped.values().removeIf(earlier -> earlier.droppedAt().plus(REMEMBER_DROPPED).isBefore(now));
  }

  // ------------------------------------------------------------------ recordings

  /** A recording in progress: its events as NDJSON lines, kept until it ends. */
  static final class Recording {

    final UUID id;
    final Instant startedAt;
    private final StringBuilder lines = new StringBuilder();
    private int events;

    Recording(UUID id, Instant startedAt) {
      this.id = id;
      this.startedAt = startedAt;
    }

    void add(Frame frame, StreamHub hub) {
      Map<String, Object> line = new LinkedHashMap<>();
      line.put("at", frame.at().toString());
      line.put("event", frame.event());
      lines.append(hub.json(line)).append('\n');
      events++;
    }

    boolean full(Instant now) {
      return events >= com.darvybm.mockupapi.model.entity.StreamRecording.MAX_EVENTS
          || !now.isBefore(
              startedAt.plusSeconds(
                  com.darvybm.mockupapi.model.entity.StreamRecording.MAX_SECONDS));
    }

    int events() {
      return events;
    }

    String content() {
      return lines.toString();
    }
  }

  synchronized boolean startRecording(UUID recordingId, Instant now) {
    if (recording != null) {
      return false;
    }
    recording = new Recording(recordingId, now);
    lastConsumer = now;
    return true;
  }

  /** Ends the recording in progress by hand; false when it is not the one recording. */
  boolean stopRecording(UUID recordingId) {
    Recording own;
    synchronized (this) {
      own = recording;
      if (own == null || !own.id.equals(recordingId)) {
        return false;
      }
      recording = null;
    }
    hub.saveRecording(own, hub.now(), StreamRecordingStopper.USER);
    return true;
  }

  /** Events of the recording in progress, or -1 when it is not this one. */
  synchronized int recorded(UUID recordingId) {
    Recording own = recording;
    return own != null && own.id.equals(recordingId) ? own.events() : -1;
  }

  /** Ends a recording that reached its time while the stream sent nothing. */
  void recordingTimeout(Instant now) {
    Recording own;
    synchronized (this) {
      own = recording;
      if (own == null || !own.full(now)) {
        return;
      }
      recording = null;
    }
    hub.saveRecording(own, now, StreamRecordingStopper.LIMIT);
  }

  // ------------------------------------------------------------------ what is counted

  /** What the consoles are told each second. */
  record Metrics(
      Instant at,
      StreamStatus status,
      int clients,
      long perSecond,
      long eventsPerMinute,
      long eventsToday,
      @Nullable Double point,
      @Nullable StreamRun run,
      @Nullable StreamPlayback playback) {}

  /** Closes the second: its count, the chart's new point, today's total. */
  synchronized Metrics second(Instant now) {
    LocalDate day = hub.today(now);
    if (!day.equals(today)) {
      today = day;
      eventsToday = second;
    }
    window[windowAt] = second;
    windowAt = (windowAt + 1) % window.length;
    windowFilled = Math.min(windowFilled + 1, window.length);
    long sum = 0;
    for (long count : window) {
      sum += count;
    }
    long perMinute = windowFilled < window.length ? Math.round(sum * 60.0 / windowFilled) : sum;
    Double point = null;
    if (plan.definition().chartField() == null) {
      point = (double) second;
    } else if (chartCount > 0) {
      point = Math.round(chartSum / chartCount * 100) / 100.0;
    }
    if (point != null) {
      if (chart.size() >= CHART) {
        chart.pollFirst();
      }
      chart.addLast(point);
    }
    long perSecond = second;
    second = 0;
    chartSum = 0;
    chartCount = 0;
    return new Metrics(
        now,
        plan.status(),
        clients.size(),
        perSecond,
        perMinute,
        eventsToday,
        point,
        run(now),
        playback());
  }

  synchronized List<Double> chart() {
    return List.copyOf(chart);
  }

  synchronized long eventsToday(Instant now) {
    return hub.today(now).equals(today) ? eventsToday : 0;
  }

  synchronized @Nullable StreamRun run(Instant now) {
    return plan.definition().rhythm().stop() == null
        ? null
        : new StreamRun(runSent, Math.round(runSeconds * 10) / 10.0, now, runFinished);
  }

  synchronized @Nullable StreamPlayback playback() {
    Plan own = plan;
    StreamReplay replay = own.definition().replay();
    if (own.source() != StreamSource.REPLAY || replay == null) {
      return null;
    }
    double total = Math.max(own.definition().totalPerMinute(own.source()), 0.1);
    double passSeconds =
        replay.timing() == StreamReplayTiming.ORIGINAL && replay.durationSeconds() != null
            ? replay.durationSeconds() / (double) Math.max(replay.speed(), 1)
            : replay.events() / total * 60;
    return new StreamPlayback(passStartedAt, pass, passSeconds, playbackFinished);
  }

  /** The events a console has not seen yet, at most a batch, and how many it missed. */
  synchronized @Nullable List<Frame> takeBatch(long[] skipped) {
    if (batch.isEmpty() && batchSkipped == 0) {
      return null;
    }
    List<Frame> taken = List.copyOf(batch);
    batch.clear();
    skipped[0] = batchSkipped;
    batchSkipped = 0;
    return taken;
  }

  /** The last events, newest last, for a console that just opened. */
  synchronized List<Frame> lastFrames(int count) {
    List<Frame> last = new ArrayList<>(Math.min(count, ring.size()));
    Iterator<Frame> iterator = ring.descendingIterator();
    while (iterator.hasNext() && last.size() < count) {
      last.add(iterator.next());
    }
    return last.reversed();
  }
}
