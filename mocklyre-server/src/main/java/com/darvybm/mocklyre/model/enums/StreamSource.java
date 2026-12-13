package com.darvybm.mocklyre.model.enums;

/**
 * Where a stream's events come from: fields of its own, a resource's records, or events played
 * back.
 */
public enum StreamSource {
  FIELDS,
  RESOURCE,
  REPLAY
}
