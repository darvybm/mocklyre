package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.WebhookSignatureStyle;
import io.swagger.v3.oas.annotations.media.Schema;

public record WebhookSignature(
    boolean enabled,
    WebhookSignatureStyle style,
    @Schema(description = "The header that carries it, such as \"X-Mockup-Signature\".")
        String header,
    @Schema(description = "Shared with the app, which checks the HMAC-SHA256 with it.")
        String secret) {

  public static final String DEFAULT_HEADER = "X-Mockup-Signature";

  public WebhookSignature withSecret(String newSecret) {
    return new WebhookSignature(enabled, style, header, newSecret);
  }
}
