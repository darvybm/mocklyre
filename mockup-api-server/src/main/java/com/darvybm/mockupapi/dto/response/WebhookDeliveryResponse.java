package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import com.darvybm.mockupapi.model.enums.WebhookDeliveryOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One attempt to deliver an event. */
public record WebhookDeliveryResponse(
    UUID id,
    @Schema(description = "The event it delivers; its attempts share it.") String eventId,
    String eventType,
    Instant at,
    int attempt,
    int maxAttempts,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "What the app answered; null when it did not answer in time.")
        @Nullable Integer statusCode,
    int durationMs,
    WebhookDeliveryOutcome outcome,
    @Schema(description = "Sent by hand: \"Enviar ahora\" or a redelivery.") boolean manual,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The chaos that touched it, if any.")
        @Nullable WebhookChaosKind chaos) {}
