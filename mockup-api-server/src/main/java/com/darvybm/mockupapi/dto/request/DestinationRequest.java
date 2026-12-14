package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.darvybm.mockupapi.model.enums.RecordChange;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record DestinationRequest(
    @NotNull UUID connectionId,
    boolean enabled,
    @Schema(description = "Topic, queue, table, bucket... as the service calls it.")
        @NotBlank
        @Size(max = 200)
        String target,
    @NotNull DestinationFormat format,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Event field whose value groups events, such as a source id.")
        @Size(max = 200)
        @Nullable String partitionKey,
    @Min(1) @Max(10_000) int batchSize,
    @Min(0) @Max(300_000) int batchIntervalMs,
    @NotNull DestinationCompression compression,
    @Schema(description = "Whether the stream's chaos (drops, repeats...) also reaches it.")
        boolean applyChaos,
    @Schema(
            description =
                "For a resource's destinations, which changes to its records are announced;\n"
                    + "null elsewhere.")
        @Nullable List<RecordChange> operations) {}
