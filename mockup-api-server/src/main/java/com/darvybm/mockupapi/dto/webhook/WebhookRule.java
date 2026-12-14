package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.RuleOperator;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A condition on the data of what triggers the webhook. */
public record WebhookRule(
    UUID id,
    @Schema(description = "JSON path into the data, such as \"$.amount\" or \"$.customer.email\".")
        String key,
    RuleOperator operator,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable String value) {}
