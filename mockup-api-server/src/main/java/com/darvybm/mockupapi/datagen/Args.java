package com.darvybm.mockupapi.datagen;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** A generator's arguments by position; a missing or mistyped one takes its default. */
record Args(List<@Nullable Object> values) {

  double number(int index, double fallback) {
    return index < values.size() && values.get(index) instanceof Number number
        ? number.doubleValue()
        : fallback;
  }

  int integer(int index, int fallback) {
    return (int) Math.round(number(index, fallback));
  }

  String text(int index, String fallback) {
    return index < values.size() && values.get(index) instanceof String text && !text.isBlank()
        ? text
        : fallback;
  }
}
