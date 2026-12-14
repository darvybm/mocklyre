package com.darvybm.mocklyre.config;

import com.darvybm.mocklyre.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Initial administrator, created on startup when no administrator exists. Configure it with the
 * environment variables {@code MOCKLYRE_ADMIN_USERNAME}, {@code MOCKLYRE_ADMIN_EMAIL} and {@code
 * MOCKLYRE_ADMIN_PASSWORD}; without a password (or with an empty one), a random one is generated
 * and logged once.
 */
@Validated
@ConfigurationProperties(prefix = "mocklyre.admin")
public record AdminProperties(
    @DefaultValue("true") boolean bootstrapEnabled,
    @NotBlank @DefaultValue("admin") String username,
    @NotBlank @Email @DefaultValue("admin@example.com") String email,
    @ValidPassword @Nullable String password) {

  /** An empty password counts as none, as a variable left blank in a compose file. */
  public AdminProperties {
    if (password != null && password.isBlank()) {
      password = null;
    }
  }
}
