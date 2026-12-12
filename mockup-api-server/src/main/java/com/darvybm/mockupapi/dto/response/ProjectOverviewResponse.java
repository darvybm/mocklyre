package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A project's traffic over the last day, by hour, and what its other screens do not carry. */
public record ProjectOverviewResponse(
    @Schema(description = "The last 24 hours, oldest first, as the start of each hour.")
        List<Instant> hours,
    @Schema(description = "Requests answered with 1xx-3xx per hour.") List<Integer> ok,
    @Schema(description = "Requests answered with 4xx-5xx per hour.") List<Integer> errors,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            description =
                "Latency under which 95 % of the last day's requests were answered; null without"
                    + " any.")
        @Nullable Integer p95LatencyMs,
    boolean docsShared,
    @Schema(description = "Whether the mock has answered any request yet, for the first steps.")
        boolean hasRequests) {}
