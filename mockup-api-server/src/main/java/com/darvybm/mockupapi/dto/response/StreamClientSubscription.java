package com.darvybm.mockupapi.dto.response;

import java.util.List;

/** The sources and event types a WebSocket client asked for; empty for all. */
public record StreamClientSubscription(List<String> sources, List<String> types) {}
