package com.darvybm.mockupapi.stream;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import org.jspecify.annotations.Nullable;

/** Times as events carry them. */
public final class StreamTimes {

  private StreamTimes() {}

  /**
   * A time as epoch milliseconds: a number already, or an ISO-8601 text with or without offset
   * (without one, UTC); else null.
   */
  public static @Nullable Long epochMillis(@Nullable Object value) {
    if (value instanceof Number number) {
      return number.longValue();
    }
    if (!(value instanceof String text)) {
      return null;
    }
    try {
      return Instant.parse(text).toEpochMilli();
    } catch (DateTimeParseException e) {
      // Not with a Z; try with an offset or none.
    }
    try {
      return OffsetDateTime.parse(text).toInstant().toEpochMilli();
    } catch (DateTimeParseException e) {
      // Not with an offset either.
    }
    try {
      return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli();
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
