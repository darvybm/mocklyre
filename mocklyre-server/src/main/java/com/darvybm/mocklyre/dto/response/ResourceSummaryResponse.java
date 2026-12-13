package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.ResourceOperation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ResourceSummaryResponse(
    UUID id,
    String name,
    @Schema(description = "Icon key, such as \"people\"; null for the default.")
        @Nullable String icon,
    String basePath,
    List<ResourceOperation> operations,
    @Schema(description = "Endpoints whose responses read its records, as \"GET /users/me\".")
        List<String> readBy,
    int fieldCount,
    int recordCount,
    @Schema(description = "Base paths of the resources it points to or that point to it.")
        List<String> relatedPaths,
    Instant updatedAt) {}
