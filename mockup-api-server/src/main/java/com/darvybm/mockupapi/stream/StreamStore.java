package com.darvybm.mockupapi.stream;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.model.entity.AuthSettings;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.MockScenario;
import com.darvybm.mockupapi.model.entity.MockStream;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.StreamRecording;
import com.darvybm.mockupapi.model.enums.StreamRecordingStatus;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
import com.darvybm.mockupapi.model.enums.StreamReplayFrom;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.repository.StreamRecordingRepository;
import com.darvybm.mockupapi.repository.StreamReplayFileRepository;
import com.darvybm.mockupapi.scenario.ScenarioJson;
import com.darvybm.mockupapi.scenario.ScenarioLookup;
import com.darvybm.mockupapi.service.ResourceData;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** What the live side reads from and writes to the database, each in a short transaction. */
@Component
@RequiredArgsConstructor
public class StreamStore {

  /** Records a stream that reads a resource keeps at hand, spread over the whole list. */
  static final int SAMPLE_RECORDS = 1000;

  private final MockStreamRepository streams;
  private final ProjectRepository projects;
  private final MockResourceRepository resources;
  private final ResourceData resourceData;
  private final ScenarioLookup scenarioLookup;
  private final ScenarioJson scenarioJson;
  private final StreamRecordingRepository recordings;
  private final StreamReplayFileRepository replayFiles;
  private final StreamJson json;

  /** Played-back events by file or recording id: they never change once made. */
  private final Map<String, List<Plan.Timed>> replays = new ConcurrentHashMap<>();

  /** A project's streams, as the live side runs them. */
  record ProjectPlans(String publicId, List<Plan> plans) {}

  /** Projects that have streams. */
  @Transactional(readOnly = true)
  public List<UUID> projectsWithStreams() {
    return streams.findAll().stream().map(MockStream::getProjectId).distinct().toList();
  }

  /** A project's streams now; empty when the project is gone. */
  @Transactional(readOnly = true)
  public Optional<ProjectPlans> project(UUID projectId) {
    Project project = projects.findById(projectId).orElse(null);
    if (project == null) {
      return Optional.empty();
    }
    ProjectContext context = ProjectContext.of(project);
    AuthSettings auth = copy(project.getAuth());
    // Streams follow the project's active scenario: its records and what it changes in each.
    Optional<MockScenario> active = scenarioLookup.active(projectId);
    UUID dataset = active.map(scenarioLookup::dataset).orElse(MockRecord.REAL);
    Map<UUID, ScenarioStreamOverride> overrides = new HashMap<>();
    active.ifPresent(scenario ->
        scenarioJson
            .streams(scenario)
            .forEach(override -> overrides.put(override.streamId(), override)));
    List<Plan> plans = new ArrayList<>();
    for (MockStream stream : streams.findAllByProjectIdOrderByCreatedAtAsc(projectId)) {
      StreamDefinition definition = json.definition(stream);
      plans.add(
          new Plan(
              stream.getId(),
              projectId,
              project.getPublicId(),
              stream.getPath(),
              stream.getChannel(),
              stream.getStatus(),
              stream.getSource(),
              stream.getControlKey(),
              definition,
              stream.getVersion(),
              project.getSettings().getDataLocale(),
              project.getSettings().getNamingConvention(),
              context,
              auth,
              json.recent(stream),
              json.run(stream),
              json.playback(stream),
              stream.getSource() == StreamSource.RESOURCE
                  ? resource(projectId, definition, dataset)
                  : null,
              stream.getSource() == StreamSource.REPLAY ? replay(stream, definition) : null,
              overrides.get(stream.getId()),
              active.map(MockScenario::isIgnoreOwnChaos).orElse(false),
              dataset));
    }
    return Optional.of(new ProjectPlans(project.getPublicId(), plans));
  }

