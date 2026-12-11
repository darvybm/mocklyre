package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse.Answer;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryDetailResponse.SentRequest;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryResponse;
import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One attempt to deliver an event, as kept. */
public record WebhookAttempt(
    UUID id,
    UUID webhookId,
    String eventId,
    String eventType,
    Instant at,
    int attempt,
    int maxAttempts,
    @Nullable Integer statusCode,
    int durationMs,
    WebhookDeliveryOutcome outcome,
    boolean manual,
    @Nullable WebhookChaosKind chaos,
    SentRequest request,
    @Nullable Answer response,
    @Nullable Instant nextAttemptAt) {

  public WebhookDeliveryResponse summary() {
    return new WebhookDeliveryResponse(
        id,
        eventId,
        eventType,
        at,
        attempt,
        maxAttempts,
        statusCode,
        durationMs,
        outcome,
        manual,
        chaos);
  }
}
