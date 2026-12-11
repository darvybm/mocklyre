package com.darvybm.mockupapi.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How webhooks are sent.
 *
 * @param allowPrivateTargets whether deliveries may go to localhost and private networks, where the
 *     app being built usually runs; turn it off on a public instance, so nobody uses it to reach
 *     the server's own network
 * @param perSecond events each webhook sends per second at most, triggered on their own; the rest
 *     are dropped, so a fast stream cannot flood the app
 * @param inFlight requests on their way at once, all webhooks together
 */
@Validated
@ConfigurationProperties(prefix = "mockupapi.webhooks")
public record WebhookProperties(
    @DefaultValue("true") boolean allowPrivateTargets,
    @DefaultValue("20") @Min(1) @Max(1000) int perSecond,
    @DefaultValue("64") @Min(1) @Max(1024) int inFlight) {}
