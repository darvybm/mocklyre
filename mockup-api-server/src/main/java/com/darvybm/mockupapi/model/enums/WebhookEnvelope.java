package com.darvybm.mockupapi.model.enums;

/** How a body is wrapped: the standard {id, type, created, data}, the bare data, or a template. */
public enum WebhookEnvelope {
  STANDARD,
  NONE,
  CUSTOM
}
