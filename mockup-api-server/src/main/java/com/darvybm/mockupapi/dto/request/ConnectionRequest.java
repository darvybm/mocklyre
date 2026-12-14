package com.darvybm.mockupapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record ConnectionRequest(
    @NotBlank @Size(max = 80) String name,
    @NotBlank @Size(max = 40) String kind,
    @Schema(ref = "#/components/schemas/ConnectionSettings") @NotNull Map<String, Object> settings,
    @Schema(description = "Secret fields to set. A field left out keeps its saved value.") @NotNull
        Map<String, String> secrets) {}
