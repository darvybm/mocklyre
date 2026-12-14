package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One attempt with the request as sent, the app's answer and the event's other attempts. */
public record WebhookDeliveryDetailResponse(
    UUID id,
    String eventId,
    String eventType,
    Instant at,
    int attempt,
    int maxAttempts,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable Integer statusCode,
    int durationMs,
    WebhookDeliveryOutcome outcome,
    boolean manual,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable WebhookChaosKind chaos,
    SentRequest request,
    @Schema(requiredMode = RequiredMode.REQUIRED, description = "Null when the app did not answer.")
        @Nullable Answer response,
    @Schema(description = "Every attempt for the same event, oldest first, this one included.")
        List<WebhookDeliveryResponse> attempts,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable Instant nextAttemptAt) {

  public record SentRequest(String method, String url, Map<String, String> headers, String body) {}

  public record Answer(Map<String, String> headers, String body) {}
}
