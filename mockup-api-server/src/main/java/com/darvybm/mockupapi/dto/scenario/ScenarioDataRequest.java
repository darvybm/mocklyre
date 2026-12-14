package com.darvybm.mockupapi.dto.scenario;

import com.darvybm.mockupapi.model.enums.ScenarioDataSource;
import com.darvybm.mockupapi.model.enums.ScenarioTemplate;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Where a scenario's records come from: a template, a snapshot or a copy of the real ones. */
public record ScenarioDataRequest(
    @NotNull ScenarioDataSource source,
    @Schema(requiredMode = RequiredMode.NOT_REQUIRED, description = "For TEMPLATE.")
        @Nullable ScenarioTemplate template,
    @Schema(requiredMode = RequiredMode.NOT_REQUIRED, description = "For SNAPSHOT.")
        @Nullable UUID snapshotId) {}
