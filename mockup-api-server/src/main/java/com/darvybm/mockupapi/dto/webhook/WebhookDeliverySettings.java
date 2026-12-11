package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.WebhookMethod;
import io.swagger.v3.oas.annotations.media.Schema;

/** How deliveries go: their method, the wait before sending, the app's time to answer, retries. */
@Schema(name = "WebhookDelivery")
public record WebhookDeliverySettings(
    WebhookMethod method,
    @Schema(description = "Wait after the trigger, between these.") int delayMinMs,
    int delayMaxMs,
    @Schema(description = "How long the app has to answer.") int timeoutMs,
    WebhookRetries retries) {

  public static final WebhookDeliverySettings DEFAULT =
      new WebhookDeliverySettings(
          WebhookMethod.POST, 0, 0, 10_000, new WebhookRetries(true, 5, 60, 5));
}
