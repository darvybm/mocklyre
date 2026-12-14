package com.darvybm.mockupapi.exception;

import org.springframework.http.HttpStatus;

/** An uploaded file cannot be read, such as a file of events with none in it. */
public class InvalidFileException extends ApplicationException {

  public InvalidFileException(String message) {
    super(HttpStatus.BAD_REQUEST, "invalid-file", "File not readable", message);
  }
}
