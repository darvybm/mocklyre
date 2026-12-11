package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.response.StreamSourceRow;
import com.darvybm.mockupapi.dto.response.StreamSourcesPage;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamNoticeTrigger;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.dto.stream.StreamStateHold;
import com.darvybm.mockupapi.dto.stream.StreamStateValue;
import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.StreamNoticeKind;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.service.ResourceData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Events and sources made outside a running stream: the examples a stream shows, the event the
 * editor previews from fields not saved yet, its sources, and the chart a stream starts with.
 */
@Component
@RequiredArgsConstructor
public class StreamPreviews {

  /** Points of a chart. */
  public static final int CHART_POINTS = LiveStream.CHART;

  /** Minutes a preview's live values are taken over, as in the app. */
  private static final int PREVIEW_MINUTES = 60;

  private final RecordGenerator generator;
  private final ResourceData resourceData;

  /** One regular event as the stream sends it, from the first state that sends. */
  public Map<String, Object> sample(
      UUID projectId, DataLocale locale, StreamDefinition definition) {
    StreamEmitter emitter = definition.emitter();
    StreamSourceState state =
        emitter.states().stream().filter(candidate -> !candidate.silent()).findFirst().orElse(null);
    String type = definition.notices().isEmpty() ? null : definition.eventName();
    return made(projectId, locale, definition, state, List.of(), type);
  }

  /** One event of each notice, by name, in the state it is sent in. */
  public Map<String, Map<String, Object>> noticeSamples(
      UUID projectId, DataLocale locale, StreamDefinition definition) {
    Map<String, Map<String, Object>> samples = new LinkedHashMap<>();
    for (StreamNotice notice : definition.notices()) {
      samples.put(
          notice.name(),
          made(
              projectId,
              locale,
              definition,
              stateOf(definition.emitter(), notice.trigger()),
              notice.fields(),
              notice.name()));
    }
    return samples;
  }

  private Map<String, Object> made(
      UUID projectId,
      DataLocale locale,
      StreamDefinition definition,
      @Nullable StreamSourceState state,
      List<ResourceFieldDto> extra,
      @Nullable String type) {
    StreamEmitter emitter = definition.emitter();
    int count = definition.sources(StreamSource.FIELDS);
    int index = ThreadLocalRandom.current().nextInt(count);
    EventMaker maker =
        new EventMaker(definition, generator, idsOf(projectId), locale, new Random(), count);
    double minutes = previewMinute();
    return maker.event(
        index,
        emitter.enabled() ? state : null,
        name -> liveValue(emitter, index, state, name, minutes),
        extra,
        type,
        null);
  }

  /**
   * The event the editor shows for fields not saved yet. With a position, that source's event at
   * the start of its preview, the same each time; without one, any source now.
   */
  public Map<String, Object> preview(
      UUID projectId,
      DataLocale locale,
      List<ResourceFieldDto> fields,
      int entityCount,
      @Nullable StreamEmitter emitter,
      @Nullable Map<String, List<String>> fieldStates,
      @Nullable Integer position) {
    StreamEmitter own = emitter == null ? StreamEmitter.NONE : emitter;
    int count = own.enabled() ? Math.max(entityCount, 1) : 1;
    StreamDefinition definition =
        new StreamDefinition(
            count,
            60,
            own,
            fields,
            fieldStates,
            List.of(),
            StreamDefinition.DEFAULT_TYPE_FIELD,
            StreamDefinition.DEFAULT_EVENT_NAME,
            null,
            null,
            null,
            null,
            null,
            com.darvybm.mockupapi.dto.stream.StreamRhythm.around(60),
            null,
            null);
    int index;
    Random random;
    double minutes;
    if (position == null) {
      index = ThreadLocalRandom.current().nextInt(count);
      random = new Random();
      minutes = previewMinute();
    } else {
      index = Math.min(position, count - 1);
      random = new Random((long) SourceMath.sourceSeed(index, own.seed()) + 1);
      minutes = 0;
    }
    StreamSourceState state =
        position == null
            ? SourceMath.stateAt(own, index, System.currentTimeMillis() / 60_000.0)
            : SourceMath.stateAt(own, index, 0);
    EventMaker maker =
        new EventMaker(definition, generator, idsOf(projectId), locale, random, count);
    return maker.event(
        index, state, name -> liveValue(own, index, state, name, minutes), List.of(), null, null);
  }

