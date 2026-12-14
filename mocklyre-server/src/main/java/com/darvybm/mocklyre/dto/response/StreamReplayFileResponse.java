package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.StreamReplayFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record StreamReplayFileResponse(
    String id,
    String name,
    StreamReplayFormat format,
    int events,
    @Nullable Integer durationSeconds,
    @Schema(description = "Lines that could not be read, left out; the first 20.")
        List<StreamReplaySkipped> skipped,
    @Schema(description = "The first events, as they will be sent.")
        List<Map<String, Object>> sample) {}
