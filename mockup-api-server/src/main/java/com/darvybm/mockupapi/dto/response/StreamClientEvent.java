package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.StreamChaosKind;
import com.darvybm.mockupapi.model.enums.StreamClientEventKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** Something that happened to a client's connection. */
public record StreamClientEvent(
    Instant at,
    StreamClientEventKind kind,
    @Schema(description = "The chaos that dropped it, if any.") @Nullable StreamChaosKind chaos) {}
