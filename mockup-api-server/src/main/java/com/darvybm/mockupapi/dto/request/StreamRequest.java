package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import com.darvybm.mockupapi.model.enums.StreamTemplate;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A new stream: from a template of fields of its own, or from one of the project's resources. */
public record StreamRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Size(max = 40) @Nullable String icon,
    @NotBlank @Size(max = 255) @Pattern(regexp = StreamPaths.PATTERN, message = StreamPaths.MESSAGE)
        String path,
    @NotNull StreamChannel channel,
    @NotNull StreamStatus status,
    @Schema(description = "FIELDS or RESOURCE; a replay is chosen once the stream exists.") @NotNull
        StreamSource source,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Required when the source is FIELDS.")
        @Nullable StreamTemplate template,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Required when the source is RESOURCE.")
        @Nullable String resourcePath,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable StreamResourceMode resourceMode,
    @Min(1) @Max(60_000) int eventsPerMinute,
    @Min(1) @Max(1000) int entityCount) {}
