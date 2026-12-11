package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record WebhookRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Icon key, such as \"bell\"; null for the default.")
        @Size(max = 40)
        @Nullable String icon,
    @Schema(description = "An http or https address.") @NotBlank @Size(max = 2048) String url,
    @NotNull @Valid WebhookTrigger trigger,
    @NotNull WebhookStatus status) {}
