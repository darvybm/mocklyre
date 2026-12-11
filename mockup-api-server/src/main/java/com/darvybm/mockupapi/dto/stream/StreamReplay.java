package com.darvybm.mockupapi.dto.stream;

import com.darvybm.mockupapi.model.enums.StreamReplayFrom;
import com.darvybm.mockupapi.model.enums.StreamReplayTiming;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/** Events a stream plays back, from a file uploaded or one of its recordings. */
public record StreamReplay(
    StreamReplayFrom from,
    @Schema(description = "The file's or the recording's id.") String id,
    @Schema(description = "The file's name, or the recording's start.") String name,
    int events,
    @Schema(description = "From the first event to the last; null when the events carry no times.")
        @Nullable Integer durationSeconds,
    @Schema(description = "ORIGINAL needs times.") StreamReplayTiming timing,
    @Schema(
            description = "1, 2 or 10 times as fast; with ORIGINAL timing.",
            allowableValues = {"1", "2", "10"})
        int speed,
    @Schema(description = "Starts over at the end; otherwise the stream pauses there.")
        boolean loop) {}
