package com.darvybm.mockupapi.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.Map;

/** An event sent at once, outside the rhythm, to every client connected. */
public record StreamSendEventRequest(@NotNull Map<String, Object> event) {}
