package com.darvybm.mocklyre.mapper;

import com.darvybm.mocklyre.dto.request.EndpointChecks;
import com.darvybm.mocklyre.dto.request.EndpointRequest;
import com.darvybm.mocklyre.dto.request.ResponseRequest;
import com.darvybm.mocklyre.dto.request.RuleRequest;
import com.darvybm.mocklyre.dto.response.EndpointDetailResponse;
import com.darvybm.mocklyre.dto.response.EndpointResponseDto;
import com.darvybm.mocklyre.dto.response.EndpointSummaryResponse;
import com.darvybm.mocklyre.dto.response.ResponseRuleDto;
import com.darvybm.mocklyre.model.entity.AuthSettings;
import com.darvybm.mocklyre.model.entity.EndpointResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.ResponseRule;
import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.MatchMode;
import com.darvybm.mocklyre.service.ResourceSources;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@RequiredArgsConstructor
public class MockEndpointMapper {

  private static final int DEFAULT_FAILURE_STATUS = 503;

  private final ResourceSources sources;
  private final JsonMapper jsonMapper;

  /** What the endpoint checks before answering; null for nothing. */
  public @Nullable EndpointChecks checks(MockEndpoint endpoint) {
    String json = endpoint.getChecksJson();
    return json == null ? null : jsonMapper.readValue(json, EndpointChecks.class);
  }

  private void setChecks(MockEndpoint endpoint, @Nullable EndpointChecks checks) {
    endpoint.setChecksJson(
        EndpointChecks.none(checks) ? null : jsonMapper.writeValueAsString(checks));
  }

  public EndpointSummaryResponse toSummary(MockEndpoint endpoint) {
    return new EndpointSummaryResponse(
        endpoint.getId(),
        endpoint.getName(),
        endpoint.getMethod(),
        endpoint.getPathTemplate(),
        endpoint.isEnabled(),
        endpoint.getExpiresAt(),
        endpoint.getResponseCount(),
        endpoint.getCollection(),
        endpoint.getUpdatedAt());
  }

  public EndpointDetailResponse toDetail(MockEndpoint endpoint) {
    return new EndpointDetailResponse(
        endpoint.getId(),
        endpoint.getProject().getId(),
        endpoint.getName(),
        endpoint.getDescription(),
        endpoint.getMethod(),
        endpoint.getPathTemplate(),
        endpoint.isEnabled(),
        endpoint.getExpiresAt(),
        endpoint.getAuthMode(),
        endpoint.getAuthMode() == AuthMode.CUSTOM
            ? AuthSettingsMapping.toResponse(endpoint.getAuth())
            : null,
        endpoint.getResponses().stream().map(this::toDto).toList(),
        endpoint.getCollection(),
        checks(endpoint),
        endpoint.getControlKey(),
        endpoint.getCreatedAt(),
        endpoint.getUpdatedAt());
  }

  public MockEndpoint toEntity(EndpointRequest request) {
    MockEndpoint endpoint =
        new MockEndpoint(request.name(), request.method(), request.pathTemplate());
    apply(request, endpoint);
    return endpoint;
  }

  /** Overwrites the endpoint with the request, replacing all of its responses. */
  public void apply(EndpointRequest request, MockEndpoint endpoint) {
    endpoint.setName(request.name().strip());
    endpoint.setDescription(request.description());
    endpoint.setCollection(collectionName(request.collection()));
    setChecks(endpoint, request.checks());
    endpoint.setMethod(request.method());
    endpoint.setPathTemplate(request.pathTemplate());
    endpoint.setEnabled(request.enabled());
    endpoint.setExpiresAt(request.expiresAt());
    endpoint.setAuthMode(request.authMode() == null ? AuthMode.INHERIT : request.authMode());
    if (endpoint.getAuthMode() != AuthMode.CUSTOM) {
      // Credentials of a custom scheme are not kept once the endpoint stops using it.
      endpoint.setAuth(new AuthSettings());
    } else if (request.auth() != null) {
      AuthSettingsMapping.apply(request.auth(), endpoint.getAuth());
    }
    endpoint.clearResponses();
    request.responses().forEach(response -> endpoint.addResponse(toEntity(response)));
  }

