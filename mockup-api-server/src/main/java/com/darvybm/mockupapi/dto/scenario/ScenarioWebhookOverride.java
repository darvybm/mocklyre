package com.darvybm.mockupapi.dto.scenario;

import java.util.UUID;

/** How a webhook behaves while the scenario is active. Rates are percentages of its deliveries. */
public record ScenarioWebhookOverride(
    UUID webhookId, boolean paused, int delayMs, double duplicateRate, double disorderRate) {}
