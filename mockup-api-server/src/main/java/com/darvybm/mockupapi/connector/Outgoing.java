package com.darvybm.mockupapi.connector;

import com.darvybm.mockupapi.model.enums.DestinationCompression;
import com.darvybm.mockupapi.model.enums.DestinationFormat;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * A group of events on its way to a destination.
 *
 * @param target the topic, table, index... as the service names it
 * @param partitionKey the event field whose value is each message's key, where the service has keys
 */
public record Outgoing(
    String target,
    List<Item> items,
    DestinationFormat format,
    @Nullable String partitionKey,
    DestinationCompression compression) {

  /**
   * One event.
   *
   * @param event its fields, as the services that need fields read them
   * @param json its text as sent: the event as JSON, or as the stream's chaos left it (broken,
   *     drifted...) when the destination takes the chaos
   * @param type its type, when its source names one (a stream's notices, a webhook's event type)
   */
  public record Item(Map<String, Object> event, String json, @Nullable String type) {}

  public List<Map<String, Object>> events() {
    return items.stream().map(Item::event).toList();
  }

  /** The value of the partition key in an event, as text; null without one. */
  public @Nullable String keyOf(Item item) {
    if (partitionKey == null) {
      return null;
    }
    Object value = item.event().get(partitionKey);
    return value == null ? null : String.valueOf(value);
  }
}
