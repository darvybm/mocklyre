package com.darvybm.mockupapi.exception;

import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A path already belongs to something of another kind: a stream, an endpoint or a resource. The
 * problem body names which ({@code usedBy}) and its route ({@code route}).
 */
public class PathInUseException extends ApplicationException {

  public enum Owner {
    STREAM,
    ENDPOINT,
    RESOURCE
  }

  private final Owner owner;
  private final String route;

  public PathInUseException(Owner owner, String route) {
    super(
        HttpStatus.CONFLICT,
        "path-in-use",
        "Path in use",
        "The " + owner.name().toLowerCase(Locale.ROOT) + " at " + route + " already answers there");
    this.owner = owner;
    this.route = route;
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of("usedBy", owner.name().toLowerCase(Locale.ROOT), "route", route);
  }
}
