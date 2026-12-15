package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The requests each endpoint answered per UTC day and response, as counters: one row per endpoint,
 * day and response however many requests there were, so a busy mock keeps its usage without keeping
 * its requests.
 *
 * <p>Requests are counted in memory and saved together every few seconds; the {@code test} profile
 * saves them one by one, as it does with the inspector's.
 */
@Component
public class EndpointUsageStore {

  /** How long the counters are kept: as long as the longest report. */
  static final int KEEP_DAYS = UsageService.MAX_DAYS;

  /** Stands for "no particular response". */
  static final UUID NONE = new UUID(0, 0);

  /**
   * Leaves out the endpoints deleted since the request, and the projects being deleted now (see
   * ProjectRepository.holdId).
   */
  private static final String SAVE =
      """
      INSERT INTO endpoint_usage
          (project_id, endpoint_id, response_id, day, requests, errors, latency_ms)
      SELECT p.id, e.id, :response, :day, :requests, :errors, :latency
      FROM mock_endpoints e JOIN projects p ON p.id = e.project_id
      WHERE e.id = :endpoint AND p.id = :project
      FOR KEY SHARE OF p SKIP LOCKED FOR KEY SHARE OF e
      ON CONFLICT (endpoint_id, day, response_id) DO UPDATE SET
          requests = endpoint_usage.requests + EXCLUDED.requests,
          errors = endpoint_usage.errors + EXCLUDED.errors,
          latency_ms = endpoint_usage.latency_ms + EXCLUDED.latency_ms
      """;

  private static final Comparator<Key> ORDER =
      Comparator.comparing(Key::projectId)
          .thenComparing(Key::endpointId)
          .thenComparing(Key::day)
          .thenComparing(Key::responseId);

  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;
  private final boolean async;

  /** What was counted and not saved yet. */
  private final PendingCounts<Key, Count> counted;

  EndpointUsageStore(
      NamedParameterJdbcTemplate jdbc,
      TransactionTemplate transactions,
      Clock clock,
      @Value("${mocklyre.inspector.async:true}") boolean async) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.async = async;
    this.counted = new PendingCounts<>(transactions, Count::plus, this::save);
  }

  private record Key(UUID projectId, UUID endpointId, UUID responseId, LocalDate day) {}

  private record Count(int requests, int errors, long latencyMs) {
    Count plus(Count other) {
      return new Count(
          requests + other.requests, errors + other.errors, latencyMs + other.latencyMs);
    }
  }

  /** One row of usage: what an endpoint's response answered on a day. */
  public record Row(
      UUID endpointId, UUID responseId, LocalDate day, int requests, int errors, long latencyMs) {}

  /** Counts a request, when an endpoint answered it. */
  public void count(MockRequestHandledEvent event) {
    if (event.projectId() == null || event.endpointId() == null) {
      return;
    }
    counted.add(
        new Key(
            event.projectId(),
            event.endpointId(),
            Objects.requireNonNullElse(event.responseId(), NONE),
            LocalDate.ofInstant(event.handledAt(), ZoneOffset.UTC)),
        new Count(1, event.status() >= 400 ? 1 : 0, event.durationMs()));
    if (!async) {
      flush();
    }
  }

  /** Saves what was counted since the last time. */
  @Scheduled(fixedDelayString = "${mocklyre.inspector.count-delay-ms:2000}")
  @PreDestroy
  public void flush() {
    counted.flush();
  }

  /** Always in the same order, so two that save at once never wait for each other in circles. */
  private void save(Map<Key, Count> counts) {
    jdbc.batchUpdate(
        SAVE,
        counts.keySet().stream()
            .sorted(ORDER)
            .map(key -> {
              Count count = counts.get(key);
              return new MapSqlParameterSource()
                  .addValue("project", key.projectId())
                  .addValue("endpoint", key.endpointId())
                  .addValue("response", key.responseId())
                  .addValue("day", key.day())
                  .addValue("requests", count.requests())
                  .addValue("errors", count.errors())
                  .addValue("latency", count.latencyMs());
            })
            .toArray(MapSqlParameterSource[]::new));
  }

  /** Drops the days no report shows any more. */
  @Scheduled(fixedRateString = "PT1H")
  public void dropOld() {
    jdbc.update(
        "DELETE FROM endpoint_usage WHERE day < :oldest",
        Map.of("oldest", LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(KEEP_DAYS)));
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
