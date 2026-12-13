package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.HmacAlgorithm;
import com.darvybm.mocklyre.model.enums.SignatureEncoding;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** What a p-endpoint checks before it answers, for testing a client's edge cases. */
public record EndpointChecks(
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description =
                "Refuses with 401 a request whose signature does not match; null for none.")
        @Valid
        @Nullable SignatureCheck signature,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "Fails the first calls, then answers as usual; null for none.")
        @Valid
        @Nullable FailFirst failFirst) {

  public static final EndpointChecks NONE = new EndpointChecks(null, null);

  /**
   * An HMAC of the request's body, as a payment service signs what it sends: the header carries it,
   * optionally after a prefix such as "sha256=".
   */
  public record SignatureCheck(
      @Schema(description = "The header that carries it, such as \"X-Signature\".")
          @NotBlank
          @Size(max = 100)
          @Pattern(regexp = "^[!#$%&'*+.^_`|~0-9A-Za-z-]+$", message = "must be a header name")
          String header,
      @Schema(description = "Shared with whoever signs; never exported.") @NotBlank @Size(max = 500)
          String secret,
      @NotNull HmacAlgorithm algorithm,
      @NotNull SignatureEncoding encoding,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description = "Text before the HMAC, such as \"sha256=\"; null or empty for none.")
          @Size(max = 40)
          @Nullable String prefix) {}

  /** The first {@code times} calls fail with {@code status}; saving the endpoint starts over. */
  public record FailFirst(
      @Schema(requiredMode = RequiredMode.REQUIRED) @Min(1) @Max(1000) int times,
      @Schema(requiredMode = RequiredMode.REQUIRED) @Min(400) @Max(599) int status) {}

  /** Whether the checks check nothing. */
  public static boolean none(@Nullable EndpointChecks checks) {
    return checks == null || (checks.signature() == null && checks.failFirst() == null);
  }
}
