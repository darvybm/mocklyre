package com.darvybm.mockupapi.stream;

import java.util.UUID;

/**
 * A project's streams, or what they depend on (its address, settings or authentication), changed:
 * the live side reloads them once the change is committed.
 */
public record StreamsChangedEvent(UUID projectId) {}
