package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

/** An administrator setting a new password for another user. */
public record PasswordResetRequest(@NotBlank @ValidPassword String newPassword) {}
