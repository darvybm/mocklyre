package com.darvybm.mockupapi.dto.scenario;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A step of a sequence: a scenario served for a while. */
public record ScenarioSequenceStep(
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The scenario served during the step; null for the project as it is.")
        @Nullable UUID scenarioId,
    int seconds) {}
