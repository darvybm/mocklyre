package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.model.entity.MockStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes what a stream keeps as JSON, and the events it plays back. */
@Component
@RequiredArgsConstructor
public class StreamJson {

  private static final TypeReference<LinkedHashMap<String, Object>> OBJECT =
      new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, Map<String, Object>>> OBJECTS =
      new TypeReference<>() {};
  private static final TypeReference<List<Map<String, Object>>> OBJECT_LIST =
      new TypeReference<>() {};
  private static final TypeReference<List<Double>> NUMBERS = new TypeReference<>() {};

  private final JsonMapper mapper;

  public JsonMapper mapper() {
    return mapper;
  }

  public String write(Object value) {
    return mapper.writeValueAsString(value);
  }

  public StreamDefinition definition(MockStream stream) {
    return mapper.readValue(stream.getDefinitionJson(), StreamDefinition.class);
  }

  public Map<String, Object> sample(MockStream stream) {
    return mapper.readValue(stream.getSampleJson(), OBJECT);
  }

  public Map<String, Map<String, Object>> noticeSamples(MockStream stream) {
    return mapper.readValue(stream.getNoticeSamplesJson(), OBJECTS);
  }

  public List<Double> recent(MockStream stream) {
    return mapper.readValue(stream.getRecentJson(), NUMBERS);
  }

  public @Nullable StreamRun run(MockStream stream) {
    return stream.getRunJson() == null
        ? null
        : mapper.readValue(stream.getRunJson(), StreamRun.class);
  }

  public @Nullable StreamPlayback playback(MockStream stream) {
    return stream.getPlaybackJson() == null
        ? null
        : mapper.readValue(stream.getPlaybackJson(), StreamPlayback.class);
  }

  /** A JSON array of objects. */
  public List<Map<String, Object>> objects(String text) {
    return mapper.readValue(text, OBJECT_LIST);
  }

  /** The first event of a recording as downloaded, or null when it has none. */
  public @Nullable Map<String, Object> firstRecorded(String content) {
    return content
        .lines()
        .filter(line -> !line.isBlank())
        .findFirst()
        .map(this::object)
        .map(entry -> entry.get("event") instanceof Map<?, ?> map ? cast(map) : null)
        .orElse(null);
  }

  /** A JSON object, or null when the text is not one. */
  public @Nullable Map<String, Object> object(String text) {
    try {
      JsonNode node = mapper.readTree(text);
      return node != null && node.isObject() ? mapper.convertValue(node, OBJECT) : null;
    } catch (JacksonException e) {
      return null;
    }
  }

  /** The events of an uploaded file as stored: one {"t", "event"} per line. */
  List<Plan.Timed> storedEvents(String content) {
    List<Plan.Timed> events = new ArrayList<>();
    content
        .lines()
        .filter(line -> !line.isBlank())
        .forEach(line -> {
          Map<String, Object> entry = mapper.readValue(line, OBJECT);
          Object at = entry.get("t");
          Object event = entry.get("event");
          if (event instanceof Map<?, ?> map) {
            events.add(
                new Plan.Timed(at instanceof Number number ? number.longValue() : null, cast(map)));
          }
        });
    return List.copyOf(events);
  }

  /** The events of a recording as downloaded: one {"at", "event"} per line. */
  List<Plan.Timed> recordedEvents(String content) {
    List<Plan.Timed> events = new ArrayList<>();
    content
        .lines()
        .filter(line -> !line.isBlank())
        .forEach(line -> {
          Map<String, Object> entry = mapper.readValue(line, OBJECT);
          if (entry.get("event") instanceof Map<?, ?> map) {
            events.add(new Plan.Timed(StreamTimes.epochMillis(entry.get("at")), cast(map)));
          }
        });
    return List.copyOf(events);
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> cast(Map<?, ?> map) {
    return (Map<String, Object>) map;
  }
}
