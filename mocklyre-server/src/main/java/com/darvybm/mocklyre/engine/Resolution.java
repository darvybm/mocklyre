package com.darvybm.mocklyre.engine;

import com.darvybm.mocklyre.dto.request.ResponseSource;
import com.darvybm.mocklyre.model.entity.AuthSettings;
import com.darvybm.mocklyre.model.entity.MockEndpoint;
import com.darvybm.mocklyre.model.entity.Project;
import com.darvybm.mocklyre.model.enums.DataLocale;
import com.darvybm.mocklyre.model.enums.ErrorFormat;
import com.darvybm.mocklyre.model.enums.ResourceOperation;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;

/**
 * Immutable outcome of resolving a request against a project's routes. It carries everything needed
 * to answer, so the response (including simulated latency) is produced apart.
 */
public sealed interface Resolution {

  /**
   * The project-level settings that shape every response, including errors.
   *
   * @param keyHeader the header its API key comes in; the inspector hides its value
   */
  record ProjectContext(
      UUID projectId,
      @Nullable String keyHeader,
      ErrorFormat errorFormat,
      boolean corsEnabled,
      List<String> allowedOrigins,
      @Nullable ScenarioEffect scenario) {

    /** What answering for a project takes from its settings. */
    public static ProjectContext of(Project project) {
      return new ProjectContext(
          project.getId(),
          keyHeaderOf(project.getAuth()),
          project.getSettings().getErrorFormat(),
          project.getSettings().isCorsEnabled(),
          List.copyOf(project.getSettings().getAllowedOrigins()),
          null);
    }

    /** The same, answering with a scenario. */
    public ProjectContext withScenario(ScenarioEffect effect) {
      return new ProjectContext(
          projectId, keyHeader, errorFormat, corsEnabled, allowedOrigins, effect);
    }
  }

  /**
   * The endpoint a request reached, as the inspector shows it.
   *
   * @param keyHeader the header its own API key comes in; the inspector hides its value
   */
  record ReachedEndpoint(UUID id, String name, @Nullable String keyHeader) {

    static ReachedEndpoint of(MockEndpoint endpoint) {
      return new ReachedEndpoint(
          endpoint.getId(), endpoint.getName(), keyHeaderOf(endpoint.getAuth()));
    }
  }

  private static @Nullable String keyHeaderOf(@Nullable AuthSettings auth) {
    return auth == null ? null : auth.getApiKeyHeader();
  }

  /**
   * What the network of a scenario does to a request before it is answered, decided at random while
   * resolving it.
   *
   * @param slug the scenario's header value, sent back in X-Mocklyre-Scenario
   * @param delay latency and jitter to wait first
   * @param timeout whether the request then waits longer still and fails with 504
   * @param errorStatus the status it fails with, or null when it does not
   */
  record ScenarioEffect(
      String slug, Duration delay, boolean timeout, @Nullable Integer errorStatus) {

    /** A scenario that answers early (no connection, access, rate limit) and waits for nothing. */
    public static ScenarioEffect named(String slug) {
      return new ScenarioEffect(slug, Duration.ZERO, false, null);
    }
  }

  /** The scenario has no connection: the request gets no answer at all. */
  record Dropped(ProjectContext project) implements Resolution {}

  /** No project exists for the public id. */
  record ProjectNotFound() implements Resolution {}

  /** The request is answered with an error (404, 405, 401, 403, 410, 429). */
  record Rejected(
      ProjectContext project,
      int status,
      String message,
      HttpHeaders headers,
      @Nullable ReachedEndpoint endpoint)
      implements Resolution {

    /** Refused before any endpoint was chosen. */
    public Rejected(ProjectContext project, int status, String message, HttpHeaders headers) {
      this(project, status, message, headers, null);
    }
  }

  /** A CORS preflight request for a path that exists. */
  record Preflight(ProjectContext project, Set<String> allowedMethods) implements Resolution {}

  /** A matched endpoint and the response chosen for this request. */
  record Respond(
      ProjectContext project,
      ReachedEndpoint endpoint,
      UUID responseId,
      String responseName,
      ResponsePlan plan)
      implements Resolution {}

  /**
   * A route of a resource: the CRUD engine answers it after the simulated latency, in a transaction
   * of its own since it may change records.
   *
   * @param recordKey the id in the URL for routes on one record; null for the collection
   * @param fail whether this call fails on purpose, answering failureStatus without touching the
   *     records
   * @param dataset the records it works on: the real ones, or those of the scenario that answers
   */
  record ResourceCall(
      ProjectContext project,
      UUID resourceId,
      String resourceName,
      ResourceOperation operation,
      @Nullable String recordKey,
      Duration delay,
      boolean fail,
      int failureStatus,
      UUID dataset)
      implements Resolution {}

  /**
   * What to send back, decided while the entities were loaded.
   *
   * @param source where the body takes its data, read once the latency has passed; null for the
   *     body as it is
   */
  record ResponsePlan(
      int status,
      String contentType,
      Map<String, String> headers,
      String body,
      Duration delay,
      boolean fail,
      int failureStatus,
      @Nullable SourcePlan source) {}

  /**
   * A response that takes its data from a resource, with the request's values already in its key,
   * filters and changes. The body of the response, when it has one, gives the answer its shape.
   *
   * @param key the id of the record it works on, for actions on one record
   * @param filters values the listed records have, by field
   * @param changes the values it saves as JSON; null saves the request's body
   * @param dataset the records it works on: the real ones, or those of the scenario that answers
   */
  record SourcePlan(
      ResponseSource source,
      @Nullable String key,
      Map<String, String> filters,
      @Nullable String changes,
      UUID dataset,
      RequestContext request,
      DataLocale locale) {}
}
