package com.darvybm.mocklyre.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** A template as the gallery shows it: what it is for and what it creates. */
public record TemplateSummary(
    @Schema(description = "Stable id, such as tienda-online.") String id,
    @Schema(description = "What it creates; only project for now.") String kind,
    String title,
    String description,
    @Schema(description = "Group it is shown under, such as comercio.") String category,
    @Schema(description = "Icon key, such as cart.") String icon,
    List<String> tags,
    @Schema(description = "Resources it creates.") int resources,
    @Schema(description = "P-endpoints it creates.") int endpoints,
    @Schema(description = "Streams it creates.") int streams,
    @Schema(description = "Webhooks it creates.") int webhooks,
    List<TemplateVariable> variables) {}
