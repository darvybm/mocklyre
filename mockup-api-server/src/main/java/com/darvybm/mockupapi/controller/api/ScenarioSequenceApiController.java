package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ScenarioSequenceRequest;
import com.darvybm.mockupapi.dto.response.ScenarioSequenceResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.ScenarioSequenceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Scenario sequences", description = "Scenarios one after the other, each for a while")
@RestController
@RequestMapping("/api/projects/{projectId}/scenario-sequences")
@RequiredArgsConstructor
public class ScenarioSequenceApiController {

  private final ScenarioSequenceService sequenceService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the sequences", description = "In the order they were made.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<ScenarioSequenceResponse> listSequences(@PathVariable UUID projectId) {
    return sequenceService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(summary = "Create a sequence", description = "It starts stopped.")
  @ProblemResponses({400, 404, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ScenarioSequenceResponse createSequence(
      @PathVariable UUID projectId, @Valid @RequestBody ScenarioSequenceRequest request) {
    return sequenceService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Change a sequence", description = "A running one goes on from where it is.")
  @ProblemResponses({400, 404, 422})
  @PutMapping("/{id}")
  public ScenarioSequenceResponse updateSequence(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody ScenarioSequenceRequest request) {
    return sequenceService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Delete a sequence",
      description = "If it was running, the project is served as it is.")
  @ProblemResponses({400, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteSequence(@PathVariable UUID projectId, @PathVariable UUID id) {
    sequenceService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Start a sequence",
      description = "From its first step; any other running sequence stops.")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/start")
  public ScenarioSequenceResponse startSequence(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return sequenceService.start(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Stop the running sequence",
      description = "The project is served as it is, with no scenario active.")
  @ProblemResponses({400, 404})
  @PostMapping("/stop")
  public ResponseEntity<Void> stopSequence(@PathVariable UUID projectId) {
    sequenceService.stop(projectId, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }
}
