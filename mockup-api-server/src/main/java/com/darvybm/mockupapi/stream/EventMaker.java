package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.datagen.RecordGenerator;
import com.darvybm.mockupapi.datagen.RecordGenerator.IdsOf;
import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamSourceState;
import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.FieldType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import net.datafaker.Faker;
import org.jspecify.annotations.Nullable;

/**
 * Makes a stream's events from its own fields: values from their generators, and from the source
 * that sends each event its id, traits, state and live values. Live, the moving values of
 * stream.wave and stream.walk follow on from one event to the next. Not thread-safe: each stream
 * makes its events on one thread at a time.
 */
final class EventMaker {

  static final String SOURCE_ID = "source.id";
  static final String SOURCE_TRAIT = "source.trait";
  static final String SOURCE_STATE = "source.state";
  static final String SOURCE_STATUS = "source.status";
  static final String WAVE = "stream.wave";
  static final String WALK = "stream.walk";

  /** Seconds a stream.wave takes from one peak to the next, live. */
  static final double WAVE_SECONDS = 60;

  /** How strongly a stream.walk is pulled back towards its base on each step. */
  private static final double WALK_PULL = 0.01;

  private final StreamDefinition definition;
  private final RecordGenerator generator;
  private final IdsOf idsOf;
  private final Faker faker;
  private final Random random;
  private final Faker traitFaker;
  private final Random traitRandom;
  private final @Nullable Map<String, Object>[] traits;
  private final Map<String, Double> walks = new HashMap<>();

  /**
   * @param random where values are drawn from: seeded, the same events come out each time
   */
  @SuppressWarnings("unchecked")
  EventMaker(
      StreamDefinition definition,
      RecordGenerator generator,
      IdsOf idsOf,
      DataLocale locale,
      Random random,
      int sources) {
    this.definition = definition;
    this.generator = generator;
    this.idsOf = idsOf;
    this.random = random;
    this.faker = RecordGenerator.faker(locale, random);
    this.traitRandom = new Random(0);
    this.traitFaker = RecordGenerator.faker(locale, traitRandom);
    this.traits = new Map[Math.max(sources, 1)];
  }

  StreamDefinition definition() {
    return definition;
  }

  Random random() {
    return random;
  }

  /** The source at a position, from 0: what never changes about it, made from its own seed. */
  Map<String, Object> traitsOf(int index) {
    StreamEmitter emitter = definition.emitter();
    if (emitter.traits().isEmpty()) {
      return Map.of();
    }
    if (index < traits.length && traits[index] != null) {
      return traits[index];
    }
    traitRandom.setSeed((long) SourceMath.sourceSeed(index, emitter.seed()));
    Map<String, Object> made =
        new LinkedHashMap<>(generator.one(emitter.traits(), traitFaker, idsOf));
    Map<String, Object> pinned = emitter.pinnedOf(index);
    for (ResourceFieldDto trait : emitter.traits()) {
      if (pinned.containsKey(trait.name())) {
        made.put(trait.name(), pinned.get(trait.name()));
      }
    }
    if (index < traits.length) {
      traits[index] = made;
    }
    return made;
  }

  /**
   * One event, sent by the source at a position.
   *
   * @param state the state the source is in, or null without states
   * @param valueOf the source's live values as they are now, by name
   * @param extra a notice's own fields, after the common ones
   * @param type what the type field says, when the stream has notices
   * @param seconds seconds since the stream started, for moving values; null for values drawn at
   *     any moment, as previews have
   */
  Map<String, Object> event(
      int index,
      @Nullable StreamSourceState state,
      Function<String, @Nullable Double> valueOf,
      List<ResourceFieldDto> extra,
      @Nullable String type,
      @Nullable Double seconds) {
    List<ResourceFieldDto> fields = definition.fields();
    if (!extra.isEmpty()) {
      fields = new ArrayList<>(fields);
      fields.addAll(extra);
    }
    Map<String, Object> made = new LinkedHashMap<>(generator.one(fields, faker, idsOf));
    Fill fill = new Fill(index, state, valueOf, seconds);
    fill.fields(fields, made, "");
    StreamEmitter emitter = definition.emitter();
    if (state != null && emitter.enabled()) {
      definition
          .fieldStates()
          .forEach((name, states) -> {
            if (made.containsKey(name) && !states.contains(state.name())) {
              made.put(name, null);
            }
          });
    }
    if (type == null || definition.notices().isEmpty()) {
      return made;
    }
    Map<String, Object> named = new LinkedHashMap<>();
    named.put(definition.typeField(), type);
    made.forEach((name, value) -> {
      if (!name.equals(definition.typeField())) {
        named.put(name, value);
      }
    });
    return named;
  }

