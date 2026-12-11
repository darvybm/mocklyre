package com.darvybm.mockupapi.dto.scenario;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** A p-endpoint that answers with one of its responses, whatever its rules say. */
public record ScenarioEndpointOverride(
    UUID endpointId,
    @Schema(description = "The response sent whatever the rules say.") UUID responseId) {}
