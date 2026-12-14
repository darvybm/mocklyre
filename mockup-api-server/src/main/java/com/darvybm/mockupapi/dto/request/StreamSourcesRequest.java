package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A page of a stream's sources, as the stream would make them. */
public record StreamSourcesRequest(
    @NotNull StreamEmitter emitter,
    @Min(1) @Max(1000) int entityCount,
    @Schema(description = "Only sources whose id has this.") @Size(max = 100)
        @Nullable String query,
    @Schema(description = "From 0.") @Min(0) int page,
    @Min(1) @Max(100) int size) {}
