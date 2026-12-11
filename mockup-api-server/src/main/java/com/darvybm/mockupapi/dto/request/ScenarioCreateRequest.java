package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.model.enums.ScenarioPreset;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A new scenario, empty or as a ready-made one starts. */
public record ScenarioCreateRequest(
    @NotBlank @Size(max = 80) String name,
    @Schema(description = "Value of the X-Mockup-Scenario header that applies it to one request.")
        @NotBlank
        @Size(max = 40)
        @Pattern(regexp = ScenarioCreateRequest.SLUG, message = ScenarioCreateRequest.SLUG_MESSAGE)
        String slug,
    @Nullable ScenarioPreset preset) {

  public static final String SLUG = "^[a-z0-9]+(?:-[a-z0-9]+)*$";
  public static final String SLUG_MESSAGE = "lowercase letters, digits and hyphens";
}
