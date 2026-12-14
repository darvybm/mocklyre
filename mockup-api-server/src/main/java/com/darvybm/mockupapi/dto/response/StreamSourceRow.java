package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

public record StreamSourceRow(
    @Schema(description = "Its number, from 1.") int number,
    String id,
    @Schema(description = "Each trait's value and where each live value starts.")
        Map<String, Object> values) {}
