package com.darvybm.mocklyre.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A value a template asks for before creating its project, such as the store's name. */
public record TemplateVariable(
    String key,
    String label,
    @Schema(description = "What it takes when it is not given.") String defaultValue,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The values it accepts; null for any text.")
        @Nullable List<String> options) {}
