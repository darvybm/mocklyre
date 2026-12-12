package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.SnapshotRequest;
import com.darvybm.mockupapi.dto.response.SnapshotCompareResponse;
import com.darvybm.mockupapi.dto.response.SnapshotFile;
import com.darvybm.mockupapi.dto.response.SnapshotRestoreResponse;
import com.darvybm.mockupapi.dto.response.SnapshotSummaryResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.SnapshotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Snapshots", description = "The records of a project at a moment")
@RestController
@RequestMapping("/api/projects/{projectId}/snapshots")
@RequiredArgsConstructor
public class SnapshotApiController {

  private final SnapshotService snapshotService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the snapshots", description = "Newest first.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<SnapshotSummaryResponse> listSnapshots(@PathVariable UUID projectId) {
    return snapshotService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Take a snapshot",
      description = "Of every resource's records. A project keeps at most 30 snapshots.")
  @ProblemResponses({400, 403, 404, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public SnapshotSummaryResponse createSnapshot(
      @PathVariable UUID projectId, @Valid @RequestBody SnapshotRequest request) {
    return snapshotService.create(projectId, request.name(), currentUser.getCurrentUser());
  }

  @Operation(summary = "Import a snapshot", description = "From a file exported before.")
  @ProblemResponses({400, 403, 404, 422})
  @PostMapping("/import")
  @ResponseStatus(HttpStatus.CREATED)
  public SnapshotSummaryResponse importSnapshot(
      @PathVariable UUID projectId, @RequestBody Map<String, Object> file) {
    return snapshotService.importFile(projectId, file, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Rename a snapshot",
      description = "An automatic snapshot named by hand is kept like a manual one.")
  @ProblemResponses({400, 403, 404})
  @PatchMapping("/{id}")
  public SnapshotSummaryResponse renameSnapshot(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody SnapshotRequest request) {
    return snapshotService.rename(projectId, id, request.name(), currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a snapshot")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteSnapshot(@PathVariable UUID projectId, @PathVariable UUID id) {
    snapshotService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Restore a snapshot",
      description =
          "Puts its records back in the resources that still exist; an automatic snapshot of the"
              + " data as it was is taken first.")
  @ProblemResponses({400, 403, 404, 422})
  @PostMapping("/{id}/restore")
  public SnapshotRestoreResponse restoreSnapshot(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return snapshotService.restore(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(summary = "Compare a snapshot with the current records")
  @ProblemResponses({400, 404, 422})
  @GetMapping("/{id}/compare")
  public SnapshotCompareResponse compareSnapshot(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return snapshotService.compare(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Export a snapshot",
      description = "As a file that import takes, written as its records are read.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = SnapshotFile.class)))
  @ProblemResponses({400, 404, 422})
  @GetMapping("/{id}/export")
  public void exportSnapshot(
      @PathVariable UUID projectId, @PathVariable UUID id, HttpServletResponse response)
      throws IOException {
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    snapshotService.export(projectId, id, currentUser.getCurrentUser(), response.getOutputStream());
  }
}
