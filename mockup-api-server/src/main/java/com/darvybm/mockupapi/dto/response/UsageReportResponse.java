package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Requests each endpoint of a project received per day over the last days. */
public record UsageReportResponse(
    @Schema(description = "The days of the report, as ISO dates in UTC, oldest first.")
        List<LocalDate> days,
    List<EndpointUsage> endpoints) {

  public record EndpointUsage(
      UUID endpointId,
      @Schema(description = "Requests per day, oldest first, one entry per day of the report.")
          List<Integer> daily,
      int requests,
      @Schema(description = "Requests answered with a 4xx or 5xx status.") int errors,
      int avgLatencyMs,
      @Schema(description = "How many times each of its responses answered.")
          List<ResponseCount> responses) {}

  public record ResponseCount(UUID responseId, int count) {}
}
