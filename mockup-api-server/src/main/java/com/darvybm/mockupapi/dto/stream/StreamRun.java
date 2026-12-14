package com.darvybm.mockupapi.dto.stream;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** How far a stream with a stop has gone since it started, counted up to countedAt. */
public record StreamRun(
    long sent,
    @Schema(description = "Seconds it has been sending, paused time left out.") double seconds,
    Instant countedAt,
    @Schema(description = "It reached its stop and paused; resuming starts the count again.")
        boolean finished) {}
