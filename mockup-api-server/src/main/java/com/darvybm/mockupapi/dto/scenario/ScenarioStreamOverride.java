package com.darvybm.mockupapi.dto.scenario;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** How a stream behaves while the scenario is active. Rates are percentages of its events. */
public record ScenarioStreamOverride(
    UUID streamId,
    boolean paused,
    @Schema(
            description =
                "Multiplies the stream's rhythm: 0.5 is half as many events, 5 is five times.")
        double speed,
    double dropRate,
    double duplicateRate,
    double disorderRate) {}
