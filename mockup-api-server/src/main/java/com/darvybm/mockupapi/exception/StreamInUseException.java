package com.darvybm.mockupapi.exception;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** A stream cannot go while webhooks listen to it; the problem body lists their names. */
public class StreamInUseException extends ApplicationException {

  private final List<String> webhooks;

  public StreamInUseException(List<String> webhooks) {
    super(
        HttpStatus.CONFLICT,
        "stream-in-use",
        "Stream in use",
        "Webhooks listen to this stream: " + String.join(", ", webhooks));
    this.webhooks = List.copyOf(webhooks);
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("webhooks", webhooks);
  }
}
