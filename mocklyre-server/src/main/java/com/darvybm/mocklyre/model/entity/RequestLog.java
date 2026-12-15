package com.darvybm.mocklyre.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * A request answered by a project's mock API, as the inspector shows it. Written once and never
 * updated, so it has no auditing or version columns. Headers and query are JSON text.
 */
@Getter
@Entity
@Table(name = "request_logs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestLog {

  /** What it takes besides its long texts, roughly. */
  private static final int ROW_BYTES = 512;

  /** Given when it is made: it is shown live before it is saved. */
  @Id private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID projectId;

  private UUID endpointId;
  private UUID responseId;
  private String endpointName;
  private String responseName;

  @Column(nullable = false)
  private String method;

  @Column(nullable = false)
  private String path;

  @Column(nullable = false)
  private String query;

  @Column(nullable = false)
  private String requestHeaders;

  private String requestBody;
  private boolean requestBodyTruncated;
  private int status;

  @Column(nullable = false)
  private String responseHeaders;

  private String responseBody;
  private boolean responseBodyTruncated;
  private long durationMs;

  @Column(nullable = false)
  private Instant handledAt;

  @Builder
  @SuppressWarnings("java:S107") // One column per argument, set through the builder.
  RequestLog(
      UUID projectId,
      UUID endpointId,
      UUID responseId,
      String endpointName,
      String responseName,
      String method,
      String path,
      String query,
      String requestHeaders,
      String requestBody,
      boolean requestBodyTruncated,
      int status,
      String responseHeaders,
      String responseBody,
      boolean responseBodyTruncated,
      long durationMs,
      Instant handledAt) {
    this.id = UUID.randomUUID();
    this.projectId = projectId;
    this.endpointId = endpointId;
    this.responseId = responseId;
    this.endpointName = endpointName;
    this.responseName = responseName;
    this.method = method;
    this.path = path;
    this.query = query;
    this.requestHeaders = requestHeaders;
    this.requestBody = requestBody;
    this.requestBodyTruncated = requestBodyTruncated;
    this.status = status;
    this.responseHeaders = responseHeaders;
    this.responseBody = responseBody;
    this.responseBodyTruncated = responseBodyTruncated;
    this.durationMs = durationMs;
    this.handledAt = handledAt;
  }

  /** About how many bytes it takes in memory, to bound how much waits to be saved. */
  public long weight() {
    return ROW_BYTES
        + size(path)
        + size(query)
        + size(requestHeaders)
        + size(requestBody)
        + size(responseHeaders)
        + size(responseBody);
  }

  /** Two bytes per character: the most a text takes. */
  private static long size(@Nullable String text) {
    return text == null ? 0 : 2L * text.length();
  }
}
