package com.darvybm.mockupapi.dto.response;

import com.darvybm.mockupapi.dto.webhook.WebhookDeliveryBucket;
import com.darvybm.mockupapi.dto.webhook.WebhookLastDelivery;
import com.darvybm.mockupapi.dto.webhook.WebhookTrigger;
import com.darvybm.mockupapi.model.enums.WebhookStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record WebhookSummaryResponse(
    UUID id,
    String name,
    @Schema(description = "Icon key, such as \"bell\"; null for the default.")
        @Nullable String icon,
    @Schema(
            description =
                "Where it is sent: the app being built, such as"
                    + " \"http://localhost:3000/hooks/orders\".")
        String url,
    WebhookStatus status,
    WebhookTrigger trigger,
    @Schema(description = "Attempts made today.") int deliveriesToday,
    @Schema(description = "Last 24 hours, oldest first.") List<WebhookDeliveryBucket> recent,
    @Nullable WebhookLastDelivery lastDelivery,
    Instant updatedAt) {}
