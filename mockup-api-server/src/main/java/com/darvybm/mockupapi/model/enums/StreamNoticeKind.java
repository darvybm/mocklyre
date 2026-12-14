package com.darvybm.mockupapi.model.enums;

/**
 * When a notice is sent: on entering or leaving a state, when a condition holds, or every so often.
 */
public enum StreamNoticeKind {
  ENTER,
  EXIT,
  WHEN,
  EVERY
}
