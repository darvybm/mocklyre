package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.SnapshotAction;
import com.darvybm.mockupapi.model.enums.SnapshotKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record SnapshotSummaryResponse(
    UUID id,
    String name,
    SnapshotKind kind,
    @Schema(description = "Only for automatic ones: the action it was taken before.")
        @Nullable SnapshotAction action,
    @Schema(description = "Only for automatic ones: the resource or snapshot the action was on.")
        @Nullable String actionTarget,
    Instant createdAt,
    int resourceCount,
    int recordCount,
    long sizeBytes) {}
