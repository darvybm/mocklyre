package com.darvybm.mockupapi.connector;

/** A service could not be reached or refused what was sent; the message says why, for people. */
public class ConnectorException extends RuntimeException {

  public ConnectorException(String message) {
    super(message);
  }

  public ConnectorException(String message, Throwable cause) {
    super(message, cause);
  }

  /** What to show of any failure: its own words, or the cause's. */
  public static String describe(Throwable failure) {
    if (failure instanceof ConnectorException) {
      return failure.getMessage();
    }
    Throwable root = failure;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    String message = root.getMessage();
    String text =
        message == null || message.isBlank()
            ? root.getClass().getSimpleName()
            : root.getClass().getSimpleName() + ": " + message;
    return text.length() > 480 ? text.substring(0, 480) + "..." : text;
  }
}
