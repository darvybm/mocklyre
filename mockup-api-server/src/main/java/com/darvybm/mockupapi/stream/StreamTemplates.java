package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The templates a stream of its own fields starts from: the same ones the app offers (exported from
 * its stream-templates.ts to streams/templates.json).
 */
@Component
public class StreamTemplates {

  /** The shape of a template's chart: a slow wave or a random walk, noise and the odd spike. */
  public record Signal(
      double base,
      double swing,
      double noise,
      @Nullable Boolean walk,
      @Nullable Integer spikeEvery,
      @Nullable Double spike,
      @Nullable Boolean integer) {}

  public record Template(
      String icon,
      String chartField,
      @Nullable String unit,
      Signal signal,
      List<ResourceFieldDto> fields,
      StreamEmitter emitter) {}

  /** What a stream charts when it counts events: a handful a second. */
  public static final Signal COUNT = new Signal(6, 2, 2, null, null, null, true);

  private final Map<StreamTemplate, Template> templates = new EnumMap<>(StreamTemplate.class);

  public StreamTemplates(JsonMapper jsonMapper) throws IOException {
    try (InputStream in = getClass().getResourceAsStream("/streams/templates.json")) {
      if (in == null) {
        throw new IllegalStateException("streams/templates.json is missing");
      }
      templates.putAll(
          jsonMapper.readValue(in, new TypeReference<Map<StreamTemplate, Template>>() {}));
    }
    for (StreamTemplate template : StreamTemplate.values()) {
      if (!templates.containsKey(template)) {
        throw new IllegalStateException("No template " + template + " in streams/templates.json");
      }
    }
  }

  public Template of(StreamTemplate template) {
    return templates.get(template);
  }

  /** A series of this shape, as the app's seriesOf: where a new stream's chart starts. */
  public static List<Double> series(
      Signal signal, int length, java.util.random.RandomGenerator random) {
    double level = signal.base();
    Double[] values = new Double[length];
    for (int index = 0; index < length; index++) {
      level =
          Boolean.TRUE.equals(signal.walk())
              ? level + between(random, -signal.swing(), signal.swing())
              : signal.base() + signal.swing() * Math.sin(index / 6.0);
      Integer every = signal.spikeEvery();
      boolean spike = every != null && every > 0 && index % every == every - 3;
      double value =
          level
              + between(random, -signal.noise(), signal.noise())
              + (spike && signal.spike() != null ? signal.spike() : 0);
      values[index] =
          Boolean.TRUE.equals(signal.integer())
              ? (double) Math.max(0, Math.round(value))
              : Math.round(value * 100) / 100.0;
    }
    return List.of(values);
  }

  private static double between(java.util.random.RandomGenerator random, double min, double max) {
    return min + random.nextDouble() * (max - min);
  }
}
