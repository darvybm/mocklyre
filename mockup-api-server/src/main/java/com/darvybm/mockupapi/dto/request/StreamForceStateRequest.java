package com.darvybm.mockupapi.dto.request;

import jakarta.validation.constraints.NotBlank;

/** A source enters a state now and goes on with its usual changes from there. */
public record StreamForceStateRequest(@NotBlank String state) {}
