package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ScenarioCreateRequest;
import com.darvybm.mockupapi.dto.request.ScenarioUpdateRequest;
import com.darvybm.mockupapi.dto.response.ScenarioResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.ScenarioService;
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

@Tag(
    name = "Scenarios",
    description =
        "Situations that change several parts of a project at once: data, network, access, forced"
            + " responses, streams and webhooks")
@RestController
@RequestMapping("/api/projects/{projectId}/scenarios")
@RequiredArgsConstructor
public class ScenarioApiController {

  private final ScenarioService scenarioService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the scenarios", description = "The newest first.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<ScenarioResponse> listScenarios(@PathVariable UUID projectId) {
    return scenarioService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a scenario",
      description = "Empty, or with what a ready-made one changes. It starts inactive.")
  @ProblemResponses({400, 404, 409, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ScenarioResponse createScenario(
      @PathVariable UUID projectId, @Valid @RequestBody ScenarioCreateRequest request) {
    return scenarioService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Get a scenario")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}")
  public ScenarioResponse getScenario(@PathVariable UUID projectId, @PathVariable UUID id) {
    return scenarioService.get(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Change a scenario",
      description =
          "Its records are made again only when where they come from changes. Overrides of"
              + " endpoints, streams or webhooks that no longer exist are dropped.")
  @ProblemResponses({400, 404, 409, 422})
  @PutMapping("/{id}")
  public ScenarioResponse updateScenario(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody ScenarioUpdateRequest request) {
    return scenarioService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Delete a scenario",
      description = "Its records go with it; steps of sequences that served it serve nothing.")
  @ProblemResponses({400, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteScenario(@PathVariable UUID projectId, @PathVariable UUID id) {
    scenarioService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Activate a scenario",
      description =
          "Every request of the project is served with it; a running sequence stops. A request"
              + " can still ask for another one with the X-Mockup-Scenario header.")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/activate")
  public ScenarioResponse activateScenario(@PathVariable UUID projectId, @PathVariable UUID id) {
    return scenarioService.activate(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Deactivate the active scenario",
      description = "The project is served as it is; a running sequence stops.")
  @ProblemResponses({400, 404})
  @DeleteMapping("/active")
  public ResponseEntity<Void> deactivateScenario(@PathVariable UUID projectId) {
    scenarioService.deactivate(projectId, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }
}
