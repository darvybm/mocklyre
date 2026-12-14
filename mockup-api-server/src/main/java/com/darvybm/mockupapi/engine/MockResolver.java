package com.darvybm.mockupapi.engine;

import com.darvybm.mockupapi.engine.Resolution.ProjectContext;
import com.darvybm.mockupapi.engine.Resolution.ResponsePlan;
import com.darvybm.mockupapi.model.entity.AuthSettings;
import com.darvybm.mockupapi.model.entity.EndpointResponse;
import com.darvybm.mockupapi.model.entity.MockEndpoint;
import com.darvybm.mockupapi.model.entity.MockResource;
import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.repository.MockEndpointRepository;
import com.darvybm.mockupapi.repository.MockResourceRepository;
import com.darvybm.mockupapi.repository.ProjectRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves a request within a short read-only transaction: project, endpoint, authentication and
 * response selection. It never waits; latency is applied by the caller once the transaction ended.
 */
@Component
@RequiredArgsConstructor
public class MockResolver {

  private final ProjectRepository projectRepository;
  private final MockEndpointRepository endpointRepository;
  private final MockResourceRepository resourceRepository;
  private final RouteMatcher routeMatcher;
  private final AuthVerifier authVerifier;
  private final ResponseSelector responseSelector;
  private final ChaosSimulator chaosSimulator;
  private final Clock clock;

  @Transactional(readOnly = true)
  public Resolution resolve(String publicId, IncomingRequest request) {
    Project project = projectRepository.findByPublicId(publicId).orElse(null);
    if (project == null) {
      return new Resolution.ProjectNotFound();
    }
    ProjectContext context = context(project);
    List<MockEndpoint> endpoints =
        endpointRepository.findAllByProjectIdAndEnabledTrue(project.getId());

    if (isPreflight(context, request)) {
      return preflight(context, endpoints, request);
    }

    RouteMatch route = routeMatcher.match(endpoints, request.method(), request.path());
    if (route instanceof RouteMatch.Matched matched) {
      // A hand-defined endpoint wins over a resource route on the same path.
      return respond(project, context, matched, request);
    }
    List<MockResource> resources =
        resourceRepository.findAllByProjectIdOrderByBasePathAsc(project.getId());
    return switch (ResourceRoutes.match(resources, request.method(), request.path())) {
      case ResourceRoutes.Found found -> resourceCall(project, context, found, request);
      case ResourceRoutes.WrongMethod wrong ->
          methodNotAllowed(context, union(wrong.allowedMethods(), route));
      case ResourceRoutes.None none ->
          route instanceof RouteMatch.MethodNotAllowed notAllowed
              ? methodNotAllowed(context, notAllowed.allowedMethods())
              : new Resolution.Rejected(
                  context, 404, "No endpoint matches this path", new HttpHeaders());
    };
  }

  private Resolution resourceCall(
      Project project,
      ProjectContext context,
      ResourceRoutes.Found found,
      IncomingRequest request) {
    Optional<Resolution> rejected = rejectUnauthorized(context, project.getAuth(), request);
    if (rejected.isPresent()) {
      return rejected.get();
    }
    MockResource resource = found.resource();
    return new Resolution.ResourceCall(
        context,
        resource.getId(),
        resource.getName(),
        found.operation(),
        found.recordKey(),
        chaosSimulator.delay(
            resource.getDelayMinMs(), resource.getDelayMaxMs(), project.getSettings()),
        chaosSimulator.shouldFail(resource.getFailureRate()),
        resource.getFailureStatusCode());
  }

  private static Set<String> union(Set<String> methods, RouteMatch route) {
    Set<String> all = new TreeSet<>(methods);
    if (route instanceof RouteMatch.MethodNotAllowed notAllowed) {
      all.addAll(notAllowed.allowedMethods());
    }
    return all;
  }

  private Resolution respond(
      Project project,
      ProjectContext context,
      RouteMatch.Matched matched,
      IncomingRequest request) {
    MockEndpoint endpoint = matched.endpoint();
    if (endpoint.isExpired(clock.instant())) {
      return new Resolution.Rejected(context, 410, "This endpoint has expired", new HttpHeaders());
    }
    AuthSettings auth =
        switch (endpoint.getAuthMode()) {
          case INHERIT -> project.getAuth();
          case CUSTOM -> endpoint.getAuth();
          case NONE -> null;
        };
    if (auth != null) {
      Optional<Resolution> rejected = rejectUnauthorized(context, auth, request);
      if (rejected.isPresent()) {
        return rejected.get();
      }
    }

    EndpointResponse response =
        responseSelector.select(endpoint, new RequestContext(request, matched.pathParams()));
    ResponsePlan plan =
        new ResponsePlan(
            response.getStatusCode(),
            response.getContentType(),
            new LinkedHashMap<>(response.getHeaders()),
            response.getBody(),
            chaosSimulator.delay(response, project.getSettings()),
            chaosSimulator.shouldFail(response),
            response.getFailureStatusCode());
    return new Resolution.Respond(context, endpoint.getId(), response.getId(), plan);
  }

  private Optional<Resolution> rejectUnauthorized(
      ProjectContext context, AuthSettings auth, IncomingRequest request) {
    return authVerifier
        .verify(auth, request)
        .map(rejection -> {
          HttpHeaders headers = new HttpHeaders();
          if (rejection.challenge() != null) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, rejection.challenge());
          }
          return new Resolution.Rejected(context, 401, rejection.message(), headers);
        });
  }

  private Resolution preflight(
      ProjectContext context, List<MockEndpoint> endpoints, IncomingRequest request) {
    String requestedMethod = request.headers().getFirst(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD);
    RouteMatch route = routeMatcher.match(endpoints, requestedMethod, request.path());
    if (route instanceof RouteMatch.Matched) {
      return new Resolution.Preflight(context, Set.of(requestedMethod));
    }
    List<MockResource> resources =
        resourceRepository.findAllByProjectIdOrderByBasePathAsc(context.projectId());
    return switch (ResourceRoutes.match(resources, requestedMethod, request.path())) {
      case ResourceRoutes.Found found -> new Resolution.Preflight(context, Set.of(requestedMethod));
      case ResourceRoutes.WrongMethod wrong ->
          new Resolution.Preflight(context, union(wrong.allowedMethods(), route));
      case ResourceRoutes.None none ->
          route instanceof RouteMatch.MethodNotAllowed notAllowed
              ? new Resolution.Preflight(context, notAllowed.allowedMethods())
              : new Resolution.Rejected(
                  context, 404, "No endpoint matches this path", new HttpHeaders());
    };
  }

  private static Resolution methodNotAllowed(ProjectContext context, Set<String> allowedMethods) {
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.ALLOW, String.join(", ", allowedMethods));
    return new Resolution.Rejected(
        context, 405, "This path does not support the requested method", headers);
  }

  private static boolean isPreflight(ProjectContext context, IncomingRequest request) {
    return context.corsEnabled()
        && "OPTIONS".equals(request.method())
        && request.headers().getOrigin() != null
        && request.headers().getFirst(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) != null;
  }

  private static ProjectContext context(Project project) {
    return new ProjectContext(
        project.getId(),
        project.getSettings().getErrorFormat(),
        project.getSettings().isCorsEnabled(),
        List.copyOf(project.getSettings().getAllowedOrigins()));
  }
}