  /** What fills the fields that take their value from the source or move over time. */
  private final class Fill {

    private final int index;
    private final @Nullable StreamSourceState state;
    private final Function<String, @Nullable Double> valueOf;
    private final @Nullable Double seconds;

    Fill(
        int index,
        @Nullable StreamSourceState state,
        Function<String, @Nullable Double> valueOf,
        @Nullable Double seconds) {
      this.index = index;
      this.state = state;
      this.valueOf = valueOf;
      this.seconds = seconds;
    }

    void fields(List<ResourceFieldDto> fields, Map<String, Object> target, String prefix) {
      for (ResourceFieldDto field : fields) {
        String generator = field.generator();
        if (generator != null) {
          switch (generator) {
            case SOURCE_ID -> target.put(field.name(), definition.emitter().sourceId(index));
            case SOURCE_TRAIT -> target.put(field.name(), traitsOf(index).get(text(field)));
            case SOURCE_STATUS -> target.put(field.name(), state == null ? null : state.name());
            case SOURCE_STATE -> target.put(field.name(), typed(field, valueOf.apply(text(field))));
            case WAVE -> {
              if (seconds != null) {
                target.put(field.name(), wave(field, seconds));
              }
            }
            case WALK -> {
              if (seconds != null) {
                target.put(field.name(), walk(field, prefix + field.name()));
              }
            }
            default -> {
              // Made by its generator already.
            }
          }
        }
        Object value = target.get(field.name());
        if (field.type() == FieldType.OBJECT
            && field.fields() != null
            && value instanceof Map<?, ?> map) {
          fields(field.fields(), cast(map), prefix + field.name() + ".");
        } else if (field.type() == FieldType.ARRAY
            && field.items() != null
            && field.items().fields() != null
            && value instanceof List<?> items) {
          for (Object item : items) {
            if (item instanceof Map<?, ?> map) {
              fields(field.items().fields(), cast(map), prefix + field.name() + "[].");
            }
          }
        }
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cast(Map<?, ?> map) {
    return (Map<String, Object>) map;
  }

  private static @Nullable String text(ResourceFieldDto field) {
    return !field.args().isEmpty() && field.args().getFirst() instanceof String name ? name : null;
  }

  /** A live value as the field's type: whole for an INTEGER field. */
  private static @Nullable Object typed(ResourceFieldDto field, @Nullable Double value) {
    if (value == null) {
      return null;
    }
    if (field.type() == FieldType.INTEGER) {
      return Math.round(value);
    }
    return value;
  }

  private static double arg(ResourceFieldDto field, int index, double fallback) {
    return index < field.args().size() && field.args().get(index) instanceof Number number
        ? number.doubleValue()
        : fallback;
  }

  /** A wave around its base that takes a minute from peak to peak, with noise and spikes. */
  private double wave(ResourceFieldDto field, double seconds) {
    double base = arg(field, 0, 50);
    double swing = arg(field, 1, 10) * Math.sin(seconds / WAVE_SECONDS * Math.PI * 2);
    double noise = arg(field, 2, 2) * (random.nextDouble() * 2 - 1);
    int every = (int) Math.round(arg(field, 3, 0));
    double spike = every > 0 && random.nextInt(every) == 0 ? arg(field, 4, 0) : 0;
    return rounded(field, base + swing + noise + spike);
  }

  /** A random walk from its base, a step each event, gently pulled back towards the base. */
  private double walk(ResourceFieldDto field, String path) {
    double base = arg(field, 0, 100);
    double level = walks.getOrDefault(path, base);
    level += arg(field, 1, 2) * (random.nextDouble() * 2 - 1);
    level += (base - level) * WALK_PULL;
    walks.put(path, level);
    return rounded(field, level + arg(field, 2, 1) * (random.nextDouble() * 2 - 1));
  }

  private static double rounded(ResourceFieldDto field, double value) {
    return field.type() == FieldType.INTEGER ? Math.round(value) : Math.round(value * 100) / 100.0;
  }
}
