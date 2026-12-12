package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.dto.response.AuthSettingsResponse;
import com.darvybm.mockupapi.dto.response.DocsResponse;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsAuth;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsEndpoint;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsProject;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsResource;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsSignature;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsStream;
import com.darvybm.mockupapi.dto.response.DocsResponse.DocsWebhook;
import com.darvybm.mockupapi.dto.response.EndpointDetailResponse;
import com.darvybm.mockupapi.dto.response.EndpointSummaryResponse;
import com.darvybm.mockupapi.dto.response.ResourceSummaryResponse;
import com.darvybm.mockupapi.dto.response.StreamDetailResponse;
import com.darvybm.mockupapi.dto.response.StreamSummaryResponse;
import com.darvybm.mockupapi.dto.response.WebhookDeliveryResponse;
import com.darvybm.mockupapi.dto.response.WebhookDetailResponse;
import com.darvybm.mockupapi.dto.response.WebhookSummaryResponse;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.exception.ResourceNotFoundException;
import com.darvybm.mockupapi.model.entity.AuthSettings;
import com.darvybm.mockupapi.model.entity.MockRecord;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.entity.User;
import com.darvybm.mockupapi.model.enums.AuthMode;
import com.darvybm.mockupapi.model.enums.AuthType;
import com.darvybm.mockupapi.repository.ProjectRepository;
import com.darvybm.mockupapi.webhook.WebhookEvent;
import com.darvybm.mockupapi.webhook.WebhookJson;
import com.darvybm.mockupapi.webhook.WebhookRenderer;
import com.darvybm.mockupapi.webhook.WebhookStore;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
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

  private final ProjectService projectService;
  private final ProjectRepository projects;
  private final ResourceService resourceService;
  private final ResourceData resourceData;
  private final MockEndpointService endpointService;
  private final StreamService streamService;
  private final WebhookService webhookService;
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
    User owner = project.getOwner();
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
        resources(projectId, owner),
        endpoints(projectId, owner, projectAuth),
        streams(projectId, owner),
        webhooks(projectId, owner));
  }

  private List<DocsResource> resources(UUID projectId, User owner) {
    return resourceService.list(projectId, owner).stream()
        .sorted(Comparator.comparing(ResourceSummaryResponse::basePath))
        .map(summary -> {
          MockResource resource = resourceService.owned(projectId, summary.id(), owner);
          Map<String, Object> sample = resourceData.first(resource, MockRecord.REAL).orElse(null);
          return new DocsResource(
              resource.getName(),
              resource.getIcon(),
              resource.getBasePath(),
              resource.getIdField(),
              resourceData.fields(resource),
              List.copyOf(resource.getOperations()),
              resource.getDefaultPageSize(),
              resource.getMaxPageSize(),
              sample);
        })
        .toList();
  }

  private List<DocsEndpoint> endpoints(UUID projectId, User owner, DocsAuth projectAuth) {
    return endpointService.list(projectId, owner, Pageable.unpaged()).content().stream()
        .filter(EndpointSummaryResponse::enabled)
        .sorted(
            Comparator.comparing(EndpointSummaryResponse::pathTemplate)
                .thenComparing(endpoint -> endpoint.method().name()))
        .map(summary -> {
          EndpointDetailResponse endpoint = endpointService.get(projectId, summary.id(), owner);
          return new DocsEndpoint(
              endpoint.id(),
              endpoint.name(),
              endpoint.description(),
              endpoint.method(),
              endpoint.pathTemplate(),
              endpointAuth(endpoint, projectAuth),
              endpoint.responses());
        })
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

  private List<DocsStream> streams(UUID projectId, User owner) {
    return streamService.list(projectId, owner).stream()
        .map(StreamSummaryResponse::id)
        .map(id -> {
          StreamDetailResponse stream = streamService.get(projectId, id, owner);
          return new DocsStream(
              stream.id(),
              stream.name(),
              stream.icon(),
              stream.path(),
              stream.channel(),
              stream.fields(),
              stream.sample(),
              stream.eventsPerMinute());
        })
        .toList();
  }

  private List<DocsWebhook> webhooks(UUID projectId, User owner) {
    return webhookService.list(projectId, owner).stream()
        .map(WebhookSummaryResponse::id)
        .map(id -> {
          WebhookDetailResponse webhook = webhookService.get(projectId, id, owner);
          WebhookSignature signature = webhook.signature();
          return new DocsWebhook(
              webhook.name(),
              webhook.icon(),
              webhook.trigger(),
              webhook.content().eventType(),
              webhook.delivery().method().name(),
              signature.enabled() ? new DocsSignature(signature.header(), signature.style()) : null,
              webhookSample(webhook));
        })
        .toList();
  }

  /** The last body the webhook sent, or one rendered from its content when it has sent none. */
  private Object webhookSample(WebhookDetailResponse webhook) {
    String body =
        webhookStore.page(webhook.id(), null, "", 0, 1).content().stream()
            .findFirst()
            .map(WebhookDeliveryResponse::id)
            .flatMap(id -> webhookStore.attempt(webhook.id(), id))
            .map(attempt -> attempt.request().body())
            .orElseGet(() ->
                webhookRenderer
                    .render(webhook.content(), WebhookEvent.of(clock.instant(), Map.of()))
                    .body());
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
