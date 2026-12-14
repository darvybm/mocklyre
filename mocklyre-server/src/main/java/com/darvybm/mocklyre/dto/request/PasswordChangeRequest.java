package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

/** A user changing their own password; the current one is required. */
public record PasswordChangeRequest(
    @NotBlank String currentPassword, @NotBlank @ValidPassword String newPassword) {}
