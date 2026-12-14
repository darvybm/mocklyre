package com.darvybm.mocklyre.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** The values a template asks for, by key; one left out takes its default. */
public record TemplateProjectRequest(
    @Schema(description = "Values by the variable's key, such as {\"storeName\": \"Mi tienda\"}.")
        @Size(max = 20)
        Map<String, @NotNull @Size(max = TemplateProjectRequest.MAX_VALUE) String> variables) {

  public static final int MAX_VALUE = 100;

  public TemplateProjectRequest {
    variables = variables == null ? Map.of() : variables;
  }
}
