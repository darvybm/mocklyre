package com.darvybm.mocklyre.dto.response;

import com.darvybm.mocklyre.dto.request.ResponseSource;
import com.darvybm.mocklyre.model.enums.MatchMode;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Output view of an endpoint response. Named with a {@code Dto} suffix because the entity itself is
 * called {@code EndpointResponse}.
 */
public record EndpointResponseDto(
    UUID id,
    String name,
    boolean defaultResponse,
    int priority,
    MatchMode matchMode,
    int statusCode,
    String contentType,
    Map<String, String> headers,
    @Nullable String body,
    boolean templated,
    int delayMinMs,
    int delayMaxMs,
    int failureRate,
    int failureStatusCode,
    List<ResponseRuleDto> rules,
    @Schema(description = "Where it takes its data; null for the body as it is.")
        @Nullable ResponseSource source) {}
