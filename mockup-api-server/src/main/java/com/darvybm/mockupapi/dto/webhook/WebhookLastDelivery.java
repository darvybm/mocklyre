package com.darvybm.mockupapi.dto.webhook;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record WebhookLastDelivery(
    Instant at,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "What the app answered; null when it did not answer in time.")
        @Nullable Integer statusCode,
    int durationMs) {}
