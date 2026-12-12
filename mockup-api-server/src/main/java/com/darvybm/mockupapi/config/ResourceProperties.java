package com.darvybm.mockupapi.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How many records resources keep.
 *
 * @param maxRecords records each resource keeps at most, in its real data and in each scenario's;
 *     creating, generating or importing past it is refused. Lists, filters and searches run in the
 *     database, so the limit is about disk and the time to generate them, not memory.
 */
@Validated
@ConfigurationProperties(prefix = "mockupapi.resources")
public record ResourceProperties(@DefaultValue("100000") @Min(1) @Max(10_000_000) int maxRecords) {}
