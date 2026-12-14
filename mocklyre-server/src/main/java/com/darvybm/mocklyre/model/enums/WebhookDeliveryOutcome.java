package com.darvybm.mocklyre.model.enums;

/**
 * OK: answered with 2xx. FAILED: other code or no answer, no attempts left. RETRYING: another
 * attempt waits.
 */
public enum WebhookDeliveryOutcome {
  OK,
  FAILED,
  RETRYING
}
