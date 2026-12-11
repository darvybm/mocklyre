package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.request.StreamForceStateRequest;
import com.darvybm.mockupapi.dto.request.StreamPaths;
import com.darvybm.mockupapi.dto.request.StreamPreviewRequest;
import com.darvybm.mockupapi.dto.request.StreamReplayFileRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.StreamSendEventRequest;
import com.darvybm.mockupapi.dto.request.StreamSourcesRequest;
import com.darvybm.mockupapi.dto.request.StreamStatusRequest;
import com.darvybm.mockupapi.dto.request.StreamUpdateRequest;
import com.darvybm.mockupapi.dto.request.WebhookPaths;
import com.darvybm.mockupapi.dto.response.StreamClientDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamClientResponse;
import com.darvybm.mockupapi.dto.response.StreamDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamPreviewResponse;
import com.darvybm.mockupapi.dto.response.StreamRecordingResponse;
import com.darvybm.mockupapi.dto.response.StreamReplayFileResponse;
import com.darvybm.mockupapi.dto.response.StreamSendEventResponse;
import com.darvybm.mockupapi.dto.response.StreamSourcesPage;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.engine.WireNames;
import com.darvybm.mockupapi.exception.BusinessRuleException;
import com.darvybm.mockupapi.exception.ConflictException;
import com.darvybm.mockupapi.exception.InvalidField;
import com.darvybm.mockupapi.exception.InvalidFieldsException;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.exception.StreamInUseException;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.MockStream;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.StreamRecording;
import com.darvybm.mockupapi.model.entity.StreamReplayFile;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.FieldType;
import com.darvybm.mockupapi.model.enums.StreamRecordingStatus;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
import com.darvybm.mockupapi.model.enums.StreamReplayFrom;
import com.darvybm.mockupapi.model.enums.StreamReplayTiming;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.MockStreamRepository;
import com.darvybm.mockupapi.repository.StreamRecordingRepository;
import com.darvybm.mockupapi.repository.StreamReplayFileRepository;
import com.darvybm.mockupapi.stream.MonitorSession;
import com.darvybm.mockupapi.stream.StreamDefinition;
import com.darvybm.mockupapi.stream.StreamHub;
import com.darvybm.mockupapi.stream.StreamJson;
import com.darvybm.mockupapi.stream.StreamPreviews;
import com.darvybm.mockupapi.stream.StreamTemplates;
import com.darvybm.mockupapi.stream.StreamsChangedEvent;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A project's streams: what they send, kept as one definition each, and the console's hand on them
 * while they run (clients, recordings, events sent by hand). The running happens in StreamHub, told
 * after each change.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StreamService {

  /** Files uploaded to play back kept per stream, besides the one it plays. */
  static final int REPLAY_FILES_KEPT = 5;

  private static final Set<Integer> SPEEDS = Set.of(1, 2, 10);
  private static final SecureRandom KEYS = new SecureRandom();

  private final MockStreamRepository streams;
  private final StreamReplayFileRepository replayFiles;
  private final StreamRecordingRepository recordings;
  private final MockResourceRepository resources;
  private final ResourceData resourceData;
  private final ProjectService projectService;
  private final StreamTemplates templates;
  private final StreamPreviews previews;
  private final StreamJson json;
  private final StreamHub hub;
  private final StreamLinks links;
  private final WebhookLinks webhookLinks;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  // ------------------------------------------------------------------ the streams

  public List<StreamSummaryResponse> list(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .map(this::summary)
        .toList();
  }

  public StreamDetailResponse get(UUID projectId, UUID id, User owner) {
    return detail(owned(projectId, id, owner));
  }

  /** A stream from a template of its own fields, or from one of the project's resources. */
  @Transactional
  public StreamSummaryResponse create(UUID projectId, StreamRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    List<InvalidField> problems = new ArrayList<>();
    pathProblems(request.path(), problems);
    MockResource resource = null;
    StreamTemplates.Template template = null;
    switch (request.source()) {
      case FIELDS -> {
        if (request.template() == null) {
          problems.add(new InvalidField("template", "is required for a stream of its own fields"));
        } else {
          template = templates.of(request.template());
        }
      }
      case RESOURCE -> {
        resource = resourceAt(projectId, request.resourcePath(), problems);
        if (request.resourceMode() == null) {
          problems.add(new InvalidField("resourceMode", "is required for a stream of a resource"));
        }
      }
      case REPLAY ->
          problems.add(
              new InvalidField(
                  "source", "a replay is chosen once the stream exists: FIELDS or RESOURCE"));
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    if (streams.countByProjectId(projectId) >= MockStream.MAX_PER_PROJECT) {
      throw new BusinessRuleException(
          "A project can have at most " + MockStream.MAX_PER_PROJECT + " streams");
    }
    if (streams.existsByProjectIdAndPath(projectId, request.path())) {
      throw new ConflictException("A stream already answers at " + request.path());
    }
    links.requireFreeForStream(projectId, request.path());

    StreamEmitter emitter = template == null ? StreamEmitter.NONE : template.emitter();
    // Without sources the stream sends as one.
    int entityCount = resource == null && emitter.enabled() ? request.entityCount() : 1;
    StreamDefinition definition =
        new StreamDefinition(
            entityCount,
            request.eventsPerMinute(),
            emitter,
            template == null ? List.of() : template.fields(),
            Map.of(),
            List.of(),
            StreamDefinition.DEFAULT_TYPE_FIELD,
            StreamDefinition.DEFAULT_EVENT_NAME,
            resource == null ? null : resource.getBasePath(),
            resource == null ? null : request.resourceMode(),
            null,
            template == null ? null : template.chartField(),
            template == null ? null : template.unit(),
            StreamRhythm.around(request.eventsPerMinute()),
            StreamChaos.NONE,
            null);

    MockStream stream = new MockStream(projectId);
    stream.setName(request.name().strip());
    stream.setIcon(request.icon());
    stream.setPath(request.path());
    stream.setChannel(request.channel());
    stream.setStatus(request.status());
    stream.setSource(request.source());
    stream.setControlKey(newControlKey());
    stream.setDefinitionJson(json.write(definition));
    Map<String, Object> sample =
        resource == null
            ? previews.sample(projectId, project.getSettings().getDataLocale(), definition)
            : resourceSample(project, resource, definition.resourceMode());
    stream.setSampleJson(json.write(sample));
    stream.setNoticeSamplesJson(json.write(Map.of()));
    stream.setRecentJson(
        json.write(
            template == null ? previews.recent(null, null) : previews.recent(template.signal())));
    streams.saveAndFlush(stream);
    changed(projectId);
    return summary(stream);
  }

  /** Changes what a stream sends; its clients stay connected unless its path or channel change. */
  @Transactional
  public StreamDetailResponse update(
      UUID projectId, UUID id, StreamUpdateRequest request, User owner) {
    MockStream stream = owned(projectId, id, owner);
    Project project = projectService.getOwnedProject(projectId, owner);
    StreamDefinition before = json.definition(stream);
    List<InvalidField> problems = new ArrayList<>();
    pathProblems(request.path(), problems);

    StreamSource source = request.source();
    StreamEmitter emitter = request.emitter();
    int entityCount =
        source == StreamSource.FIELDS && emitter.enabled() ? request.entityCount() : 1;
    StreamRules.emitter(emitter, request.entityCount(), problems);
    StreamRules.events(
        request.fields(),
        emitter,
        request.fieldStates(),
        request.notices(),
        request.typeField(),
        request.eventName(),
        problems);
    StreamRules.rhythm(request.eventsPerMinute(), request.rhythm(), entityCount, problems);
    StreamRules.chaos(request.chaos(), problems);

    MockResource resource = null;
    StreamReplay replay = null;
    Map<String, Object> replayFirst = null;
    switch (source) {
      case FIELDS -> {
        if (request.fields().isEmpty()) {
          problems.add(new InvalidField("fields", "needs at least one field"));
        }
        problems.addAll(ResourceFieldRules.problems(request.fields()));
      }
      case RESOURCE -> {
        resource = resourceAt(projectId, request.resourcePath(), problems);
        if (request.resourceMode() == null) {
          problems.add(new InvalidField("resourceMode", "is required for a stream of a resource"));
        }
      }
      case REPLAY -> {
        Replayed replayed = replayed(stream, request.replay(), problems);
        if (replayed != null) {
          replay = replayed.replay();
          replayFirst = replayed.first();
        }
      }
    }
    ResourceFieldDto charted = null;
    if (request.chartField() != null) {
      charted = chartedField(source, request.chartField(), request.fields(), resource, replayFirst);
      if (charted == null) {
        problems.add(new InvalidField("chartField", "must be a numeric field"));
      }
    }
    if (!problems.isEmpty()) {
      throw new InvalidFieldsException(problems);
    }
    if (streams.existsByProjectIdAndPathAndIdNot(projectId, request.path(), id)) {
      throw new ConflictException("A stream already answers at " + request.path());
    }
    // Only a new path is checked, so a clash saved before these checks never blocks other edits.
    if (!request.path().equals(stream.getPath())) {
      links.requireFreeForStream(projectId, request.path());
    }

    String typeField = request.typeField().strip();
    String eventName = request.eventName().strip();
    StreamDefinition definition =
        new StreamDefinition(
            entityCount,
            request.eventsPerMinute(),
            emitter,
            request.fields(),
            request.fieldStates(),
            request.notices(),
            typeField.isEmpty() ? StreamDefinition.DEFAULT_TYPE_FIELD : typeField,
            eventName.isEmpty() ? StreamDefinition.DEFAULT_EVENT_NAME : eventName,
            resource == null ? null : resource.getBasePath(),
            resource == null ? null : request.resourceMode(),
            replay,
            charted == null ? null : charted.name(),
            // A unit goes with a charted field; a count of events has none.
            charted == null || request.unit() == null || request.unit().isBlank()
                ? null
                : request.unit().strip(),
            request.rhythm(),
            request.chaos(),
            request.seed());

    stream.setName(request.name().strip());
    stream.setIcon(request.icon());
    stream.setPath(request.path());
    stream.setChannel(request.channel());
    stream.setSource(source);
    stream.setDefinitionJson(json.write(definition));

    Map<String, Object> sample;
    Map<String, Map<String, Object>> noticeSamples = Map.of();
    if (replayFirst != null) {
      sample = replayFirst;
    } else if (resource != null) {
      sample = resourceSample(project, resource, definition.resourceMode());
    } else {
      sample = previews.sample(projectId, project.getSettings().getDataLocale(), definition);
      noticeSamples =
          previews.noticeSamples(projectId, project.getSettings().getDataLocale(), definition);
    }
    stream.setSampleJson(json.write(sample));
    stream.setNoticeSamplesJson(json.write(noticeSamples));

    boolean chartChanged =
        !Objects.equals(before.chartField(), definition.chartField())
            || stream.getSource() != source
            || !Objects.equals(chartedOf(before), charted);
    if (chartChanged) {
      stream.setRecentJson(
          json.write(
              previews.recent(charted, charted == null ? null : sample.get(charted.name()))));
    }
    // A new stop counts from now; the same one keeps its count.
    if (!Objects.equals(before.rhythm().stop(), definition.rhythm().stop())) {
      stream.setRunJson(definition.rhythm().stop() == null ? null : json.write(freshRun()));
    }
    if (!Objects.equals(before.replay(), replay) || source != StreamSource.REPLAY) {
      stream.setPlaybackJson(replay == null ? null : json.write(freshPlayback(definition, source)));
    }
    stream.touch(clock.instant());
    streams.saveAndFlush(stream);
    changed(projectId);
    return detail(stream, true);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    MockStream stream = owned(projectId, id, owner);
    List<String> listeners = webhookLinks.listenersOfStream(projectId, id);
    if (!listeners.isEmpty()) {
      throw new StreamInUseException(listeners);
    }
    streams.delete(stream);
    streams.flush();
    changed(projectId);
  }

  /** Starts or pauses a stream. A paused stream keeps its clients connected, without events. */
  @Transactional
  public StreamSummaryResponse setStatus(
      UUID projectId, UUID id, StreamStatusRequest request, User owner) {
    MockStream stream = owned(projectId, id, owner);
    // What it got to, counted up to the change, so paused time is left out.
    hub.live(id)
        .ifPresent(live -> {
          stream.setRunJson(live.run() == null ? null : json.write(live.run()));
          stream.setPlaybackJson(live.playback() == null ? null : json.write(live.playback()));
        });
    stream.setStatus(request.status());
    stream.touch(clock.instant());
    streams.saveAndFlush(stream);
    changed(projectId);
    return summary(stream);
  }

  /** Starts over: the same events again from the seed, or the replay from its first event. */
  @Transactional
  public StreamDetailResponse restart(UUID projectId, UUID id, User owner) {
    MockStream stream = owned(projectId, id, owner);
    StreamDefinition definition = json.definition(stream);
    stream.setStatus(StreamStatus.RUNNING);
    stream.setRunJson(definition.rhythm().stop() == null ? null : json.write(freshRun()));
    stream.setPlaybackJson(
        definition.replay() == null || stream.getSource() != StreamSource.REPLAY
            ? null
            : json.write(freshPlayback(definition, stream.getSource())));
    stream.touch(clock.instant());
    streams.saveAndFlush(stream);
    hub.restart(id);
    changed(projectId);
    return detail(stream, true);
  }

  /** A new control key; the old one stops working at once. */
  @Transactional
  public StreamDetailResponse rotateControlKey(UUID projectId, UUID id, User owner) {
    MockStream stream = owned(projectId, id, owner);
    stream.setControlKey(newControlKey());
    stream.touch(clock.instant());
    streams.saveAndFlush(stream);
    changed(projectId);
    return detail(stream);
  }

  // ------------------------------------------------------------------ from the control endpoints

  /** Pauses or resumes a stream from its control endpoints, where the control key is the owner. */
  @Transactional
  public void controlStatus(UUID id, StreamStatus status) {
    streams
        .findById(id)
        .ifPresent(stream -> {
          hub.live(id)
              .ifPresent(live -> {
                stream.setRunJson(live.run() == null ? null : json.write(live.run()));
                stream.setPlaybackJson(
                    live.playback() == null ? null : json.write(live.playback()));
              });
          stream.setStatus(status);
          stream.touch(clock.instant());
          streams.saveAndFlush(stream);
          changed(stream.getProjectId());
        });
  }

  /** Starts a stream over from its control endpoints. */
  @Transactional
  public void controlRestart(UUID id) {
    streams
        .findById(id)
        .ifPresent(stream -> {
          StreamDefinition definition = json.definition(stream);
          stream.setStatus(StreamStatus.RUNNING);
          stream.setRunJson(definition.rhythm().stop() == null ? null : json.write(freshRun()));
          stream.setPlaybackJson(
              definition.replay() == null || stream.getSource() != StreamSource.REPLAY
                  ? null
                  : json.write(freshPlayback(definition, stream.getSource())));
          stream.touch(clock.instant());
          streams.saveAndFlush(stream);
          hub.restart(id);
          changed(stream.getProjectId());
        });
  }

  // ------------------------------------------------------------------ what the editor previews

  public StreamPreviewResponse preview(UUID projectId, StreamPreviewRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    return new StreamPreviewResponse(
        previews.preview(
            projectId,
            project.getSettings().getDataLocale(),
            request.fields(),
            request.entityCount(),
            request.emitter(),
            request.fieldStates(),
            request.seed()));
  }

  public StreamSourcesPage sources(UUID projectId, StreamSourcesRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    return previews.sources(
        projectId,
        project.getSettings().getDataLocale(),
        request.emitter(),
        request.entityCount(),
        request.query(),
        request.page(),
        request.size());
  }

  // ------------------------------------------------------------------ while it runs

  public List<StreamClientResponse> clients(UUID projectId, UUID id, User owner) {
    owned(projectId, id, owner);
    return hub.clients(id);
  }

  public StreamClientDetailResponse client(UUID projectId, UUID id, String clientId, User owner) {
    owned(projectId, id, owner);
    return hub.client(id, clientId)
        .orElseThrow(() -> ResourceNotFoundException.of("Client", clientId));
  }

  public void disconnect(UUID projectId, UUID id, String clientId, User owner) {
    owned(projectId, id, owner);
    if (!hub.disconnect(id, clientId)) {
      throw ResourceNotFoundException.of("Client", clientId);
    }
  }

  /** Sends an event now to every client, outside the rhythm and without chaos. */
  public StreamSendEventResponse send(
      UUID projectId, UUID id, StreamSendEventRequest request, User owner) {
    owned(projectId, id, owner);
    Instant now = clock.instant();
    return new StreamSendEventResponse(hub.send(id, new LinkedHashMap<>(request.event())), now);
  }

  /** Puts a source in a state now; it goes on with its usual changes from there. */
  public void force(
      UUID projectId, UUID id, String sourceId, StreamForceStateRequest request, User owner) {
    MockStream stream = owned(projectId, id, owner);
    if (!hub.hasSource(id, sourceId)) {
      throw ResourceNotFoundException.of("Source", sourceId);
    }
    StreamEmitter emitter = json.definition(stream).emitter();
    if (emitter.states().stream().noneMatch(state -> state.name().equals(request.state()))
        || !hub.force(id, sourceId, request.state())) {
      throw InvalidFieldsException.of("state", "must be one of the source's states");
    }
  }

  /** A console watching one stream live. */
  public MonitorSession watch(UUID projectId, UUID id, User owner) {
    owned(projectId, id, owner);
    return hub.monitor(id);
  }

  public void unwatch(UUID id, MonitorSession session) {
    hub.unmonitor(id, session);
  }

  /** A console watching every stream of a project. */
  public MonitorSession watchAll(UUID projectId, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return hub.monitorProject(projectId);
  }

  public void unwatchAll(UUID projectId, MonitorSession session) {
    hub.unmonitorProject(projectId, session);
  }

  // ------------------------------------------------------------------ recordings

  public List<StreamRecordingResponse> recordings(UUID projectId, UUID id, User owner) {
    owned(projectId, id, owner);
    return recordings.findAllByStreamIdOrderByStartedAtDesc(id).stream()
        .map(recording -> recordingResponse(id, recording))
        .toList();
  }

  /** Starts recording; one at a time per stream, and the oldest beyond the kept ones go. */
  @Transactional
  public StreamRecordingResponse startRecording(UUID projectId, UUID id, User owner) {
    MockStream stream = owned(projectId, id, owner);
    List<StreamRecording> all = recordings.findAllByStreamIdOrderByStartedAtDesc(id);
    if (all.stream()
        .anyMatch(recording -> recording.getStatus() == StreamRecordingStatus.RECORDING)) {
      throw new ConflictException("This stream is already recording.");
    }
    StreamReplay replay = json.definition(stream).replay();
    String played =
        replay != null && replay.from() == StreamReplayFrom.RECORDING ? replay.id() : null;
    List<StreamRecording> old =
        all.stream().filter(recording -> !recording.getId().toString().equals(played)).toList();
    if (old.size() >= StreamRecording.KEPT) {
      recordings.deleteAll(old.subList(StreamRecording.KEPT - 1, old.size()));
    }
    StreamRecording recording = new StreamRecording(id, clock.instant());
    recordings.saveAndFlush(recording);
    if (!hub.startRecording(id, recording.getId())) {
      throw new ConflictException("This stream is already recording.");
    }
    return recordingResponse(id, recording);
  }

  @Transactional
  public StreamRecordingResponse stopRecording(
      UUID projectId, UUID id, UUID recordingId, User owner) {
    owned(projectId, id, owner);
    StreamRecording recording = recording(id, recordingId);
    if (recording.getStatus() != StreamRecordingStatus.RECORDING) {
      return recordingResponse(id, recording);
    }
    int events = Math.max(hub.recorded(id, recordingId), 0);
    // The hub writes the events; what it answers is what is written.
    if (!hub.stopRecording(id, recordingId)) {
      recording.setStatus(StreamRecordingStatus.DONE);
      recording.setEndedAt(clock.instant());
      recording.setStoppedBy(StreamRecordingStopper.USER);
      recordings.saveAndFlush(recording);
      return recordingResponse(id, recording);
    }
    return new StreamRecordingResponse(
        recordingId.toString(),
        recording.getStartedAt(),
        clock.instant(),
        events,
        StreamRecordingStatus.DONE,
        StreamRecordingStopper.USER);
  }

  @Transactional
  public void deleteRecording(UUID projectId, UUID id, UUID recordingId, User owner) {
    owned(projectId, id, owner);
    StreamRecording recording = recording(id, recordingId);
    if (recording.getStatus() == StreamRecordingStatus.RECORDING) {
      hub.stopRecording(id, recordingId);
    }
    recordings.delete(recording);
  }

  /** The recorded events, one {"at", "event"} per line. */
  public String recordedEvents(UUID projectId, UUID id, UUID recordingId, User owner) {
    owned(projectId, id, owner);
    recording(id, recordingId);
    return recordings.findContent(recordingId).orElse("");
  }

  private StreamRecording recording(UUID streamId, UUID recordingId) {
    return recordings
        .findByIdAndStreamId(recordingId, streamId)
        .orElseThrow(() -> ResourceNotFoundException.of("Recording", recordingId));
  }

  private StreamRecordingResponse recordingResponse(UUID streamId, StreamRecording recording) {
    int events = recording.getEvents();
    if (recording.getStatus() == StreamRecordingStatus.RECORDING) {
      events = Math.max(hub.recorded(streamId, recording.getId()), 0);
    }
    return new StreamRecordingResponse(
        recording.getId().toString(),
        recording.getStartedAt(),
        recording.getEndedAt(),
        events,
        recording.getStatus(),
        recording.getStoppedBy());
  }

  // ------------------------------------------------------------------ files to play back

  /** Reads a file of events to play back; nothing plays until the stream is saved with it. */
  @Transactional
  public StreamReplayFileResponse uploadReplayFile(
      UUID projectId, UUID id, StreamReplayFileRequest request, User owner) {
    MockStream stream = owned(projectId, id, owner);
    ReplayFileReader.Read read =
        ReplayFileReader.read(request.name(), request.content(), json.mapper());
    List<Map<String, Object>> sample =
        read.events().stream()
            .limit(ReplayFileReader.SAMPLE)
            .map(ReplayFileReader.Event::event)
            .toList();
    StreamReplayFile file =
        new StreamReplayFile(
            id,
            clock.instant(),
            request.name().strip(),
            read.format(),
            read.events().size(),
            read.durationSeconds(),
            json.write(read.skipped()),
            json.write(sample));
    replayFiles.saveAndFlush(file);
    StringBuilder content = new StringBuilder();
    for (ReplayFileReader.Event event : read.events()) {
      Map<String, Object> line = new LinkedHashMap<>();
      line.put("t", event.at());
      line.put("event", event.event());
      content.append(json.write(line)).append('\n');
    }
    replayFiles.writeContent(file.getId(), content.toString());
    keepLatestFiles(stream);
    return new StreamReplayFileResponse(
        file.getId().toString(),
        file.getName(),
        file.getFormat(),
        file.getEvents(),
        file.getDurationSeconds(),
        read.skipped(),
        sample);
  }

  private void keepLatestFiles(MockStream stream) {
    StreamReplay replay = json.definition(stream).replay();
    String played = replay != null && replay.from() == StreamReplayFrom.FILE ? replay.id() : null;
    List<StreamReplayFile> others =
        replayFiles.findAllByStreamIdOrderByCreatedAtDesc(stream.getId()).stream()
            .filter(file -> !file.getId().toString().equals(played))
            .toList();
    if (others.size() > REPLAY_FILES_KEPT) {
      replayFiles.deleteAll(others.subList(REPLAY_FILES_KEPT, others.size()));
    }
  }

  /** The replay asked for, with what its events really are, and its first event. */
  private record Replayed(StreamReplay replay, Map<String, Object> first) {}

  private @Nullable Replayed replayed(
      MockStream stream, @Nullable StreamReplay asked, List<InvalidField> problems) {
    if (asked == null) {
      problems.add(new InvalidField("replay", "is required to play events back"));
      return null;
    }
    if (!SPEEDS.contains(asked.speed())) {
      problems.add(new InvalidField("replay.speed", "must be 1, 2 or 10"));
    }
    UUID id;
    try {
      id = UUID.fromString(asked.id());
    } catch (IllegalArgumentException e) {
      problems.add(new InvalidField("replay.id", "needs a file uploaded or a recording"));
      return null;
    }
    int events;
    Integer duration;
    Map<String, Object> first = null;
    if (asked.from() == StreamReplayFrom.FILE) {
      StreamReplayFile file = replayFiles.findByIdAndStreamId(id, stream.getId()).orElse(null);
      if (file == null) {
        problems.add(new InvalidField("replay.id", "needs a file uploaded to this stream"));
        return null;
      }
      events = file.getEvents();
      duration = file.getDurationSeconds();
      List<Map<String, Object>> sample = json.objects(file.getSampleJson());
      first = sample.isEmpty() ? null : sample.getFirst();
    } else {
      StreamRecording recording = recordings.findByIdAndStreamId(id, stream.getId()).orElse(null);
      if (recording == null
          || recording.getStatus() != StreamRecordingStatus.DONE
          || recording.getEvents() == 0) {
        problems.add(
            new InvalidField("replay.id", "needs a finished recording of this stream with events"));
        return null;
      }
      events = recording.getEvents();
      duration =
          recording.getEndedAt() == null
              ? null
              : (int)
                  Math.round(
                      java.time.Duration.between(recording.getStartedAt(), recording.getEndedAt())
                              .toMillis()
                          / 1000.0);
      first = recordings.findContent(id).map(json::firstRecorded).orElse(null);
    }
    if (first == null) {
      problems.add(new InvalidField("replay.id", "has no events to play"));
      return null;
    }
    if (asked.timing() == StreamReplayTiming.ORIGINAL && duration == null) {
      problems.add(new InvalidField("replay.timing", "ORIGINAL needs events with times"));
    }
    return new Replayed(
        new StreamReplay(
            asked.from(),
            asked.id(),
            asked.name(),
            events,
            duration,
            asked.timing(),
            asked.speed(),
            asked.loop()),
        first);
  }

  // ------------------------------------------------------------------ helpers

  private MockStream owned(UUID projectId, UUID id, User owner) {
    projectService.getOwnedProject(projectId, owner);
    return streams
        .findByIdAndProjectId(id, projectId)
        .orElseThrow(() -> ResourceNotFoundException.of("Stream", id));
  }

  private void changed(UUID projectId) {
    events.publishEvent(new StreamsChangedEvent(projectId));
  }

  private static void pathProblems(String path, List<InvalidField> problems) {
    if (WebhookPaths.reserved(path)) {
      problems.add(
          new InvalidField(
              "path",
              "must not start with "
                  + WebhookPaths.PREFIX
                  + ", kept for the webhooks' control"
                  + " endpoints"));
    }
    if ((path + "/").contains(StreamPaths.CONTROL + "/")) {
      problems.add(
          new InvalidField(
              "path", "must not use " + StreamPaths.CONTROL + ", kept for the control endpoints"));
    }
  }

  private @Nullable MockResource resourceAt(
      UUID projectId, @Nullable String path, List<InvalidField> problems) {
    MockResource resource =
        path == null ? null : resources.findByProjectIdAndBasePath(projectId, path).orElse(null);
    if (resource == null) {
      problems.add(new InvalidField("resourcePath", "needs a resource of the project"));
    }
    return resource;
  }

  /** One record of a resource as the stream sends it: named as the API names it. */
  @SuppressWarnings("unchecked")
  private Map<String, Object> resourceSample(
      Project project, MockResource resource, @Nullable StreamResourceMode mode) {
    List<Map<String, Object>> records = resourceData.records(resource);
    Map<String, Object> record = records.isEmpty() ? Map.of() : records.getFirst();
    Object named = new WireNames(project.getSettings().getNamingConvention()).out(record);
    Map<String, Object> sample = new LinkedHashMap<>();
    if (mode == StreamResourceMode.CHANGES) {
      sample.put("op", "created");
    }
    if (named instanceof Map<?, ?> map) {
      sample.putAll((Map<String, Object>) map);
    }
    return sample;
  }

  /** The numeric field a chart follows, or null when there is none by that name. */
  private @Nullable ResourceFieldDto chartedField(
      StreamSource source,
      String name,
      List<ResourceFieldDto> fields,
      @Nullable MockResource resource,
      @Nullable Map<String, Object> replayFirst) {
    if (source == StreamSource.REPLAY) {
      return replayFirst != null && replayFirst.get(name) instanceof Number
          ? new ResourceFieldDto(
              name, FieldType.NUMBER, null, List.of(), false, false, null, null, null, null, null)
          : null;
    }
    List<ResourceFieldDto> candidates =
        source == StreamSource.RESOURCE
            ? (resource == null ? List.of() : resourceData.fields(resource))
            : fields;
    return candidates.stream()
        .filter(field -> field.name().equals(name))
        .filter(field -> field.type() == FieldType.NUMBER || field.type() == FieldType.INTEGER)
        .findFirst()
        .orElse(null);
  }

  private static @Nullable ResourceFieldDto chartedOf(StreamDefinition definition) {
    return definition.chartField() == null
        ? null
        : definition.fields().stream()
            .filter(field -> field.name().equals(definition.chartField()))
            .findFirst()
            .orElse(null);
  }

  private StreamRun freshRun() {
    return new StreamRun(0, 0, clock.instant(), false);
  }

  private StreamPlayback freshPlayback(StreamDefinition definition, StreamSource source) {
    StreamReplay replay = Objects.requireNonNull(definition.replay());
    double total = Math.max(definition.totalPerMinute(source), 0.1);
    double passSeconds =
        replay.timing() == StreamReplayTiming.ORIGINAL && replay.durationSeconds() != null
            ? replay.durationSeconds() / (double) Math.max(replay.speed(), 1)
            : replay.events() / total * 60;
    return new StreamPlayback(clock.instant(), 1, passSeconds, false);
  }

  private static String newControlKey() {
    byte[] bytes = new byte[12];
    KEYS.nextBytes(bytes);
    return "ck_" + HexFormat.of().formatHex(bytes);
  }

  // ------------------------------------------------------------------ responses

  private StreamSummaryResponse summary(MockStream stream) {
    View view = view(stream, false);
    StreamDefinition definition = view.definition();
    return new StreamSummaryResponse(
        stream.getId(),
        stream.getName(),
        stream.getIcon(),
        stream.getPath(),
        stream.getChannel(),
        stream.getStatus(),
        stream.getSource(),
        definition.resourcePath(),
        definition.resourceMode(),
        definition.replay(),
        view.playback(),
        view.run(),
        stream.getControlKey(),
        definition.eventsPerMinute(),
        definition.totalPerMinute(stream.getSource()),
        definition.entityCount(),
        view.clients(),
        definition.chartField(),
        view.recent(),
        definition.unit(),
        json.sample(stream),
        definition.fieldStates(),
        definition.notices(),
        definition.typeField(),
        definition.eventName(),
        json.noticeSamples(stream),
        view.eventsToday(),
        stream.getUpdatedAt());
  }

  private StreamDetailResponse detail(MockStream stream) {
    return detail(stream, false);
  }

  /**
   * @param saved whether it was just changed: the running stream takes the change after the commit,
   *     so the chart and progress show as saved
   */
  private StreamDetailResponse detail(MockStream stream, boolean saved) {
    View view = view(stream, saved);
    StreamDefinition definition = view.definition();
    return new StreamDetailResponse(
        stream.getId(),
        stream.getName(),
        stream.getIcon(),
        stream.getPath(),
        stream.getChannel(),
        stream.getStatus(),
        stream.getSource(),
        definition.resourcePath(),
        definition.resourceMode(),
        definition.replay(),
        view.playback(),
        view.run(),
        stream.getControlKey(),
        definition.eventsPerMinute(),
        definition.totalPerMinute(stream.getSource()),
        definition.entityCount(),
        view.clients(),
        definition.chartField(),
        view.recent(),
        definition.unit(),
        json.sample(stream),
        definition.fieldStates(),
        definition.notices(),
        definition.typeField(),
        definition.eventName(),
        json.noticeSamples(stream),
        view.eventsToday(),
        stream.getUpdatedAt(),
        definition.emitter(),
        definition.seed(),
        definition.fields(),
        definition.rhythm(),
        definition.chaos());
  }

  /** What a response shows: what is saved, with what the running stream has now in its place. */
  private record View(
      StreamDefinition definition,
      int clients,
      long eventsToday,
      List<Double> recent,
      @Nullable StreamRun run,
      @Nullable StreamPlayback playback) {}

  private View view(MockStream stream, boolean saved) {
    StreamDefinition definition = json.definition(stream);
    StreamHub.Live live = hub.live(stream.getId()).orElse(null);
    if (live == null || saved) {
      return new View(
          definition,
          live == null ? 0 : live.clients(),
          live == null ? 0 : live.eventsToday(),
          json.recent(stream),
          json.run(stream),
          json.playback(stream));
    }
    return new View(
        definition,
        live.clients(),
        live.eventsToday(),
        live.recent().isEmpty() ? json.recent(stream) : live.recent(),
        definition.rhythm().stop() == null ? null : live.run(),
        stream.getSource() == StreamSource.REPLAY ? live.playback() : null);
  }
}