  /** Creates a detached copy of an endpoint with a new name and path. */
  public MockEndpoint copy(MockEndpoint source, String name, String pathTemplate) {
    MockEndpoint copy = new MockEndpoint(name, source.getMethod(), pathTemplate);
    copy.setDescription(source.getDescription());
    copy.setCollection(source.getCollection());
    copy.setChecksJson(source.getChecksJson());
    copy.setEnabled(source.isEnabled());
    copy.setExpiresAt(source.getExpiresAt());
    copy.setAuthMode(source.getAuthMode());
    copy.setAuth(AuthSettingsMapping.copy(source.getAuth()));
    source.getResponses().forEach(response -> copy.addResponse(copy(response)));
    return copy;
  }

  private EndpointResponse toEntity(ResponseRequest request) {
    EndpointResponse response =
        new EndpointResponse(
            request.name().strip(), request.defaultResponse(), request.statusCode());
    response.setPriority(request.priority());
    response.setMatchMode(request.matchMode() == null ? MatchMode.ALL : request.matchMode());
    response.setContentType(request.contentType().strip());
    if (request.headers() != null) {
      response.getHeaders().putAll(request.headers());
    }
    response.setBody(request.body());
    response.setTemplated(request.templated());
    response.setDelayMinMs(request.delayMinMs());
    response.setDelayMaxMs(request.delayMaxMs());
    response.setFailureRate(request.failureRate());
    response.setFailureStatusCode(
        request.failureStatusCode() == null ? DEFAULT_FAILURE_STATUS : request.failureStatusCode());
    if (request.rules() != null) {
      request.rules().forEach(rule -> response.addRule(toEntity(rule)));
    }
    sources.setSource(response, request.source());
    return response;
  }

  private ResponseRule toEntity(RuleRequest request) {
    String value = request.value() == null || request.value().isEmpty() ? null : request.value();
    return new ResponseRule(request.source(), request.key().strip(), request.operator(), value);
  }

  private EndpointResponse copy(EndpointResponse source) {
    EndpointResponse copy =
        new EndpointResponse(source.getName(), source.isDefaultResponse(), source.getStatusCode());
    copy.setPriority(source.getPriority());
    copy.setMatchMode(source.getMatchMode());
    copy.setContentType(source.getContentType());
    copy.getHeaders().putAll(source.getHeaders());
    copy.setBody(source.getBody());
    copy.setTemplated(source.isTemplated());
    copy.setDelayMinMs(source.getDelayMinMs());
    copy.setDelayMaxMs(source.getDelayMaxMs());
    copy.setFailureRate(source.getFailureRate());
    copy.setFailureStatusCode(source.getFailureStatusCode());
    copy.setSourcePath(source.getSourcePath());
    copy.setSourceJson(source.getSourceJson());
    source
        .getRules()
        .forEach(rule ->
            copy.addRule(
                new ResponseRule(
                    rule.getSource(), rule.getKey(), rule.getOperator(), rule.getValue())));
    return copy;
  }

  private EndpointResponseDto toDto(EndpointResponse response) {
    Map<String, String> headers = new LinkedHashMap<>(response.getHeaders());
    return new EndpointResponseDto(
        response.getId(),
        response.getName(),
        response.isDefaultResponse(),
        response.getPriority(),
        response.getMatchMode(),
        response.getStatusCode(),
        response.getContentType(),
        headers,
        response.getBody(),
        response.isTemplated(),
        response.getDelayMinMs(),
        response.getDelayMaxMs(),
        response.getFailureRate(),
        response.getFailureStatusCode(),
        response.getRules().stream().map(this::toDto).toList(),
        sources.source(response));
  }

  private ResponseRuleDto toDto(ResponseRule rule) {
    return new ResponseRuleDto(
        rule.getId(), rule.getSource(), rule.getKey(), rule.getOperator(), rule.getValue());
  }

  /** A collection name as kept: trimmed, with inner runs of spaces collapsed; null when blank. */
  public static @Nullable String collectionName(@Nullable String name) {
    if (name == null) {
      return null;
    }
    String clean = name.strip().replaceAll("\\s+", " ");
    return clean.isEmpty() ? null : clean;
  }
}
