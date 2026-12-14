package com.darvybm.mockupapi.connector;

import java.util.UUID;

/** A project's connections or destinations changed: the runtime takes them anew. */
public record DestinationsChangedEvent(UUID projectId) {}
