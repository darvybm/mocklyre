package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.model.enums.MatchMode;
import com.darvybm.mocklyre.validation.ValidHttpStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record ResponseRequest(
    @NotBlank @Size(max = 100) String name,
    boolean defaultResponse,
    @Min(0) @Max(1000) int priority,
    MatchMode matchMode,
    @ValidHttpStatus int statusCode,
    @NotBlank @Size(max = 100) String contentType,
    @Size(max = 50) Map<String, String> headers,
    @Size(max = 60_000) String body,
    boolean templated,
    @Min(0) @Max(10_000) int delayMinMs,
    @Min(0) @Max(10_000) int delayMaxMs,
    @Min(0) @Max(100) int failureRate,
    Integer failureStatusCode,
    @Valid @Size(max = 20) List<RuleRequest> rules,
    @Schema(
            description =
                "Where it takes its data: a resource of the project. Null for the body as it is.")
        @Valid
        @Nullable ResponseSource source) {

  /** A response that answers its body as it is. */
  public ResponseRequest(
      String name,
      boolean defaultResponse,
      int priority,
      MatchMode matchMode,
      int statusCode,
      String contentType,
      Map<String, String> headers,
      String body,
      boolean templated,
      int delayMinMs,
      int delayMaxMs,
      int failureRate,
      Integer failureStatusCode,
      List<RuleRequest> rules) {
    this(
        name,
        defaultResponse,
        priority,
        matchMode,
        statusCode,
        contentType,
        headers,
        body,
        templated,
        delayMinMs,
        delayMaxMs,
        failureRate,
        failureStatusCode,
        rules,
        null);
  }
}
