package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.model.entity.EndpointResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.MockScenario;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.ResponseRule;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * All a project's mock API needs to decide how it answers: its settings and access, its enabled
 * endpoints with their responses, its resources and its scenarios. The entities are whole and no
 * longer tied to a database session; they are shared by every request, so nobody changes them.
 */
public record ProjectRoutes(
    Project project,
    List<MockEndpoint> endpoints,
    List<MockResource> resources,
    List<MockScenario> scenarios) {

  /** What an entity takes besides its texts, roughly. */
  private static final int ENTITY_BYTES = 512;

  /** About how many bytes it takes in memory, to bound how much is kept. */
  int weight() {
    long bytes = ENTITY_BYTES;
    for (MockEndpoint endpoint : endpoints) {
      bytes += ENTITY_BYTES + size(endpoint.getChecksJson());
      for (EndpointResponse response : endpoint.getResponses()) {
        bytes += ENTITY_BYTES + size(response.getBody()) + size(response.getSourceJson());
        for (var header : response.getHeaders().entrySet()) {
          bytes += size(header.getKey()) + size(header.getValue());
        }
        for (ResponseRule rule : response.getRules()) {
          bytes += ENTITY_BYTES + size(rule.getKey()) + size(rule.getValue());
        }
      }
    }
    for (MockResource resource : resources) {
      bytes += ENTITY_BYTES + size(resource.getFieldsJson());
    }
    for (MockScenario scenario : scenarios) {
      bytes +=
          ENTITY_BYTES
              + size(scenario.getEndpointsJson())
              + size(scenario.getStreamsJson())
              + size(scenario.getWebhooksJson());
    }
    return (int) Math.min(bytes, Integer.MAX_VALUE);
  }

  /** Two bytes per character: the most a text takes. */
  private static long size(@Nullable String text) {
    return text == null ? 0 : 2L * text.length();
  }
}
