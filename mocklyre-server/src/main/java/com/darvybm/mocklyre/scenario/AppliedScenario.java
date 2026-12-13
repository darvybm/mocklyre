package com.darvybm.mocklyre.scenario;

import com.darvybm.mocklyre.dto.scenario.ScenarioNetwork;
import com.darvybm.mocklyre.model.enums.ScenarioAuth;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The scenario a mock request is answered with, and what it changes.
 *
 * @param dataset the records resources serve: the scenario's own, or the real ones
 * @param ignoreOwnChaos whether the latency and failures of endpoints and resources are left out
 * @param forced the response each endpoint answers with, by endpoint id
 * @param requestsThisMinute requests answered with it in the last minute, this one included
 */
public record AppliedScenario(
    UUID id,
    String slug,
    UUID dataset,
    @Nullable ScenarioNetwork network,
    @Nullable ScenarioAuth auth,
    boolean ignoreOwnChaos,
    Map<UUID, UUID> forced,
    int requestsThisMinute) {}
