package com.darvybm.mockupapi.dto.webhook;

import java.time.Instant;

/** Attempts in one hour: answered with 2xx, and failed (other codes, or no answer). */
public record WebhookDeliveryBucket(Instant at, int ok, int failed) {}
