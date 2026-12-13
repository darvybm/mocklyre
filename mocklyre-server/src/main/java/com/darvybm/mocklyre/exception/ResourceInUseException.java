package com.darvybm.mocklyre.exception;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A resource cannot go while streams read it, webhooks listen to its changes or endpoints answer
 * with its records; the problem body lists the streams' paths, the webhooks' names and the
 * endpoints, such as "GET /users/me".
 */
public class ResourceInUseException extends ApplicationException {

  private final List<String> streams;
  private final List<String> webhooks;
  private final List<String> endpoints;

  public ResourceInUseException(
      List<String> streams, List<String> webhooks, List<String> endpoints) {
    super(
        HttpStatus.CONFLICT,
        "resource-in-use",
        "Resource in use",
        message(streams, webhooks, endpoints));
    this.streams = List.copyOf(streams);
    this.webhooks = List.copyOf(webhooks);
    this.endpoints = List.copyOf(endpoints);
  }

  private static String message(
      List<String> streams, List<String> webhooks, List<String> endpoints) {
    List<String> parts = new ArrayList<>();
    if (!streams.isEmpty()) {
      parts.add("Streams read this resource: " + String.join(", ", streams));
    }
    if (!webhooks.isEmpty()) {
      parts.add("Webhooks listen to this resource: " + String.join(", ", webhooks));
    }
    if (!endpoints.isEmpty()) {
      parts.add("Endpoints answer with its records: " + String.join(", ", endpoints));
    }
    return String.join(". ", parts);
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("streams", streams, "webhooks", webhooks, "endpoints", endpoints);
  }
}
