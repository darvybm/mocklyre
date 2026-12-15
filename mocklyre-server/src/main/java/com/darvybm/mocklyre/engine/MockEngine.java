package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.dto.request.ResponseSource;
import com.darvybm.mocklyre.engine.Resolution.ProjectContext;
import com.darvybm.mocklyre.engine.Resolution.ReachedEndpoint;
import com.darvybm.mocklyre.engine.Resolution.ResponsePlan;
import com.darvybm.mocklyre.engine.Resolution.ScenarioEffect;
import com.darvybm.mocklyre.model.enums.ErrorFormat;
import com.darvybm.mocklyre.scenario.ScenarioLookup;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

/**
 * Answers calls to mock APIs. Simulated latency is applied once the request is resolved and before
 * any record is read, so slow mocks never hold a database connection.
 */
@Service
@RequiredArgsConstructor
public class MockEngine {

  /** How long a request that times out in a scenario waits before its 504. */
  static final Duration TIMEOUT = Duration.ofSeconds(8);

  /** Times a change is tried when the database refuses it. */
  private static final int CHANGE_ATTEMPTS = 3;

  private final MockResolver resolver;
  private final ResourceEngine resourceEngine;
  private final WriteSlots slots;
  private final EngineErrors errors;
  private final CorsSupport cors;
  private final Sleeper sleeper;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public EngineResponse handle(String publicId, IncomingRequest request) {
    long start = System.nanoTime();
    String instance = "/m/" + publicId + request.path();
    Resolution resolution = resolver.resolve(publicId, request);
    EngineResponse response = answer(resolution, request, instance);
    ProjectContext answered = contextOf(resolution);
    ScenarioEffect scenario = answered == null ? null : answered.scenario();
    if (scenario != null && !response.isDropped()) {
      // Says which scenario answered, so the console and the inspector show it.
      response.headers().set(ScenarioLookup.HEADER, scenario.slug());
    }
    publish(resolution, request, response, start);
    return response;
  }

  private EngineResponse answer(Resolution resolution, IncomingRequest request, String instance) {
    ProjectContext context = contextOf(resolution);
    ScenarioEffect scenario = context == null ? null : context.scenario();
    if (scenario != null) {
      pause(scenario.delay());
      if (scenario.timeout()) {
        pause(TIMEOUT);
        return withCors(
            context,
            request,
            errors.error(
                504, "The server took too long to answer", context.errorFormat(), instance));
      }
      if (scenario.errorStatus() != null) {
        return withCors(
            context,
            request,
            errors.error(
                scenario.errorStatus(),
                "Simulated by the scenario",
                context.errorFormat(),
                instance));
      }
    }
    return switch (resolution) {
      case Resolution.Dropped dropped -> EngineResponse.dropped();
      case Resolution.ProjectNotFound notFound ->
          errors.error(
              404, "No mock API exists at this address", ErrorFormat.PROBLEM_DETAILS, instance);
      case Resolution.Rejected rejected ->
          withCors(
              rejected.project(),
              request,
              errors.error(
                  rejected.status(),
                  rejected.message(),
                  rejected.project().errorFormat(),
                  instance,
                  rejected.headers()));
      case Resolution.Preflight preflight ->
          new EngineResponse(
              204,
              cors.preflight(preflight.project(), request.headers(), preflight.allowedMethods()),
              new byte[0]);
      case Resolution.Respond respond ->
          withCors(respond.project(), request, answer(respond, request, instance));
      case Resolution.ResourceCall call -> {
        pause(call.delay());
        EngineResponse answered =
            call.fail()
                ? errors.error(
                    call.failureStatus(),
                    "Simulated failure",
                    call.project().errorFormat(),
                    instance)
                : call.operation().changesRecords()
                    ? change(
                        call.resourceId(), () -> resourceEngine.handle(call, request, instance))
                    : resourceEngine.handle(call, request, instance);
        yield withCors(
            call.project(),
            request,
            "HEAD".equals(request.method())
                ? new EngineResponse(answered.status(), answered.headers(), new byte[0])
                : answered);
      }
    };
  }

