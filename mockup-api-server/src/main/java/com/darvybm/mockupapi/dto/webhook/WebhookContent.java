package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.WebhookEnvelope;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What a webhook sends: the event's name, how its body is made, extra headers and variants. */
public record WebhookContent(
    @Schema(description = "What the event is called, such as \"payment_intent.succeeded\".")
        String eventType,
    WebhookEnvelope envelope,
    @Schema(
            requiredMode = RequiredMode.REQUIRED,
            description = "The body template when the envelope is CUSTOM, with {{...}} variables.")
        @Nullable String body,
    @Schema(description = "Extra headers, beside the ones every delivery carries.")
        Map<String, String> headers,
    List<WebhookVariant> variants,
    @Schema(
            description =
                "The event's data when it is sent by hand, for a webhook with a manual trigger.")
        Map<String, Object> manualData) {

  public WebhookContent {
    headers =
        headers == null
            ? Map.of()
            : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(headers));
    variants = variants == null ? List.of() : List.copyOf(variants);
    manualData = manualData == null ? Map.of() : manualData;
  }

  public WebhookContent withEventType(String type) {
    return new WebhookContent(type, envelope, body, headers, variants, manualData);
  }

  /** What a new webhook sends: the standard envelope, with the type its trigger proposes. */
  public static WebhookContent defaultFor(WebhookTrigger trigger) {
    return new WebhookContent(
        defaultEventType(trigger), WebhookEnvelope.STANDARD, null, Map.of(), List.of(), Map.of());
  }

  /** "books.created" for a resource, the stream's type, "schedule.tick" or "manual.sent". */
  public static String defaultEventType(WebhookTrigger trigger) {
    return switch (trigger) {
      case WebhookTrigger.Resource resource ->
          slugOf(resource.resourcePath())
              + "."
              + (resource.events().isEmpty()
                  ? "created"
                  : resource.events().getFirst().name().toLowerCase(java.util.Locale.ROOT));
      case WebhookTrigger.Stream stream ->
          stream.eventType() == null || stream.eventType().isBlank()
              ? "update"
              : stream.eventType();
      case WebhookTrigger.Schedule schedule -> "schedule.tick";
      case WebhookTrigger.Manual manual -> "manual.sent";
    };
  }

  /** "/shop/orders" as an event type starts: "shop.orders". */
  public static String slugOf(String path) {
    return (path.startsWith("/") ? path.substring(1) : path).replace('/', '.');
  }
}
