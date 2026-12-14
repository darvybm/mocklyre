package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.WebhookStatus;
import jakarta.validation.constraints.NotNull;

public record WebhookStatusRequest(@NotNull WebhookStatus status) {}
