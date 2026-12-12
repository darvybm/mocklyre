package com.darvybm.mockupapi.model.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;
import java.util.Locale;

/**
 * What a MockupAPI document carries: a whole project or one of its pieces, written in lowercase.
 */
public enum PortableKind {
  PROJECT,
  RESOURCE,
  ENDPOINT,
  STREAM,
  WEBHOOK,
  SCENARIO,
  SEQUENCE,
  CONNECTION;

  @JsonValue
  public String key() {
    return name().toLowerCase(Locale.ROOT);
  }

  @JsonCreator
  public static PortableKind of(String key) {
    return Arrays.stream(values())
        .filter(kind -> kind.key().equals(key))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown kind: " + key));
  }
}
