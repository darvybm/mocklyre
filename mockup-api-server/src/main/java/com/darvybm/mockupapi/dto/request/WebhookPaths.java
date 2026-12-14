package com.darvybm.mockupapi.dto.request;

import com.darvybm.mockupapi.exception.InvalidFieldsException;

/** The paths of a mock API kept for the webhooks' control endpoints. */
public final class WebhookPaths {

  /** Everything under it answers the webhooks' control endpoints. */
  public static final String PREFIX = "/_webhooks";

  private WebhookPaths() {}

  public static boolean reserved(String path) {
    return path.equals(PREFIX) || path.startsWith(PREFIX + "/");
  }

  /** Fails when an endpoint, a resource or a stream asks for a path kept for webhooks. */
  public static void requireFree(String field, String path) {
    if (reserved(path.strip())) {
      throw InvalidFieldsException.of(
          field, "must not start with " + PREFIX + ", kept for the webhooks' control endpoints");
    }
  }
}
