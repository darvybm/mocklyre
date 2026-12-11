package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A webhook as a whole; its status is changed apart. */
public record WebhookUpdateRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Size(max = 40) @Nullable String icon,
    @NotBlank @Size(max = 2048) String url,
    @NotNull WebhookTrigger trigger,
    @NotNull WebhookContent content,
    @NotNull WebhookDeliverySettings delivery,
    @NotNull WebhookSignature signature,
    @NotNull WebhookChaos chaos) {}
