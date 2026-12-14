package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.dto.request.ListFormat;
import com.darvybm.mocklyre.dto.request.ResourceFieldDto;
import com.darvybm.mocklyre.model.enums.ResourceOperation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ResourceDetailResponse(
    UUID id,
    UUID projectId,
    String name,
    String basePath,
    String idField,
    @Schema(description = "Icon key, such as \"people\"; null for the default.")
        @Nullable String icon,
    List<ResourceFieldDto> fields,
    List<ResourceOperation> operations,
    int defaultPageSize,
    int maxPageSize,
    @Schema(
            description =
                "Shortest latency of its routes in ms; null, with delayMaxMs, for the project's"
                    + " default.")
        @Nullable Integer delayMinMs,
    @Schema(description = "Longest latency of its routes in ms.") @Nullable Integer delayMaxMs,
    @Schema(description = "Share of calls, 0 to 100, that fail on purpose.") int failureRate,
    @Schema(description = "What a failed call answers, such as 503.") int failureStatusCode,
    @Schema(description = "How its lists look; null when they follow the project's settings.")
        @Nullable ListFormat listFormat,
    @Schema(description = "Endpoints whose responses read its records, as \"GET /users/me\".")
        List<String> readBy,
    int recordCount,
    @Schema(
            description =
                "Records it keeps at most, as the server is set up; creating, generating or"
                    + " importing past it is refused.")
        int recordLimit,
    Instant createdAt,
    Instant updatedAt) {}
