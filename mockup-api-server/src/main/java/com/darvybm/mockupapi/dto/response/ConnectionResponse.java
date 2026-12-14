package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.model.enums.ConnectionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ConnectionResponse(
    UUID id,
    String name,
    @Schema(description = "Service it connects to, such as \"KAFKA\" or \"CLICKHOUSE\".")
        String kind,
    @Schema(
            ref = "#/components/schemas/ConnectionSettings",
            description = "Settings that are not secret. Secrets are never sent back.")
        Map<String, Object> settings,
    @Schema(description = "Names of the secret fields that have a value.") List<String> secretsSet,
    ConnectionStatus status,
    @Nullable String lastError,
    @Nullable Instant lastTestedAt,
    @Schema(description = "How many stream destinations use it.") int usedBy,
    Instant createdAt) {}
