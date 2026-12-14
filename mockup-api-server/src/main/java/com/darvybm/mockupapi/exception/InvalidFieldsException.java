package com.darvybm.mockupapi.exception;

import java.util.List;

/** Rules on several fields of a request that bean validation cannot express. Answered with 400. */
public class InvalidFieldsException extends RuntimeException {

  private final transient List<InvalidField> errors;

  public InvalidFieldsException(List<InvalidField> errors) {
    super("Invalid request");
    this.errors = List.copyOf(errors);
  }

  public static InvalidFieldsException of(String field, String message) {
    return new InvalidFieldsException(List.of(new InvalidField(field, message)));
  }

  public List<InvalidField> getErrors() {
    return errors;
  }
}
