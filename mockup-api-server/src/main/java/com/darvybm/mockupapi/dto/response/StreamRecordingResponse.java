package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.StreamRecordingStatus;
import com.darvybm.mockupapi.model.enums.StreamRecordingStopper;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Minutes of a stream's events kept on request, to download. One records at a time, for up to 5
 * minutes or 10000 events; the server keeps the last 10 and drops the oldest.
 */
public record StreamRecordingResponse(
    String id,
    Instant startedAt,
    @Nullable Instant endedAt,
    int events,
    StreamRecordingStatus status,
    @Schema(description = "Why it ended: stopped by hand, or a limit reached.")
        @Nullable StreamRecordingStopper stoppedBy) {}
