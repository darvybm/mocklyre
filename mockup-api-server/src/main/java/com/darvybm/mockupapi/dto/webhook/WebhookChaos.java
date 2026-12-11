package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.WebhookChaosKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Every kind's settings are kept; only those in {@code active} apply. */
public record WebhookChaos(
    List<WebhookChaosKind> active,
    @Schema(description = "Percentages of deliveries, 0 to 100.") int duplicatePercent,
    int outOfOrderPercent,
    int delayPercent,
    @Schema(description = "Extra wait for the delayed ones.") int delayMs,
    int invalidSignaturePercent,
    int brokenJsonPercent,
    int missingFieldsPercent,
    @Schema(description = "Deliveries sent at once in a burst.") int burstSize) {

  public static final WebhookChaos NONE = new WebhookChaos(List.of(), 5, 10, 10, 5000, 5, 2, 5, 10);

  public WebhookChaos {
    active = active == null ? List.of() : List.copyOf(active);
  }

  public boolean on(WebhookChaosKind kind) {
    return active.contains(kind);
  }
}
