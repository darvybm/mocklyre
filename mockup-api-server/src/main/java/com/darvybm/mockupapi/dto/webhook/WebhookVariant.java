package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.MatchMode;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Another event to send when its rules match, such as a failed payment; checked in order, the first
 * that matches wins. One without rules never does.
 */
public record WebhookVariant(
    UUID id,
    String name,
    MatchMode matchMode,
    List<WebhookRule> rules,
    String eventType,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Its own body template; null sends the webhook's body.")
        @Nullable String body) {

  public WebhookVariant {
    rules = rules == null ? List.of() : List.copyOf(rules);
  }
}
