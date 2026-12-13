package com.darvybm.mocklyre.dto.request;

import com.darvybm.mocklyre.exception.InvalidFieldsException;

/** The paths of a mock API kept for the p-endpoints' control endpoints. */
public final class EndpointPaths {

  /** Everything under it answers the p-endpoints' control endpoints. */
  public static final String PREFIX = "/_endpoints";

  private EndpointPaths() {}

  public static boolean reserved(String path) {
    return path.equals(PREFIX) || path.startsWith(PREFIX + "/");
  }

  /** Fails when an endpoint or a resource asks for a path kept for the control endpoints. */
  public static void requireFree(String field, String path) {
    if (reserved(path.strip())) {
      throw InvalidFieldsException.of(
          field, "must not start with " + PREFIX + ", kept for the p-endpoints' control endpoints");
    }
  }
}
