package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/** A client connected to a stream now. */
public record StreamClientResponse(
    String id,
    @Schema(description = "Where it connects from, such as \"189.203.14.7\".") String address,
    @Schema(description = "What it says it is, such as \"python-requests/2.32\".") String agent,
    Instant connectedAt,
    long eventsReceived) {}