  private static @Nullable ProjectContext contextOf(Resolution resolution) {
    return switch (resolution) {
      case Resolution.Dropped dropped -> dropped.project();
      case Resolution.ProjectNotFound notFound -> null;
      case Resolution.Rejected rejected -> rejected.project();
      case Resolution.Preflight preflight -> preflight.project();
      case Resolution.Respond respond -> respond.project();
      case Resolution.ResourceCall call -> call.project();
    };
  }

  private EngineResponse answer(
      Resolution.Respond respond, IncomingRequest request, String instance) {
    ResponsePlan plan = respond.plan();
    pause(plan.delay());
    if (plan.fail()) {
      return errors.error(
          plan.failureStatus(), "Simulated failure", respond.project().errorFormat(), instance);
    }
    if (plan.source() != null) {
      EngineResponse answered = fromSource(respond.project(), plan, instance);
      if (answered.status() < 400) {
        plan.headers().forEach(answered.headers()::set);
      }
      return "HEAD".equals(request.method())
          ? new EngineResponse(answered.status(), answered.headers(), new byte[0])
          : answered;
    }

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.parseMediaType(plan.contentType()));
    plan.headers().forEach(headers::set);
    byte[] body =
        "HEAD".equals(request.method()) || plan.body() == null
            ? new byte[0]
            : plan.body().getBytes(StandardCharsets.UTF_8);
    return new EngineResponse(plan.status(), headers, body);
  }

  /** A response that takes its data from a resource; one that changes it waits for its slot. */
  private EngineResponse fromSource(ProjectContext project, ResponsePlan plan, String instance) {
    ResponseSource source = Objects.requireNonNull(plan.source()).source();
    UUID resourceId =
        source.action().changesRecords()
            ? resourceEngine.resourceAt(project.projectId(), source.resourcePath())
            : null;
    return resourceId == null
        ? resourceEngine.fromSource(project, plan, instance)
        : change(resourceId, () -> resourceEngine.fromSource(project, plan, instance));
  }

  /**
   * Changes a resource's records. The database may still refuse an id someone else has just saved;
   * the call left nothing behind, so it is answered again, now with that record there.
   */
  private EngineResponse change(UUID resourceId, Supplier<EngineResponse> call) {
    for (int attempt = 1; ; attempt++) {
      try {
        return slots.run(resourceId, call);
      } catch (DataIntegrityViolationException e) {
        if (attempt == CHANGE_ATTEMPTS) {
          throw e;
        }
      }
    }
  }

  private EngineResponse withCors(
      ProjectContext project, IncomingRequest request, EngineResponse response) {
    cors.apply(project, request.headers(), response.headers());
    return response;
  }

  private void pause(Duration delay) {
    if (delay.isZero()) {
      return;
    }
    try {
      sleeper.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void publish(
      Resolution resolution, IncomingRequest request, EngineResponse response, long start) {
    ProjectContext project = contextOf(resolution);
    ReachedEndpoint endpoint = null;
    UUID responseId = null;
    String responseName = null;
    String answeredBy = null;
    switch (resolution) {
      case Resolution.Respond respond -> {
        endpoint = respond.endpoint();
        responseId = respond.responseId();
        responseName = respond.responseName();
      }
      case Resolution.ResourceCall call -> answeredBy = call.resourceName();
      case Resolution.Rejected rejected -> endpoint = rejected.endpoint();
      default -> {
        // Nothing but the project, if there is one, has to do with it.
      }
    }
    long durationMs = Duration.ofNanos(System.nanoTime() - start).toMillis();
    events.publishEvent(
        new MockRequestHandledEvent(
            project == null ? null : project.projectId(),
            endpoint == null ? null : endpoint.id(),
            responseId,
            endpoint == null ? answeredBy : endpoint.name(),
            responseName,
            Stream.of(
                    project == null ? null : project.keyHeader(),
                    endpoint == null ? null : endpoint.keyHeader())
                .filter(Objects::nonNull)
                .toList(),
            request.method(),
            request.path(),
            response.status(),
            durationMs,
            clock.instant(),
            request,
            response));
  }
}
