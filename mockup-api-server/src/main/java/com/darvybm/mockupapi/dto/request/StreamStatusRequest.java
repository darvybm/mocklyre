package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.StreamStatus;
import jakarta.validation.constraints.NotNull;

public record StreamStatusRequest(@NotNull StreamStatus status) {}
