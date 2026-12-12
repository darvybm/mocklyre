package com.darvybm.mockupapi.service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The requests each endpoint answered per UTC day and response, as counters: one row per endpoint,
 * day and response however many requests there were, so a busy mock keeps its usage without keeping
 * its requests.
 */
@Component
@RequiredArgsConstructor
public class EndpointUsageStore {

  /** How long the counters are kept: as long as the longest report. */
  static final int KEEP_DAYS = UsageService.MAX_DAYS;

  /** Stands for "no particular response". */
  static final UUID NONE = new UUID(0, 0);

  private static final String COUNT =
      """
      INSERT INTO endpoint_usage
          (project_id, endpoint_id, response_id, day, requests, errors, latency_ms)
      SELECT :project, e.id, :response, :day, 1, :error, :latency
      FROM mock_endpoints e WHERE e.id = :endpoint AND e.project_id = :project
      ON CONFLICT (endpoint_id, day, response_id) DO UPDATE SET
          requests = endpoint_usage.requests + 1,
          errors = endpoint_usage.errors + EXCLUDED.errors,
          latency_ms = endpoint_usage.latency_ms + EXCLUDED.latency_ms
      """;

  private final NamedParameterJdbcTemplate jdbc;

  /** One row of usage: what an endpoint's response answered on a day. */
  public record Row(
      UUID endpointId, UUID responseId, LocalDate day, int requests, int errors, long latencyMs) {}

  /** Counts a request an endpoint answered, and drops the counters past the kept days. */
  public void count(
      UUID projectId,
      UUID endpointId,
      @Nullable UUID responseId,
      LocalDate day,
      int status,
      long latencyMs) {
    jdbc.update(
        COUNT,
        new MapSqlParameterSource()
            .addValue("project", projectId)
            .addValue("endpoint", endpointId)
            .addValue("response", responseId == null ? NONE : responseId)
            .addValue("day", day)
            .addValue("error", status >= 400 ? 1 : 0)
            .addValue("latency", latencyMs));
    jdbc.update(
        "DELETE FROM endpoint_usage WHERE project_id = :project AND day < :oldest",
        new MapSqlParameterSource()
            .addValue("project", projectId)
            .addValue("oldest", day.minusDays(KEEP_DAYS)));
  }

  /** The project's usage since a day, that day included. */
  public List<Row> since(UUID projectId, LocalDate first) {
    return jdbc.query(
        """
        SELECT endpoint_id, response_id, day, requests, errors, latency_ms
        FROM endpoint_usage WHERE project_id = :project AND day >= :first
        """,
        new MapSqlParameterSource().addValue("project", projectId).addValue("first", first),
        (rs, i) ->
            new Row(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getObject(3, LocalDate.class),
                rs.getInt(4),
                rs.getInt(5),
                rs.getLong(6)));
  }
}
