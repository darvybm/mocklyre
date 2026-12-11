package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.ResourceOperation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record ResourceRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Icon key, such as \"people\"; null for the default.")
        @Size(max = 40)
        @Nullable String icon,
    @NotBlank
        @Size(max = 255)
        @Pattern(
            regexp = "^(?:/[A-Za-z0-9._~-]+)+$",
            message = "must start with '/' and have no parameters, such as /pokemon")
        String basePath,
    @NotEmpty @Size(max = 50) @Valid List<ResourceFieldDto> fields,
    @Schema(
            description =
                "The routes it answers: list, get one, create, replace (PUT), update (PATCH),"
                    + " delete.")
        @NotEmpty
        List<@NotNull ResourceOperation> operations,
    @Schema(
            description =
                "Field that identifies each record: a top-level INTEGER, UUID or STRING one."
                    + " Defaults to \"id\".")
        @Size(max = 60)
        @Nullable String idField,
    @Schema(
            description =
                "Records a list returns when the request does not ask for a size. Defaults to 20.")
        @Min(1)
        @Max(1000)
        @Nullable Integer defaultPageSize,
    @Schema(
            description =
                "Most records a list returns, whatever the request asks. Defaults to 100.")
        @Min(1)
        @Max(1000)
        @Nullable Integer maxPageSize,
    @Schema(
            description =
                "Shortest latency of its routes in ms. Null, with delayMaxMs, takes the project's"
                    + " default; equal to delayMaxMs for a fixed latency.")
        @Min(0)
        @Max(10_000)
        @Nullable Integer delayMinMs,
    @Schema(
            description =
                "Longest latency of its routes in ms: each call waits a random time in between.")
        @Min(0)
        @Max(10_000)
        @Nullable Integer delayMaxMs,
    @Schema(description = "Share of calls, 0 to 100, that fail on purpose. Defaults to 0.")
        @Min(0)
        @Max(100)
        @Nullable Integer failureRate,
    @Schema(description = "What a failed call answers, such as 503. Defaults to 503.")
        @Min(400)
        @Max(599)
        @Nullable Integer failureStatusCode,
    @Schema(
            description =
                "Initial records; when absent, the server generates them from the fields.")
        @Size(max = 1000)
        @Nullable List<Map<String, Object>> records) {}
