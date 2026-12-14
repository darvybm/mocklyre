package com.darvybm.mockupapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
    @NotBlank @Size(max = 50) String username,
    @NotBlank @Size(max = 72) String password,
    @Schema(
            description =
                "Keeps the session for 7 days, through browser restarts; without it the session"
                    + " ends when the browser closes.")
        Boolean rememberMe) {

  public boolean remembered() {
    return Boolean.TRUE.equals(rememberMe);
  }
}
