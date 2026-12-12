package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import com.darvybm.mockupapi.model.enums.DestinationStatus;
import com.darvybm.mockupapi.model.enums.RecordChange;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A destination as the request made it, with what it has done since. */
public record DestinationResponse(
    UUID id,
    UUID connectionId,
    boolean enabled,
    @Schema(description = "Topic, queue, table, bucket... as the service calls it.") String target,
    DestinationFormat format,
    @Schema(description = "Event field whose value groups events, such as a source id.")
        @Nullable String partitionKey,
    int batchSize,
    int batchIntervalMs,
    DestinationCompression compression,
    @Schema(description = "Whether the stream's chaos (drops, repeats...) also reaches it.")
        boolean applyChaos,
    @Schema(
            description =
                "For a resource's destinations, which changes to its records are announced;\n"
                    + "null elsewhere.")
        @Nullable List<RecordChange> operations,
    DestinationStatus status,
    long sentCount,
    @Schema(description = "Events sent per minute over the last 30 minutes, oldest first.")
        List<Integer> sentPerMinute,
    @Nullable String lastError,
    Instant createdAt) {}
