package com.darvybm.mockupapi.exception;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A resource cannot go while streams read it or webhooks listen to its changes; the problem body
 * lists the streams' paths and the webhooks' names.
 */
public class ResourceInUseException extends ApplicationException {

  private final List<String> streams;
  private final List<String> webhooks;

  public ResourceInUseException(List<String> streams, List<String> webhooks) {
    super(HttpStatus.CONFLICT, "resource-in-use", "Resource in use", message(streams, webhooks));
    this.streams = List.copyOf(streams);
    this.webhooks = List.copyOf(webhooks);
  }

  private static String message(List<String> streams, List<String> webhooks) {
    List<String> parts = new ArrayList<>();
    if (!streams.isEmpty()) {
      parts.add("Streams read this resource: " + String.join(", ", streams));
    }
    if (!webhooks.isEmpty()) {
      parts.add("Webhooks listen to this resource: " + String.join(", ", webhooks));
    }
    return String.join(". ", parts);
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("streams", streams, "webhooks", webhooks);
  }
}
