package com.darvybm.mockupapi.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How connections to outside services are kept and used.
 *
 * @param secretKey the key that encrypts the connections' secrets: 32 bytes in Base64, from
 *     MOCKEUS_SECRET_KEY. Without it the server makes one the first time and keeps it in keyFile
 * @param keyFile where the generated key is kept; losing it loses the saved secrets
 * @param timeoutMs how long a test or a send waits for the service
 * @param attempts tries per batch before the destination shows the error and moves on
 */
@Validated
@ConfigurationProperties(prefix = "mockupapi.connectors")
public record ConnectorProperties(
    @Nullable String secretKey,
    @DefaultValue("data/secret.key") Path keyFile,
    @DefaultValue("10000") @Min(1000) @Max(120000) int timeoutMs,
    @DefaultValue("3") @Min(1) @Max(10) int attempts) {}
