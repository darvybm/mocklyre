package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.HttpMethod;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Lightweight endpoint view for lists. */
public record EndpointSummaryResponse(
    UUID id,
    String name,
    HttpMethod method,
    String pathTemplate,
    boolean enabled,
    @Nullable Instant expiresAt,
    int responseCount,
    /** Collection that groups it; null when it is in none. */
    @Nullable String collection,
    Instant updatedAt) {}
