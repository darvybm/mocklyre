package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.webhook.WebhookChaos;
import com.darvybm.mockupapi.dto.webhook.WebhookContent;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliveryBucket;
import com.darvybm.mockupapi.dto.webhook.WebhookDeliverySettings;
import com.darvybm.mockupapi.dto.webhook.WebhookLastDelivery;
import com.darvybm.mockupapi.dto.webhook.WebhookSignature;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A webhook with everything that shapes its deliveries. */
public record WebhookDetailResponse(
    UUID id,
    String name,
    @Nullable String icon,
    String url,
    WebhookStatus status,
    WebhookTrigger trigger,
    int deliveriesToday,
    List<WebhookDeliveryBucket> recent,
    @Nullable WebhookLastDelivery lastDelivery,
    Instant updatedAt,
    WebhookContent content,
    WebhookDeliverySettings delivery,
    WebhookSignature signature,
    WebhookChaos chaos,
    @Schema(
            description =
                "Secret for the control endpoints tests call, in the X-Control-Key header.")
        String controlKey) {}
