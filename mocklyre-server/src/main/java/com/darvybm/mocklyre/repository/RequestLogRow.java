package com.darvybm.mocklyre.repository;

import com.darvybm.mocklyre.model.entity.RequestLog;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What the list of requests shows of each one, without its headers and bodies. */
public record RequestLogRow(
    UUID id,
    String method,
    String path,
    String query,
    int status,
    long durationMs,
    Instant handledAt,
    @Nullable UUID endpointId,
    @Nullable String endpointName,
    @Nullable String responseName) {

  /** The columns it is read from, in its own order. */
  static final List<String> FIELDS =
      List.of(
          "id",
          "method",
          "path",
          "query",
          "status",
          "durationMs",
          "handledAt",
          "endpointId",
          "endpointName",
          "responseName");

  public static RequestLogRow of(RequestLog log) {
    return new RequestLogRow(
        log.getId(),
        log.getMethod(),
        log.getPath(),
        log.getQuery(),
        log.getStatus(),
        log.getDurationMs(),
        log.getHandledAt(),
        log.getEndpointId(),
        log.getEndpointName(),
        log.getResponseName());
  }
}
