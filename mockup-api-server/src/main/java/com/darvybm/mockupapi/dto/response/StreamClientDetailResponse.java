package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A client with what it asked for, what happened to its connection and what it got last. */
public record StreamClientDetailResponse(
    String id,
    String address,
    String agent,
    Instant connectedAt,
    long eventsReceived,
    @Schema(description = "WebSocket: what it subscribed to; null on SSE.")
        @Nullable StreamClientSubscription subscription,
    @Schema(description = "Newest first.") List<StreamClientEvent> history,
    @Schema(description = "The last events it received, newest first; up to 50.")
        List<StreamClientRecentEvent> recent) {}