  private Plan.@Nullable ResourceData resource(
      UUID projectId, StreamDefinition definition, UUID dataset) {
    if (definition.resourcePath() == null) {
      return null;
    }
    return resources
        .findByProjectIdAndBasePath(projectId, definition.resourcePath())
        .map(resource -> resourceData(resource, dataset))
        .orElse(null);
  }

  private Plan.ResourceData resourceData(MockResource resource, UUID dataset) {
    List<ResourceFieldDto> fields = resourceData.fields(resource);
    return new Plan.ResourceData(
        resource.getId(),
        resource.getIdField(),
        fields,
        resourceData.spread(resource, dataset, SAMPLE_RECORDS),
        resourceData.largestKey(resource, dataset),
        dataset);
  }

  private @Nullable List<Plan.Timed> replay(MockStream stream, StreamDefinition definition) {
    StreamReplay replay = definition.replay();
    if (replay == null) {
      return null;
    }
    List<Plan.Timed> known = replays.get(replay.id());
    if (known != null) {
      return known;
    }
    UUID id;
    try {
      id = UUID.fromString(replay.id());
    } catch (IllegalArgumentException e) {
      return null;
    }
    Optional<String> content =
        replay.from() == StreamReplayFrom.FILE
            ? replayFiles
                .findByIdAndStreamId(id, stream.getId())
                .flatMap(file -> replayFiles.findContent(id))
            : recordings
                .findByIdAndStreamId(id, stream.getId())
                .flatMap(found -> recordings.findContent(id));
    if (content.isEmpty()) {
      return null;
    }
    List<Plan.Timed> events =
        replay.from() == StreamReplayFrom.FILE
            ? json.storedEvents(content.get())
            : json.recordedEvents(content.get());
    replays.put(replay.id(), events);
    return events;
  }

  /** Forgets played-back events no stream uses any more. */
  void keepReplays(Set<String> used) {
    replays.keySet().retainAll(new HashSet<>(used));
  }

  /** Saves where a stream got to: paused at its stop or the end of its replay, or just counted. */
  @Transactional
  public void progress(
      UUID streamId,
      @Nullable StreamStatus status,
      @Nullable StreamRun run,
      @Nullable StreamPlayback playback) {
    streams
        .findById(streamId)
        .ifPresent(stream -> {
          if (status != null) {
            stream.setStatus(status);
          }
          stream.setRunJson(run == null ? null : json.write(run));
          stream.setPlaybackJson(playback == null ? null : json.write(playback));
          streams.save(stream);
        });
  }

  /** Writes a recording's events once it ends. */
  @Transactional
  public void finishRecording(
      UUID recordingId,
      Instant endedAt,
      int events,
      StreamRecordingStopper stoppedBy,
      String content) {
    recordings
        .findById(recordingId)
        .ifPresent(recording -> {
          recording.setEndedAt(endedAt);
          recording.setEvents(events);
          recording.setStatus(StreamRecordingStatus.DONE);
          recording.setStoppedBy(stoppedBy);
          recordings.saveAndFlush(recording);
          recordings.writeContent(recordingId, content);
        });
  }

  /** Recordings cut short by a restart of the server: done with what they had, which was lost. */
  @Transactional
  public void endInterruptedRecordings() {
    for (StreamRecording recording : recordings.findAllByStatus(StreamRecordingStatus.RECORDING)) {
      recording.setStatus(StreamRecordingStatus.DONE);
      recording.setEndedAt(recording.getStartedAt());
      recording.setEvents(0);
    }
  }

  private static AuthSettings copy(AuthSettings auth) {
    AuthSettings copy = new AuthSettings();
    copy.setType(auth.getType());
    copy.setApiKeyHeader(auth.getApiKeyHeader());
    copy.setApiKeyValue(auth.getApiKeyValue());
    copy.setJwtSecret(auth.getJwtSecret());
    copy.setBasicUsername(auth.getBasicUsername());
    copy.setBasicPassword(auth.getBasicPassword());
    return copy;
  }
}
