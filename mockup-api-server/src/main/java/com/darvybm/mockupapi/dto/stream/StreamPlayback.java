package com.darvybm.mockupapi.dto.stream;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * The replay's place: the pass it is on and when that pass began, to count forward from. Without
 * loop it ends at the last event and the stream pauses.
 */
public record StreamPlayback(
    Instant passStartedAt,
    @Schema(description = "1 on the first pass.") int pass,
    @Schema(description = "Seconds a whole pass takes at the speed chosen.") double passSeconds,
    boolean finished) {}
