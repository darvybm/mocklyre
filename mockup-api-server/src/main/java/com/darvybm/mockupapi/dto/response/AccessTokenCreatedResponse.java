package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A token just created: the only response that carries its whole value. */
public record AccessTokenCreatedResponse(
    UUID id,
    String name,
    String prefix,
    Instant createdAt,
    @Nullable Instant lastUsedAt,
    @Nullable Instant expiresAt,
    @Schema(description = "The whole token. It is not stored in clear and cannot be read again.")
        String token) {}
