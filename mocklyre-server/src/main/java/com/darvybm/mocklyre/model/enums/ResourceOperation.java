package com.darvybm.mocklyre.model.enums;

/** A route a resource answers on its mock API. */
public enum ResourceOperation {
  LIST("GET", false),
  GET("GET", true),
  CREATE("POST", false),
  REPLACE("PUT", true),
  UPDATE("PATCH", true),
  DELETE("DELETE", true);

  private final String method;
  private final boolean onRecord;

  ResourceOperation(String method, boolean onRecord) {
    this.method = method;
    this.onRecord = onRecord;
  }

  public String method() {
    return method;
  }

  /** Whether the route is on one record ({@code /books/{id}}) rather than the collection. */
  public boolean onRecord() {
    return onRecord;
  }

  /** Whether the route changes the records, rather than only reading them. */
  public boolean changesRecords() {
    return this != LIST && this != GET;
  }
}
