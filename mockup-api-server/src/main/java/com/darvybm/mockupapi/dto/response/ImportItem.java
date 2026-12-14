package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.ImportAction;
import com.darvybm.mockupapi.model.enums.PortableKind;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import org.jspecify.annotations.Nullable;

public record ImportItem(
    @Schema(description = "Stable within the document, such as \"resource:/captures\".") String key,
    PortableKind kind,
    String name,
    @Schema(
            description =
                "Path, method and path, slug or name: what tells it apart in the project.")
        String ref,
    @Schema(description = "A piece with the same ref exists in the project.") boolean conflict,
    ImportAction action,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "After importing: its ref, which differs for a copy; null in a preview.")
        @Nullable String finalRef,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Why it could not be imported; the rest goes on.")
        @Nullable String error) {}
