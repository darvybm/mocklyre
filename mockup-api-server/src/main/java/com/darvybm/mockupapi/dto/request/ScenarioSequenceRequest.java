package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.scenario.ScenarioSequenceStep;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Scenarios one after the other, each for a while. */
public record ScenarioSequenceRequest(
    @NotBlank @Size(max = 80) String name,
    @NotNull List<ScenarioSequenceStep> steps,
    @Schema(description = "Starts over after the last step instead of stopping.") boolean loop) {}
