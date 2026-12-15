package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.ReceivedRequest;
import com.darvybm.mocklyre.engine.EndpointChecker;
import com.darvybm.mocklyre.engine.Resolution.ProjectContext;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.RequestLog;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.repository.RequestLogRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What tests do with a p-endpoint through its control endpoints, under {@code
 * /m/{publicId}/_endpoints/{id}}: read the calls it received and start its checks over.
 */
@Service
@RequiredArgsConstructor
public class EndpointControlService {

  private final ProjectRepository projects;
  private final MockEndpointRepository endpoints;
  private final RequestLogRepository logs;
  private final RequestLogStore store;
  private final EndpointChecker checker;
  private final JsonMapper jsonMapper;

  /** The endpoint of a mock API, with what answering for its project takes and its key. */
  public record Target(ProjectContext context, UUID endpointId, String controlKey) {}

  @Transactional(readOnly = true)
  public Optional<ProjectContext> contextOf(String publicId) {
    return projects.findByPublicId(publicId).map(ProjectContext::of);
  }

  @Transactional(readOnly = true)
  public Optional<Target> target(String publicId, UUID endpointId) {
    Optional<Project> project = projects.findByPublicId(publicId);
    if (project.isEmpty()) {
      return Optional.empty();
    }
    Optional<MockEndpoint> endpoint =
        endpoints.findByIdAndProjectId(endpointId, project.get().getId());
    return endpoint.map(found ->
        new Target(ProjectContext.of(project.get()), found.getId(), found.getControlKey()));
  }

  /** The latest calls the endpoint received, newest first; secret headers stay masked. */
  public List<ReceivedRequest> received(Target target, int size) {
    store.flush(target.context().projectId());
    return logs
        .findByEndpointIdOrderByHandledAtDesc(target.endpointId(), PageRequest.of(0, size))
        .stream()
        .map(this::received)
        .toList();
  }

  public void reset(UUID endpointId) {
    checker.reset(endpointId);
  }

  private ReceivedRequest received(RequestLog log) {
    return new ReceivedRequest(
        log.getHandledAt(),
        log.getMethod(),
        log.getPath(),
        pairs(log.getQuery(), false),
        pairs(log.getRequestHeaders(), true),
        log.getRequestBody(),
        log.getStatus());
  }

  /** Name and value pairs, as stored, as an object: the first value of each name. */
  private Map<String, String> pairs(String json, boolean lowerCase) {
    Map<String, String> values = new LinkedHashMap<>();
    JsonNode list = jsonMapper.readTree(json);
    for (JsonNode pair : list) {
      if (pair.size() == 2) {
        String name = pair.get(0).asString();
        values.putIfAbsent(
            lowerCase ? name.toLowerCase(Locale.ROOT) : name, pair.get(1).asString());
      }
    }
    return values;
  }
}
