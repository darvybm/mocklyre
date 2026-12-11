package com.darvybm.mockupapi.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/** One entry per event, newest first: its latest attempt. */
@Schema(name = "PageWebhookDeliveryResponse")
public record WebhookDeliveryPage(
    List<WebhookDeliveryResponse> content,
    long totalElements,
    int totalPages,
    @Schema(
            description =
                "Events by outcome, whatever the outcome filter, for the filter's counts.")
        Outcomes outcomes) {

  @Schema(name = "WebhookDeliveryOutcomes")
  public record Outcomes(
      @Schema(requiredMode = RequiredMode.REQUIRED) @JsonProperty("OK") long ok,
      @Schema(requiredMode = RequiredMode.REQUIRED) @JsonProperty("FAILED") long failed,
      @Schema(requiredMode = RequiredMode.REQUIRED) @JsonProperty("RETRYING") long retrying) {}
}
