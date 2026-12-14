package com.darvybm.mocklyre.webhook;

import com.darvybm.mocklyre.dto.response.WebhookDeliveryDetailResponse.Answer;
import com.darvybm.mocklyre.dto.response.WebhookDeliveryDetailResponse.SentRequest;
import com.darvybm.mocklyre.dto.response.WebhookDeliveryPage;
import com.darvybm.mocklyre.dto.webhook.WebhookDeliveryBucket;
import com.darvybm.mocklyre.dto.webhook.WebhookLastDelivery;
import com.darvybm.mocklyre.model.enums.WebhookChaosKind;
import com.darvybm.mocklyre.model.enums.WebhookDeliveryOutcome;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The attempts of every webhook and their hourly counts. Attempts are kept a week and at most the
 * newest {@value #KEPT_PER_WEBHOOK} per webhook; one waiting to be retried is always kept.
 */
@Component
@RequiredArgsConstructor
public class WebhookStore {

  static final int KEPT_PER_WEBHOOK = 1000;
  static final Duration KEPT_FOR = Duration.ofDays(7);
  static final int HOURS_SHOWN = 24;
  private static final long HOUR_MS = 3_600_000L;

  private static final String COLUMNS =
      "id, webhook_id, event_id, event_type, at, attempt, max_attempts, status_code, duration_ms,"
          + " outcome, manual, chaos, request, response, next_attempt_at";

  private final NamedParameterJdbcTemplate jdbc;
  private final WebhookJson json;

  /** An attempt's hourly counts, today's total and the last attempt of a webhook. */
  public record Stats(
      int today, List<WebhookDeliveryBucket> recent, @Nullable WebhookLastDelivery last) {}

  /**
   * Keeps an attempt and counts it in its hour. The attempt it retries, if any, stops waiting: it
   * failed for good once the next one is made.
   */
  @Transactional
  public void record(WebhookAttempt attempt, @Nullable UUID retried) {
    jdbc.update(
        "INSERT INTO webhook_deliveries ("
            + COLUMNS
            + ") VALUES (:id, :webhookId, :eventId, :eventType, :at, :attempt, :maxAttempts,"
            + " :statusCode, :durationMs, :outcome, :manual, :chaos, :request, :response,"
            + " :nextAttemptAt)",
        new MapSqlParameterSource()
            .addValue("id", attempt.id())
            .addValue("webhookId", attempt.webhookId())
            .addValue("eventId", attempt.eventId())
            .addValue("eventType", cut(attempt.eventType(), 200))
            .addValue("at", Timestamp.from(attempt.at()))
            .addValue("attempt", attempt.attempt())
            .addValue("maxAttempts", attempt.maxAttempts())
            .addValue("statusCode", attempt.statusCode())
            .addValue("durationMs", attempt.durationMs())
            .addValue("outcome", attempt.outcome().name())
            .addValue("manual", attempt.manual())
            .addValue("chaos", attempt.chaos() == null ? null : attempt.chaos().name())
            .addValue("request", json.write(attempt.request()))
            .addValue(
                "response", attempt.response() == null ? null : json.write(attempt.response()))
            .addValue(
                "nextAttemptAt",
                attempt.nextAttemptAt() == null ? null : Timestamp.from(attempt.nextAttemptAt())));
    if (retried != null) {
      jdbc.update(
          "UPDATE webhook_deliveries SET outcome = 'FAILED', next_attempt_at = NULL"
              + " WHERE id = :id AND outcome = 'RETRYING'",
          Map.of("id", retried));
    }
    boolean ok = attempt.outcome() == WebhookDeliveryOutcome.OK;
    jdbc.update(
        "INSERT INTO webhook_hours (webhook_id, hour, ok, failed) VALUES (:webhookId, :hour, :ok,"
            + " :failed) ON CONFLICT (webhook_id, hour) DO UPDATE SET ok = webhook_hours.ok +"
            + " EXCLUDED.ok, failed = webhook_hours.failed + EXCLUDED.failed",
        new MapSqlParameterSource()
            .addValue("webhookId", attempt.webhookId())
            .addValue("hour", attempt.at().toEpochMilli() / HOUR_MS)
            .addValue("ok", ok ? 1 : 0)
            .addValue("failed", ok ? 0 : 1));
  }

  /** Gives up on an attempt waiting to be retried: its webhook can no longer send it. */
  @Transactional
  public void giveUp(UUID id) {
    jdbc.update(
        "UPDATE webhook_deliveries SET outcome = 'FAILED', next_attempt_at = NULL"
            + " WHERE id = :id AND outcome = 'RETRYING'",
        Map.of("id", id));
  }

  public Optional<WebhookAttempt> attempt(UUID webhookId, UUID id) {
    return jdbc
        .query(
            "SELECT " + COLUMNS + " FROM webhook_deliveries WHERE id = :id AND webhook_id = :w",
            Map.of("id", id, "w", webhookId),
            this::attempt)
        .stream()
        .findFirst();
  }

  /** The last attempt of each of these webhooks, by webhook; those with none are left out. */
  public Map<UUID, WebhookAttempt> last(Collection<UUID> webhookIds) {
    if (webhookIds.isEmpty()) {
      return Map.of();
    }
    return jdbc
        .query(
            "SELECT DISTINCT ON (webhook_id) "
                + COLUMNS
                + " FROM webhook_deliveries WHERE webhook_id IN (:ids)"
                + " ORDER BY webhook_id, at DESC, attempt DESC",
            Map.of("ids", webhookIds),
            this::attempt)
        .stream()
        .collect(Collectors.toMap(WebhookAttempt::webhookId, Function.identity()));
  }

  /** Every attempt of an event, oldest first. */
  public List<WebhookAttempt> attemptsOf(UUID webhookId, String eventId) {
    return jdbc.query(
        "SELECT "
            + COLUMNS
            + " FROM webhook_deliveries WHERE webhook_id = :w AND event_id = :e"
            + " ORDER BY at, attempt",
        Map.of("w", webhookId, "e", eventId),
        this::attempt);
  }

  /** Attempts waiting to be retried: of one webhook, or of all when it is null. */
  public List<WebhookAttempt> retrying(@Nullable UUID webhookId) {
    return webhookId == null
        ? jdbc.query(
            "SELECT " + COLUMNS + " FROM webhook_deliveries WHERE outcome = 'RETRYING'",
            Map.of(),
            this::attempt)
        : jdbc.query(
            "SELECT "
                + COLUMNS
                + " FROM webhook_deliveries WHERE outcome = 'RETRYING' AND webhook_id = :w",
            Map.of("w", webhookId),
            this::attempt);
  }

  /**
   * A page of events, newest first, each as its latest attempt; maybe only those of one outcome or
   * whose id or type has some text. The counts by outcome ignore the outcome asked for.
   */
  public WebhookDeliveryPage page(
      UUID webhookId, @Nullable WebhookDeliveryOutcome outcome, String q, int page, int size) {
    String like =
        "%"
            + q.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
            + "%";
    String latest =
        "WITH latest AS (SELECT DISTINCT ON (event_id) "
            + COLUMNS
            + " FROM webhook_deliveries WHERE webhook_id = :w"
            + (q.isBlank()
                ? ""
                : " AND (lower(event_id) LIKE :like OR lower(event_type) LIKE :like)")
            + " ORDER BY event_id, at DESC, attempt DESC) ";
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("w", webhookId)
            .addValue("like", like)
            .addValue("outcome", outcome == null ? null : outcome.name())
            .addValue("size", size)
            .addValue("offset", (long) page * size);
    Map<String, Long> counts = new HashMap<>();
    jdbc.query(
        latest + "SELECT outcome, count(*) AS n FROM latest GROUP BY outcome",
        params,
        (ResultSet rs) -> {
          counts.put(rs.getString("outcome"), rs.getLong("n"));
        });
    String filter = outcome == null ? "" : " WHERE outcome = :outcome";
    List<WebhookAttempt> content =
        jdbc.query(
            latest
                + "SELECT * FROM latest"
                + filter
                + " ORDER BY at DESC LIMIT :size OFFSET :offset",
            params,
            this::attempt);
    long total =
        outcome == null
            ? counts.values().stream().mapToLong(Long::longValue).sum()
            : counts.getOrDefault(outcome.name(), 0L);
    return new WebhookDeliveryPage(
        content.stream().map(WebhookAttempt::summary).toList(),
        total,
        (int) ((total + size - 1) / size),
        new WebhookDeliveryPage.Outcomes(
            counts.getOrDefault("OK", 0L),
            counts.getOrDefault("FAILED", 0L),
            counts.getOrDefault("RETRYING", 0L)));
  }

  /** The day's chart, today's attempts and the last one, for each webhook. */
  public Map<UUID, Stats> stats(Collection<UUID> webhookIds, Instant now, ZoneId zone) {
    Map<UUID, Stats> stats = new HashMap<>();
    if (webhookIds.isEmpty()) {
      return stats;
    }
    long thisHour = now.toEpochMilli() / HOUR_MS;
    long firstShown = thisHour - HOURS_SHOWN + 1;
    long midnight = LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant().toEpochMilli();
    long firstToday = Math.floorDiv(midnight, HOUR_MS);
    long firstRead = Math.min(firstShown, firstToday);
    Map<UUID, Map<Long, int[]>> hours = new HashMap<>();
    jdbc.query(
        "SELECT webhook_id, hour, ok, failed FROM webhook_hours"
            + " WHERE webhook_id IN (:ids) AND hour >= :from",
        new MapSqlParameterSource().addValue("ids", webhookIds).addValue("from", firstRead),
        (ResultSet rs) -> {
          hours
              .computeIfAbsent(rs.getObject("webhook_id", UUID.class), id -> new HashMap<>())
              .put(rs.getLong("hour"), new int[] {rs.getInt("ok"), rs.getInt("failed")});
        });
    Map<UUID, WebhookLastDelivery> last = new HashMap<>();
    jdbc.query(
        "SELECT DISTINCT ON (webhook_id) webhook_id, at, status_code, duration_ms"
            + " FROM webhook_deliveries WHERE webhook_id IN (:ids)"
            + " ORDER BY webhook_id, at DESC",
        Map.of("ids", webhookIds),
        (ResultSet rs) -> {
          last.put(
              rs.getObject("webhook_id", UUID.class),
              new WebhookLastDelivery(
                  rs.getTimestamp("at").toInstant(),
                  (Integer) rs.getObject("status_code"),
                  rs.getInt("duration_ms")));
        });
    for (UUID id : webhookIds) {
      Map<Long, int[]> own = hours.getOrDefault(id, Map.of());
      List<WebhookDeliveryBucket> recent = new ArrayList<>(HOURS_SHOWN);
      for (long hour = firstShown; hour <= thisHour; hour++) {
        int[] counts = own.getOrDefault(hour, new int[2]);
        recent.add(
            new WebhookDeliveryBucket(Instant.ofEpochMilli(hour * HOUR_MS), counts[0], counts[1]));
      }
      int today = 0;
      for (Map.Entry<Long, int[]> entry : own.entrySet()) {
        // An hour that began before midnight counts when part of it is today.
        if (entry.getKey() >= firstToday) {
          today += entry.getValue()[0] + entry.getValue()[1];
        }
      }
      stats.put(id, new Stats(today, recent, last.get(id)));
    }
    return stats;
  }

  /** Drops attempts past a week or beyond the newest thousand per webhook, and old hours. */
  @Transactional
  public void prune(Instant now) {
    jdbc.update(
        "DELETE FROM webhook_deliveries WHERE at < :cutoff AND outcome <> 'RETRYING'",
        Map.of("cutoff", Timestamp.from(now.minus(KEPT_FOR))));
    jdbc.update(
        "DELETE FROM webhook_deliveries d USING (SELECT id FROM (SELECT id, outcome,"
            + " row_number() OVER (PARTITION BY webhook_id ORDER BY at DESC) AS position"
            + " FROM webhook_deliveries) ranked WHERE position > :kept AND outcome <> 'RETRYING')"
            + " old WHERE d.id = old.id",
        Map.of("kept", KEPT_PER_WEBHOOK));
    jdbc.update(
        "DELETE FROM webhook_hours WHERE hour < :from",
        Map.of("from", now.toEpochMilli() / HOUR_MS - 48));
  }

  private WebhookAttempt attempt(ResultSet rs, int row) throws SQLException {
    String response = rs.getString("response");
    String chaos = rs.getString("chaos");
    Timestamp next = rs.getTimestamp("next_attempt_at");
    return new WebhookAttempt(
        rs.getObject("id", UUID.class),
        rs.getObject("webhook_id", UUID.class),
        rs.getString("event_id"),
        rs.getString("event_type"),
        rs.getTimestamp("at").toInstant(),
        rs.getInt("attempt"),
        rs.getInt("max_attempts"),
        (Integer) rs.getObject("status_code"),
        rs.getInt("duration_ms"),
        WebhookDeliveryOutcome.valueOf(rs.getString("outcome")),
        rs.getBoolean("manual"),
        chaos == null ? null : WebhookChaosKind.valueOf(chaos),
        json.mapper().readValue(rs.getString("request"), SentRequest.class),
        response == null ? null : json.mapper().readValue(response, Answer.class),
        next == null ? null : next.toInstant());
  }

  private static String cut(String text, int max) {
    return text.length() <= max ? text : text.substring(0, max);
  }
}
