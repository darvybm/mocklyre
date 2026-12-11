package com.darvybm.mockupapi.model.enums;

/** A way a delivery goes wrong on purpose. */
public enum WebhookChaosKind {
  DUPLICATES,
  OUT_OF_ORDER,
  DELAY,
  INVALID_SIGNATURE,
  BROKEN_JSON,
  MISSING_FIELDS,
  BURST
}
