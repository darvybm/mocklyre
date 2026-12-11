package com.darvybm.mockupapi.webhook;

import java.util.UUID;

/** A project's webhooks changed: the live side takes them anew once the change is committed. */
public record WebhooksChangedEvent(UUID projectId) {}
