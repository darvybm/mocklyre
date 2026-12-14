package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public record StreamSendEventResponse(
    @Schema(description = "Clients it went to.") int clients, Instant sentAt) {}
