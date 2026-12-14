package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@Schema(
    description =
        "A personal token for the API, for scripts, CI and the CLI; its value is only shown once.")
public record AccessTokenResponse(
    UUID id,
    String name,
    @Schema(description = "The first characters, to tell tokens apart: \"mk_7f3a\".") String prefix,
    Instant createdAt,
    @Nullable Instant lastUsedAt,
    @Nullable Instant expiresAt) {}
