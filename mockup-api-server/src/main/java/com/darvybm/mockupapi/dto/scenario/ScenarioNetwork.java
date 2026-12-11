package com.darvybm.mockupapi.dto.scenario;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import org.jspecify.annotations.Nullable;

/**
 * How the network behaves for every request of the project's mock API while the scenario serves.
 */
@Schema(description = "Applied to every request of the project's p-endpoints.")
public record ScenarioNetwork(
    int latencyMs,
    @Schema(description = "Up to this much more latency, chosen at random per request.")
        int jitterMs,
    @Schema(description = "Percentage of requests that fail with errorStatus.") double errorRate,
    int errorStatus,
    @Schema(description = "Percentage of requests that never get an answer in time (504).")
        double timeoutRate,
    @Schema(description = "Every request fails as if there were no connection.") boolean offline,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Requests per minute before answering 429; null for no limit.")
        @Nullable Integer rateLimitPerMinute) {

  /** A network that changes nothing, the base every preset edits. */
  public static final ScenarioNetwork CALM = new ScenarioNetwork(0, 0, 0, 503, 0, false, null);

  public ScenarioNetwork withLatency(int latency, int jitter) {
    return new ScenarioNetwork(
        latency, jitter, errorRate, errorStatus, timeoutRate, offline, rateLimitPerMinute);
  }

  public ScenarioNetwork withErrors(double rate, int status) {
    return new ScenarioNetwork(
        latencyMs, jitterMs, rate, status, timeoutRate, offline, rateLimitPerMinute);
  }

  public ScenarioNetwork withTimeouts(double rate) {
    return new ScenarioNetwork(
        latencyMs, jitterMs, errorRate, errorStatus, rate, offline, rateLimitPerMinute);
  }

  public ScenarioNetwork withOffline(boolean off) {
    return new ScenarioNetwork(
        latencyMs, jitterMs, errorRate, errorStatus, timeoutRate, off, rateLimitPerMinute);
  }

  public ScenarioNetwork withRateLimit(@Nullable Integer perMinute) {
    return new ScenarioNetwork(
        latencyMs, jitterMs, errorRate, errorStatus, timeoutRate, offline, perMinute);
  }
}
