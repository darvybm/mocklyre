package com.darvybm.mockupapi.webhook;

import com.darvybm.mockupapi.model.enums.WebhookSignatureStyle;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The signature header of a delivery, an HMAC-SHA256 in hex with the webhook's secret: {@code
 * t=<unix>,v1=<hmac of "t.body">}, {@code sha256=<hmac of body>} or the bare hmac of the body.
 */
public final class WebhookSigner {

  private WebhookSigner() {}

  public static String sign(WebhookSignatureStyle style, String secret, String body, Instant at) {
    return switch (style) {
      case TIMESTAMPED -> {
        long stamp = at.getEpochSecond();
        yield "t=" + stamp + ",v1=" + hmac(secret, stamp + "." + body);
      }
      case PREFIXED -> "sha256=" + hmac(secret, body);
      case PLAIN -> hmac(secret, body);
    };
  }

  /** A signature that does not match the body: made with another secret. */
  public static String forged(WebhookSignatureStyle style, String secret, String body, Instant at) {
    return sign(style, secret + "-forged", body, at);
  }

  static String hmac(String secret, String text) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC-SHA256 is not available", e);
    }
  }
}
