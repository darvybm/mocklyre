package com.darvybm.mocklyre.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record ExportResponse(
    @Schema(description = "Suggested file name, such as \"capturas.mocklyre.yaml\".")
        String filename,
    String content,
    List<PortableWarning> warnings) {}
