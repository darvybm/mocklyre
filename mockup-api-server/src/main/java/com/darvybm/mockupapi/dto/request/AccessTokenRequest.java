package com.darvybm.mockupapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record AccessTokenRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(
            description = "Days until it stops working, from 1 to 365; null for never.",
            requiredMode = Schema.RequiredMode.REQUIRED)
        @Min(1)
        @Max(365)
        @Nullable Integer expiresInDays) {}
