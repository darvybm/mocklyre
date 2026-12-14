package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.PortableWarningCode;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import org.jspecify.annotations.Nullable;

@Schema(
    description =
        "Something the document could not carry or the import could not do, such as a secret left"
            + " out or a piece it points to that is missing.")
public record PortableWarning(
    PortableWarningCode code,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description =
                "The piece it is about, as its kind and path or name; null for the document.")
        @Nullable String item,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "What is missing, such as a connection's name.")
        @Nullable String detail) {}
