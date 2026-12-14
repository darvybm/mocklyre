package com.darvybm.mockupapi.model.enums;

/** What an import of records does with the ones a resource has. */
public enum ImportMode {
  /** The file's records take the place of all of them; the old list is kept as a snapshot. */
  REPLACE,
  /** The file's records go after them; a key already in the list is refused. */
  APPEND
}
