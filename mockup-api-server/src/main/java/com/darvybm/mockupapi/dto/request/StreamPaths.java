package com.darvybm.mockupapi.dto.request;

/** What a stream's path looks like. */
public final class StreamPaths {

  /** Segments of letters, digits and . _ ~ -, such as /sensors/humidity. */
  public static final String PATTERN = "^(?:/[A-Za-z0-9._~-]+)+$";

  public static final String MESSAGE =
      "must start with '/' and have no parameters, such as /sensors";

  /** The segment its control endpoints answer under. */
  public static final String CONTROL = "/_control";

  private StreamPaths() {}
}
