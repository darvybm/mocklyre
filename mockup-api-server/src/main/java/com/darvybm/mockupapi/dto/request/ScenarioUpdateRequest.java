package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.dto.scenario.ScenarioDataRequest;
import com.darvybm.mockupapi.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioNetwork;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.model.enums.ScenarioAuth;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A scenario as a whole: each part it changes, or null to leave that part as it is. */
public record ScenarioUpdateRequest(
    @NotBlank @Size(max = 80) String name,
    @NotBlank
        @Size(max = 40)
        @Pattern(regexp = ScenarioCreateRequest.SLUG, message = ScenarioCreateRequest.SLUG_MESSAGE)
        String slug,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Valid @Nullable ScenarioDataRequest data,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable ScenarioNetwork network,
    @Schema(requiredMode = RequiredMode.REQUIRED) @Nullable ScenarioAuth auth,
    @Schema(
            description =
                "Leaves out the latency, failures and chaos of endpoints, resources, streams and"
                    + " webhooks while it serves; otherwise they add up with its own.")
        boolean ignoreOwnChaos,
    @NotNull @Size(max = 200) List<ScenarioEndpointOverride> endpoints,
    @NotNull @Size(max = 100) List<ScenarioStreamOverride> streams,
    @NotNull @Size(max = 100) List<ScenarioWebhookOverride> webhooks) {}
