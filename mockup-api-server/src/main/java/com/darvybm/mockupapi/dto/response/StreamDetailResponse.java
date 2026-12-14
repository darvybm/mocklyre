package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.request.ResourceFieldDto;
import com.darvybm.mockupapi.dto.stream.StreamChaos;
import com.darvybm.mockupapi.dto.stream.StreamEmitter;
import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
import com.darvybm.mockupapi.dto.stream.StreamRhythm;
import com.darvybm.mockupapi.dto.stream.StreamRun;
import com.darvybm.mockupapi.model.enums.StreamChannel;
import com.darvybm.mockupapi.model.enums.StreamResourceMode;
import com.darvybm.mockupapi.model.enums.StreamSource;
import com.darvybm.mockupapi.model.enums.StreamStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A stream with everything that makes its events. */
public record StreamDetailResponse(
    UUID id,
    String name,
    @Nullable String icon,
    String path,
    StreamChannel channel,
    StreamStatus status,
    StreamSource source,
    @Nullable String resourcePath,
    @Nullable StreamResourceMode resourceMode,
    @Nullable StreamReplay replay,
    @Nullable StreamPlayback playback,
    @Nullable StreamRun run,
    String controlKey,
    int eventsPerMinute,
    int totalPerMinute,
    int entityCount,
    int clients,
    @Nullable String chartField,
    List<Double> recent,
    @Nullable String unit,
    Map<String, Object> sample,
    Map<String, List<String>> fieldStates,
    List<StreamNotice> notices,
    String typeField,
    String eventName,
    Map<String, Map<String, Object>> noticeSamples,
    long eventsToday,
    Instant updatedAt,
    StreamEmitter emitter,
    @Schema(description = "Makes the generated data repeat; null for different data each time.")
        @Nullable Integer seed,
    @Schema(description = "Its own fields; kept while it reads a resource or plays events back.")
        List<ResourceFieldDto> fields,
    StreamRhythm rhythm,
    StreamChaos chaos) {}
