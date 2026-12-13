package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.ProjectColor;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ProjectResponse(
    UUID id,
    String name,
    @Nullable String description,
    @Nullable ProjectColor color,
    @Nullable String icon,
    String publicId,
    ProjectSettingsResponse settings,
    AuthSettingsResponse auth,
    int endpointCount,
    Instant createdAt,
    Instant updatedAt) {}