  /** A page of the sources a stream would make: ids, traits and where live values start. */
  public StreamSourcesPage sources(
      UUID projectId,
      DataLocale locale,
      StreamEmitter emitter,
      int entityCount,
      @Nullable String query,
      int page,
      int size) {
    int count = Math.max(1, Math.min(entityCount, 1000));
    String wanted = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
    List<Integer> matching = new ArrayList<>();
    for (int index = 0; index < count; index++) {
      if (emitter.sourceId(index).toLowerCase(Locale.ROOT).contains(wanted)) {
        matching.add(index);
      }
    }
    StreamDefinition definition =
        new StreamDefinition(
            count,
            60,
            emitter,
            List.of(),
            Map.of(),
            List.of(),
            StreamDefinition.DEFAULT_TYPE_FIELD,
            StreamDefinition.DEFAULT_EVENT_NAME,
            null,
            null,
            null,
            null,
            null,
            com.darvybm.mockupapi.dto.stream.StreamRhythm.around(60),
            null,
            null);
    EventMaker maker =
        new EventMaker(definition, generator, idsOf(projectId), locale, new Random(), count);
    List<StreamSourceRow> rows = new ArrayList<>();
    int from = (int) Math.min((long) page * size, matching.size());
    int to = Math.min(from + size, matching.size());
    for (int index : matching.subList(from, to)) {
      Map<String, Object> values = new LinkedHashMap<>(maker.traitsOf(index));
      Map<String, Object> pinned = emitter.pinnedOf(index);
      double seed = SourceMath.sourceSeed(index, emitter.seed());
      for (StreamStateValue value : emitter.state()) {
        values.put(value.name(), SourceMath.startOf(value, seed, pinned.get(value.name())));
      }
      rows.add(new StreamSourceRow(index + 1, emitter.sourceId(index), values));
    }
    return new StreamSourcesPage(rows, matching.size());
  }

  /**
   * The chart a stream starts with: a field's wave or walk, a spread around its example, or a count
   * of events when it charts none.
   */
  public List<Double> recent(@Nullable ResourceFieldDto charted, @Nullable Object sample) {
    return StreamTemplates.series(signalOf(charted, sample), CHART_POINTS, new Random());
  }

  public List<Double> recent(StreamTemplates.Signal signal) {
    return StreamTemplates.series(signal, CHART_POINTS, new Random());
  }

  static StreamTemplates.Signal signalOf(
      @Nullable ResourceFieldDto field, @Nullable Object sample) {
    if (field == null) {
      return StreamTemplates.COUNT;
    }
    if (EventMaker.WAVE.equals(field.generator())) {
      double spikeEvery = arg(field, 3, 0);
      return new StreamTemplates.Signal(
          arg(field, 0, 50),
          arg(field, 1, 10),
          arg(field, 2, 2),
          null,
          spikeEvery == 0 ? null : (int) spikeEvery,
          arg(field, 4, 0),
          null);
    }
    if (EventMaker.WALK.equals(field.generator())) {
      return new StreamTemplates.Signal(
          arg(field, 0, 100), arg(field, 1, 2), arg(field, 2, 1), true, null, null, null);
    }
    double base = sample instanceof Number number ? number.doubleValue() : 50;
    double swing = Math.abs(base) * 0.1;
    double noise = Math.abs(base) * 0.05;
    return new StreamTemplates.Signal(
        base,
        swing == 0 ? 5 : swing,
        noise == 0 ? 2 : noise,
        null,
        null,
        null,
        field.type() == FieldType.INTEGER);
  }

  private static double arg(ResourceFieldDto field, int index, double fallback) {
    List<?> args = field.args();
    return args != null && index < args.size() && args.get(index) instanceof Number number
        ? number.doubleValue()
        : fallback;
  }

  /**
   * The state a notice's example is taken in: the one it enters, or where the one it leaves goes
   * next; none for the rest.
   */
  private static @Nullable StreamSourceState stateOf(
      StreamEmitter emitter, StreamNoticeTrigger trigger) {
    if (trigger.states().isEmpty()) {
      return null;
    }
    StreamSourceState named = named(emitter, trigger.states().getFirst());
    if (trigger.kind() == StreamNoticeKind.ENTER) {
      return named;
    }
    if (trigger.kind() == StreamNoticeKind.EXIT && named != null && !named.next().isEmpty()) {
      return named(emitter, named.next().getFirst().to());
    }
    return null;
  }

  private static @Nullable StreamSourceState named(StreamEmitter emitter, String name) {
    return emitter.states().stream()
        .filter(state -> state.name().equals(name))
        .findFirst()
        .orElse(null);
  }

  private static @Nullable Double liveValue(
      StreamEmitter emitter,
      int index,
      @Nullable StreamSourceState state,
      String name,
      double minutes) {
    if (state != null) {
      for (StreamStateHold hold : state.hold()) {
        if (hold.value().equals(name)) {
          return hold.to();
        }
      }
    }
    for (StreamStateValue value : emitter.state()) {
      if (value.name().equals(name)) {
        return new SourceMath.Level(
                value,
                SourceMath.sourceSeed(index, emitter.seed()),
                emitter.pinnedOf(index).get(name))
            .at(minutes);
      }
    }
    return null;
  }

  private static double previewMinute() {
    return (System.currentTimeMillis() / 60_000.0) % PREVIEW_MINUTES;
  }

  private RecordGenerator.IdsOf idsOf(UUID projectId) {
    RecordGenerator.IdsOf ids = resourceData.idsOf(projectId);
    return path -> {
      try {
        return ids.apply(path);
      } catch (RuntimeException e) {
        return List.of();
      }
    };
  }
}
