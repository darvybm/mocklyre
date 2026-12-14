package com.darvybm.mockupapi.service;

import com.darvybm.mockupapi.model.enums.FieldType;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Which records of a dataset a list shows and in what order, answered by the database.
 *
 * @param text only records with this text in any value, already {@linkplain ResourceData#normalize
 *     normalized}; null for all
 * @param filters only records whose field has one of the values
 * @param sorts the order, field by field; records keep their own order where these tie
 * @param keyFirst whether the record whose id is exactly the text comes first
 */
public record RecordQuery(
    @Nullable String text, List<Filter> filters, List<Sort> sorts, boolean keyFirst) {

  /** Every record, in its own order. */
  public static final RecordQuery ALL = new RecordQuery(null, List.of(), List.of(), false);

  /**
   * Records whose field has one of the values, compared as the id of a URL is: without case,
   * numbers by value, and an empty value for an empty field. On the id field ({@code key}) values
   * are compared with the records' keys as they are, which the database finds by its index.
   */
  public record Filter(String field, List<String> values, boolean key) {

    public Filter(String field, List<String> values) {
      this(field, values, false);
    }
  }

  /** An order by a field: numbers by value, booleans false first, text without case. */
  public record Sort(String field, FieldType type, boolean descending) {}
}
