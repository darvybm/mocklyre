package com.darvybm.mockupapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record ExportResponse(
    @Schema(description = "Suggested file name, such as \"capturas.mockupapi.yaml\".")
        String filename,
    String content,
    List<PortableWarning> warnings) {}
