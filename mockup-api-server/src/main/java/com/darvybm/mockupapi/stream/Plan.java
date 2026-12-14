package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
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
 * @param scenario what the active scenario changes in it, when it changes something
 * @param ignoreOwnChaos whether the active scenario leaves out the stream's own chaos
 * @param dataset the records it reads and points to: the real ones, or the active scenario's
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
    @Nullable List<Timed> replay,
    @Nullable ScenarioStreamOverride scenario,
    boolean ignoreOwnChaos,
    UUID dataset) {

  /** The chaos it runs with: its own, or none while the active scenario leaves it out. */
  StreamChaos chaos() {
    return ignoreOwnChaos ? StreamChaos.NONE : definition.chaos();
  }

  /**
   * What a stream reads of a resource: how its records are made, and records now, taken from a
   * dataset: the real records, or those of the active scenario.
   *
   * @param records a sample of the records: all of them, or as many as {@link
   *     StreamStore#SAMPLE_RECORDS} spread over the whole list
   * @param largestId the largest whole-number id among all the records, 0 when there is none
   */
  record ResourceData(
      UUID id,
      String idField,
      List<ResourceFieldDto> fields,
      List<Map<String, Object>> records,
      long largestId,
      UUID dataset) {}

  /** A played-back event, with its time in epoch milliseconds when it carries one. */
  record Timed(@Nullable Long at, Map<String, Object> event) {}

  /** Whether running it needs a new generator: what makes the events changed. */
  boolean remakes(Plan before) {
    return !definition.equals(before.definition)
        || source != before.source
        || !locale.equals(before.locale)
        || naming != before.naming
        || resource != before.resource
        || replay != before.replay
        || !dataset.equals(before.dataset);
  }
}
