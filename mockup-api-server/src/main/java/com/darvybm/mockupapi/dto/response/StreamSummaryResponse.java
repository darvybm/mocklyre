package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.stream.StreamNotice;
import com.darvybm.mockupapi.dto.stream.StreamPlayback;
import com.darvybm.mockupapi.dto.stream.StreamReplay;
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

public record StreamSummaryResponse(
    UUID id,
    String name,
    @Schema(description = "Icon key, such as \"water\"; null for the default.")
        @Nullable String icon,
    @Schema(description = "Path under the project's mock API, such as \"/humedad\".") String path,
    StreamChannel channel,
    StreamStatus status,
    StreamSource source,
    @Nullable String resourcePath,
    @Nullable StreamResourceMode resourceMode,
    @Nullable StreamReplay replay,
    @Schema(description = "Where the replay goes now; null unless the source is REPLAY.")
        @Nullable StreamPlayback playback,
    @Schema(description = "Progress towards the rhythm's stop; null when it has none.")
        @Nullable StreamRun run,
    @Schema(description = "Secret for the control endpoints, in the X-Control-Key header.")
        String controlKey,
    @Schema(description = "Events sent per minute: 480 is 8 per second.") int eventsPerMinute,
    @Schema(description = "The base rate of the whole stream, all its sources together.")
        int totalPerMinute,
    @Schema(description = "Sources it simulates at once; 1 for a single series.") int entityCount,
    @Schema(description = "Clients connected right now.") int clients,
    @Schema(description = "The numeric field its chart follows; null to chart events per second.")
        @Nullable String chartField,
    @Schema(description = "Latest values of the chart, oldest first.") List<Double> recent,
    @Nullable String unit,
    @Schema(description = "One event as it is sent, for previews.") Map<String, Object> sample,
    Map<String, List<String>> fieldStates,
    List<StreamNotice> notices,
    String typeField,
    String eventName,
    @Schema(description = "One event of each notice as it is sent, by notice name.")
        Map<String, Map<String, Object>> noticeSamples,
    @Schema(description = "Events sent since midnight.") long eventsToday,
    Instant updatedAt) {}
