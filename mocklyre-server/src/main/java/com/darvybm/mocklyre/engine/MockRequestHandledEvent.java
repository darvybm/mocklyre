package com.darvybm.mocklyre.engine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Published after the engine answers a request; the inspector records it. Identifiers are {@code
 * null} when the request did not reach that far.
 *
 * @param answeredBy name of the endpoint or the resource that answered
 * @param responseName name of the endpoint's response that was chosen
 * @param keyHeaders headers that carry API keys of the project or the endpoint
 * @param request the request as received
 * @param response the response as sent
 */
public record MockRequestHandledEvent(
    @Nullable UUID projectId,
    @Nullable UUID endpointId,
    @Nullable UUID responseId,
    @Nullable String answeredBy,
    @Nullable String responseName,
    List<String> keyHeaders,
    String method,
    String path,
    int status,
    long durationMs,
    Instant handledAt,
    IncomingRequest request,
    EngineResponse response) {}
