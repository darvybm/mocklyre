package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What a stream's events carry and how fast they go. */
public record StreamUpdateRequest(
    @NotBlank @Size(max = 100) String name,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Size(max = 40) @Nullable String icon,
    @Schema(description = "Unique among the project's streams; a new path stops the old one.")
        @NotBlank
        @Size(max = 255)
        @Pattern(regexp = StreamPaths.PATTERN, message = StreamPaths.MESSAGE)
        String path,
    @NotNull StreamChannel channel,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Ignored while the source is a resource, which sends as one entity.")
        @Min(1)
        @Max(1000)
        int entityCount,
    @NotNull StreamEmitter emitter,
    @NotNull StreamSource source,
    @NotNull @Size(max = 50) @Valid List<ResourceFieldDto> fields,
    @Schema(
            description =
                "The states in which a field of the first level has a value, by field name; out of"
                    + " them it is sent as null. A field not listed always has one.")
        @NotNull
        Map<String, List<String>> fieldStates,
    @Schema(description = "Events sent at moments besides the regular ones; empty for none.")
        @NotNull
        @Size(max = 50)
        List<StreamNotice> notices,
    @Schema(description = "With notices, the field that tells events apart, such as \"type\".")
        @NotNull
        @Size(max = 60)
        String typeField,
    @Schema(description = "With notices, what the type field says on regular events.")
        @NotNull
        @Size(max = 40)
        String eventName,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Required when the source is RESOURCE.")
        @Nullable String resourcePath,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable StreamResourceMode resourceMode,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Required when the source is REPLAY.")
        @Nullable StreamReplay replay,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "A numeric field the chart follows; null charts how many events arrive.")
        @Nullable String chartField,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Size(max = 12) @Nullable String unit,
    @Schema(requiredMode = RequiredMode.REQUIRED, description = "The base rate.")
        int eventsPerMinute,
    @NotNull StreamRhythm rhythm,
    @NotNull StreamChaos chaos,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description =
                "Makes the generated data repeat: with the same seed, values, sources and chaos"
                    + " come out in the same order each time the stream starts over. Null for"
                    + " different data each time. From 0 to 2147483647.")
        @Min(0)
        @Nullable Integer seed) {}
