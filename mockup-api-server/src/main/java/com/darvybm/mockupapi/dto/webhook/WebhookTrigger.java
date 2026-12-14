package com.darvybm.mockupapi.dto.webhook;

import com.darvybm.mockupapi.model.enums.WebhookResourceEvent;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * When a webhook is sent: a change of a resource's records, a stream's event, a schedule, or by
 * hand.
 */
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "kind",
    visible = true)
@JsonSubTypes({
  @JsonSubTypes.Type(value = WebhookTrigger.Resource.class, name = "RESOURCE"),
  @JsonSubTypes.Type(value = WebhookTrigger.Stream.class, name = "STREAM"),
  @JsonSubTypes.Type(value = WebhookTrigger.Schedule.class, name = "SCHEDULE"),
  @JsonSubTypes.Type(value = WebhookTrigger.Manual.class, name = "MANUAL")
})
@Schema(
    description = "When a webhook is sent.",
    oneOf = {
      WebhookTrigger.Resource.class,
      WebhookTrigger.Stream.class,
      WebhookTrigger.Schedule.class,
      WebhookTrigger.Manual.class
    })
public sealed interface WebhookTrigger {

  /** A schedule sends at most every 10 seconds, at least once a week. */
  int EVERY_MIN = 10;

  int EVERY_MAX = 7 * 24 * 3600;

  String kind();

  @Schema(name = "WebhookResourceTrigger")
  record Resource(
      @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = "RESOURCE") String kind,
      @Schema(description = "Base path of the project's resource, such as \"/books\".")
          String resourcePath,
      List<WebhookResourceEvent> events)
      implements WebhookTrigger {

    public Resource {
      events = events == null ? List.of() : List.copyOf(events);
    }

    /** The same trigger on the resource at another path. */
    public Resource at(String path) {
      return new Resource(kind, path, events);
    }
  }

  @Schema(name = "WebhookStreamTrigger")
  record Stream(
      @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = "STREAM") String kind,
      UUID streamId,
      @Schema(
              requiredMode = RequiredMode.REQUIRED,
              description =
                  "What the stream's type field says, such as \"fault\"; null for every event.")
          @Nullable String eventType)
      implements WebhookTrigger {}

  @Schema(name = "WebhookScheduleTrigger")
  record Schedule(
      @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = "SCHEDULE") String kind,
      int everySeconds)
      implements WebhookTrigger {}

  @Schema(
      name = "WebhookManualTrigger",
      description = "Only when asked: from the panel or from tests, with the control key.")
  record Manual(
      @Schema(requiredMode = RequiredMode.REQUIRED, allowableValues = "MANUAL") String kind)
      implements WebhookTrigger {}
}
