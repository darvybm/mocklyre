package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

public record SnapshotRestoreResponse(
    int restoredRecords,
    @Schema(
            description =
                "The snapshot taken just before restoring; null when automatic snapshots are off.")
        @Nullable SnapshotSummaryResponse backup) {}
