package com.darvybm.mockupapi.model.enums;

/** A way a stream misbehaves on purpose, to test what receives it. */
public enum StreamChaosKind {
  DUPLICATES,
  OUT_OF_ORDER,
  MISSING_FIELDS,
  WRONG_TYPES,
  BROKEN_JSON,
  SPLIT_MESSAGES,
  SCHEMA_DRIFT,
  DISCONNECTS,
  MASS_DISCONNECT,
  SLOW_CONSUMER,
  TOKEN_EXPIRY,
  REJECT_CONNECTIONS,
  SLOW_HANDSHAKE
}
