package com.darvybm.mockupapi.controller.api;

import com.darvybm.mockupapi.dto.request.WebhookRequest;
import com.darvybm.mockupapi.dto.request.WebhookStatusRequest;
import com.darvybm.mockupapi.dto.request.WebhookUpdateRequest;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryPage;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryResponse;
import com.darvybm.mockupapi.dto.response.WebhookDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookSummaryResponse;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import com.darvybm.mockupapi.security.CurrentUserProvider;
import com.darvybm.mockupapi.service.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(
    name = "Webhooks",
    description = "Requests the mock API sends to the app being built when something happens")
@RestController
@RequestMapping("/api/projects/{projectId}/webhooks")
@RequiredArgsConstructor
public class WebhookApiController {

  private final WebhookService webhookService;
  private final CurrentUserProvider currentUser;

  @Operation(summary = "List the webhooks", description = "In the order they were made.")
  @ProblemResponses({400, 404})
  @GetMapping
  public List<WebhookSummaryResponse> listWebhooks(@PathVariable UUID projectId) {
    return webhookService.list(projectId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Create a webhook",
      description = "With the standard envelope, signed, and retries on; the rest is set later.")
  @ProblemResponses({400, 404, 422})
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public WebhookSummaryResponse createWebhook(
      @PathVariable UUID projectId, @Valid @RequestBody WebhookRequest request) {
    return webhookService.create(projectId, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Get a webhook")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}")
  public WebhookDetailResponse getWebhook(@PathVariable UUID projectId, @PathVariable UUID id) {
    return webhookService.get(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Change a webhook",
      description = "Its secret is only changed by rotating it.")
  @ProblemResponses({400, 404})
  @PutMapping("/{id}")
  public WebhookDetailResponse updateWebhook(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody WebhookUpdateRequest request) {
    return webhookService.update(projectId, id, request, currentUser.getCurrentUser());
  }

  @Operation(summary = "Pause or resume a webhook")
  @ProblemResponses({400, 404})
  @PatchMapping("/{id}")
  public WebhookSummaryResponse setWebhookStatus(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @Valid @RequestBody WebhookStatusRequest request) {
    return webhookService.setStatus(projectId, id, request.status(), currentUser.getCurrentUser());
  }

  @Operation(summary = "Delete a webhook", description = "Its deliveries go with it.")
  @ProblemResponses({400, 404})
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteWebhook(@PathVariable UUID projectId, @PathVariable UUID id) {
    webhookService.delete(projectId, id, currentUser.getCurrentUser());
    return ResponseEntity.noContent().build();
  }

  @Operation(
      summary = "Send a webhook now",
      description =
          "Whatever its trigger and even when paused. Answers once the first attempt is made.")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/send")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public WebhookDeliveryResponse sendWebhook(@PathVariable UUID projectId, @PathVariable UUID id) {
    return webhookService.send(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "List a webhook's deliveries",
      description =
          "One per event, as its latest attempt, newest first. The counts by outcome ignore the"
              + " outcome asked for.")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}/deliveries")
  public WebhookDeliveryPage listWebhookDeliveries(
      @PathVariable UUID projectId,
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) @Nullable WebhookDeliveryOutcome outcome,
      @RequestParam(required = false) @Nullable String q) {
    return webhookService.deliveries(
        projectId, id, outcome, q, page, size, currentUser.getCurrentUser());
  }

  @Operation(summary = "Get a delivery", description = "With the event's other attempts.")
  @ProblemResponses({400, 404})
  @GetMapping("/{id}/deliveries/{deliveryId}")
  public WebhookDeliveryDetailResponse getWebhookDelivery(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable UUID deliveryId) {
    return webhookService.delivery(projectId, id, deliveryId, currentUser.getCurrentUser());
  }

  @Operation(
      summary = "Send a delivery again",
      description = "The same event and body, as one more attempt.")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/deliveries/{deliveryId}/redeliver")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public WebhookDeliveryResponse redeliverWebhook(
      @PathVariable UUID projectId, @PathVariable UUID id, @PathVariable UUID deliveryId) {
    return webhookService.redeliver(projectId, id, deliveryId, currentUser.getCurrentUser());
  }

  @Operation(summary = "Rotate a webhook's signing secret")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/secret")
  public WebhookDetailResponse rotateWebhookSecret(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return webhookService.rotateSecret(projectId, id, currentUser.getCurrentUser());
  }

  @Operation(summary = "Rotate a webhook's control key")
  @ProblemResponses({400, 404})
  @PostMapping("/{id}/control-key")
  public WebhookDetailResponse rotateWebhookControlKey(
      @PathVariable UUID projectId, @PathVariable UUID id) {
    return webhookService.rotateControlKey(projectId, id, currentUser.getCurrentUser());
  }
}
