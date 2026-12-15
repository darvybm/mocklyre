package com.darvybm.mocklyre.model.enums;

/** What a response that reads from a resource does with its records. */
public enum SourceAction {
  /** A page of records, filtered, sorted and paged like the resource's list. */
  LIST,
  /** One record, found by its id. */
  GET,
  /** Adds a record. */
  CREATE,
  /** Changes some values of one record. */
  UPDATE,
  /** Removes one record and answers it. */
  DELETE;

  /** Whether the action works on one record, found by the key the response gives. */
  public boolean onRecord() {
    return this == GET || this == UPDATE || this == DELETE;
  }

  /** Whether the action saves values: the request's body or the response's own. */
  public boolean saves() {
    return this == CREATE || this == UPDATE;
  }

  /** Whether the action changes the records, rather than only reading them. */
  public boolean changesRecords() {
    return this != LIST && this != GET;
  }
}
