package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.WebhookStatus;
import jakarta.validation.constraints.NotNull;

public record WebhookStatusRequest(@NotNull WebhookStatus status) {}
