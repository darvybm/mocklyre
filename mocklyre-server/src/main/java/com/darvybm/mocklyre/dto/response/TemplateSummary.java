package com.darvybm.mocklyre.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** A template as a gallery shows it: what it is for, where it is offered and what it creates. */
public record TemplateSummary(
    @Schema(description = "Stable id, such as tienda-online.") String id,
    @Schema(description = "What its document is: project for several pieces, or one piece's kind.")
        String kind,
    @Schema(
            description =
                "Where it is offered: project for a new project, or resource, endpoint, stream,"
                    + " webhook or scenario for adding to one.")
        List<String> galleries,
    String title,
    String description,
    @Schema(description = "Group it is shown under, such as comercio.") String category,
    @Schema(description = "Icon key, such as cart.") String icon,
    List<String> tags,
    @Schema(description = "Resources it creates.") int resources,
    @Schema(description = "P-endpoints it creates.") int endpoints,
    @Schema(description = "Streams it creates.") int streams,
    @Schema(description = "Webhooks it creates.") int webhooks,
    @Schema(description = "Scenarios it creates.") int scenarios,
    List<TemplateVariable> variables) {}
