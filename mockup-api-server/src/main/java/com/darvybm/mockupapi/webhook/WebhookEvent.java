package com.darvybm.mockupapi.webhook;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Something that triggers a webhook: its id ("evt_" and 16 hex digits, as deliveries show it), when
 * it happened, and its data.
 *
 * @param change for a resource's record, what happened to it (CREATED, UPDATED or DELETED)
 */
public record WebhookEvent(
    String id,
    Instant at,
    Map<String, Object> data,
    @org.jspecify.annotations.Nullable String change) {

  /** As JavaScript's toISOString writes it: always with milliseconds, in UTC. */
  private static final DateTimeFormatter ISO =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  public static String iso(Instant at) {
    return ISO.format(at);
  }

  public static WebhookEvent of(Instant at, Map<String, Object> data) {
    return new WebhookEvent(newId(), at, data, null);
  }

  public static String newId() {
    byte[] bytes = new byte[8];
    ThreadLocalRandom.current().nextBytes(bytes);
    return "evt_" + HexFormat.of().formatHex(bytes);
  }
}
