package com.darvybm.mocklyre.scenario;

import com.darvybm.mocklyre.dto.scenario.ScenarioData;
import com.darvybm.mocklyre.dto.scenario.ScenarioEndpointOverride;
import com.darvybm.mocklyre.dto.scenario.ScenarioNetwork;
import com.darvybm.mocklyre.dto.scenario.ScenarioSequenceStep;
import com.darvybm.mocklyre.dto.scenario.ScenarioStreamOverride;
import com.darvybm.mocklyre.dto.scenario.ScenarioWebhookOverride;
import com.darvybm.mocklyre.model.entity.MockScenario;
import com.darvybm.mocklyre.model.entity.ScenarioSequence;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes the JSON parts of scenarios and sequences. */
@Component
@RequiredArgsConstructor
public class ScenarioJson {

  private static final TypeReference<List<ScenarioEndpointOverride>> ENDPOINTS =
      new TypeReference<>() {};
  private static final TypeReference<List<ScenarioStreamOverride>> STREAMS =
      new TypeReference<>() {};
  private static final TypeReference<List<ScenarioWebhookOverride>> WEBHOOKS =
      new TypeReference<>() {};
  private static final TypeReference<List<ScenarioSequenceStep>> STEPS = new TypeReference<>() {};

  private final JsonMapper mapper;

  public @Nullable String write(@Nullable Object value) {
    return value == null ? null : mapper.writeValueAsString(value);
  }

  public @Nullable ScenarioData data(MockScenario scenario) {
    String json = scenario.getDataJson();
    return json == null ? null : mapper.readValue(json, ScenarioData.class);
  }

  public @Nullable ScenarioNetwork network(MockScenario scenario) {
    String json = scenario.getNetworkJson();
    return json == null ? null : mapper.readValue(json, ScenarioNetwork.class);
  }

  public List<ScenarioEndpointOverride> endpoints(MockScenario scenario) {
    return mapper.readValue(scenario.getEndpointsJson(), ENDPOINTS);
  }

  public List<ScenarioStreamOverride> streams(MockScenario scenario) {
    return mapper.readValue(scenario.getStreamsJson(), STREAMS);
  }

  public List<ScenarioWebhookOverride> webhooks(MockScenario scenario) {
    return mapper.readValue(scenario.getWebhooksJson(), WEBHOOKS);
  }

  public List<ScenarioSequenceStep> steps(ScenarioSequence sequence) {
    return mapper.readValue(sequence.getStepsJson(), STEPS);
  }
}
