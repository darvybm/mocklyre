package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.model.entity.AuthSettings;
import com.darvybm.mockupapi.model.enums.DataLocale;
import com.darvybm.mockupapi.model.enums.NamingConvention;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A stream as the live side runs it: its settings and what it reads, copied out of the database
 * once per change so sending events never touches it.
 *
 * @param resource the resource it reads, when its source is RESOURCE and the resource exists
 * @param replay the events it plays back, when its source is REPLAY and they exist
 */
record Plan(
    UUID id,
    UUID projectId,
    String publicId,
    String path,
    StreamChannel channel,
    StreamStatus status,
    StreamSource source,
    String controlKey,
    StreamDefinition definition,
    long version,
    DataLocale locale,
    NamingConvention naming,
    ProjectContext context,
    AuthSettings auth,
    List<Double> recent,
    @Nullable StreamRun run,
    @Nullable StreamPlayback playback,
    @Nullable ResourceData resource,
    @Nullable List<Timed> replay) {

  /** What a stream reads of a resource: how its records are made, and the records now. */
  record ResourceData(
      UUID id, String idField, List<ResourceFieldDto> fields, List<Map<String, Object>> records) {}

  /** A played-back event, with its time in epoch milliseconds when it carries one. */
  record Timed(@Nullable Long at, Map<String, Object> event) {}

  /** Whether running it needs a new generator: what makes the events changed. */
  boolean remakes(Plan before) {
    return !definition.equals(before.definition)
        || source != before.source
        || !locale.equals(before.locale)
        || naming != before.naming
        || resource != before.resource
        || replay != before.replay;
  }
}
