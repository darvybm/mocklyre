package com.darvybm.mocklyre.controller.api;

import com.darvybm.mocklyre.dto.request.DeleteRecordsRequest;
import com.darvybm.mocklyre.dto.request.RegenerateRecordsRequest;
import com.darvybm.mocklyre.dto.response.PageResponse;
import com.darvybm.mocklyre.dto.response.ResourceDetailResponse;
import com.darvybm.mocklyre.model.enums.ImportMode;
import com.darvybm.mocklyre.security.CurrentUserProvider;
import com.darvybm.mocklyre.service.RecordService;
import com.darvybm.mocklyre.service.RecordService.Changed;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Resources", description = "Collections of records served with CRUD routes")
@RestController
@RequestMapping("/api/projects/{projectId}/resources/{id}/records")
@RequiredArgsConstructor
public class RecordApiController {

  /** Tells which automatic snapshot was taken before a change, so the app can offer to undo it. */
  public static final String SNAPSHOT_HEADER = "X-Mocklyre-Snapshot";

  private final RecordService recordService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "List the records",
      description =
          "A page of records (page from 0, size up to 100); q keeps those with the text in any"
              + " value, the record whose id is q first.")
  @ProblemResponses({400, 404})
  @GetMapping
  public PageResponse<Map<String, Object>> listRecords(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) @Nullable String q) {
    return recordService.list(projectId, id, page, size, q, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a record",
      description = "Generated from the fields, with the body's values on top; first in the list.")
  @ProblemResponses({400, 403, 404, 409, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String, Object> createRecord(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestBody Map<String, Object> record) {
    return recordService.create(projectId, id, record, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Draft a record",
      description =
          "Values generated from the fields for a new record, without its id. Nothing is saved:"
              + " send them, changed or not, to create it.")
  @ProblemResponses({403, 404})
  @PostMapping("/draft")
  public Map<String, Object> draftRecord(@PathVariable UUID projectId, @PathVariable UUID id) {
    return recordService.draft(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Replace every record",
      description =
          "As the JSON view and an import send them; each needs a different id. Takes an automatic"
              + " snapshot first, named in the X-Mocklyre-Snapshot header.")
  @ProblemResponses({400, 403, 404, 422})
  @PutMapping
  public ResponseEntity<ResourceDetailResponse> replaceRecords(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestBody List<Map<String, Object>> records) {
    return withSnapshot(
        recordService.replaceAll(projectId, id, records, currentUser.getCurrentUser()));
  }

  @Operation(summary = "Get a record", description = "By the value of its id field.")
  @ProblemResponses({400, 404})
  @GetMapping("/{recordId}")
  public Map<String, Object> getRecord(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable String recordId) {
    return recordService.get(projectId, id, recordId, currentUser.getCurrentUser());
  }

  @Operation(summary = "Replace a record", description = "Without an id, it keeps its own.")
  @ProblemResponses({400, 403, 404, 409, 422})
  @PutMapping("/{recordId}")
  public Map<String, Object> updateRecord(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @PathVariable String recordId,
      @RequestBody Map<String, Object> record) {
    return recordService.replace(projectId, id, recordId, record, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a record")
  @ProblemResponses({400, 403, 404})
  @DeleteMapping("/{recordId}")
  public ResponseEntity<Void> deleteRecord(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable String recordId) {
    recordService.delete(projectId, id, recordId, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Delete several records",
      description = "Takes an automatic snapshot first, named in the X-Mocklyre-Snapshot header.")
  @ProblemResponses({400, 403, 404})
  @PostMapping("/bulk-delete")
  public ResponseEntity<Void> deleteRecords(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody DeleteRecordsRequest request) {
    Changed<Void> changed =
        recordService.deleteMany(projectId, id, request.ids(), currentUser.getCurrentUser());
    ResponseEntity.HeadersBuilder<?> response = ResponseEntity.noContent();
    if (changed.snapshotId() != null) {
      response.header(SNAPSHOT_HEADER, changed.snapshotId().toString());
    }
    return response.build();
  }

  @Operation(
      summary = "Generate the records again",
      description =
          "Replaces every record with count new ones, from 0 to the records a resource keeps at"
              + " most. Takes an automatic snapshot first, named in the X-Mocklyre-Snapshot header.")
  @ProblemResponses({400, 403, 404, 422})
  @PostMapping("/regenerate")
  public ResponseEntity<ResourceDetailResponse> regenerateRecords(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody RegenerateRecordsRequest request) {
    return withSnapshot(
        recordService.regenerate(projectId, id, request.count(), currentUser.getCurrentUser()));
  }

  @Operation(
      summary = "Export the records",
      description = "Every record, as a JSON array written as it is read.")
  @ApiResponse(
      responseCode = "200",
      description = "OK",
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              array =
                  @ArraySchema(
                      schema =
                          @Schema(type = "object", additionalPropertiesSchema = Object.class))))
  @ProblemResponses({400, 404})
  @GetMapping("/export")
  public void exportRecords(
      @PathVariable UUID projectId, @PathVariable UUID id, HttpServletResponse response)
      throws IOException {
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    recordService.export(projectId, id, currentUser.getCurrentUser(), response.getOutputStream());
  }

  @Operation(
      summary = "Import records from a file",
      description =
          "The body is the file itself: a JSON array of objects, or one object. It is read and"
              + " written as it arrives, so its size only meets the records a resource keeps at"
              + " most. REPLACE puts the records in place of all the current ones and takes an"
              + " automatic snapshot, named in the X-Mocklyre-Snapshot header; APPEND adds them after"
              + " the current ones and refuses an id already in the list. Any error leaves the"
              + " records as they were.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              array =
                  @ArraySchema(
                      schema =
                          @Schema(type = "object", additionalPropertiesSchema = Object.class))))
  @ProblemResponses({400, 403, 404, 422})
  @PostMapping(value = "/import", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ResourceDetailResponse> importRecords(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestParam(defaultValue = "REPLACE") ImportMode mode,
      HttpServletRequest request)
      throws IOException {
    return withSnapshot(
        recordService.importStream(
            projectId, id, mode, request.getInputStream(), currentUser.getCurrentUser()));
  }

  private static <T> ResponseEntity<T> withSnapshot(Changed<T> changed) {
    ResponseEntity.BodyBuilder response = ResponseEntity.ok();
    if (changed.snapshotId() != null) {
      response.header(SNAPSHOT_HEADER, changed.snapshotId().toString());
    }
    return response.body(changed.result());
  }
}
