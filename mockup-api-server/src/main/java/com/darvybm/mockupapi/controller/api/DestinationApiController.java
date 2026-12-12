package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.DestinationRequest;
import com.darvybm.mockupapi.dto.response.DestinationResponse;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.DestinationService;
import com.darvybm.mockupapi.service.DestinationService.Owner;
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
    name = "Destinations",
    description =
        "Where a stream's events, a resource's record changes and a webhook's deliveries are also"
            + " sent, through a connection")
@RestController
@RequestMapping("/api/projects/{projectId}")
@RequiredArgsConstructor
public class DestinationApiController {

  private final DestinationService destinationService;
  private final CurrentUserProvider currentUser;

  // ------------------------------------------------------------------ streams

  @Operation(summary = "List a stream's destinations")
  @ProblemResponses({400, 404})
  @GetMapping("/streams/{streamId}/destinations")
  public List<DestinationResponse> listDestinations(
      @PathVariable UUID projectId, @PathVariable UUID streamId) {
    return destinationService.list(projectId, Owner.STREAM, streamId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Add a destination to a stream",
      description = "While it is on, the stream runs even with nobody connected.")
  @ProblemResponses({400, 404, 422})
  @PostMapping("/streams/{streamId}/destinations")
  @ResponseStatus(HttpStatus.CREATED)
  public DestinationResponse createDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID streamId,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.create(
        projectId, Owner.STREAM, streamId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Change a stream's destination")
  @ProblemResponses({400, 404})
  @PutMapping("/streams/{streamId}/destinations/{id}")
  public DestinationResponse updateDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID streamId,
      @PathVariable UUID id,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.update(
        projectId, Owner.STREAM, streamId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a stream's destination")
  @ProblemResponses({400, 404})
  @DeleteMapping("/streams/{streamId}/destinations/{id}")
  public ResponseEntity<Void> deleteDestination(
      @PathVariable UUID projectId, @PathVariable UUID streamId, @PathVariable UUID id) {
    destinationService.delete(projectId, Owner.STREAM, streamId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  // ------------------------------------------------------------------ resources

  @Operation(summary = "List a resource's destinations")
  @ProblemResponses({400, 404})
  @GetMapping("/resources/{resourceId}/destinations")
  public List<DestinationResponse> listResourceDestinations(
      @PathVariable UUID projectId, @PathVariable UUID resourceId) {
    return destinationService.list(
        projectId, Owner.RESOURCE, resourceId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Add a destination to a resource",
      description =
          "It announces the changes to the records the project serves: created, updated or"
              + " deleted, all of them when operations is left out.")
  @ProblemResponses({400, 404, 422})
  @PostMapping("/resources/{resourceId}/destinations")
  @ResponseStatus(HttpStatus.CREATED)
  public DestinationResponse createResourceDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID resourceId,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.create(
        projectId, Owner.RESOURCE, resourceId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Change a resource's destination")
  @ProblemResponses({400, 404})
  @PutMapping("/resources/{resourceId}/destinations/{id}")
  public DestinationResponse updateResourceDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID resourceId,
      @PathVariable UUID id,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.update(
        projectId, Owner.RESOURCE, resourceId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a resource's destination")
  @ProblemResponses({400, 404})
  @DeleteMapping("/resources/{resourceId}/destinations/{id}")
  public ResponseEntity<Void> deleteResourceDestination(
      @PathVariable UUID projectId, @PathVariable UUID resourceId, @PathVariable UUID id) {
    destinationService.delete(
        projectId, Owner.RESOURCE, resourceId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  // ------------------------------------------------------------------ webhooks

  @Operation(summary = "List a webhook's destinations")
  @ProblemResponses({400, 404})
  @GetMapping("/webhooks/{webhookId}/destinations")
  public List<DestinationResponse> listWebhookDestinations(
      @PathVariable UUID projectId, @PathVariable UUID webhookId) {
    return destinationService.list(
        projectId, Owner.WEBHOOK, webhookId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Add a destination to a webhook",
      description =
          "It gets a copy of each event the webhook sends: as rendered, or with applyChaos as each"
              + " delivery went out (waits, repeats and broken bodies included).")
  @ProblemResponses({400, 404, 422})
  @PostMapping("/webhooks/{webhookId}/destinations")
  @ResponseStatus(HttpStatus.CREATED)
  public DestinationResponse createWebhookDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID webhookId,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.create(
        projectId, Owner.WEBHOOK, webhookId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Change a webhook's destination")
  @ProblemResponses({400, 404})
  @PutMapping("/webhooks/{webhookId}/destinations/{id}")
  public DestinationResponse updateWebhookDestination(
      @PathVariable UUID projectId,
      @PathVariable UUID webhookId,
      @PathVariable UUID id,
      @Valid @RequestBody DestinationRequest request) {
    return destinationService.update(
        projectId, Owner.WEBHOOK, webhookId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a webhook's destination")
  @ProblemResponses({400, 404})
  @DeleteMapping("/webhooks/{webhookId}/destinations/{id}")
  public ResponseEntity<Void> deleteWebhookDestination(
      @PathVariable UUID projectId, @PathVariable UUID webhookId, @PathVariable UUID id) {
    destinationService.delete(
        projectId, Owner.WEBHOOK, webhookId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }
}
