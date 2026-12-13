package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.ProjectColor;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Lightweight project view for lists. */
public record ProjectSummaryResponse(
    UUID id,
    String name,
    @Nullable String description,
    @Nullable ProjectColor color,
    @Nullable String icon,
    String publicId,
    int endpointCount,
    Instant updatedAt) {}
