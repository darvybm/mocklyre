package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.StreamStatus;
import jakarta.validation.constraints.NotNull;

public record StreamStatusRequest(@NotNull StreamStatus status) {}
