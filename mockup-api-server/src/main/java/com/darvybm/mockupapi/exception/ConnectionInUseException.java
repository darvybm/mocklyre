package com.darvybm.mockupapi.exception;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** A connection cannot go while destinations send through it; the body says how many. */
public class ConnectionInUseException extends ApplicationException {

  private final long usedBy;

  public ConnectionInUseException(long usedBy) {
    super(
        HttpStatus.CONFLICT,
        "connection-in-use",
        "Connection in use",
        usedBy == 1
            ? "A destination still sends through this connection"
            : usedBy + " destinations still send through this connection");
    this.usedBy = usedBy;
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("usedBy", usedBy);
  }
}
