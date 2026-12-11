package com.darvybm.mockupapi.engine;

import com.darvybm.mockupapi.model.entity.Project;
import com.darvybm.mockupapi.model.enums.ErrorFormat;
import com.darvybm.mockupapi.model.enums.ResourceOperation;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;

/**
 * Immutable outcome of resolving a request against the database. It carries everything needed to
 * answer, so the response (including simulated latency) is produced after the transaction ends.
 */
public sealed interface Resolution {

  /** The project-level settings that shape every response, including errors. */
  record ProjectContext(
      UUID projectId, ErrorFormat errorFormat, boolean corsEnabled, List<String> allowedOrigins) {

    /** What answering for a project takes from its settings. */
    public static ProjectContext of(Project project) {
      return new ProjectContext(
          project.getId(),
          project.getSettings().getErrorFormat(),
          project.getSettings().isCorsEnabled(),
          List.copyOf(project.getSettings().getAllowedOrigins()));
    }
  }

  /** No project exists for the public id. */
  record ProjectNotFound() implements Resolution {}

  /** The request is answered with an error (404, 405, 401, 410). */
  record Rejected(ProjectContext project, int status, String message, HttpHeaders headers)
      implements Resolution {}

  /** A CORS preflight request for a path that exists. */
  record Preflight(ProjectContext project, Set<String> allowedMethods) implements Resolution {}

  /** A matched endpoint and the response chosen for this request. */
  record Respond(ProjectContext project, UUID endpointId, UUID responseId, ResponsePlan plan)
      implements Resolution {}

  /**
   * A route of a resource: the CRUD engine answers it after the simulated latency, in a transaction
   * of its own since it may change records.
   *
   * @param recordKey the id in the URL for routes on one record; null for the collection
   * @param fail whether this call fails on purpose, answering failureStatus without touching the
   *     records
   */
  record ResourceCall(
      ProjectContext project,
      UUID resourceId,
      String resourceName,
      ResourceOperation operation,
      @Nullable String recordKey,
      Duration delay,
      boolean fail,
      int failureStatus)
      implements Resolution {}

  /** What to send back, decided while the entities were loaded. */
  record ResponsePlan(
      int status,
      String contentType,
      Map<String, String> headers,
      String body,
      Duration delay,
      boolean fail,
      int failureStatus) {}
}
