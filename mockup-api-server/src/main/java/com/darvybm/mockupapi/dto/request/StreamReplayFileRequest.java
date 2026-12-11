package com.darvybm.mockupapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * An uploaded file of events, read: NDJSON (one JSON object per line, or {"at", "event"} as
 * recordings are) or CSV with a header row. A column or key "at" or "timestamp" gives times. Up to
 * 10 MB or 50000 events.
 */
public record StreamReplayFileRequest(
    @NotBlank @Size(max = 255) String name,
    @Schema(description = "The file's text.") @NotNull String content) {}
