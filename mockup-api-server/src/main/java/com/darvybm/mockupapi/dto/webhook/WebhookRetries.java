package com.darvybm.mockupapi.dto.webhook;

import io.swagger.v3.oas.annotations.media.Schema;

/** How a failed attempt is tried again: each wait is the last one times the multiplier. */
public record WebhookRetries(
    boolean enabled,
    @Schema(description = "Attempts in all, the first included.") int maxAttempts,
    @Schema(description = "Wait before the second attempt.") int initialDelaySeconds,
    @Schema(description = "Each wait is the last one times this.") double multiplier) {

  /** Attempts an event gets: all of them with retries on, else one. */
  public int attempts() {
    return enabled ? maxAttempts : 1;
  }

  /** The wait after a failed attempt (1 for the first) before the next one. */
  public long waitMillisAfter(int attempt) {
    double seconds = initialDelaySeconds * Math.pow(multiplier, attempt - 1);
    return Math.round(Math.min(seconds, 365.0 * 24 * 3600) * 1000);
  }
}
