package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.StreamForceStateRequest;
import com.darvybm.mockupapi.dto.request.StreamPreviewRequest;
import com.darvybm.mockupapi.dto.request.StreamReplayFileRequest;
import com.darvybm.mockupapi.dto.request.StreamRequest;
import com.darvybm.mockupapi.dto.request.StreamSendEventRequest;
import com.darvybm.mockupapi.dto.request.StreamSourcesRequest;
import com.darvybm.mockupapi.dto.request.StreamStatusRequest;
import com.darvybm.mockupapi.dto.request.StreamUpdateRequest;
import com.darvybm.mockupapi.dto.response.StreamClientDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamClientResponse;
import com.darvybm.mockupapi.dto.response.StreamDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamPreviewResponse;
import com.darvybm.mockupapi.dto.response.StreamRecordingResponse;
import com.darvybm.mockupapi.dto.response.StreamReplayFileResponse;
import com.darvybm.mockupapi.dto.response.StreamSendEventResponse;
import com.darvybm.mockupapi.dto.response.StreamSourcesPage;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.StreamService;
import com.darvybm.mockupapi.stream.MonitorSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(
    name = "Streams",
    description = "Live events sent over SSE or WebSocket at a path of the mock API")
@RestController
@RequestMapping("/api/projects/{projectId}/streams")
@RequiredArgsConstructor
public class StreamApiController {

  static final String NDJSON = "application/x-ndjson";

