package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Everything that makes a stream's events, as stored with it: its own fields and source, notices,
 * the resource or replay it reads instead, its rhythm and chaos. Its fields stay while it reads a
 * resource or plays events back, so switching back restores them.
 */
public record StreamDefinition(
    int entityCount,
    int eventsPerMinute,
    StreamEmitter emitter,
    List<ResourceFieldDto> fields,
    Map<String, List<String>> fieldStates,
    List<StreamNotice> notices,
    String typeField,
    String eventName,
    @Nullable String resourcePath,
    @Nullable StreamResourceMode resourceMode,
    @Nullable StreamReplay replay,
    @Nullable String chartField,
    @Nullable String unit,
    StreamRhythm rhythm,
    StreamChaos chaos,
    @Nullable Integer seed) {

  public static final String DEFAULT_TYPE_FIELD = "type";
  public static final String DEFAULT_EVENT_NAME = "update";

  public StreamDefinition {
    fields = fields == null ? List.of() : List.copyOf(fields);
    fieldStates = fieldStates == null ? Map.of() : Map.copyOf(fieldStates);
    notices = notices == null ? List.of() : List.copyOf(notices);
    emitter = emitter == null ? StreamEmitter.NONE : emitter;
    chaos = chaos == null ? StreamChaos.NONE : chaos;
  }

  /** The same definition reading the resource at another path. */
  public StreamDefinition withResourcePath(String path) {
    return new StreamDefinition(
        entityCount,
        eventsPerMinute,
        emitter,
        fields,
        fieldStates,
        notices,
        typeField,
        eventName,
        path,
        resourceMode,
        replay,
        chartField,
        unit,
        rhythm,
        chaos,
        seed);
  }

  /** How many sources send: one unless the stream makes its own events with sources on. */
  public int sources(StreamSource source) {
    return source == StreamSource.FIELDS && emitter.enabled() ? Math.max(entityCount, 1) : 1;
  }

  /** The whole stream's base rate, all its sources together. */
  public int totalPerMinute(StreamSource source) {
    if (source == StreamSource.REPLAY
        && replay != null
        && replay.timing() == com.darvybm.mockupapi.model.enums.StreamReplayTiming.ORIGINAL
        && replay.durationSeconds() != null
        && replay.durationSeconds() > 0) {
      return (int) Math.round(replay.events() * 60.0 / replay.durationSeconds() * replay.speed());
    }
    return eventsPerMinute * rhythm.factor(entityCount);
  }
}
