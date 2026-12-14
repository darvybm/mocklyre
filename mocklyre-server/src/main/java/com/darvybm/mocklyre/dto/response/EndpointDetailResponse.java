package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Full endpoint view, including every response and rule. */
public record EndpointDetailResponse(
    UUID id,
    UUID projectId,
    String name,
    @Nullable String description,
    HttpMethod method,
    String pathTemplate,
    boolean enabled,
    @Nullable Instant expiresAt,
    AuthMode authMode,
    /** The endpoint's own authentication, without secrets; present only when it is custom. */
    @Nullable AuthSettingsResponse auth,
    List<EndpointResponseDto> responses,
    /** Collection that groups it; null when it is in none. */
    @Nullable String collection,
    Instant createdAt,
    Instant updatedAt) {}
