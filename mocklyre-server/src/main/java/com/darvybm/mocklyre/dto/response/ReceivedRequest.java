package com.darvybm.mocklyre.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A call a p-endpoint received, as a test reads it from the endpoint's control endpoint. */
public record ReceivedRequest(
    Instant at,
    String method,
    @Schema(description = "Relative to the mock API, such as /orders/42.") String path,
    @Schema(description = "The first value of each query parameter.") Map<String, String> query,
    @Schema(
            description =
                "The first value of each header, by its name in lower case; secrets masked.")
        Map<String, String> headers,
    @Schema(requiredMode = RequiredMode.REQUIRED, description = "Null when it had none.")
        @Nullable String body,
    @Schema(description = "What the mock answered.") int status) {}
