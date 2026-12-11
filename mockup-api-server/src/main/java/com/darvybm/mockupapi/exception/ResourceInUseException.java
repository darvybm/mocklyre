package com.darvybm.mockupapi.exception;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** A resource cannot go while streams read it; the problem body lists their paths. */
public class ResourceInUseException extends ApplicationException {

  private final List<String> streams;

  public ResourceInUseException(List<String> streams) {
    super(
        HttpStatus.CONFLICT,
        "resource-in-use",
        "Resource in use",
        "Streams read this resource: " + String.join(", ", streams));
    this.streams = List.copyOf(streams);
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("streams", streams);
  }
}
