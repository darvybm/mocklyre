package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.dto.request.ResponseSource;
import com.darvybm.mocklyre.dto.scenario.ScenarioNetwork;
import com.darvybm.mocklyre.engine.Resolution.ProjectContext;
import com.darvybm.mocklyre.engine.Resolution.ResponsePlan;
import com.darvybm.mocklyre.engine.Resolution.ScenarioEffect;
import com.darvybm.mocklyre.engine.Resolution.SourcePlan;
import com.darvybm.mocklyre.model.entity.AuthSettings;
import com.darvybm.mocklyre.model.entity.EndpointResponse;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.MockRecord;
import com.darvybm.mocklyre.model.entity.MockResource;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.enums.DataLocale;
import com.darvybm.mocklyre.repository.MockEndpointRepository;
import com.darvybm.mocklyre.repository.MockResourceRepository;
import com.darvybm.mocklyre.repository.ProjectRepository;
import com.darvybm.mocklyre.scenario.AppliedScenario;
import com.darvybm.mocklyre.scenario.ScenarioLookup;
import com.darvybm.mocklyre.service.ResourceSources;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.random.RandomGenerator;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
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
  private final ScenarioLookup scenarioLookup;
  private final RandomGenerator random;
  private final Clock clock;
  private final BodyTemplate bodyTemplate;
  private final ResourceSources sources;
  private final EndpointChecker checker;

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

    AppliedScenario scenario = scenarioLookup.forRequest(project.getId(), request.headers());
    if (scenario != null) {
      Optional<Resolution> early = scenarioAnswer(context, scenario);
      if (early.isPresent()) {
        return early.get();
      }
      context = context.withScenario(effect(scenario));
    }

    RouteMatch route = routeMatcher.match(endpoints, request.method(), request.path());
    if (route instanceof RouteMatch.Matched matched) {
      // A hand-defined endpoint wins over a resource route on the same path.
      return respond(project, context, matched, request, scenario);
    }
    List<MockResource> resources =
        resourceRepository.findAllByProjectIdOrderByBasePathAsc(project.getId());
    UUID dataset = scenario == null ? MockRecord.REAL : scenario.dataset();
    ProjectContext answering = context;
    boolean ownChaos = scenario == null || !scenario.ignoreOwnChaos();
    return switch (ResourceRoutes.match(resources, request.method(), request.path())) {
      case ResourceRoutes.Found found ->
          resourceCall(project, answering, found, request, dataset, ownChaos);
      case ResourceRoutes.WrongMethod wrong ->
          methodNotAllowed(answering, union(wrong.allowedMethods(), route));
      case ResourceRoutes.None none ->
          route instanceof RouteMatch.MethodNotAllowed notAllowed
              ? methodNotAllowed(answering, notAllowed.allowedMethods())
              : new Resolution.Rejected(
                  answering, 404, "No endpoint matches this path", new HttpHeaders());
    };
  }

  /**
   * What a scenario answers before any endpoint is looked at: no connection, refused access or the
   * rate limit. Empty lets the request go on.
   */
  private static Optional<Resolution> scenarioAnswer(
      ProjectContext context, AppliedScenario scenario) {
    ProjectContext named = context.withScenario(ScenarioEffect.named(scenario.slug()));
    ScenarioNetwork network = scenario.network();
    if (network != null && network.offline()) {
      return Optional.of(new Resolution.Dropped(named));
    }
    if (scenario.auth() != null) {
      HttpHeaders headers = new HttpHeaders();
      return Optional.of(
          switch (scenario.auth()) {
            case UNAUTHORIZED -> {
              headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
              yield new Resolution.Rejected(named, 401, "Missing or invalid credentials", headers);
            }
            case EXPIRED -> {
              headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
              yield new Resolution.Rejected(named, 401, "The access token expired", headers);
            }
            case FORBIDDEN ->
                new Resolution.Rejected(
                    named, 403, "You do not have permission for this resource", headers);
          });
    }
    Integer limit = network == null ? null : network.rateLimitPerMinute();
    if (limit != null && scenario.requestsThisMinute() > limit) {
      HttpHeaders headers = new HttpHeaders();
      headers.set(HttpHeaders.RETRY_AFTER, "60");
      return Optional.of(new Resolution.Rejected(named, 429, "Too many requests", headers));
    }
    return Optional.empty();
  }

  /** The latency, timeout and failure a scenario's network gives this request, drawn now. */
  private ScenarioEffect effect(AppliedScenario scenario) {
    ScenarioNetwork network = scenario.network();
    if (network == null) {
      return ScenarioEffect.named(scenario.slug());
    }
    int jitter = network.jitterMs() > 0 ? random.nextInt(network.jitterMs() + 1) : 0;
    boolean timeout = roll(network.timeoutRate());
    boolean error = !timeout && roll(network.errorRate());
    return new ScenarioEffect(
        scenario.slug(),
        Duration.ofMillis((long) network.latencyMs() + jitter),
        timeout,
        error ? network.errorStatus() : null);
  }

  private boolean roll(double rate) {
    return rate > 0 && random.nextDouble() * 100 < rate;
  }

  private Resolution resourceCall(
      Project project,
      ProjectContext context,
      ResourceRoutes.Found found,
      IncomingRequest request,
      UUID dataset,
      boolean ownChaos) {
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
        ownChaos
            ? chaosSimulator.delay(
                resource.getDelayMinMs(), resource.getDelayMaxMs(), project.getSettings())
            : Duration.ZERO,
        ownChaos && chaosSimulator.shouldFail(resource.getFailureRate()),
        resource.getFailureStatusCode(),
        dataset);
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
      IncomingRequest request,
      @Nullable AppliedScenario scenario) {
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
    EndpointChecker.Refusal refusal = checker.check(endpoint, request);
    if (refusal != null) {
      return new Resolution.Rejected(
          context, refusal.status(), refusal.message(), new HttpHeaders(), endpoint.getId());
    }

    // A scenario can leave out the latency and failures each response has of its own.
    boolean ownChaos = scenario == null || !scenario.ignoreOwnChaos();
    // A scenario can force one of the endpoint's responses, whatever its rules say.
    UUID forcedId = scenario == null ? null : scenario.forced().get(endpoint.getId());
    RequestContext values = new RequestContext(request, matched.pathParams());
    EndpointResponse response =
        endpoint.getResponses().stream()
            .filter(candidate -> candidate.getId().equals(forcedId))
            .findFirst()
            .orElseGet(() -> responseSelector.select(endpoint, values));
    String body = response.getBody();
    ResponseSource source = sources.source(response);
    SourcePlan sourcePlan =
        source == null
            ? null
            : sourcePlan(
                source,
                values,
                project.getSettings().getDataLocale(),
                scenario == null ? MockRecord.REAL : scenario.dataset());
    if (sourcePlan == null && response.isTemplated() && body != null) {
      body =
          bodyTemplate.render(
              body,
              values,
              project.getSettings().getDataLocale(),
              response.getContentType().contains("json"));
    }
    ResponsePlan plan =
        new ResponsePlan(
            response.getStatusCode(),
            response.getContentType(),
            new LinkedHashMap<>(response.getHeaders()),
            body,
            ownChaos ? chaosSimulator.delay(response, project.getSettings()) : Duration.ZERO,
            ownChaos && chaosSimulator.shouldFail(response),
            response.getFailureStatusCode(),
            sourcePlan);
    return new Resolution.Respond(context, endpoint.getId(), response.getId(), plan);
  }

  /** The source with the request's values in its key, filters and changes. */
  private SourcePlan sourcePlan(
      ResponseSource source, RequestContext values, DataLocale locale, UUID dataset) {
    String key =
        source.key() == null || source.key().isBlank()
            ? null
            : bodyTemplate.render(source.key(), values, locale, false).strip();
    Map<String, String> filters = new LinkedHashMap<>();
    if (source.filters() != null) {
      for (ResponseSource.Filter filter : source.filters()) {
        filters.put(filter.field(), bodyTemplate.render(filter.value(), values, locale, false));
      }
    }
    String changes =
        source.changes() == null || source.changes().isBlank()
            ? null
            : bodyTemplate.render(source.changes(), values, locale, true);
    return new SourcePlan(source, key, filters, changes, dataset, values, locale);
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
    return ProjectContext.of(project);
  }
}
