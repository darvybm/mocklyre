package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.model.enums.ImportSource;
import com.darvybm.mocklyre.model.enums.PortableFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ImportResponse(
    PortableFormat format,
    @Schema(description = "What the document was written as, told apart by its content.")
        ImportSource source,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The document's project, when it carries one.")
        @Nullable String projectName,
    List<ImportItem> items,
    List<PortableWarning> warnings,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The project created by importing a whole one; null otherwise.")
        @Nullable UUID projectId) {}
