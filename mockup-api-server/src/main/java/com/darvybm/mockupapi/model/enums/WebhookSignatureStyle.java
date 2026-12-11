package com.darvybm.mockupapi.model.enums;

/**
 * What the signature header carries, an HMAC-SHA256 in hex: "t=<unix>,v1=<hmac of t.body>",
 * "sha256=<hmac of body>" or the bare hmac of the body.
 */
public enum WebhookSignatureStyle {
  TIMESTAMPED,
  PREFIXED,
  PLAIN
}
