package com.darvybm.mocklyre.service;

import com.darvybm.mocklyre.engine.MockRequestHandledEvent;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The requests each project answered over the last day, by hour: how many, how many failed and how
 * long they took. The inspector keeps only the latest requests, so a busy mock would look idle if
 * they were counted there.
 *
 * <p>Requests are counted in memory and saved together every few seconds, so counting costs the
 * mock nothing however many there are; the {@code test} profile saves them one by one, as it does
 * with the inspector's. What was not saved yet is lost if the server is killed: a few seconds of a
 * chart.
 */
@Slf4j
@Component
public class RequestHours {

  static final int HOURS = 24;

  private static final long HOUR_MS = Duration.ofHours(1).toMillis();

  /**
   * Leaves out the projects deleted since the request, or being deleted now: it neither waits for
   * the delete nor fails because of it (see ProjectRepository.holdId).
   */
  private static final String SAVE =
      """
      INSERT INTO request_hours (project_id, hour, failed, latency_ms, requests)
      SELECT p.id, :hour, :failed, :latency, :requests FROM projects p WHERE p.id = :project
      FOR KEY SHARE SKIP LOCKED
      ON CONFLICT (project_id, hour, failed, latency_ms) DO UPDATE SET
          requests = request_hours.requests + EXCLUDED.requests
      """;

  private static final Comparator<Key> ORDER =
      Comparator.comparing(Key::projectId)
          .thenComparing(Key::hour)
          .thenComparing(Key::failed)
          .thenComparing(Key::latencyMs);

  private final NamedParameterJdbcTemplate jdbc;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final boolean async;

  /** What was counted and not saved yet. */
  private final Map<Key, Integer> counted = new ConcurrentHashMap<>();

  RequestHours(
      NamedParameterJdbcTemplate jdbc,
      TransactionTemplate transactions,
      Clock clock,
      @Value("${mocklyre.inspector.async:true}") boolean async) {
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.clock = clock;
    this.async = async;
  }

  private record Key(UUID projectId, long hour, boolean failed, int latencyMs) {}

  /** The requests of an hour: how many hours ago, counting the current one as 0. */
  public record Hour(int ago, int ok, int failed) {}

  /** Counts a request a project answered. */
  public void count(MockRequestHandledEvent event) {
    if (event.projectId() == null) {
      return;
    }
    Key key =
        new Key(
            event.projectId(),
            event.handledAt().toEpochMilli() / HOUR_MS,
            event.status() >= 400,
            rounded(event.durationMs()));
    if (async) {
      counted.merge(key, 1, Integer::sum);
    } else {
      save(Map.of(key, 1));
    }
  }

  /** Two significant digits: close enough for a percentile, and few different values to keep. */
  static int rounded(long latencyMs) {
    long unit = 1;
    while (latencyMs / unit >= 100) {
      unit *= 10;
    }
    return Math.toIntExact((latencyMs + unit / 2) / unit * unit);
  }

  /** Saves what was counted since the last time. */
  @Scheduled(fixedDelayString = "${mocklyre.inspector.count-delay-ms:2000}")
  @PreDestroy
  public void flush() {
    Map<Key, Integer> taken = new ConcurrentHashMap<>();
    for (Key key : counted.keySet()) {
      Integer requests = counted.remove(key);
      if (requests != null) {
        taken.put(key, requests);
      }
    }
    if (taken.isEmpty()) {
      return;
    }
    try {
      transactions.executeWithoutResult(status -> save(taken));
    } catch (RuntimeException e) {
      // Counted again with the next ones.
      taken.forEach((key, requests) -> counted.merge(key, requests, Integer::sum));
      log.warn("Could not save the requests counted by hour", e);
    }
  }

  /** Always in the same order, so two that save at once never wait for each other in circles. */
  private void save(Map<Key, Integer> requests) {
    jdbc.batchUpdate(
        SAVE,
        requests.keySet().stream()
            .sorted(ORDER)
            .map(key ->
                new MapSqlParameterSource()
                    .addValue("project", key.projectId())
                    .addValue("hour", key.hour())
                    .addValue("failed", key.failed())
                    .addValue("latency", key.latencyMs())
                    .addValue("requests", requests.get(key)))
            .toArray(MapSqlParameterSource[]::new));
  }

  /** Drops the hours no chart shows any more. */
  @Scheduled(fixedRateString = "PT1H")
  public void dropOld() {
    jdbc.update("DELETE FROM request_hours WHERE hour <= :hour", Map.of("hour", now() - HOURS));
  }

  /** The hours of the last day that had requests. */
  public List<Hour> lastDay(UUID projectId) {
    long now = now();
    List<Hour> hours = new ArrayList<>();
    jdbc.query(
        """
        SELECT hour, sum(requests) FILTER (WHERE NOT failed), sum(requests) FILTER (WHERE failed)
        FROM request_hours WHERE project_id = :project AND hour > :from GROUP BY hour
        """,
        new MapSqlParameterSource().addValue("project", projectId).addValue("from", now - HOURS),
        rs -> {
          int ago = Math.toIntExact(now - rs.getLong(1));
          if (ago >= 0) {
            hours.add(new Hour(ago, rs.getInt(2), rs.getInt(3)));
          }
        });
    return hours;
  }

  /** The latency under which 95 % of the last day's requests were answered; null without any. */
  public @Nullable Integer p95OfLastDay(UUID projectId) {
    return jdbc.queryForObject(
        """
        SELECT min(latency_ms)
        FROM (SELECT latency_ms,
                     sum(sum(requests)) OVER (ORDER BY latency_ms) AS up_to,
                     sum(sum(requests)) OVER () AS total
              FROM request_hours WHERE project_id = :project AND hour > :from
              GROUP BY latency_ms) AS latencies
        WHERE up_to >= 0.95 * total
        """,
        new MapSqlParameterSource().addValue("project", projectId).addValue("from", now() - HOURS),
        Integer.class);
  }

  private long now() {
    return clock.millis() / HOUR_MS;
  }
}
