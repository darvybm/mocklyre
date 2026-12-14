package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Fields not saved yet, for one example event. */
public record StreamPreviewRequest(
    @Schema(description = "Asks for the same example again: that of the source at this position.")
        @Min(0)
        @Nullable Integer seed,
    @NotNull @Size(max = 50) @Valid List<ResourceFieldDto> fields,
    @Min(1) @Max(1000) int entityCount,
    @Schema(description = "The source whose id, traits and state fields linked to it take.")
        @Nullable StreamEmitter emitter,
    @Schema(description = "Fields with a value only in some states; null in the rest.")
        @Nullable Map<String, List<String>> fieldStates) {}
