package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.request.EndpointPaths;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.WebhookPaths;
import com.darvybm.mocklyre.dto.response.EndpointDetailResponse;
import com.darvybm.mocklyre.dto.response.EndpointSummaryResponse;
import com.darvybm.mocklyre.dto.response.PageResponse;
import com.darvybm.mocklyre.exception.BusinessRuleException;
import com.darvybm.mocklyre.exception.ConflictException;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.mapper.MockEndpointMapper;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.validation.EntityValidator;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Management of hand-defined endpoints, always scoped to a project owned by the caller. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MockEndpointService {

  static final String COPY_SUFFIX = " (copy)";
  static final int MAX_COPY_ATTEMPTS = 50;

  private final MockEndpointRepository endpointRepository;
  private final ProjectService projectService;
  private final MockEndpointMapper endpointMapper;
  private final EntityValidator entityValidator;
  private final StreamLinks streamLinks;
  private final ResourceSources sources;

  public PageResponse<EndpointSummaryResponse> list(UUID projectId, User owner, Pageable pageable) {
    Project project = projectService.getOwnedProject(projectId, owner);
    return PageResponse.of(
        endpointRepository.findAllByProjectId(project.getId(), pageable),
        endpointMapper::toSummary);
  }

  public EndpointDetailResponse get(UUID projectId, UUID id, User owner) {
    return endpointMapper.toDetail(findOwned(projectId, id, owner));
  }

  @Transactional
  public EndpointDetailResponse create(UUID projectId, EndpointRequest request, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    requireCapacity(project);
    requireRouteAvailable(project, request.method(), request.pathTemplate(), null);
    WebhookPaths.requireFree("pathTemplate", request.pathTemplate());
    EndpointPaths.requireFree("pathTemplate", request.pathTemplate());
    streamLinks.requireFreeOfStreams(project.getId(), request.pathTemplate().strip());
    sources.requireValid(project.getId(), request);
    MockEndpoint endpoint = endpointMapper.toEntity(request);
    project.addEndpoint(endpoint);
    return save(endpoint);
  }

  @Transactional
  public EndpointDetailResponse update(
      UUID projectId, UUID id, EndpointRequest request, User owner) {
    MockEndpoint endpoint = findOwned(projectId, id, owner);
    // Check before modifying the entity: the query would otherwise auto-flush pending changes.
    requireRouteAvailable(
        endpoint.getProject(), request.method(), request.pathTemplate(), endpoint.getId());
    String path = request.pathTemplate().strip();
    if (!path.equals(endpoint.getPathTemplate())) {
      WebhookPaths.requireFree("pathTemplate", path);
      EndpointPaths.requireFree("pathTemplate", path);
      streamLinks.requireFreeOfStreams(endpoint.getProject().getId(), path);
    }
    sources.requireValid(endpoint.getProject().getId(), request);
    endpointMapper.apply(request, endpoint);
    return save(endpoint);
  }

  @Transactional
  public EndpointDetailResponse setEnabled(UUID projectId, UUID id, boolean enabled, User owner) {
    MockEndpoint endpoint = findOwned(projectId, id, owner);
    endpoint.setEnabled(enabled);
    return save(endpoint);
  }

  /** Moves an endpoint into a collection, or out of any when the name is blank. */
  @Transactional
  public EndpointDetailResponse setCollection(
      UUID projectId, UUID id, @Nullable String collection, User owner) {
    MockEndpoint endpoint = findOwned(projectId, id, owner);
    endpoint.setCollection(MockEndpointMapper.collectionName(collection));
    return save(endpoint);
  }

  /** Copies an endpoint under a free path such as {@code /books/copy} or {@code /books/copy-2}. */
  @Transactional
  public EndpointDetailResponse duplicate(UUID projectId, UUID id, User owner) {
    MockEndpoint source = findOwned(projectId, id, owner);
    Project project = source.getProject();
    requireCapacity(project);

    String path = freeCopyPath(project, source);
    MockEndpoint copy = endpointMapper.copy(source, copyName(source.getName()), path);
    project.addEndpoint(copy);
    return save(copy);
  }

  @Transactional
  public void delete(UUID projectId, UUID id, User owner) {
    MockEndpoint endpoint = findOwned(projectId, id, owner);
    endpoint.getProject().removeEndpoint(endpoint);
    endpointRepository.delete(endpoint);
  }

  private MockEndpoint findOwned(UUID projectId, UUID id, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    return endpointRepository
        .findByIdAndProjectId(id, project.getId())
        .orElseThrow(() -> ResourceNotFoundException.of("Endpoint", id));
  }

  private EndpointDetailResponse save(MockEndpoint endpoint) {
    entityValidator.validate(endpoint);
    return endpointMapper.toDetail(endpointRepository.saveAndFlush(endpoint));
  }

  private void requireCapacity(Project project) {
    if (endpointRepository.countByProjectId(project.getId()) >= Project.MAX_ENDPOINTS) {
      throw new BusinessRuleException(
          "A project can have at most " + Project.MAX_ENDPOINTS + " endpoints");
    }
  }

  private void requireRouteAvailable(
      Project project, HttpMethod method, String pathTemplate, UUID excludedId) {
    String routeKey = MockEndpoint.routeKeyOf(pathTemplate.strip());
    boolean taken =
        excludedId == null
            ? endpointRepository.existsByProjectIdAndMethodAndRouteKey(
                project.getId(), method, routeKey)
            : endpointRepository.existsByProjectIdAndMethodAndRouteKeyAndIdNot(
                project.getId(), method, routeKey, excludedId);
    if (taken) {
      throw new ConflictException(
          "Another endpoint already handles " + method + " " + pathTemplate.strip());
    }
  }

  private String freeCopyPath(Project project, MockEndpoint source) {
    String base = source.getPathTemplate().equals("/") ? "" : source.getPathTemplate();
    for (int attempt = 1; attempt <= MAX_COPY_ATTEMPTS; attempt++) {
      String candidate = base + (attempt == 1 ? "/copy" : "/copy-" + attempt);
      if (!endpointRepository.existsByProjectIdAndMethodAndRouteKey(
              project.getId(), source.getMethod(), MockEndpoint.routeKeyOf(candidate))
          && streamLinks.freeOfStreams(project.getId(), candidate)) {
        return candidate;
      }
    }
    throw new ConflictException("Could not find a free path for the copy");
  }

  private static String copyName(String name) {
    int maxBase = 100 - COPY_SUFFIX.length();
    String base = name.length() > maxBase ? name.substring(0, maxBase) : name;
    return base + COPY_SUFFIX;
  }
}