  private final StreamService streamService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the streams", description = "In the order they were made.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<StreamSummaryResponse> listStreams(@PathVariable UUID projectId) {
    return streamService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a stream",
      description = "From a template of its own fields or from one of the project's resources.")
  @ProblemResponses({400, 403, 404, 409, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public StreamSummaryResponse createStream(
      @PathVariable UUID projectId, @Valid @RequestBody StreamRequest request) {
    return streamService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Get a stream")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}")
  public StreamDetailResponse getStream(@PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.get(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Change a stream",
      description = "Its clients stay connected unless its path or channel change.")
  @ProblemResponses({400, 403, 404, 409})
  @PutMapping("/{id}")
  public StreamDetailResponse updateStream(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody StreamUpdateRequest request) {
    return streamService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a stream", description = "Its clients are disconnected.")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteStream(@PathVariable UUID projectId, @PathVariable UUID id) {
    streamService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Start or pause a stream",
      description = "A paused stream keeps its clients connected, without events.")
  @ProblemResponses({400, 403, 404})
  @PatchMapping("/{id}")
  public StreamSummaryResponse setStreamStatus(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody StreamStatusRequest request) {
    return streamService.setStatus(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "One event made from fields not saved yet, for the editor's example")
  @ProblemResponses({400, 404})
  @PostMapping("/preview")
  public StreamPreviewResponse previewStreamEvent(
      @PathVariable UUID projectId, @Valid @RequestBody StreamPreviewRequest request) {
    return streamService.preview(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "A page of the sources a stream would make")
  @ProblemResponses({400, 404})
  @PostMapping("/sources")
  public StreamSourcesPage previewStreamSources(
      @PathVariable UUID projectId, @Valid @RequestBody StreamSourcesRequest request) {
    return streamService.sources(projectId, request, currentUser.getCurrentUser());
  }

  // ------------------------------------------------------------------ while it runs

  @Operation(summary = "List the clients connected now")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}/clients")
  public List<StreamClientResponse> listStreamClients(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.clients(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Get a client",
      description = "With what happened to it and its last events.")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}/clients/{clientId}")
  public StreamClientDetailResponse getStreamClient(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable String clientId) {
    return streamService.client(projectId, id, clientId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Disconnect a client",
      description = "Closes its connection; a real client would usually reconnect.")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{id}/clients/{clientId}")
  public ResponseEntity<Void> disconnectStreamClient(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable String clientId) {
    streamService.disconnect(projectId, id, clientId, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(summary = "Send an event now to every client")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/{id}/events")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public StreamSendEventResponse sendStreamEvent(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody StreamSendEventRequest request) {
    return streamService.send(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Put a source in a state now")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/{id}/sources/{sourceId}/state")
  public ResponseEntity<Void> forceStreamSourceState(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @PathVariable String sourceId,
      @Valid @RequestBody StreamForceStateRequest request) {
    streamService.force(projectId, id, sourceId, request, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Start over",
      description = "The same events again from the seed, or the replay from its first event")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/{id}/restart")
  public StreamDetailResponse restartStream(@PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.restart(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(summary = "Make a new control key; the old one stops working")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/{id}/control-key")
  public StreamDetailResponse rotateStreamControlKey(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.rotateControlKey(projectId, id, currentUser.getCurrentUser());
  }

  // ------------------------------------------------------------------ recordings

  @Operation(summary = "List the recordings", description = "Newest first; the last 10 are kept.")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}/recordings")
  public List<StreamRecordingResponse> listStreamRecordings(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.recordings(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Start recording",
      description = "One at a time; it ends by hand, at 10,000 events or at 5 minutes.")
  @ProblemResponses({400, 403, 404, 409})
  @PostMapping("/{id}/recordings")
  @ResponseStatus(HttpStatus.CREATED)
  public StreamRecordingResponse startStreamRecording(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return streamService.startRecording(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(summary = "Stop recording")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/{id}/recordings/{recordingId}/stop")
  public StreamRecordingResponse stopStreamRecording(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable UUID recordingId) {
    return streamService.stopRecording(projectId, id, recordingId, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a recording")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{id}/recordings/{recordingId}")
  public ResponseEntity<Void> deleteStreamRecording(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable UUID recordingId) {
    streamService.deleteRecording(projectId, id, recordingId, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(summary = "Download a recording")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              mediaType = NDJSON,
              schema =
                  @Schema(
                      type = "string",
                      description = "One line per event: {\"at\": \"...\", \"event\": {...}}.")))
  @ProblemResponses({400, 404})
  @GetMapping(value = "/{id}/recordings/{recordingId}/events", produces = NDJSON)
  public ResponseEntity<String> downloadStreamRecording(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable UUID recordingId) {
    String content =
        streamService.recordedEvents(projectId, id, recordingId, currentUser.getCurrentUser());
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(NDJSON))
        .header(
            "Content-Disposition", "attachment; filename=\"recording-" + recordingId + ".ndjson\"")
        .body(content);
  }

  @Operation(
      summary = "Upload a file of events to play back",
      description = "It is read and summed up, not played until saved.")
  @ApiResponse(
      responseCode = "400",
      description = "Not NDJSON or CSV, too large, or no event could be read.",
      content =
          @Content(
              mediaType = "application/problem+json",
              schema = @Schema(ref = "#/components/schemas/ProblemDetail")))
  @ProblemResponses({403, 404})
  @PostMapping("/{id}/replay-files")
  @ResponseStatus(HttpStatus.CREATED)
  public StreamReplayFileResponse uploadStreamReplayFile(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody StreamReplayFileRequest request) {
    return streamService.uploadReplayFile(projectId, id, request, currentUser.getCurrentUser());
  }

  // ------------------------------------------------------------------ the console's live view

  @Operation(
      summary = "Watch a stream live",
      description =
          "Server-Sent Events for the console: \"snapshot\" on connect (the last events, the chart,"
              + " clients and today's count), \"events\" four times a second with what was sent,"
              + " \"metrics\" each second and \"note\" when a connection changes.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
              schema = @Schema(type = "string")))
  @ProblemResponses({400, 404})
  @GetMapping(value = "/{id}/monitor", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public void monitorStream(
      @PathVariable UUID projectId, @PathVariable UUID id, HttpServletResponse response)
      throws IOException {
    MonitorSession session = streamService.watch(projectId, id, currentUser.getCurrentUser());
    try {
      stream(response, session);
    } finally {
      streamService.unwatch(id, session);
    }
  }

  @Operation(
      summary = "Watch every stream of the project",
      description =
          "Server-Sent Events: \"metrics\" each second with each stream's counts and chart point.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
              schema = @Schema(type = "string")))
  @ProblemResponses({400, 404})
  @GetMapping(value = "/monitor", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public void monitorStreams(@PathVariable UUID projectId, HttpServletResponse response)
      throws IOException {
    MonitorSession session = streamService.watchAll(projectId, currentUser.getCurrentUser());
    try {
      stream(response, session);
    } finally {
      streamService.unwatchAll(projectId, session);
    }
  }

  /** Writes the session to the response on this request's own (virtual) thread until it ends. */
  private static void stream(HttpServletResponse response, MonitorSession session)
      throws IOException {
    response.setStatus(HttpServletResponse.SC_OK);
    response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.setHeader("Cache-Control", "no-cache");
    response.setHeader("X-Accel-Buffering", "no");
    try {
      session.run(response.getOutputStream());
    } catch (IOException e) {
      // The console left.
    }
  }
}
