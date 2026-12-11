package com.darvybm.mockupapi.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record RegenerateRecordsRequest(@NotNull @Min(0) @Max(1000) Integer count) {}
