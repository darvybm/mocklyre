package com.darvybm.mockupapi.dto.response;

import java.time.Instant;
import java.util.Map;

/** An event a client received. */
public record StreamClientRecentEvent(Instant at, Map<String, Object> event) {}
