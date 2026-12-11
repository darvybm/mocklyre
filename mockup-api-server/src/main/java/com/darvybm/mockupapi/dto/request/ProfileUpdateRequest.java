package com.darvybm.mockupapi.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The signed-in user's own name and email. The username and role belong to administrators. */
public record ProfileUpdateRequest(
    @NotBlank @Size(max = 100) String name, @NotBlank @Email @Size(max = 254) String email) {}
