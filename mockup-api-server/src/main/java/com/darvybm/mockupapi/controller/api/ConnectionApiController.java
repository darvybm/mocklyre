package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.ConnectionRequest;
import com.darvybm.mockupapi.dto.response.ConnectionResponse;
import com.darvybm.mockupapi.dto.response.ConnectionTestResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.ConnectionService;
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
    name = "Connections",
    description = "How a project reaches outside services, such as Kafka or ClickHouse")
@RestController
@RequestMapping("/api/projects/{projectId}/connections")
@RequiredArgsConstructor
public class ConnectionApiController {

  private final ConnectionService connectionService;
  private final CurrentUserProvider currentUser;

  @Operation(
      summary = "List the connections",
      description = "In the order they were made. Secrets are never sent back.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<ConnectionResponse> listConnections(@PathVariable UUID projectId) {
    return connectionService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a connection",
      description = "Its secrets are encrypted with the server's key. It starts untested.")
  @ProblemResponses({400, 404, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ConnectionResponse createConnection(
      @PathVariable UUID projectId, @Valid @RequestBody ConnectionRequest request) {
    return connectionService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Change a connection",
      description =
          "It keeps its service. A secret left out keeps its saved value. It goes back to"
              + " untested.")
  @ProblemResponses({400, 404})
  @PutMapping("/{id}")
  public ConnectionResponse updateConnection(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody ConnectionRequest request) {
    return connectionService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a connection", description = "Only once no destination uses it.")
  @ProblemResponses({400, 404, 409})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteConnection(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    connectionService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Test a connection",
      description =
          "Reaches the service with the saved settings and keeps the outcome. A failure is an"
              + " answer too: ok is false and the message says why.")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/test")
  public ConnectionTestResponse testConnection(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return connectionService.test(projectId, id, currentUser.getCurrentUser());
  }
}
