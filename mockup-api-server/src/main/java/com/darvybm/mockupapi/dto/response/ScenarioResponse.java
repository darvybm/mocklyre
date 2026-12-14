package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.scenario.ScenarioData;
import com.darvybm.mockupapi.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioNetwork;
import com.darvybm.mockupapi.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mockupapi.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mockupapi.model.enums.ScenarioAuth;
import com.darvybm.mockupapi.model.enums.ScenarioPreset;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A scenario with every part it changes. */
public record ScenarioResponse(
    UUID id,
    String name,
    @Schema(description = "Value of the X-Mockup-Scenario header that applies it to one request.")
        String slug,
    @Schema(description = "Whether every request of the project is served with this scenario.")
        boolean active,
    @Nullable ScenarioPreset preset,
    Instant createdAt,
    Instant updatedAt,
    @Schema(description = "Null keeps the real records.") @Nullable ScenarioData data,
    @Nullable ScenarioNetwork network,
    @Nullable ScenarioAuth auth,
    @Schema(
            description =
                "Leaves out the latency, failures and chaos of endpoints, resources, streams and"
                    + " webhooks while it serves; otherwise they add up with its own.")
        boolean ignoreOwnChaos,
    List<ScenarioEndpointOverride> endpoints,
    List<ScenarioStreamOverride> streams,
    List<ScenarioWebhookOverride> webhooks) {}
