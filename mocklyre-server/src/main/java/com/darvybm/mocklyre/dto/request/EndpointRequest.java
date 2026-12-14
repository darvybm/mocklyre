package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.AuthMode;
import com.darvybm.mocklyre.model.enums.HttpMethod;
import com.darvybm.mocklyre.validation.ValidPathTemplate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A complete endpoint definition: an endpoint is always saved together with its responses. */
public record EndpointRequest(
    @NotBlank @Size(max = 100) String name,
    @Size(max = 1000) String description,
    @NotNull HttpMethod method,
    @NotBlank @Size(max = 255) @ValidPathTemplate String pathTemplate,
    boolean enabled,
    @Future Instant expiresAt,
    AuthMode authMode,
    @Valid @Nullable AuthSettingsRequest auth,
    @NotEmpty @Valid @Size(max = 20) List<ResponseRequest> responses,
    /** Collection that groups it in the panel; null or blank for none. */
    @Size(max = 100) @Nullable String collection,
    /** What it checks before answering: a signature, failing the first calls. Null for none. */
    @Valid @Nullable EndpointChecks checks) {

  /** An endpoint that checks nothing before answering. */
  public EndpointRequest(
      String name,
      String description,
      HttpMethod method,
      String pathTemplate,
      boolean enabled,
      Instant expiresAt,
      AuthMode authMode,
      @Nullable AuthSettingsRequest auth,
      List<ResponseRequest> responses,
      @Nullable String collection) {
    this(
        name,
        description,
        method,
        pathTemplate,
        enabled,
        expiresAt,
        authMode,
        auth,
        responses,
        collection,
        null);
  }

  /** An endpoint in no collection. */
  public EndpointRequest(
      String name,
      String description,
      HttpMethod method,
      String pathTemplate,
      boolean enabled,
      Instant expiresAt,
      AuthMode authMode,
      @Nullable AuthSettingsRequest auth,
      List<ResponseRequest> responses) {
    this(
        name,
        description,
        method,
        pathTemplate,
        enabled,
        expiresAt,
        authMode,
        auth,
        responses,
        null);
  }

  /** An endpoint without its own authentication. */
  public EndpointRequest(
      String name,
      String description,
      HttpMethod method,
      String pathTemplate,
      boolean enabled,
      Instant expiresAt,
      AuthMode authMode,
      List<ResponseRequest> responses) {
    this(
        name,
        description,
        method,
        pathTemplate,
        enabled,
        expiresAt,
        authMode,
        null,
        responses,
        null);
  }
}
