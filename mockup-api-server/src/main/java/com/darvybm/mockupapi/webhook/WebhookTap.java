package com.darvybm.mockupapi.webhook;

import java.util.UUID;

/**
 * Hears what a webhook sends, as the destinations of its deliveries take it. Called on the
 * webhook's own threads, so it must return at once.
 */
public interface WebhookTap {

  /** An event fired the webhook: its body as rendered, before chaos, waits or retries. */
  void fired(UUID webhookId, String type, String body);

  /**
   * A delivery went out for the first time: after its wait, with what chaos did to its body, and
   * once more for each copy chaos sent. Retries are not heard.
   */
  void attempted(UUID webhookId, String type, String body);
}
