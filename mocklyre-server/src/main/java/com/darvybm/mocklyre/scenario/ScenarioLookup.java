package com.darvybm.mocklyre.scenario;

import com.darvybm.mocklyre.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockScenario;
import com.darvybm.mocklyre.repository.MockScenarioRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds the scenario a request is answered with: the one its X-Mocklyre-Scenario header names, or
 * else the project's active one. A header that names no scenario serves the project as it is.
 */
@Component
@RequiredArgsConstructor
public class ScenarioLookup {

  public static final String HEADER = "X-Mocklyre-Scenario";

  private final MockScenarioRepository scenarios;
  private final ScenarioJson json;
  private final ScenarioRateLimiter rateLimiter;

  /**
   * The scenario of a mock request among its project's, counted for its rate limit; null for none.
   */
  public @Nullable AppliedScenario forRequest(List<MockScenario> ofProject, HttpHeaders headers) {
    String asked = headers.getFirst(HEADER);
    String slug = asked == null || asked.isBlank() ? null : asked.strip().toLowerCase(Locale.ROOT);
    return ofProject.stream()
        .filter(scenario -> slug == null ? scenario.isActive() : scenario.getSlug().equals(slug))
        .findFirst()
        .map(scenario -> applied(scenario, rateLimiter.count(scenario.getId())))
        .orElse(null);
  }

  /** The project's active scenario, for streams and webhooks; null for none. */
  @Transactional(readOnly = true)
  public Optional<MockScenario> active(UUID projectId) {
    return scenarios.findByProjectIdAndActiveTrue(projectId);
  }

  /** The records streams and webhooks read: the active scenario's own, or the real ones. */
  @Transactional(readOnly = true)
  public UUID liveDataset(UUID projectId) {
    return active(projectId).map(this::dataset).orElse(MockRecord.REAL);
  }

  /** The records a scenario serves. */
  public UUID dataset(MockScenario scenario) {
    return scenario.getDataJson() == null ? MockRecord.REAL : scenario.dataset();
  }

  private AppliedScenario applied(MockScenario scenario, int requestsThisMinute) {
    Map<UUID, UUID> forced = new HashMap<>();
    for (ScenarioEndpointOverride override : json.endpoints(scenario)) {
      forced.put(override.endpointId(), override.responseId());
    }
    return new AppliedScenario(
        scenario.getId(),
        scenario.getSlug(),
        dataset(scenario),
        json.network(scenario),
        scenario.getAuth(),
        scenario.isIgnoreOwnChaos(),
        forced,
        requestsThisMinute);
  }
}
