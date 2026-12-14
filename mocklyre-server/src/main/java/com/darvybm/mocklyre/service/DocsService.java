package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.dto.response.AuthSettingsResponse;
import com.darvybm.mocklyre.dto.response.DocsResponse;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsAuth;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsEndpoint;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsProject;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsResource;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsSignature;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsStream;
import com.darvybm.mocklyre.dto.response.DocsResponse.DocsWebhook;
import com.darvybm.mocklyre.dto.response.EndpointDetailResponse;
import com.darvybm.mocklyre.dto.webhook.WebhookSignature;
import com.darvybm.mocklyre.exception.ResourceNotFoundException;
import com.darvybm.mocklyre.mapper.MockEndpointMapper;
import com.darvybm.mocklyre.model.entity.AuthSettings;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.MockWebhook;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.entity.User;
import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.AuthType;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.repository.MockStreamRepository;
import com.darvybm.mocklyre.repository.MockWebhookRepository;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.stream.StreamDefinition;
import com.darvybm.mocklyre.stream.StreamJson;
import com.darvybm.mocklyre.webhook.WebhookAttempt;
import com.darvybm.mocklyre.webhook.WebhookEvent;
import com.darvybm.mocklyre.webhook.WebhookJson;
import com.darvybm.mocklyre.webhook.WebhookRenderer;
import com.darvybm.mocklyre.webhook.WebhookStore;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * A project's docs, built from what the project has now: its resources, enabled endpoints, streams
 * and webhooks, each with an example. Secrets never appear. The owner can share them read-only
 * through the project's public id.
 */
@Service
@RequiredArgsConstructor
public class DocsService {

  private final ResourceSources resourceSources;
  private final ProjectService projectService;
  private final ProjectRepository projects;
  private final MockResourceRepository resources;
  private final ResourceData resourceData;
  private final MockEndpointRepository endpoints;
  private final MockEndpointMapper endpointMapper;
  private final MockStreamRepository streams;
  private final StreamJson streamJson;
  private final MockWebhookRepository webhooks;
  private final WebhookStore webhookStore;
  private final WebhookRenderer webhookRenderer;
  private final WebhookJson webhookJson;
  private final Clock clock;

  @Transactional(readOnly = true)
  public DocsResponse docs(UUID projectId, User owner) {
    return docsOf(projectService.getOwnedProject(projectId, owner));
  }

  /** The docs of a project whose owner shared them; any other public id is not found. */
  @Transactional(readOnly = true)
  public DocsResponse publicDocs(String publicId) {
    Project project =
        projects
            .findByPublicId(publicId)
            .filter(Project::isDocsShared)
            .orElseThrow(() -> ResourceNotFoundException.of("Docs", publicId));
    return docsOf(project);
  }

  @Transactional
  public boolean setShared(UUID projectId, boolean shared, User owner) {
    Project project = projectService.getOwnedProject(projectId, owner);
    project.setDocsShared(shared);
    return shared;
  }

  private DocsResponse docsOf(Project project) {
    UUID projectId = project.getId();
    DocsAuth projectAuth = authOf(project.getAuth());
    var settings = project.getSettings();
    return new DocsResponse(
        new DocsProject(
            project.getName(),
            project.getDescription(),
            project.getPublicId(),
            projectAuth,
            settings.getPaginationStyle(),
            settings.getResponseEnvelope(),
            settings.getErrorFormat()),
        project.isDocsShared(),
        resources(projectId),
        endpoints(projectId, projectAuth),
        streams(projectId),
        webhooks(projectId));
  }

  private List<DocsResource> resources(UUID projectId) {
    List<MockResource> all = resources.findAllByProjectIdOrderByBasePathAsc(projectId);
    Map<UUID, Map<String, Object>> samples = resourceData.firsts(all);
    return all.stream()
        .sorted(Comparator.comparing(MockResource::getBasePath))
        .map(resource ->
            new DocsResource(
                resource.getName(),
                resource.getIcon(),
                resource.getBasePath(),
                resource.getIdField(),
                resourceData.fields(resource),
                List.copyOf(resource.getOperations()),
                resource.getDefaultPageSize(),
                resource.getMaxPageSize(),
                samples.get(resource.getId()),
                resourceSources.listFormat(resource)))
        .toList();
  }

  private List<DocsEndpoint> endpoints(UUID projectId, DocsAuth projectAuth) {
    return endpoints.findAllByProjectIdAndEnabledTrue(projectId).stream()
        .sorted(
            Comparator.comparing(MockEndpoint::getPathTemplate)
                .thenComparing(endpoint -> endpoint.getMethod().name()))
        .map(endpointMapper::toDetail)
        .map(endpoint ->
            new DocsEndpoint(
                endpoint.id(),
                endpoint.name(),
                endpoint.description(),
                endpoint.method(),
                endpoint.pathTemplate(),
                endpointAuth(endpoint, projectAuth),
                endpoint.responses(),
                endpoint.collection()))
        .toList();
  }

  /** What an endpoint asks for: nothing, its own scheme, or the project's when it has one. */
  private static @Nullable DocsAuth endpointAuth(
      EndpointDetailResponse endpoint, DocsAuth project) {
    if (endpoint.authMode() == AuthMode.NONE) {
      return null;
    }
    AuthSettingsResponse own = endpoint.auth();
    if (endpoint.authMode() == AuthMode.CUSTOM && own != null) {
      return authOf(own.type(), own.apiKeyHeader());
    }
    return project.type() == AuthType.NONE ? null : project;
  }

  private List<DocsStream> streams(UUID projectId) {
    return streams.findAllByProjectIdOrderByCreatedAtAsc(projectId).stream()
        .map(stream -> {
          StreamDefinition definition = streamJson.definition(stream);
          return new DocsStream(
              stream.getId(),
              stream.getName(),
              stream.getIcon(),
              stream.getPath(),
              stream.getChannel(),
              definition.fields(),
              streamJson.sample(stream),
              definition.eventsPerMinute());
        })
        .toList();
  }

  private List<DocsWebhook> webhooks(UUID projectId) {
    List<MockWebhook> all = webhooks.findAllByProjectIdOrderByCreatedAtAsc(projectId);
    Map<UUID, WebhookAttempt> sent =
        webhookStore.last(all.stream().map(MockWebhook::getId).toList());
    return all.stream()
        .map(webhook -> {
          WebhookSignature signature = webhookJson.signature(webhook);
          return new DocsWebhook(
              webhook.getName(),
              webhook.getIcon(),
              webhookJson.trigger(webhook),
              webhookJson.content(webhook).eventType(),
              webhookJson.delivery(webhook).method().name(),
              signature.enabled() ? new DocsSignature(signature.header(), signature.style()) : null,
              webhookSample(webhook, sent.get(webhook.getId())));
        })
        .toList();
  }

  /** The last body the webhook sent, or one rendered from its content when it has sent none. */
  private Object webhookSample(MockWebhook webhook, @Nullable WebhookAttempt last) {
    String body =
        last != null
            ? last.request().body()
            : webhookRenderer
                .render(webhookJson.content(webhook), WebhookEvent.of(clock.instant(), Map.of()))
                .body();
    JsonNode parsed = webhookJson.parse(body);
    return parsed == null ? body : parsed;
  }

  private static DocsAuth authOf(AuthSettings auth) {
    return authOf(auth.getType(), auth.getApiKeyHeader());
  }

  /** The scheme without secrets; the API key header only matters for an API key. */
  private static DocsAuth authOf(AuthType type, @Nullable String apiKeyHeader) {
    return new DocsAuth(type, type == AuthType.API_KEY ? apiKeyHeader : null);
  }
}
