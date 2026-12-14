package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.PortableFormat;
import com.darvybm.mockupapi.model.enums.PortableKind;
import com.darvybm.mockupapi.model.enums.PortableStandard;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ExportRequest(
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The pieces to export; null for the whole project.")
        @Size(max = 500)
        @Nullable List<@Valid @NotNull ExportPiece> items,
    @Schema(description = "Whether resources carry their records.") boolean records,
    @NotNull PortableFormat format,
    @Schema(
            description =
                "MOCKUPAPI (the default) for a MockupAPI document; ASYNCAPI for an AsyncAPI 3.0"
                    + " document of the streams among the pieces, or of all of them for the whole"
                    + " project.")
        @Nullable PortableStandard standard) {

  public record ExportPiece(@NotNull PortableKind kind, @NotNull UUID id) {}
}
